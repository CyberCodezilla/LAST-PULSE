import crypto from 'node:crypto';
import {
  buildBackupEnvelopeUnsignedCanonical,
  buildDeviceProofCanonical,
  canonicalJson,
  parseAndHashP256Spki,
  sha256Hex,
  verifyEcdsaP256Der
} from '../crypto/ecdsa.js';
import { MissionRepository } from '../store/repository.js';
import { AppError } from './errors.js';
import { LIMITS } from './limits.js';
import {
  BackupEnvelopeV1,
  BatchItemStatus,
  ChallengeAction,
  CleanupJobRecord,
  ErasureCaseRecord,
  MissionMetaRecord,
  SignedDeviceProof
} from './types.js';
import {
  assertAllowedKeys,
  assertBase64Url,
  assertPlainObject,
  assertSha256Hex,
  assertUnixSeconds,
  assertUuidV4,
  validateBackupEnvelope,
  validateChallengeAction,
  validateSignedDeviceProof
} from './validation.js';

export interface AuthContext {
  sub: string;
  scopes: Set<string>;
}

export interface ServiceDeps {
  repo: MissionRepository;
  now?: () => number;
  uuid?: () => string;
  randomBytes?: (n: number) => Uint8Array;
}

export class LastPulseService {
  private readonly repo: MissionRepository;
  private readonly now: () => number;
  private readonly uuid: () => string;
  private readonly randomBytes: (n: number) => Uint8Array;

  constructor(deps: ServiceDeps) {
    this.repo = deps.repo;
    this.now = deps.now ?? (() => Math.floor(Date.now() / 1000));
    this.uuid = deps.uuid ?? (() => crypto.randomUUID().toLowerCase());
    this.randomBytes = deps.randomBytes ?? ((n) => crypto.randomBytes(n));
  }

  getHealth() {
    return {
      status: 'ok' as const,
      protocolVersion: LIMITS.protocolVersion,
      timestamp: this.now()
    };
  }

  private requireScope(auth: AuthContext, required: string): void {
    if (!auth.scopes.has(required)) {
      throw new AppError(403, 'FORBIDDEN', false, `Missing required scope: ${required}`);
    }
  }

  async createChallenge(auth: AuthContext, rawBody: unknown) {
    const obj = assertPlainObject(rawBody, 'CreateChallengeRequest');
    assertAllowedKeys(obj, ['missionId', 'deviceKeyId', 'action', 'bodyHash'], 'CreateChallengeRequest');

    const missionId = assertUuidV4(obj.missionId, 'missionId');
    const deviceKeyId = assertSha256Hex(obj.deviceKeyId, 'deviceKeyId');
    const action = validateChallengeAction(obj.action);
    const bodyHash = assertSha256Hex(obj.bodyHash, 'bodyHash');

    if (action === 'ROTATE_RECOVERY') {
      throw new AppError(400, 'BAD_REQUEST', false, 'ROTATE_RECOVERY is deferred in P0');
    }
    if (action === 'REGISTER' || action === 'DELETE') {
      this.requireScope(auth, 'lp/admin');
    } else if (action === 'UPLOAD_BATCH') {
      this.requireScope(auth, 'lp/write');
    }

    const now = this.now();
    const challengeId = this.uuid();
    const nonce = Buffer.from(this.randomBytes(16))
      .toString('base64')
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
      .replace(/=+$/g, '');
    const expiresAt = now + LIMITS.timingSeconds.cloudChallengeExpiry;

    await this.repo.saveChallenge({
      challengeId,
      nonce,
      sub: auth.sub,
      missionId,
      action,
      deviceKeyId,
      bodyHash,
      expiresAt,
      consumed: false
    });

    return { challengeId, nonce, expiresAt };
  }

