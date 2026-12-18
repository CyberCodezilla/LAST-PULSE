import crypto from 'node:crypto';
import { describe, expect, it } from 'vitest';
import {
  base64UrlEncode,
  buildBackupEnvelopeUnsignedCanonical,
  sha256Hex
} from '../../src/crypto/ecdsa.js';
import {
  ChallengeRecord,
  CleanupJobRecord,
  MissionMetaRecord,
  StoredEventRecord
} from '../../src/domain/types.js';
import { DynamoDbMissionRepository } from '../../src/store/dynamoRepository.js';
import { InMemoryMissionRepository } from '../../src/store/inMemoryRepository.js';
import { MissionRepository } from '../../src/store/repository.js';

type Item = Record<string, unknown>;

/**
 * Lightweight stateful DynamoDB DocumentClient fake that evaluates the key
 * condition expressions used by DynamoDbMissionRepository so CI executes
 * the production adapter code path directly.
 */
class FakeDynamoClient {
  readonly items = new Map<string, Item>();
  failNextCommand: { name: string; err: Error } | null = null;

  private keyOf(pk: unknown, sk: unknown): string {
    return `${String(pk)}|${String(sk)}`;
  }

  private clone<T>(v: T): T {
    return structuredClone(v);
  }

  async send(cmd: { constructor: { name: string }; input: Record<string, unknown> }): Promise<Record<string, unknown>> {
    const name = cmd.constructor.name;
    if (this.failNextCommand && this.failNextCommand.name === name) {
      const err = this.failNextCommand.err;
      this.failNextCommand = null;
      throw err;
    }
    const input = cmd.input;

    if (name === 'GetCommand') {
      const key = input.Key as Item;
      const item = this.items.get(this.keyOf(key.PK, key.SK));
      return { Item: item ? this.clone(item) : undefined };
    }

    if (name === 'PutCommand') {
      const item = input.Item as Item;
      const k = this.keyOf(item.PK, item.SK);
      if (input.ConditionExpression === 'attribute_not_exists(PK)' && this.items.has(k)) {
        const err = new Error('ConditionalCheckFailed');
        err.name = 'ConditionalCheckFailedException';
        throw err;
      }
      this.items.set(k, this.clone(item));
      return {};
    }

    if (name === 'DeleteCommand') {
      const key = input.Key as Item;
      this.items.delete(this.keyOf(key.PK, key.SK));
      return {};
    }

    if (name === 'UpdateCommand') {
      const key = input.Key as Item;
      const k = this.keyOf(key.PK, key.SK);
      const item = this.items.get(k);
      const expr = String(input.ConditionExpression ?? '');
      const vals = (input.ExpressionAttributeValues ?? {}) as Record<string, unknown>;
      if (expr.includes('attribute_exists(PK)') && !item) {
        const err = new Error('ConditionalCheckFailed');
        err.name = 'ConditionalCheckFailedException';
        throw err;
      }
      if (expr.includes('#consumed = :f') && (!item || item.consumed !== vals[':f'])) {
        const err = new Error('ConditionalCheckFailed');
        err.name = 'ConditionalCheckFailedException';
        throw err;
      }
      if (expr.includes('expiresAt > :now') && (!item || (item.expiresAt as number) <= (vals[':now'] as number))) {
        const err = new Error('ConditionalCheckFailed');
        err.name = 'ConditionalCheckFailedException';
        throw err;
      }
      if (item && String(input.UpdateExpression ?? '').includes('#consumed = :t')) {
        item.consumed = true;
      }
      if (item && String(input.UpdateExpression ?? '').includes('leaseUntil = :lease')) {
        if (item.status !== vals[':pending'] || item.generation !== vals[':gen'] || (item.leaseUntil as number) > (vals[':now'] as number)) {
          const err = new Error('ConditionalCheckFailed');
          err.name = 'ConditionalCheckFailedException';
          throw err;
        }
        item.leaseUntil = vals[':lease'];
        item.attempts = (item.attempts as number) + 1;
      }
      return {};
    }

    if (name === 'QueryCommand') {
      const vals = (input.ExpressionAttributeValues ?? {}) as Record<string, unknown>;
      const pk = vals[':pk'];
      const matches: Item[] = [];
      for (const item of this.items.values()) {
        if (input.IndexName === 'GSI1') {
          if (item.GSI1PK === pk && String(item.GSI1SK ?? '') <= String(vals[':cutoff'])) {
            matches.push(this.clone(item));
          }
        } else if (item.PK === pk) {
          if (vals[':prefix'] && !String(item.SK).startsWith(String(vals[':prefix']))) continue;
          if (vals[':start'] && String(item.SK) < String(vals[':start'])) continue;
          if (vals[':end'] && String(item.SK) > String(vals[':end'])) continue;
          matches.push(this.clone(item));
        }
      }
      const limit = (input.Limit as number | undefined) ?? matches.length;
      return { Items: matches.slice(0, limit) };
    }

    if (name === 'BatchWriteCommand') {
      const reqs = input.RequestItems as Record<string, Array<{ DeleteRequest: { Key: Item } }>>;
      for (const list of Object.values(reqs)) {
        for (const r of list) {
          this.items.delete(this.keyOf(r.DeleteRequest.Key.PK, r.DeleteRequest.Key.SK));
        }
      }
      return { UnprocessedItems: {} };
    }

    if (name === 'TransactWriteCommand') {
      const txItems = input.TransactItems as Array<Record<string, Record<string, unknown>>>;
      const reasons: Array<{ Code: string }> = [];
      const ops: Array<() => void> = [];
      let failed = false;

      for (const t of txItems) {
        if (t.Put) {
          const item = t.Put.Item as Item;
          const k = this.keyOf(item.PK, item.SK);
          const cond = String(t.Put.ConditionExpression ?? '');
          if ((cond === 'attribute_not_exists(PK)' || cond === 'attribute_not_exists(SK)') && this.items.has(k)) {
            reasons.push({ Code: 'ConditionalCheckFailed' });
            failed = true;
          } else {
            reasons.push({ Code: 'None' });
            ops.push(() => this.items.set(k, this.clone(item)));
          }
        } else if (t.Update) {
          const key = t.Update.Key as Item;
          const k = this.keyOf(key.PK, key.SK);
          const item = this.items.get(k);
          const cond = String(t.Update.ConditionExpression ?? '');
          const vals = (t.Update.ExpressionAttributeValues ?? {}) as Record<string, unknown>;
          const upd = String(t.Update.UpdateExpression ?? '');

          let ok = !!item;
          if (ok && cond.includes('#consumed = :f')) ok = item!.consumed === vals[':f'];
          if (ok && cond.includes('expiresAt > :now')) ok = (item!.expiresAt as number) > (vals[':now'] as number);
          if (ok && cond.includes('ownerSub = :sub')) ok = item!.ownerSub === vals[':sub'];
          if (ok && cond.includes('#st = :active')) ok = item!.state === vals[':active'];
          if (ok && cond.includes('#st = :pending')) ok = item!.status === vals[':pending'];
          if (ok && cond.includes('generation = :gen')) ok = item!.generation === vals[':gen'];
          if (ok && cond.includes('generation = :expGen')) ok = item!.generation === vals[':expGen'];
          if (ok && cond.includes('eventCount = :cnt')) ok = item!.eventCount === vals[':cnt'];
          if (ok && cond.includes('eventCount < :maxCnt')) ok = (item!.eventCount as number) < (vals[':maxCnt'] as number);
          if (ok && cond.includes('bytesTotal = :expBytes')) ok = item!.bytesTotal === vals[':expBytes'];
          if (ok && cond.includes('bytesTotal <= :maxBytes')) ok = (item!.bytesTotal as number) <= (vals[':maxBytes'] as number);
          if (ok && cond.includes('headHash = :expHead')) ok = item!.headHash === vals[':expHead'];

          if (!ok) {
            reasons.push({ Code: 'ConditionalCheckFailed' });
            failed = true;
          } else {
            reasons.push({ Code: 'None' });
            ops.push(() => {
              const cur = this.items.get(k)!;
              if (upd.includes('#consumed = :t')) cur.consumed = true;
              if (upd.includes('headHash = :newHead')) {
                cur.headHash = vals[':newHead'];
                cur.eventCount = (cur.eventCount as number) + (vals[':one'] as number);
                cur.bytesTotal = (cur.bytesTotal as number) + (vals[':sz'] as number);
              }
              if (upd.includes('#st = :del')) {
                cur.state = vals[':del'];
                if (vals[':nextGen'] !== undefined) cur.generation = vals[':nextGen'];
                if (vals[':now'] !== undefined && upd.includes('deletedAt')) cur.deletedAt = vals[':now'];
                if (upd.includes('recoveryBlob = :empty')) cur.recoveryBlob = vals[':empty'];
                if (upd.includes('deletionCompletedAt = :now')) cur.deletionCompletedAt = vals[':now'];
              }
              if (upd.includes('#st = :comp')) {
                cur.status = vals[':comp'];
                cur.completedAt = vals[':now'];
                delete cur.GSI1PK;
                delete cur.GSI1SK;
              }
            });
          }
        }
      }

      if (failed) {
        const err = new Error('Transaction canceled') as Error & { CancellationReasons?: Array<{ Code: string }> };
        err.name = 'TransactionCanceledException';
        err.CancellationReasons = reasons;
        throw err;
      }
      for (const fn of ops) fn();
      return {};
    }

    throw new Error(`Unsupported command: ${name}`);
  }
}

