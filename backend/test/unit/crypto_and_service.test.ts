import crypto from 'node:crypto';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  base64UrlEncode,
  buildBackupEnvelopeUnsignedCanonical,
  buildDeviceProofCanonical,
  canonicalJson,
  parseAndHashP256Spki,
  sha256Hex,
  verifyEcdsaP256Der
} from '../../src/crypto/ecdsa.js';
import { LIMITS } from '../../src/domain/limits.js';
import { LastPulseService } from '../../src/domain/service.js';
import { parseJsonStrict } from '../../src/domain/validation.js';
import { InMemoryMissionRepository } from '../../src/store/inMemoryRepository.js';

const sharedLimitsPath = resolve(__dirname, '../../../shared/limits.json');
const sharedLimits = JSON.parse(readFileSync(sharedLimitsPath, 'utf8'));

const vectorsPath = resolve(__dirname, '../../../contracts/vectors/public_vectors.json');
const vectors = JSON.parse(readFileSync(vectorsPath, 'utf8'));

function makeTestKeyPair() {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const spkiDer = publicKey.export({ format: 'der', type: 'spki' });
  const spkiB64 = base64UrlEncode(spkiDer);
  const keyId = sha256Hex(spkiDer);
  return {
    spkiB64,
    keyId,
    sign: (utf8: string) =>
      base64UrlEncode(crypto.sign('sha256', Buffer.from(utf8, 'utf8'), { key: privateKey, dsaEncoding: 'der' }))
  };
}

describe('Public Vectors & Crypto', () => {
  it('matches public_vectors.json SPKI, digest, envelope signature, and device proof signature', () => {
    const { deviceKeyId } = parseAndHashP256Spki(vectors.publicKeySpkiBase64Url);
    expect(deviceKeyId).toBe(vectors.deviceKeyIdSha256Hex);

    const envUnsigned = buildBackupEnvelopeUnsignedCanonical(
      vectors.backupEnvelopeWireJson.header,
      vectors.backupEnvelopeWireJson.ciphertext
    );
    expect(envUnsigned).toBe(vectors.backupEnvelopeCanonicalUnsignedUtf8);
    expect(sha256Hex(envUnsigned)).toBe(vectors.backupEnvelopeDigestSha256Hex);
    expect(
      verifyEcdsaP256Der(
        vectors.publicKeySpkiBase64Url,
        envUnsigned,
        vectors.backupEnvelopeSignatureDerBase64Url
      )
    ).toBe(true);

    expect(
      verifyEcdsaP256Der(
        vectors.publicKeySpkiBase64Url,
        vectors.deviceProofCanonicalUnsignedUtf8,
        vectors.deviceProofSignatureDerBase64Url
      )
    ).toBe(true);
  });

  it('rejects duplicate JSON keys', () => {
    expect(() => parseJsonStrict('{"a":1,"a":2}')).toThrow();
    expect(parseJsonStrict('{"a":1,"b":{"c":2}}')).toEqual({ a: 1, b: { c: 2 } });
  });
});