  private async verifyChallengeAndProof(params: {
    auth: AuthContext;
    missionId: string;
    expectedAction: ChallengeAction;
    proof: SignedDeviceProof;
    unsignedBody: unknown;
    creatorSignPub: string;
    expectedCreatorKeyId: string;
  }): Promise<void> {
    const { auth, missionId, expectedAction, proof, unsignedBody, creatorSignPub, expectedCreatorKeyId } = params;
    const challenge = await this.repo.getChallenge(proof.challengeId);
    if (!challenge) {
      throw new AppError(422, 'SIGNATURE_INVALID', false, 'Unknown challenge');
    }
    if (challenge.consumed) {
      throw new AppError(409, 'CONFLICT', false, 'Challenge already consumed');
    }
    if (challenge.expiresAt <= this.now()) {
      throw new AppError(422, 'EXPIRED', false, 'Challenge expired');
    }
    if (
      challenge.sub !== auth.sub ||
      challenge.missionId !== missionId ||
      challenge.action !== expectedAction ||
      challenge.nonce !== proof.nonce ||
      challenge.deviceKeyId !== proof.deviceKeyId ||
      challenge.bodyHash !== proof.bodyHash
    ) {
      throw new AppError(422, 'SIGNATURE_INVALID', false, 'Challenge binding mismatch');
    }
    if (proof.deviceKeyId !== expectedCreatorKeyId) {
      throw new AppError(422, 'SIGNATURE_INVALID', false, 'deviceKeyId does not match creator key');
    }

    const computedBodyHash = sha256Hex(canonicalJson(unsignedBody));
    if (computedBodyHash !== proof.bodyHash) {
      throw new AppError(422, 'SIGNATURE_INVALID', false, 'bodyHash mismatch');
    }

    const canonicalProof = buildDeviceProofCanonical({
      action: challenge.action,
      bodyHash: challenge.bodyHash,
      challengeId: challenge.challengeId,
      deviceKeyId: challenge.deviceKeyId,
      expiresAt: challenge.expiresAt,
      missionId: challenge.missionId,
      nonce: challenge.nonce,
      sub: challenge.sub
    });

    const validSig = verifyEcdsaP256Der(creatorSignPub, canonicalProof, proof.signature);
    if (!validSig) {
      throw new AppError(422, 'SIGNATURE_INVALID', false, 'Invalid device proof signature');
    }
  }

  async registerMission(auth: AuthContext, rawBody: unknown) {
    this.requireScope(auth, 'lp/admin');
    const obj = assertPlainObject(rawBody, 'RegisterMissionRequest');
    assertAllowedKeys(
      obj,
      ['missionId', 'creatorSignPub', 'createdAt', 'expiresAt', 'recoveryBlob', 'recoveryVersion', 'proof'],
      'RegisterMissionRequest'
    );

    const missionId = assertUuidV4(obj.missionId, 'missionId');
    const creatorSignPub = assertBase64Url(obj.creatorSignPub, 'creatorSignPub');
    const createdAt = assertUnixSeconds(obj.createdAt, 'createdAt');
    const expiresAt = assertUnixSeconds(obj.expiresAt, 'expiresAt');
    const recoveryBlob = assertBase64Url(obj.recoveryBlob, 'recoveryBlob', LIMITS.bytes.recoveryBlobEncodedMax);
    if (obj.recoveryVersion !== 1) {
      throw new AppError(422, 'VALIDATION_FAILED', false, 'recoveryVersion must be 1');
    }
    const proof = validateSignedDeviceProof(obj.proof);

    const now = this.now();
    const CLOCK_SKEW_SECONDS = 300;
    if (createdAt > now + CLOCK_SKEW_SECONDS) {
      throw new AppError(422, 'VALIDATION_FAILED', false, 'createdAt is too far in the future');
    }
    if (expiresAt <= now) {
      throw new AppError(422, 'EXPIRED', false, 'expiresAt is already in the past');
    }
    if (expiresAt <= createdAt) {
      throw new AppError(422, 'VALIDATION_FAILED', false, 'expiresAt must be after createdAt');
    }
    const minExp = createdAt + LIMITS.missionRetentionDays.min * 86400;
    const maxExp = createdAt + LIMITS.missionRetentionDays.max * 86400;
    if (expiresAt < minExp || expiresAt > maxExp || expiresAt > now + LIMITS.missionRetentionDays.max * 86400 + CLOCK_SKEW_SECONDS) {
      throw new AppError(422, 'VALIDATION_FAILED', false, 'expiresAt outside 1..7 day retention window');
    }

    let creatorKeyId: string;
    try {
      creatorKeyId = parseAndHashP256Spki(creatorSignPub).deviceKeyId;
    } catch {
      throw new AppError(422, 'VALIDATION_FAILED', false, 'Invalid creatorSignPub P-256 SPKI');
    }

    const unsignedBody = {
      missionId,
      creatorSignPub,
      createdAt,
      expiresAt,
      recoveryBlob,
      recoveryVersion: 1
    };

    await this.verifyChallengeAndProof({
      auth,
      missionId,
      expectedAction: 'REGISTER',
      proof,
      unsignedBody,
      creatorSignPub,
      expectedCreatorKeyId: creatorKeyId
    });

    const meta: MissionMetaRecord = {
      missionId,
      ownerSub: auth.sub,
      creatorSignPub,
      creatorKeyId,
      state: 'ACTIVE',
      generation: 1,
      headHash: null,
      eventCount: 0,
      bytesTotal: 0,
      createdAt,
      expiresAt,
      registeredAt: now,
      recoveryBlob,
      recoveryVersion: 1,
      deletedAt: null,
      deletionCompletedAt: null
    };

    const cleanupJob: CleanupJobRecord = {
      missionId,
      ownerSub: auth.sub,
      generation: 1,
      reason: 'EXPIRED',
      dueAt: expiresAt,
      status: 'PENDING',
      attempts: 0,
      leaseUntil: 0,
      requestedAt: now,
      completedAt: null
    };

    const outcome = await this.repo.registerMissionAtomic({
      meta,
      challengeId: proof.challengeId,
      now,
      cleanupJob
    });

    if (outcome.outcome === 'CONFLICT') {
      throw new AppError(409, 'CONFLICT', false, 'Mission already exists');
    }

    return {
      statusCode: outcome.outcome === 'CREATED' ? 201 : 200,
      body: {
        missionId,
        state: 'ACTIVE' as const,
        generation: 1,
        recoveryVersion: 1,
        registeredAt: outcome.registeredAt
      }
    };
  }

