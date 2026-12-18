import crypto from 'node:crypto';
import { DynamoDBClient } from '@aws-sdk/client-dynamodb';
import { DeleteCommand, DynamoDBDocumentClient, GetCommand } from '@aws-sdk/lib-dynamodb';
import { describe, expect, it } from 'vitest';
import {
  base64UrlEncode,
  buildBackupEnvelopeUnsignedCanonical,
  sha256Hex
} from '../../src/crypto/ecdsa.js';
import { DynamoDbMissionRepository } from '../../src/store/dynamoRepository.js';

const tableName = process.env.TABLE_NAME;
const region = process.env.AWS_REGION || 'ap-south-1';

describe.skipIf(!tableName)('Live DynamoDB expressions & lifecycle', () => {
  it('runs register -> root -> successor -> duplicate -> gap reject -> delete -> purge -> complete on real DynamoDB', async () => {
    const rawClient = new DynamoDBClient({ region });
    const ddb = DynamoDBDocumentClient.from(rawClient);
    const repo = new DynamoDbMissionRepository(tableName!, rawClient);

    const now = Math.floor(Date.now() / 1000);
    const missionId = crypto.randomUUID().toLowerCase();
    const ownerSub = `live-smoke-${crypto.randomUUID().toLowerCase()}`;
    const keyId = sha256Hex('live-pub');
    const regChId = crypto.randomUUID().toLowerCase();
    const delChId = crypto.randomUUID().toLowerCase();

    try {
      // 1. Register with #consumed in TransactWriteCommand
      await repo.saveChallenge({
        challengeId: regChId,
        nonce: 'bm9uY2U',
        sub: ownerSub,
        missionId,
        action: 'REGISTER',
        deviceKeyId: keyId,
        bodyHash: sha256Hex('reg'),
        expiresAt: now + 300,
        consumed: false
      });
      const reg = await repo.registerMissionAtomic({
        meta: {
          missionId,
          ownerSub,
          creatorSignPub: 'cHVi',
          creatorKeyId: keyId,
          state: 'ACTIVE',
          generation: 1,
          headHash: null,
          eventCount: 0,
          bytesTotal: 0,
          createdAt: now,
          expiresAt: now + 86400,
          registeredAt: now,
          recoveryBlob: 'YmxvYg',
          recoveryVersion: 1,
          deletedAt: null,
          deletionCompletedAt: null
        },
        challengeId: regChId,
        now,
        cleanupJob: {
          missionId,
          ownerSub,
          generation: 1,
          reason: 'EXPIRED',
          dueAt: now + 86400,
          status: 'PENDING',
          attempts: 0,
          leaseUntil: 0,
          requestedAt: now,
          completedAt: null
        }
      });
      expect(reg.outcome).toBe('CREATED');

      // 2. Gap at root rejected
      const makeEnv = (seq: number, eventId: string, prevHash: string | null) => {
        const header = {
          v: 1 as const, missionId, seq, eventId, prevHash,
          authorKeyId: keyId, cloudAllowed: true as const,
          expiresAt: now + 86400, recoveryDomain: 'route-v1' as const
        };
        const ciphertext = base64UrlEncode(Buffer.from(`live-${seq}`));
        return {
          missionId, generation: 1, seq, eventId,
          hash: sha256Hex(buildBackupEnvelopeUnsignedCanonical(header, ciphertext)),
          storedAt: now, byteSize: 220,
          envelope: { header, ciphertext, signature: base64UrlEncode(Buffer.from('sig')) }
        };
      };
      const gap = await repo.commitEventAtomic({
        missionId, ownerSub, expectedGeneration: 1,
        expectedHeadHash: null, expectedEventCount: 0, expectedBytesTotal: 0,
        now, event: makeEnv(2, crypto.randomUUID().toLowerCase(), null)
      });
      expect(gap.status).toBe('CONFLICT');

      // 3. Valid root + successor + duplicate
      const e1 = makeEnv(1, crypto.randomUUID().toLowerCase(), null);
      const r1 = await repo.commitEventAtomic({
        missionId, ownerSub, expectedGeneration: 1,
        expectedHeadHash: null, expectedEventCount: 0, expectedBytesTotal: 0,
        now, event: e1
      });
      expect(r1.status).toBe('COMMITTED');
      expect(r1.bytesTotal).toBe(220);

      const e2 = makeEnv(2, crypto.randomUUID().toLowerCase(), e1.hash);
      const r2 = await repo.commitEventAtomic({
        missionId, ownerSub, expectedGeneration: 1,
        expectedHeadHash: e1.hash, expectedEventCount: 1, expectedBytesTotal: 220,
        now, event: e2
      });
      expect(r2.status).toBe('COMMITTED');
      expect(r2.bytesTotal).toBe(440);

      const dup = await repo.commitEventAtomic({
        missionId, ownerSub, expectedGeneration: 1,
        expectedHeadHash: e2.hash, expectedEventCount: 2, expectedBytesTotal: 440,
        now, event: e1
      });
      expect(dup.status).toBe('DUPLICATE');
      expect(dup.eventCount).toBe(2);

      // 4. Delete with #consumed in TransactWriteCommand
      await repo.saveChallenge({
        challengeId: delChId,
        nonce: 'ZGVs',
        sub: ownerSub,
        missionId,
        action: 'DELETE',
        deviceKeyId: keyId,
        bodyHash: sha256Hex('del'),
        expiresAt: now + 300,
        consumed: false
      });
      const del = await repo.markMissionDeletingAtomic({
        missionId, ownerSub, expectedGeneration: 1, challengeId: delChId, now,
        cleanupJob: {
          missionId, ownerSub, generation: 2, reason: 'DELETED',
          dueAt: now, status: 'PENDING', attempts: 0, leaseUntil: 0, requestedAt: now, completedAt: null
        }
      });
      expect(del.generation).toBe(2);

      // 5. Claim, purge, and atomic markCleanupCompleted with #ttl
      expect(await repo.claimCleanupJob(missionId, 2, now, 60)).toBe(true);
      const purge = await repo.purgeMissionChunk(missionId, ownerSub, 2, now);
      expect(purge.remaining).toBe(false);
      await repo.markCleanupCompleted(missionId, 2, now);

      const finalMeta = await ddb.send(new GetCommand({ TableName: tableName!, Key: { PK: `M#${missionId}`, SK: 'META' }, ConsistentRead: true }));
      const finalJob = await ddb.send(new GetCommand({ TableName: tableName!, Key: { PK: `CLEANUP#${missionId}`, SK: 'JOB' }, ConsistentRead: true }));
      const ownerRef = await ddb.send(new GetCommand({ TableName: tableName!, Key: { PK: `O#${ownerSub}`, SK: `MISSION#${String(now).padStart(12, '0')}#${missionId}` }, ConsistentRead: true }));

      expect(finalMeta.Item?.state).toBe('DELETED');
      expect(finalMeta.Item?.recoveryBlob).toBe('');
      expect(finalMeta.Item?.ttl).toBeGreaterThan(now);
      expect(finalJob.Item?.status).toBe('COMPLETED');
      expect(finalJob.Item?.ttl).toBeGreaterThan(now);
      expect(ownerRef.Item).toBeUndefined();
    } finally {
      await Promise.allSettled([
        ddb.send(new DeleteCommand({ TableName: tableName!, Key: { PK: `C#${regChId}`, SK: 'META' } })),
        ddb.send(new DeleteCommand({ TableName: tableName!, Key: { PK: `C#${delChId}`, SK: 'META' } })),
        ddb.send(new DeleteCommand({ TableName: tableName!, Key: { PK: `M#${missionId}`, SK: 'META' } })),
        ddb.send(new DeleteCommand({ TableName: tableName!, Key: { PK: `CLEANUP#${missionId}`, SK: 'JOB' } })),
        ddb.send(new DeleteCommand({ TableName: tableName!, Key: { PK: `O#${ownerSub}`, SK: `MISSION#${String(now).padStart(12, '0')}#${missionId}` } }))
      ]);
    }
  });
});