function makeFixtureRepo(kind: 'inMemory' | 'dynamo'): { repo: MissionRepository; ddb?: FakeDynamoClient } {
  if (kind === 'inMemory') {
    return { repo: new InMemoryMissionRepository() };
  }
  const ddb = new FakeDynamoClient();
  const repo = new DynamoDbMissionRepository('test-table', ddb as never);
  return { repo, ddb };
}

function makeEvent(
  missionId: string,
  seq: number,
  eventId: string,
  prevHash: string | null,
  authorKeyId: string,
  expiresAt: number,
  storedAt: number,
  tag = 'ct'
): StoredEventRecord {
  const header = {
    v: 1 as const,
    missionId,
    seq,
    eventId,
    prevHash,
    authorKeyId,
    cloudAllowed: true as const,
    expiresAt,
    recoveryDomain: 'route-v1' as const
  };
  const ciphertext = base64UrlEncode(Buffer.from(`${tag}-${seq}`));
  const hash = sha256Hex(buildBackupEnvelopeUnsignedCanonical(header, ciphertext));
  return {
    missionId,
    generation: 1,
    seq,
    eventId,
    hash,
    storedAt,
    byteSize: 200,
    envelope: { header, ciphertext, signature: base64UrlEncode(Buffer.from('sig')) }
  };
}