  async listMissions(auth: AuthContext, limitRaw?: string, cursor?: string) {
    this.requireScope(auth, 'lp/read');
    let limit: number = LIMITS.counts.cloudPageMaxItems;
    if (limitRaw !== undefined) {
      const parsed = Number(limitRaw);
      if (!Number.isInteger(parsed) || parsed < 1 || parsed > LIMITS.counts.cloudPageMaxItems) {
        throw new AppError(400, 'BAD_REQUEST', false, 'Invalid limit');
      }
      limit = parsed;
    }

    const now = this.now();
    const page = await this.repo.listOwnerMissions(auth.sub, limit, cursor);
    return {
      items: page.items.map((m) => {
        const effectiveState = m.state === 'ACTIVE' && m.expiresAt <= now ? 'EXPIRED' : m.state;
        return {
          missionId: m.missionId,
          createdAt: m.createdAt,
          expiresAt: m.expiresAt,
          state: effectiveState,
          backupAvailable: effectiveState === 'ACTIVE' && m.eventCount > 0,
          recoveryVersion: m.recoveryVersion
        };
      }),
      nextCursor: page.nextCursor
    };
  }

  private async requireOwnedMission(auth: AuthContext, missionId: string): Promise<MissionMetaRecord> {
    const meta = await this.repo.getMissionMeta(missionId);
    if (!meta || meta.ownerSub !== auth.sub) {
      throw new AppError(403, 'FORBIDDEN', false, 'Forbidden');
    }
    return meta;
  }

  private assertMissionActive(meta: MissionMetaRecord): void {
    if (meta.state === 'DELETING' || meta.state === 'DELETED') {
      throw new AppError(410, 'DELETED', false, 'Mission deleted');
    }
    if (meta.state === 'EXPIRED' || meta.expiresAt <= this.now()) {
      throw new AppError(410, 'EXPIRED', false, 'Mission expired');
    }
  }

  async getMissionStatus(auth: AuthContext, missionId: string) {
    this.requireScope(auth, 'lp/read');
    assertUuidV4(missionId, 'id');
    const meta = await this.requireOwnedMission(auth, missionId);
    this.assertMissionActive(meta);

    return {
      missionId: meta.missionId,
      eventCount: meta.eventCount,
      bytesTotal: meta.bytesTotal,
      expiresAt: meta.expiresAt,
      state: meta.state,
      headHash: meta.headHash,
      generation: meta.generation,
      recoveryVersion: meta.recoveryVersion
    };
  }

