import crypto from 'node:crypto';
import type { APIGatewayProxyEventV2WithJWTAuthorizer, APIGatewayProxyStructuredResultV2 } from 'aws-lambda';
import { describe, expect, it } from 'vitest';
import {
  base64UrlEncode,
  buildBackupEnvelopeUnsignedCanonical,
  buildDeviceProofCanonical,
  canonicalJson,
  sha256Hex
} from '../../src/crypto/ecdsa.js';
import { LastPulseService } from '../../src/domain/service.js';
import { createApiHandler } from '../../src/handlers/api.js';
import { InMemoryMissionRepository } from '../../src/store/inMemoryRepository.js';

function makeKeyPair() {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const spkiDer = publicKey.export({ format: 'der', type: 'spki' });
  return {
    spkiB64: base64UrlEncode(spkiDer),
    keyId: sha256Hex(spkiDer),
    sign: (utf8: string) =>
      base64UrlEncode(crypto.sign('sha256', Buffer.from(utf8, 'utf8'), { key: privateKey, dsaEncoding: 'der' }))
  };
}

function makeEvent(
  method: string,
  rawPath: string,
  body?: unknown,
  jwt?: { sub: string; scope: string },
  queryStringParameters?: Record<string, string>
): APIGatewayProxyEventV2WithJWTAuthorizer {
  return {
    version: '2.0',
    routeKey: `${method} ${rawPath}`,
    rawPath,
    rawQueryString: '',
    queryStringParameters,
    headers: { 'content-type': 'application/json' },
    isBase64Encoded: false,
    body: body !== undefined ? JSON.stringify(body) : undefined,
    requestContext: {
      accountId: '000000000000',
      apiId: 'local',
      domainName: 'local',
      domainPrefix: 'local',
      http: {
        method,
        path: rawPath,
        protocol: 'HTTP/1.1',
        sourceIp: '127.0.0.1',
        userAgent: 'vitest'
      },
      requestId: 'req-test-1',
      routeKey: `${method} ${rawPath}`,
      stage: '$default',
      time: '18/Dec/2026:00:00:00 +0000',
      timeEpoch: 1766000000000,
      authorizer: jwt
        ? {
            jwt: {
              claims: {
                sub: jwt.sub,
                token_use: 'access',
                scope: jwt.scope
              },
              scopes: jwt.scope.split(' ')
            },
            principalId: jwt.sub
          }
        : undefined
    } as unknown as APIGatewayProxyEventV2WithJWTAuthorizer['requestContext']
  };
}