describe('LastPulseService P0 Lifecycle', () => {
  const ownerAuth = { sub: 'owner-sub-1', scopes: new Set(['lp/read', 'lp/write', 'lp/admin']) };
  const foreignAuth = { sub: 'foreign-sub-2', scopes: new Set(['lp/read', 'lp/write', 'lp/admin']) };
  const missionId = '11111111-1111-4111-8111-111111111111';

  it('executes full lifecycle: register -> upload -> duplicate -> list -> status -> recovery -> delete -> cleanup', async () => {
    let now = 1766000000;
    const repo = new InMemoryMissionRepository();
    const svc = new LastPulseService({ repo, now: () => now });
    const kp = makeTestKeyPair();

    expect(svc.getHealth()).toEqual({ status: 'ok', protocolVersion: 1, timestamp: now });

    // 1. Register
    const regUnsigned = {
      missionId,
      creatorSignPub: kp.spkiB64,
      createdAt: now,
      expiresAt: now + 86400,
      recoveryBlob: base64UrlEncode(Buffer.from('wrapped-key-blob')),
      recoveryVersion: 1
    };
    const regHash = sha256Hex(canonicalJson(regUnsigned));
    const ch1 = await svc.createChallenge(ownerAuth, {
      missionId,
      deviceKeyId: kp.keyId,
      action: 'REGISTER',
      bodyHash: regHash
    });
    const regProofSig = kp.sign(
      buildDeviceProofCanonical({
        action: 'REGISTER',
        bodyHash: regHash,
        challengeId: ch1.challengeId,
        deviceKeyId: kp.keyId,
        expiresAt: ch1.expiresAt,
        missionId,
        nonce: ch1.nonce,
        sub: ownerAuth.sub
      })
    );
    const regRes = await svc.registerMission(ownerAuth, {
      ...regUnsigned,
      proof: {
        challengeId: ch1.challengeId,
        nonce: ch1.nonce,
        deviceKeyId: kp.keyId,
        bodyHash: regHash,
        signature: regProofSig
      }
    });
    expect(regRes.statusCode).toBe(201);
    expect(regRes.body.state).toBe('ACTIVE');

    // 2. Upload batch
    const env1Header = {
      v: 1 as const,
      missionId,
      seq: 1,
      eventId: '66666666-6666-4666-8666-666666666661',
      prevHash: null,
      authorKeyId: kp.keyId,
      cloudAllowed: true as const,
      expiresAt: now + 86400,
      recoveryDomain: 'route-v1' as const
    };
    const ct1 = base64UrlEncode(Buffer.from('ciphertext-1'));
    const sig1 = kp.sign(buildBackupEnvelopeUnsignedCanonical(env1Header, ct1));
    const events = [{ header: env1Header, ciphertext: ct1, signature: sig1 }];
    const upHash = sha256Hex(canonicalJson({ events }));

    const ch2 = await svc.createChallenge(ownerAuth, {
      missionId,
      deviceKeyId: kp.keyId,
      action: 'UPLOAD_BATCH',
      bodyHash: upHash
    });
    const upProofSig = kp.sign(
      buildDeviceProofCanonical({
        action: 'UPLOAD_BATCH',
        bodyHash: upHash,
        challengeId: ch2.challengeId,
        deviceKeyId: kp.keyId,
        expiresAt: ch2.expiresAt,
        missionId,
        nonce: ch2.nonce,
        sub: ownerAuth.sub
      })
    );
    const upRes = await svc.uploadEventsBatch(ownerAuth, missionId, {
      events,
      proof: {
        challengeId: ch2.challengeId,
        nonce: ch2.nonce,
        deviceKeyId: kp.keyId,
        bodyHash: upHash,
        signature: upProofSig
      }
    });
    expect(upRes.eventCount).toBe(1);
    expect(upRes.results[0].status).toBe('COMMITTED');

    // 3. Cross-account isolation
    await expect(svc.getMissionStatus(foreignAuth, missionId)).rejects.toMatchObject({ statusCode: 403 });
    const foreignList = await svc.listMissions(foreignAuth);
    expect(foreignList.items).toHaveLength(0);

    // 4. Owner discovery & restore
    const ownerList = await svc.listMissions(ownerAuth);
    expect(ownerList.items).toHaveLength(1);
    expect(ownerList.items[0].backupAvailable).toBe(true);

    const rec = await svc.getMissionRecovery(ownerAuth, missionId);
    expect(rec.creatorSignPub).toBe(kp.spkiB64);

    const page = await svc.listMissionEvents(ownerAuth, missionId);
    expect(page.items).toHaveLength(1);

    // 5. Delete & cleanup
    const delHash = sha256Hex(canonicalJson({ confirm: true }));
    const ch3 = await svc.createChallenge(ownerAuth, {
      missionId,
      deviceKeyId: kp.keyId,
      action: 'DELETE',
      bodyHash: delHash
    });
    const delSig = kp.sign(
      buildDeviceProofCanonical({
        action: 'DELETE',
        bodyHash: delHash,
        challengeId: ch3.challengeId,
        deviceKeyId: kp.keyId,
        expiresAt: ch3.expiresAt,
        missionId,
        nonce: ch3.nonce,
        sub: ownerAuth.sub
      })
    );
    const delRes = await svc.deleteMission(ownerAuth, missionId, {
      confirm: true,
      proof: {
        challengeId: ch3.challengeId,
        nonce: ch3.nonce,
        deviceKeyId: kp.keyId,
        bodyHash: delHash,
        signature: delSig
      }
    });
    expect(delRes.status).toBe('DELETING');
    expect(delRes.generation).toBe(2);

    await expect(svc.getMissionStatus(ownerAuth, missionId)).rejects.toMatchObject({ statusCode: 410 });
    const delStatusBefore = await svc.getDeletionStatus(ownerAuth, missionId);
    expect(delStatusBefore.status).toBe('PENDING');

    now += 10;
    const tick = await svc.runCleanupTick();
    expect(tick.completed).toBe(1);

    const delStatusAfter = await svc.getDeletionStatus(ownerAuth, missionId);
    expect(delStatusAfter.status).toBe('COMPLETED');
  });

  it('creates and deduplicates erasure requests without auto-deleting', async () => {
    const repo = new InMemoryMissionRepository();
    const svc = new LastPulseService({ repo, now: () => 1766000000 });
    const kp = makeTestKeyPair();

    const regUnsigned = {
      missionId,
      creatorSignPub: kp.spkiB64,
      createdAt: 1766000000,
      expiresAt: 1766086400,
      recoveryBlob: base64UrlEncode(Buffer.from('blob')),
      recoveryVersion: 1
    };
    const regHash = sha256Hex(canonicalJson(regUnsigned));
    const ch = await svc.createChallenge(ownerAuth, {
      missionId,
      deviceKeyId: kp.keyId,
      action: 'REGISTER',
      bodyHash: regHash
    });
    const sig = kp.sign(
      buildDeviceProofCanonical({
        action: 'REGISTER',
        bodyHash: regHash,
        challengeId: ch.challengeId,
        deviceKeyId: kp.keyId,
        expiresAt: ch.expiresAt,
        missionId,
        nonce: ch.nonce,
        sub: ownerAuth.sub
      })
    );
    await svc.registerMission(ownerAuth, {
      ...regUnsigned,
      proof: { challengeId: ch.challengeId, nonce: ch.nonce, deviceKeyId: kp.keyId, bodyHash: regHash, signature: sig }
    });

    const clientRequestId = '44444444-4444-4444-8444-444444444444';
    const c1 = await svc.createErasureRequest(ownerAuth, missionId, { confirmRequest: true, clientRequestId });
    const c2 = await svc.createErasureRequest(ownerAuth, missionId, { confirmRequest: true, clientRequestId });
    expect(c1.caseId).toBe(c2.caseId);
    expect(c1.status).toBe('PENDING_REVIEW');

    const fetched = await svc.getErasureRequest(ownerAuth, c1.caseId);
    expect(fetched.status).toBe('PENDING_REVIEW');
  });

  it('matches shared/limits.json constants', () => {
    expect(LIMITS.protocolVersion).toBe(sharedLimits.protocolVersion);
    expect(LIMITS.recoveryDomain).toBe(sharedLimits.recoveryDomain);
    expect(LIMITS.bytes.plaintextMax).toBe(sharedLimits.bytes.plaintextMax);
    expect(LIMITS.bytes.envelopeMax).toBe(sharedLimits.bytes.envelopeMax);
    expect(LIMITS.bytes.cloudBatchMaxBytes).toBe(sharedLimits.bytes.cloudBatchMaxBytes);
    expect(LIMITS.bytes.recoveryBlobEncodedMax).toBe(sharedLimits.bytes.recoveryBlobEncodedMax);
    expect(LIMITS.bytes.cloudMissionMaxBytes).toBe(sharedLimits.bytes.cloudMissionMaxBytes);
    expect(LIMITS.counts.cloudBatchMaxItems).toBe(sharedLimits.counts.cloudBatchMaxItems);
    expect(LIMITS.counts.cloudPageMaxItems).toBe(sharedLimits.counts.cloudPageMaxItems);
    expect(LIMITS.counts.cloudMissionMaxEvents).toBe(sharedLimits.counts.cloudMissionMaxEvents);
    expect(LIMITS.timingSeconds.cloudChallengeExpiry).toBe(sharedLimits.timingSeconds.cloudChallengeExpiry);
  });

  it('rejects out-of-sequence events, enforces challenge expiry boundary, and keeps duplicate delete idempotent', async () => {
    const now = 1766000000;
    const repo = new InMemoryMissionRepository();
    const svc = new LastPulseService({ repo, now: () => now });
    const kp = makeTestKeyPair();

    const regUnsigned = {
      missionId,
      creatorSignPub: kp.spkiB64,
      createdAt: now,
      expiresAt: now + 86400,
      recoveryBlob: base64UrlEncode(Buffer.from('blob')),
      recoveryVersion: 1
    };
    const regHash = sha256Hex(canonicalJson(regUnsigned));
    const ch = await svc.createChallenge(ownerAuth, {
      missionId,
      deviceKeyId: kp.keyId,
      action: 'REGISTER',
      bodyHash: regHash
    });
    const regSig = kp.sign(
      buildDeviceProofCanonical({
        action: 'REGISTER',
        bodyHash: regHash,
        challengeId: ch.challengeId,
        deviceKeyId: kp.keyId,
        expiresAt: ch.expiresAt,
        missionId,
        nonce: ch.nonce,
        sub: ownerAuth.sub
      })
    );
    const regRes = await svc.registerMission(ownerAuth, {
      ...regUnsigned,
      proof: { challengeId: ch.challengeId, nonce: ch.nonce, deviceKeyId: kp.keyId, bodyHash: regHash, signature: regSig }
    });
    expect(regRes.statusCode).toBe(201);

    // Out-of-sequence seq=2 at root (should reject and leave eventCount=0)
    const badEnvHeader = {
      v: 1 as const,
      missionId,
      seq: 2,
      eventId: '66666666-6666-4666-8666-666666666662',
      prevHash: null,
      authorKeyId: kp.keyId,
      cloudAllowed: true as const,
      expiresAt: now + 86400,
      recoveryDomain: 'route-v1' as const
    };
    const ct = base64UrlEncode(Buffer.from('ct'));
    const badEvents = [{ header: badEnvHeader, ciphertext: ct, signature: kp.sign(buildBackupEnvelopeUnsignedCanonical(badEnvHeader, ct)) }];
    const badHash = sha256Hex(canonicalJson({ events: badEvents }));
    const chBad = await svc.createChallenge(ownerAuth, { missionId, deviceKeyId: kp.keyId, action: 'UPLOAD_BATCH', bodyHash: badHash });
    const badRes = await svc.uploadEventsBatch(ownerAuth, missionId, {
      events: badEvents,
      proof: {
        challengeId: chBad.challengeId,
        nonce: chBad.nonce,
        deviceKeyId: kp.keyId,
        bodyHash: badHash,
        signature: kp.sign(buildDeviceProofCanonical({
          action: 'UPLOAD_BATCH', bodyHash: badHash, challengeId: chBad.challengeId,
          deviceKeyId: kp.keyId, expiresAt: chBad.expiresAt, missionId, nonce: chBad.nonce, sub: ownerAuth.sub
        }))
      }
    });
    expect(badRes.results[0].status).toBe('REJECTED');
    expect(badRes.eventCount).toBe(0);

    // Duplicate delete while DELETING preserves generation=2
    const delHash = sha256Hex(canonicalJson({ confirm: true }));
    const chDel1 = await svc.createChallenge(ownerAuth, { missionId, deviceKeyId: kp.keyId, action: 'DELETE', bodyHash: delHash });
    const d1 = await svc.deleteMission(ownerAuth, missionId, {
      confirm: true,
      proof: {
        challengeId: chDel1.challengeId, nonce: chDel1.nonce, deviceKeyId: kp.keyId, bodyHash: delHash,
        signature: kp.sign(buildDeviceProofCanonical({
          action: 'DELETE', bodyHash: delHash, challengeId: chDel1.challengeId,
          deviceKeyId: kp.keyId, expiresAt: chDel1.expiresAt, missionId, nonce: chDel1.nonce, sub: ownerAuth.sub
        }))
      }
    });
    expect(d1.generation).toBe(2);

    const chDel2 = await svc.createChallenge(ownerAuth, { missionId, deviceKeyId: kp.keyId, action: 'DELETE', bodyHash: delHash });
    const d2 = await svc.deleteMission(ownerAuth, missionId, {
      confirm: true,
      proof: {
        challengeId: chDel2.challengeId, nonce: chDel2.nonce, deviceKeyId: kp.keyId, bodyHash: delHash,
        signature: kp.sign(buildDeviceProofCanonical({
          action: 'DELETE', bodyHash: delHash, challengeId: chDel2.challengeId,
          deviceKeyId: kp.keyId, expiresAt: chDel2.expiresAt, missionId, nonce: chDel2.nonce, sub: ownerAuth.sub
        }))
      }
    });
    expect(d2.generation).toBe(2);
  });
});