  async getMissionRecovery(auth: AuthContext, missionId: string) {
    this.requireScope(auth, 'lp/read');
    assertUuidV4(missionId, 'id');
    const meta = await this.requireOwnedMission(auth, missionId);
    this.assertMissionActive(meta);

    return {
      missionId: meta.missionId,
      recoveryBlob: meta.recoveryBlob,
      recoveryVersion: meta.recoveryVersion,
      creatorSignPub: meta.creatorSignPub,
      expiresAt: meta.expiresAt
    };
  }

  async uploadEventsBatch(auth: AuthContext, missionId: string, rawBody: unknown) {
    this.requireScope(auth, 'lp/write');
    assertUuidV4(missionId, 'id');

    const obj = assertPlainObject(rawBody, 'UploadEventsBatchRequest');
    assertAllowedKeys(obj, ['events', 'proof'], 'UploadEventsBatchRequest');

    if (!Array.isArray(obj.events) || obj.events.length < 1 || obj.events.length > LIMITS.counts.cloudBatchMaxItems) {
      throw new AppError(400, 'BAD_REQUEST', false, `events must have 1..${LIMITS.counts.cloudBatchMaxItems} items`);
    }
    const proof = validateSignedDeviceProof(obj.proof);
    const envelopes: BackupEnvelopeV1[] = obj.events.map((e) => validateBackupEnvelope(e, missionId));

    const meta = await this.requireOwnedMission(auth, missionId);
    this.assertMissionActive(meta);

    await this.verifyChallengeAndProof({
      auth,
      missionId,
      expectedAction: 'UPLOAD_BATCH',
      proof,
      unsignedBody: { events: obj.events },
      creatorSignPub: meta.creatorSignPub,
      expectedCreatorKeyId: meta.creatorKeyId
    });

    const now = this.now();
    const consumed = await this.repo.consumeChallenge(proof.challengeId, now);
    if (!consumed) {
      throw new AppError(409, 'CONFLICT', false, 'Challenge already consumed or expired');
    }
    const results: Array<{
      eventId: string;
      hash: string;
      status: BatchItemStatus;
      storedAt: number | null;
      errorCode: string | null;
    }> = [];

    let currentHead = meta.headHash;
    let currentCount = meta.eventCount;
    let currentBytes = meta.bytesTotal;
    let halted = false;

    for (const env of envelopes) {
      const unsignedCanonical = buildBackupEnvelopeUnsignedCanonical(env.header, env.ciphertext);
      const hash = sha256Hex(unsignedCanonical);

      if (halted) {
        results.push({
          eventId: env.header.eventId,
          hash,
          status: 'DEFERRED',
          storedAt: null,
          errorCode: null
        });
        continue;
      }

      if (env.header.authorKeyId !== meta.creatorKeyId) {
        results.push({
          eventId: env.header.eventId,
          hash,
          status: 'REJECTED',
          storedAt: null,
          errorCode: 'KEY_MISMATCH'
        });
        halted = true;
        continue;
      }

      if (!verifyEcdsaP256Der(meta.creatorSignPub, unsignedCanonical, env.signature)) {
        results.push({
          eventId: env.header.eventId,
          hash,
          status: 'REJECTED',
          storedAt: null,
          errorCode: 'SIGNATURE_INVALID'
        });
        halted = true;
        continue;
      }

      if (env.header.expiresAt !== meta.expiresAt || env.header.expiresAt <= now) {
        results.push({
          eventId: env.header.eventId,
          hash,
          status: 'REJECTED',
          storedAt: null,
          errorCode: 'VALIDATION_FAILED'
        });
        halted = true;
        continue;
      }

      const byteSize = Buffer.byteLength(canonicalJson(env), 'utf8');
      const commitRes = await this.repo.commitEventAtomic({
        missionId,
        ownerSub: auth.sub,
        expectedGeneration: meta.generation,
        expectedHeadHash: currentHead,
        expectedEventCount: currentCount,
        expectedBytesTotal: currentBytes,
        now,
        event: {
          missionId,
          generation: meta.generation,
          seq: env.header.seq,
          eventId: env.header.eventId,
          hash,
          storedAt: now,
          byteSize,
          envelope: env
        }
      });

      if (commitRes.status === 'COMMITTED') {
        currentHead = commitRes.headHash;
        currentCount = commitRes.eventCount;
        currentBytes = commitRes.bytesTotal;
        results.push({
          eventId: env.header.eventId,
          hash,
          status: 'COMMITTED',
          storedAt: commitRes.storedAt,
          errorCode: null
        });
      } else if (commitRes.status === 'DUPLICATE') {
        results.push({
          eventId: env.header.eventId,
          hash,
          status: 'DUPLICATE',
          storedAt: commitRes.storedAt,
          errorCode: null
        });
      } else {
        results.push({
          eventId: env.header.eventId,
          hash,
          status: 'REJECTED',
          storedAt: null,
          errorCode: 'CONFLICT'
        });
        halted = true;
      }
    }

    return {
      results,
      headHash: currentHead,
      generation: meta.generation,
      eventCount: currentCount,
      bytesTotal: currentBytes
    };
  }