describe('API Gateway Handler Contract (P0 routes)', () => {
  it('serves GET /v1/health publicly and rejects unauthenticated /v1/missions', async () => {
    const svc = new LastPulseService({ repo: new InMemoryMissionRepository(), now: () => 1766000000 });
    const handler = createApiHandler(svc);

    const health = (await handler(makeEvent('GET', '/v1/health'))) as APIGatewayProxyStructuredResultV2;
    expect(health.statusCode).toBe(200);
    expect(JSON.parse(health.body!)).toEqual({
      status: 'ok',
      protocolVersion: 1,
      timestamp: 1766000000
    });

    const unauth = (await handler(makeEvent('GET', '/v1/missions'))) as APIGatewayProxyStructuredResultV2;
    expect(unauth.statusCode).toBe(401);
    expect(JSON.parse(unauth.body!)).toEqual({
      requestId: 'req-test-1',
      error: { code: 'UNAUTHORIZED', retryable: false }
    });
  });

  it('validates all P0 route groups, snapshot cursor rejection, foreign denial, and erasure', async () => {
    const now = 1766000000;
    const svc = new LastPulseService({ repo: new InMemoryMissionRepository(), now: () => now });
    const handler = createApiHandler(svc);
    const kp = makeKeyPair();
    const owner = { sub: 'owner-sub', scope: 'lp/read lp/write lp/admin' };
    const foreign = { sub: 'foreign-sub', scope: 'lp/read lp/write lp/admin' };
    const missionId = '11111111-1111-4111-8111-111111111111';

    // Register
    const regUnsigned = {
      missionId,
      creatorSignPub: kp.spkiB64,
      createdAt: now,
      expiresAt: now + 86400,
      recoveryBlob: base64UrlEncode(Buffer.from('blob')),
      recoveryVersion: 1
    };
    const regHash = sha256Hex(canonicalJson(regUnsigned));
    const ch1Res = (await handler(
      makeEvent('POST', '/v1/challenges', { missionId, deviceKeyId: kp.keyId, action: 'REGISTER', bodyHash: regHash }, owner)
    )) as APIGatewayProxyStructuredResultV2;
    expect(ch1Res.statusCode).toBe(201);
    const ch1 = JSON.parse(ch1Res.body!);

    const regRes = (await handler(
      makeEvent(
        'POST',
        '/v1/missions',
        {
          ...regUnsigned,
          proof: {
            challengeId: ch1.challengeId, nonce: ch1.nonce, deviceKeyId: kp.keyId, bodyHash: regHash,
            signature: kp.sign(buildDeviceProofCanonical({
              action: 'REGISTER', bodyHash: regHash, challengeId: ch1.challengeId,
              deviceKeyId: kp.keyId, expiresAt: ch1.expiresAt, missionId, nonce: ch1.nonce, sub: owner.sub
            }))
          }
        },
        owner
      )
    )) as APIGatewayProxyStructuredResultV2;
    expect(regRes.statusCode).toBe(201);

    // Upload 1 event
    const envHeader = {
      v: 1 as const, missionId, seq: 1, eventId: '66666666-6666-4666-8666-666666666601',
      prevHash: null, authorKeyId: kp.keyId, cloudAllowed: true as const, expiresAt: now + 86400, recoveryDomain: 'route-v1' as const
    };
    const ct = base64UrlEncode(Buffer.from('ct-1'));
    const events = [{ header: envHeader, ciphertext: ct, signature: kp.sign(buildBackupEnvelopeUnsignedCanonical(envHeader, ct)) }];
    const upHash = sha256Hex(canonicalJson({ events }));
    const ch2 = JSON.parse(
      ((await handler(
        makeEvent('POST', '/v1/challenges', { missionId, deviceKeyId: kp.keyId, action: 'UPLOAD_BATCH', bodyHash: upHash }, owner)
      )) as APIGatewayProxyStructuredResultV2).body!
    );
    const upRes = (await handler(
      makeEvent(
        'POST',
        `/v1/missions/${missionId}/events:batch`,
        {
          events,
          proof: {
            challengeId: ch2.challengeId, nonce: ch2.nonce, deviceKeyId: kp.keyId, bodyHash: upHash,
            signature: kp.sign(buildDeviceProofCanonical({
              action: 'UPLOAD_BATCH', bodyHash: upHash, challengeId: ch2.challengeId,
              deviceKeyId: kp.keyId, expiresAt: ch2.expiresAt, missionId, nonce: ch2.nonce, sub: owner.sub
            }))
          }
        },
        owner
      )
    )) as APIGatewayProxyStructuredResultV2;
    expect(upRes.statusCode).toBe(200);

    // Status, recovery, events, foreign denial
    expect(((await handler(makeEvent('GET', `/v1/missions/${missionId}/status`, undefined, owner))) as APIGatewayProxyStructuredResultV2).statusCode).toBe(200);
    expect(((await handler(makeEvent('GET', `/v1/missions/${missionId}/status`, undefined, foreign))) as APIGatewayProxyStructuredResultV2).statusCode).toBe(403);
    expect(((await handler(makeEvent('GET', `/v1/missions/${missionId}/recovery`, undefined, owner))) as APIGatewayProxyStructuredResultV2).statusCode).toBe(200);
    expect(((await handler(makeEvent('GET', `/v1/missions/${missionId}/events`, undefined, owner))) as APIGatewayProxyStructuredResultV2).statusCode).toBe(200);

    // Stale/malformed snapshot cursor rejected with 400 (matches frozen OpenAPI)
    const staleCursor = Buffer.from(JSON.stringify({ s: owner.sub, m: missionId, g: 1, h: '0'.repeat(64), c: 1, seq: 1 })).toString('base64url');
    expect(((await handler(makeEvent('GET', `/v1/missions/${missionId}/events`, undefined, owner, { cursor: staleCursor }))) as APIGatewayProxyStructuredResultV2).statusCode).toBe(400);

    // Erasure request + get
    const erRes = (await handler(
      makeEvent('POST', `/v1/missions/${missionId}/erasure-requests`, { confirmRequest: true, clientRequestId: '44444444-4444-4444-8444-444444444444' }, owner)
    )) as APIGatewayProxyStructuredResultV2;
    expect(erRes.statusCode).toBe(202);
    const er = JSON.parse(erRes.body!);
    expect(((await handler(makeEvent('GET', `/v1/erasure-requests/${er.caseId}`, undefined, owner))) as APIGatewayProxyStructuredResultV2).statusCode).toBe(200);
    expect(((await handler(makeEvent('GET', `/v1/erasure-requests/${er.caseId}`, undefined, foreign))) as APIGatewayProxyStructuredResultV2).statusCode).toBe(403);

    // Delete + status
    const delHash = sha256Hex(canonicalJson({ confirm: true }));
    const ch3 = JSON.parse(
      ((await handler(
        makeEvent('POST', '/v1/challenges', { missionId, deviceKeyId: kp.keyId, action: 'DELETE', bodyHash: delHash }, owner)
      )) as APIGatewayProxyStructuredResultV2).body!
    );
    const delRes = (await handler(
      makeEvent(
        'DELETE',
        `/v1/missions/${missionId}`,
        {
          confirm: true,
          proof: {
            challengeId: ch3.challengeId, nonce: ch3.nonce, deviceKeyId: kp.keyId, bodyHash: delHash,
            signature: kp.sign(buildDeviceProofCanonical({
              action: 'DELETE', bodyHash: delHash, challengeId: ch3.challengeId,
              deviceKeyId: kp.keyId, expiresAt: ch3.expiresAt, missionId, nonce: ch3.nonce, sub: owner.sub
            }))
          }
        },
        owner
      )
    )) as APIGatewayProxyStructuredResultV2;
    expect(delRes.statusCode).toBe(202);
    expect(((await handler(makeEvent('GET', `/v1/missions/${missionId}/deletion`, undefined, owner))) as APIGatewayProxyStructuredResultV2).statusCode).toBe(200);
    expect(((await handler(makeEvent('GET', `/v1/missions/${missionId}/status`, undefined, owner))) as APIGatewayProxyStructuredResultV2).statusCode).toBe(410);
  });
});