describe.each(['inMemory', 'dynamo'] as const)('Repository parity (%s)', (kind) => {
  const now = 1766000000;
  const missionId = '11111111-1111-4111-8111-111111111111';
  const ownerSub = 'owner-sub';
  const keyId = sha256Hex('pub');

  async function seedMission(repo: MissionRepository) {
    const chId = crypto.randomUUID().toLowerCase();
    const ch: ChallengeRecord = {
      challengeId: chId,
      nonce: 'bm9uY2U',
      sub: ownerSub,
      missionId,
      action: 'REGISTER',
      deviceKeyId: keyId,
      bodyHash: sha256Hex('body'),
      expiresAt: now + 300,
      consumed: false
    };
    await repo.saveChallenge(ch);
    const meta: MissionMetaRecord = {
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
    };
    const job: CleanupJobRecord = {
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
    };
    await repo.registerMissionAtomic({ meta, challengeId: chId, now, cleanupJob: job });
  }

  it('enforces chain ordering (rejects gap and wrong prevHash) and preserves exact duplicate semantics', async () => {
    const { repo } = makeFixtureRepo(kind);
    await seedMission(repo);

    // 1. Gap at root (seq=2 when eventCount=0) MUST be rejected
    const gap = makeEvent(missionId, 2, '66666666-6666-4666-8666-666666666602', null, keyId, now + 86400, now);
    const gapRes = await repo.commitEventAtomic({
      missionId,
      ownerSub,
      expectedGeneration: 1,
      expectedHeadHash: null,
      expectedEventCount: 0,
      expectedBytesTotal: 0,
      now,
      event: gap
    });
    expect(gapRes.status).toBe('CONFLICT');
    const afterGap = await repo.getMissionMeta(missionId);
    expect(afterGap?.eventCount).toBe(0);
    expect(afterGap?.headHash).toBeNull();
    expect(afterGap?.bytesTotal).toBe(0);

    // 2. Valid root (seq=1, prevHash=null)
    const e1 = makeEvent(missionId, 1, '66666666-6666-4666-8666-666666666601', null, keyId, now + 86400, now);
    const r1 = await repo.commitEventAtomic({
      missionId,
      ownerSub,
      expectedGeneration: 1,
      expectedHeadHash: null,
      expectedEventCount: 0,
      expectedBytesTotal: 0,
      now,
      event: e1
    });
    expect(r1.status).toBe('COMMITTED');
    expect(r1.eventCount).toBe(1);
    expect(r1.bytesTotal).toBe(200);
    expect(r1.headHash).toBe(e1.hash);

    // 3. Wrong prevHash on successor MUST be rejected
    const badParent = makeEvent(missionId, 2, '66666666-6666-4666-8666-666666666603', sha256Hex('wrong'), keyId, now + 86400, now);
    const badParentRes = await repo.commitEventAtomic({
      missionId,
      ownerSub,
      expectedGeneration: 1,
      expectedHeadHash: e1.hash,
      expectedEventCount: 1,
      expectedBytesTotal: 200,
      now,
      event: badParent
    });
    expect(badParentRes.status).toBe('CONFLICT');

    // 4. Valid successor (seq=2, prevHash=e1.hash)
    const e2 = makeEvent(missionId, 2, '66666666-6666-4666-8666-666666666604', e1.hash, keyId, now + 86400, now);
    const r2 = await repo.commitEventAtomic({
      missionId,
      ownerSub,
      expectedGeneration: 1,
      expectedHeadHash: e1.hash,
      expectedEventCount: 1,
      expectedBytesTotal: 200,
      now,
      event: e2
    });
    expect(r2.status).toBe('COMMITTED');
    expect(r2.eventCount).toBe(2);
    expect(r2.bytesTotal).toBe(400);

    // 5. Duplicate root AFTER later revision returns DUPLICATE without altering counters
    const dupRes = await repo.commitEventAtomic({
      missionId,
      ownerSub,
      expectedGeneration: 1,
      expectedHeadHash: e2.hash,
      expectedEventCount: 2,
      expectedBytesTotal: 400,
      now,
      event: e1
    });
    expect(dupRes.status).toBe('DUPLICATE');
    expect(dupRes.eventCount).toBe(2);
    expect(dupRes.bytesTotal).toBe(400);

    // 6. Same ID with altered content returns CONFLICT
    const altered = makeEvent(missionId, 1, e1.eventId, null, keyId, now + 86400, now, 'altered');
    const altRes = await repo.commitEventAtomic({
      missionId,
      ownerSub,
      expectedGeneration: 1,
      expectedHeadHash: e2.hash,
      expectedEventCount: 2,
      expectedBytesTotal: 400,
      now,
      event: altered
    });
    expect(altRes.status).toBe('CONFLICT');
  });

  it('classifies TransactionConflict as retryable on DynamoDB', async () => {
    if (kind !== 'dynamo') return;
    const { repo, ddb } = makeFixtureRepo(kind);
    await seedMission(repo);

    const txConflict = new Error('Transaction conflict') as Error & { CancellationReasons?: Array<{ Code: string }> };
    txConflict.name = 'TransactionCanceledException';
    txConflict.CancellationReasons = [{ Code: 'None' }, { Code: 'None' }, { Code: 'TransactionConflict' }];
    ddb!.failNextCommand = { name: 'TransactWriteCommand', err: txConflict };

    const e1 = makeEvent(missionId, 1, '66666666-6666-4666-8666-666666666699', null, keyId, now + 86400, now);
    await expect(
      repo.commitEventAtomic({
        missionId,
        ownerSub,
        expectedGeneration: 1,
        expectedHeadHash: null,
        expectedEventCount: 0,
        expectedBytesTotal: 0,
        now,
        event: e1
      })
    ).rejects.toMatchObject({ statusCode: 503, retryable: true });

    // Ambiguous cancellation with no CancellationReasons MUST be treated as transient/retryable
    const ambiguous = new Error('Transaction canceled');
    ambiguous.name = 'TransactionCanceledException';
    ddb!.failNextCommand = { name: 'TransactWriteCommand', err: ambiguous };
    await expect(
      repo.commitEventAtomic({
        missionId,
        ownerSub,
        expectedGeneration: 1,
        expectedHeadHash: null,
        expectedEventCount: 0,
        expectedBytesTotal: 0,
        now,
        event: e1
      })
    ).rejects.toMatchObject({ statusCode: 503, retryable: true });
  });
});