  async listMissionEvents(auth: AuthContext, missionId: string, limitRaw?: string, cursor?: string) {
    this.requireScope(auth, 'lp/read');
    assertUuidV4(missionId, 'id');

    let limit: number = LIMITS.counts.cloudPageMaxItems;
    if (limitRaw !== undefined) {
      const parsed = Number(limitRaw);
      if (!Number.isInteger(parsed) || parsed < 1 || parsed > LIMITS.counts.cloudPageMaxItems) {
        throw new AppError(400, 'BAD_REQUEST', false, 'Invalid limit');
      }
      limit = parsed;
    }

    const meta = await this.requireOwnedMission(auth, missionId);
    this.assertMissionActive(meta);

    let afterSeq: number | undefined;
    if (cursor !== undefined) {
      try {
        const decoded = JSON.parse(Buffer.from(cursor, 'base64url').toString('utf8')) as {
          s?: string;
          m?: string;
          g?: number;
          h?: string | null;
          c?: number;
          seq?: number;
        };
        if (
          decoded.s !== auth.sub ||
          decoded.m !== missionId ||
          decoded.g !== meta.generation ||
          decoded.h !== meta.headHash ||
          decoded.c !== meta.eventCount ||
          typeof decoded.seq !== 'number' ||
          !Number.isInteger(decoded.seq) ||
          decoded.seq < 0
        ) {
          throw new Error('Cursor context mismatch');
        }
        afterSeq = decoded.seq;
      } catch {
        throw new AppError(400, 'BAD_REQUEST', false, 'Invalid or stale cursor');
      }
    }

    const page = await this.repo.listMissionEvents({
      missionId,
      generation: meta.generation,
      limit,
      afterSeq
    });

    const metaAfter = await this.requireOwnedMission(auth, missionId);
    this.assertMissionActive(metaAfter);
    if (
      metaAfter.generation !== meta.generation ||
      metaAfter.headHash !== meta.headHash ||
      metaAfter.eventCount !== meta.eventCount
    ) {
      throw new AppError(400, 'BAD_REQUEST', false, 'Mission snapshot changed during pagination; restart from page 1');
    }

    const lastItem = page.items[page.items.length - 1];
    const nextCursor =
      page.hasMore && lastItem
        ? Buffer.from(
            JSON.stringify({
              s: auth.sub,
              m: missionId,
              g: metaAfter.generation,
              h: metaAfter.headHash,
              c: metaAfter.eventCount,
              seq: lastItem.seq
            }),
            'utf8'
          ).toString('base64url')
        : null;
    return {
      items: page.items.map((e) => ({
        seq: e.seq,
        eventId: e.eventId,
        hash: e.hash,
        storedAt: e.storedAt,
        envelope: e.envelope
      })),
      nextCursor,
      headHash: metaAfter.headHash,
      generation: metaAfter.generation
    };
  }

  async deleteMission(auth: AuthContext, missionId: string, rawBody: unknown) {
    this.requireScope(auth, 'lp/admin');
    assertUuidV4(missionId, 'id');

    const obj = assertPlainObject(rawBody, 'DeleteMissionRequest');
    assertAllowedKeys(obj, ['confirm', 'proof'], 'DeleteMissionRequest');
    if (obj.confirm !== true) {
      throw new AppError(422, 'VALIDATION_FAILED', false, 'confirm must be true');
    }
    const proof = validateSignedDeviceProof(obj.proof);

    const meta = await this.requireOwnedMission(auth, missionId);
    if (meta.state === 'DELETED') {
      throw new AppError(410, 'DELETED', false, 'Mission already deleted');
    }

    await this.verifyChallengeAndProof({
      auth,
      missionId,
      expectedAction: 'DELETE',
      proof,
      unsignedBody: { confirm: true },
      creatorSignPub: meta.creatorSignPub,
      expectedCreatorKeyId: meta.creatorKeyId
    });

    const now = this.now();
    const res = await this.repo.markMissionDeletingAtomic({
      missionId,
      ownerSub: auth.sub,
      expectedGeneration: meta.generation,
      challengeId: proof.challengeId,
      now,
      cleanupJob: {
        missionId,
        ownerSub: auth.sub,
        generation: meta.generation + 1,
        reason: 'DELETED',
        dueAt: now,
        status: 'PENDING',
        attempts: 0,
        leaseUntil: 0,
        requestedAt: now,
        completedAt: null
      }
    });

    return {
      missionId,
      status: 'DELETING' as const,
      generation: res.generation
    };
  }

  async getDeletionStatus(auth: AuthContext, missionId: string) {
    this.requireScope(auth, 'lp/read');
    assertUuidV4(missionId, 'id');
    const meta = await this.requireOwnedMission(auth, missionId);
    const job = await this.repo.getDeletionStatus(missionId);
    if (!job || (meta.state === 'ACTIVE' && job.reason !== 'DELETED')) {
      throw new AppError(403, 'FORBIDDEN', false, 'No deletion record');
    }
    return {
      missionId,
      status: job.status,
      requestedAt: job.requestedAt,
      completedAt: job.completedAt
    };
  }

  async createErasureRequest(auth: AuthContext, missionId: string, rawBody: unknown) {
    this.requireScope(auth, 'lp/admin');
    assertUuidV4(missionId, 'id');
    await this.requireOwnedMission(auth, missionId);

    const obj = assertPlainObject(rawBody, 'CreateErasureRequest');
    assertAllowedKeys(obj, ['confirmRequest', 'clientRequestId'], 'CreateErasureRequest');
    if (obj.confirmRequest !== true) {
      throw new AppError(422, 'VALIDATION_FAILED', false, 'confirmRequest must be true');
    }
    const clientRequestId = assertUuidV4(obj.clientRequestId, 'clientRequestId');

    const now = this.now();
    const newCase: ErasureCaseRecord = {
      caseId: this.uuid(),
      missionId,
      ownerSub: auth.sub,
      clientRequestId,
      status: 'PENDING_REVIEW',
      createdAt: now,
      updatedAt: null
    };

    const saved = await this.repo.createOrGetErasureCase({
      ownerSub: auth.sub,
      missionId,
      clientRequestId,
      newCase
    });

    return {
      caseId: saved.caseId,
      missionId: saved.missionId,
      status: saved.status,
      createdAt: saved.createdAt,
      updatedAt: saved.updatedAt
    };
  }

  async getErasureRequest(auth: AuthContext, caseId: string) {
    this.requireScope(auth, 'lp/read');
    assertUuidV4(caseId, 'caseId');
    const c = await this.repo.getErasureCase(caseId);
    if (!c || c.ownerSub !== auth.sub) {
      throw new AppError(403, 'FORBIDDEN', false, 'Forbidden');
    }
    return {
      caseId: c.caseId,
      missionId: c.missionId,
      status: c.status,
      createdAt: c.createdAt,
      updatedAt: c.updatedAt
    };
  }

  async runCleanupTick(maxJobs = 10, maxChunksPerJob = 25): Promise<{ processed: number; completed: number; failed: number }> {
    const now = this.now();
    const jobs = await this.repo.listDueCleanupJobs(now, maxJobs);
    let processed = 0;
    let completed = 0;
    let failed = 0;

    for (const job of jobs) {
      try {
        const claimed = await this.repo.claimCleanupJob(job.missionId, job.generation, now, 60);
        if (!claimed) continue;
        processed++;

        let remaining = true;
        for (let chunk = 0; chunk < maxChunksPerJob && remaining; chunk++) {
          const res = await this.repo.purgeMissionChunk(job.missionId, job.ownerSub, job.generation, now);
          remaining = res.remaining;
        }
        if (!remaining) {
          await this.repo.markCleanupCompleted(job.missionId, job.generation, now);
          completed++;
        }
      } catch {
        failed++;
      }
    }

    return { processed, completed, failed };
  }
}
