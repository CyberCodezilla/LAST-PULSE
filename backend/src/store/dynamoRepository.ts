import { DynamoDBClient } from '@aws-sdk/client-dynamodb';
import {
  BatchWriteCommand,
  DeleteCommand,
  DynamoDBDocumentClient,
  GetCommand,
  PutCommand,
  QueryCommand,
  TransactWriteCommand,
  UpdateCommand
} from '@aws-sdk/lib-dynamodb';
import { isValidChainAppend } from '../domain/chain.js';
import { AppError } from '../domain/errors.js';
import { LIMITS } from '../domain/limits.js';
import {
  ChallengeRecord,
  CleanupJobRecord,
  ErasureCaseRecord,
  MissionMetaRecord,
  StoredEventRecord
} from '../domain/types.js';
import { CommitEventResult, MissionRepository } from './repository.js';

function getAwsErrorName(err: unknown): string {
  if (typeof err === 'object' && err !== null && 'name' in err) {
    return String((err as { name: unknown }).name);
  }
  return '';
}

function classifyTxCanceled(err: unknown): 'CONDITIONAL' | 'THROTTLED' | 'TRANSIENT' {
  const name = getAwsErrorName(err);
  if (name === 'ConditionalCheckFailedException') return 'CONDITIONAL';
  if (name !== 'TransactionCanceledException') return 'TRANSIENT';
  const reasons =
    typeof err === 'object' && err !== null && 'CancellationReasons' in err
      ? ((err as { CancellationReasons?: Array<{ Code?: string }> }).CancellationReasons ?? [])
      : [];
  const codes = reasons.map((r) => r.Code ?? '').filter((c) => c && c !== 'None');
  if (codes.some((c) => c === 'ProvisionedThroughputExceeded' || c === 'ThrottlingError')) {
    return 'THROTTLED';
  }
  if (codes.some((c) => c === 'TransactionConflict' || c === 'InternalServerError')) {
    return 'TRANSIENT';
  }
  if (codes.length > 0 && codes.every((c) => c === 'ConditionalCheckFailed')) {
    return 'CONDITIONAL';
  }
  return codes.length === 0 ? 'TRANSIENT' : 'TRANSIENT';
}

function isConditionalOrTxCanceled(err: unknown): boolean {
  return classifyTxCanceled(err) === 'CONDITIONAL';
}

function isThrottlingError(err: unknown): boolean {
  const name = getAwsErrorName(err);
  return (
    name === 'ProvisionedThroughputExceededException' ||
    name === 'ThrottlingException' ||
    name === 'RequestLimitExceeded' ||
    classifyTxCanceled(err) === 'THROTTLED'
  );
}

function rethrowClassifiedAwsError(err: unknown): never {
  if (err instanceof AppError) throw err;
  if (isThrottlingError(err)) {
    throw new AppError(429, 'RATE_LIMITED', true, 'DynamoDB throttled', 2);
  }
  throw new AppError(503, 'INTERNAL_ERROR', true, 'Transient database error');
}

export class DynamoDbMissionRepository implements MissionRepository {
  private readonly ddb: DynamoDBDocumentClient;
  private readonly tableName: string;

  constructor(tableName: string, client?: DynamoDBClient | DynamoDBDocumentClient) {
    this.tableName = tableName;
    if (client && !(client instanceof DynamoDBClient) && 'send' in client) {
      this.ddb = client as DynamoDBDocumentClient;
    } else {
      this.ddb = DynamoDBDocumentClient.from((client as DynamoDBClient | undefined) ?? new DynamoDBClient({}), {
        marshallOptions: { removeUndefinedValues: true }
      });
    }
  }

  async saveChallenge(challenge: ChallengeRecord): Promise<void> {
    try {
      await this.ddb.send(
        new PutCommand({
          TableName: this.tableName,
          Item: {
            PK: `C#${challenge.challengeId}`,
            SK: 'META',
            ...challenge,
            ttl: challenge.expiresAt + 3600
          },
          ConditionExpression: 'attribute_not_exists(PK)'
        })
      );
    } catch (err) {
      if (isConditionalOrTxCanceled(err)) {
        throw new AppError(409, 'CONFLICT', false, 'Challenge ID collision');
      }
      rethrowClassifiedAwsError(err);
    }
  }

  async getChallenge(challengeId: string): Promise<ChallengeRecord | null> {
    const res = await this.ddb.send(
      new GetCommand({
        TableName: this.tableName,
        Key: { PK: `C#${challengeId}`, SK: 'META' },
        ConsistentRead: true
      })
    );
    return (res.Item as ChallengeRecord | undefined) ?? null;
  }

  async consumeChallenge(challengeId: string, now: number): Promise<boolean> {
    try {
      await this.ddb.send(
        new UpdateCommand({
          TableName: this.tableName,
          Key: { PK: `C#${challengeId}`, SK: 'META' },
          UpdateExpression: 'SET #consumed = :t',
          ConditionExpression: 'attribute_exists(PK) AND #consumed = :f AND expiresAt > :now',
          ExpressionAttributeNames: { '#consumed': 'consumed' },
          ExpressionAttributeValues: { ':t': true, ':f': false, ':now': now }
        })
      );
      return true;
    } catch (err) {
      if (isConditionalOrTxCanceled(err)) return false;
      rethrowClassifiedAwsError(err);
    }
  }

  async getMissionMeta(missionId: string): Promise<MissionMetaRecord | null> {
    const res = await this.ddb.send(
      new GetCommand({
        TableName: this.tableName,
        Key: { PK: `M#${missionId}`, SK: 'META' },
        ConsistentRead: true
      })
    );
    return (res.Item as MissionMetaRecord | undefined) ?? null;
  }

  async registerMissionAtomic(params: {
    meta: MissionMetaRecord;
    challengeId: string;
    now: number;
    cleanupJob: CleanupJobRecord;
  }): Promise<{ outcome: 'CREATED' | 'IDEMPOTENT' | 'CONFLICT'; registeredAt: number }> {
    try {
      await this.ddb.send(
        new TransactWriteCommand({
          TransactItems: [
            {
              Update: {
                TableName: this.tableName,
                Key: { PK: `C#${params.challengeId}`, SK: 'META' },
                UpdateExpression: 'SET #consumed = :t',
                ConditionExpression: 'attribute_exists(PK) AND #consumed = :f AND expiresAt > :now',
                ExpressionAttributeNames: { '#consumed': 'consumed' },
                ExpressionAttributeValues: { ':t': true, ':f': false, ':now': params.now }
              }
            },
            {
              Put: {
                TableName: this.tableName,
                Item: {
                  PK: `M#${params.meta.missionId}`,
                  SK: 'META',
                  ...params.meta
                },
                ConditionExpression: 'attribute_not_exists(PK)'
              }
            },
            {
              Put: {
                TableName: this.tableName,
                Item: {
                  PK: `O#${params.meta.ownerSub}`,
                  SK: `MISSION#${String(params.meta.createdAt).padStart(12, '0')}#${params.meta.missionId}`,
                  missionId: params.meta.missionId,
                  createdAt: params.meta.createdAt
                }
              }
            },
            {
              Put: {
                TableName: this.tableName,
                Item: {
                  PK: `CLEANUP#${params.meta.missionId}`,
                  SK: 'JOB',
                  GSI1PK: 'DUE_CLEANUP',
                  GSI1SK: `${String(params.cleanupJob.dueAt).padStart(12, '0')}#${params.meta.missionId}`,
                  ...params.cleanupJob
                }
              }
            }
          ]
        })
      );
      return { outcome: 'CREATED', registeredAt: params.meta.registeredAt };
    } catch (err) {
      if (!isConditionalOrTxCanceled(err)) {
        rethrowClassifiedAwsError(err);
      }
      const existing = await this.getMissionMeta(params.meta.missionId);
      if (existing) {
        if (existing.ownerSub !== params.meta.ownerSub) {
          throw new AppError(409, 'KEY_MISMATCH', false, 'Mission already registered');
        }
        if (
          existing.creatorSignPub === params.meta.creatorSignPub &&
          existing.createdAt === params.meta.createdAt &&
          existing.expiresAt === params.meta.expiresAt &&
          existing.recoveryBlob === params.meta.recoveryBlob &&
          existing.recoveryVersion === params.meta.recoveryVersion &&
          existing.state === 'ACTIVE'
        ) {
          const consumed = await this.consumeChallenge(params.challengeId, params.now);
          if (!consumed) {
            throw new AppError(409, 'CONFLICT', false, 'Challenge already consumed or expired');
          }
          return { outcome: 'IDEMPOTENT', registeredAt: existing.registeredAt };
        }
        if (existing.creatorSignPub !== params.meta.creatorSignPub) {
          throw new AppError(409, 'KEY_MISMATCH', false, 'Mission already registered with different key');
        }
        return { outcome: 'CONFLICT', registeredAt: existing.registeredAt };
      }
      const ch = await this.getChallenge(params.challengeId);
      if (ch && ch.expiresAt <= params.now) {
        throw new AppError(422, 'EXPIRED', false, 'Challenge expired');
      }
      return { outcome: 'CONFLICT', registeredAt: params.meta.registeredAt };
    }
  }

  async listOwnerMissions(ownerSub: string, limit: number, cursor?: string): Promise<{
    items: MissionMetaRecord[];
    nextCursor: string | null;
  }> {
    let exclusiveStartKey: Record<string, unknown> | undefined;
    if (cursor) {
      try {
        const parsed = JSON.parse(Buffer.from(cursor, 'base64url').toString('utf8')) as {
          PK?: string;
          SK?: string;
        };
        if (parsed.PK !== `O#${ownerSub}` || typeof parsed.SK !== 'string' || !parsed.SK.startsWith('MISSION#')) {
          throw new Error('Cursor subject mismatch');
        }
        exclusiveStartKey = { PK: parsed.PK, SK: parsed.SK };
      } catch {
        throw new AppError(400, 'BAD_REQUEST', false, 'Invalid or cross-context cursor');
      }
    }

    const res = await this.ddb.send(
      new QueryCommand({
        TableName: this.tableName,
        KeyConditionExpression: 'PK = :pk AND begins_with(SK, :prefix)',
        ExpressionAttributeValues: { ':pk': `O#${ownerSub}`, ':prefix': 'MISSION#' },
        ScanIndexForward: false,
        Limit: limit,
        ExclusiveStartKey: exclusiveStartKey
      })
    );

    const items: MissionMetaRecord[] = [];
    for (const row of res.Items ?? []) {
      const meta = await this.getMissionMeta(row.missionId as string);
      if (meta && meta.ownerSub === ownerSub) {
        items.push(meta);
      }
    }

    const nextCursor = res.LastEvaluatedKey
      ? Buffer.from(JSON.stringify(res.LastEvaluatedKey), 'utf8').toString('base64url')
      : null;
    return { items, nextCursor };
  }

  async commitEventAtomic(params: {
    missionId: string;
    ownerSub: string;
    expectedGeneration: number;
    expectedHeadHash: string | null;
    expectedEventCount: number;
    expectedBytesTotal: number;
    now: number;
    event: StoredEventRecord;
  }): Promise<CommitEventResult> {
    const existingPre = await this.ddb.send(
      new GetCommand({
        TableName: this.tableName,
        Key: { PK: `M#${params.missionId}`, SK: `ID#${params.event.eventId}` },
        ConsistentRead: true
      })
    );
    const metaPre = await this.getMissionMeta(params.missionId);
    if (!metaPre || metaPre.ownerSub !== params.ownerSub) {
      throw new AppError(403, 'FORBIDDEN', false, 'Forbidden');
    }
    if (metaPre.state === 'DELETING' || metaPre.state === 'DELETED') {
      throw new AppError(410, 'DELETED', false, 'Mission deleted');
    }
    if (metaPre.state === 'EXPIRED' || metaPre.expiresAt <= params.now) {
      throw new AppError(410, 'EXPIRED', false, 'Mission expired');
    }
    if (existingPre.Item) {
      if (existingPre.Item.hash === params.event.hash) {
        return {
          status: 'DUPLICATE',
          storedAt: existingPre.Item.storedAt as number,
          headHash: metaPre.headHash,
          eventCount: metaPre.eventCount,
          bytesTotal: metaPre.bytesTotal
        };
      }
      return {
        status: 'CONFLICT',
        storedAt: null,
        headHash: metaPre.headHash,
        eventCount: metaPre.eventCount,
        bytesTotal: metaPre.bytesTotal
      };
    }

    if (
      !isValidChainAppend({
        eventSeq: params.event.seq,
        eventPrevHash: params.event.envelope.header.prevHash,
        expectedEventCount: params.expectedEventCount,
        expectedHeadHash: params.expectedHeadHash
      })
    ) {
      return {
        status: 'CONFLICT',
        storedAt: null,
        headHash: metaPre.headHash,
        eventCount: metaPre.eventCount,
        bytesTotal: metaPre.bytesTotal
      };
    }

    const maxExistingBytes = LIMITS.bytes.cloudMissionMaxBytes - params.event.byteSize;
    const seqPadded = String(params.event.seq).padStart(6, '0');

    try {
      await this.ddb.send(
        new TransactWriteCommand({
          TransactItems: [
            {
              Put: {
                TableName: this.tableName,
                Item: {
                  PK: `M#${params.missionId}`,
                  SK: `ID#${params.event.eventId}`,
                  eventId: params.event.eventId,
                  hash: params.event.hash,
                  storedAt: params.event.storedAt
                },
                ConditionExpression: 'attribute_not_exists(SK)'
              }
            },
            {
              Put: {
                TableName: this.tableName,
                Item: {
                  PK: `M#${params.missionId}`,
                  SK: `EVENT#${params.expectedGeneration}#${seqPadded}`,
                  ...params.event
                },
                ConditionExpression: 'attribute_not_exists(SK)'
              }
            },
            {
              Update: {
                TableName: this.tableName,
                Key: { PK: `M#${params.missionId}`, SK: 'META' },
                UpdateExpression: 'SET headHash = :newHead, eventCount = eventCount + :one, bytesTotal = bytesTotal + :sz',
                ConditionExpression:
                  'ownerSub = :sub AND #st = :active AND generation = :gen AND expiresAt > :now AND eventCount = :cnt AND eventCount < :maxCnt AND bytesTotal = :expBytes AND bytesTotal <= :maxBytes AND headHash = :expHead',
                ExpressionAttributeNames: { '#st': 'state' },
                ExpressionAttributeValues: {
                  ':newHead': params.event.hash,
                  ':one': 1,
                  ':sz': params.event.byteSize,
                  ':sub': params.ownerSub,
                  ':active': 'ACTIVE',
                  ':gen': params.expectedGeneration,
                  ':now': params.now,
                  ':cnt': params.expectedEventCount,
                  ':maxCnt': LIMITS.counts.cloudMissionMaxEvents,
                  ':expBytes': params.expectedBytesTotal,
                  ':maxBytes': maxExistingBytes,
                  ':expHead': params.expectedHeadHash
                }
              }
            }
          ]
        })
      );

      return {
        status: 'COMMITTED',
        storedAt: params.event.storedAt,
        headHash: params.event.hash,
        eventCount: params.expectedEventCount + 1,
        bytesTotal: params.expectedBytesTotal + params.event.byteSize
      };
    } catch (err) {
      if (!isConditionalOrTxCanceled(err)) {
        rethrowClassifiedAwsError(err);
      }
      const existingId = await this.ddb.send(
        new GetCommand({
          TableName: this.tableName,
          Key: { PK: `M#${params.missionId}`, SK: `ID#${params.event.eventId}` },
          ConsistentRead: true
        })
      );
      const meta = await this.getMissionMeta(params.missionId);
      if (!meta || meta.ownerSub !== params.ownerSub) {
        throw new AppError(403, 'FORBIDDEN', false, 'Forbidden');
      }
      if (meta.state === 'DELETING' || meta.state === 'DELETED') {
        throw new AppError(410, 'DELETED', false, 'Mission deleted');
      }
      if (meta.state === 'EXPIRED' || meta.expiresAt <= params.now) {
        throw new AppError(410, 'EXPIRED', false, 'Mission expired');
      }
      if (existingId.Item) {
        if (existingId.Item.hash === params.event.hash) {
          return {
            status: 'DUPLICATE',
            storedAt: existingId.Item.storedAt as number,
            headHash: meta.headHash,
            eventCount: meta.eventCount,
            bytesTotal: meta.bytesTotal
          };
        }
        return {
          status: 'CONFLICT',
          storedAt: null,
          headHash: meta.headHash,
          eventCount: meta.eventCount,
          bytesTotal: meta.bytesTotal
        };
      }
      if (meta.eventCount >= LIMITS.counts.cloudMissionMaxEvents || meta.bytesTotal > maxExistingBytes) {
        throw new AppError(409, 'CAP_REACHED', false, 'Mission cap reached');
      }
      return {
        status: 'CONFLICT',
        storedAt: null,
        headHash: meta.headHash,
        eventCount: meta.eventCount,
        bytesTotal: meta.bytesTotal
      };
    }
  }

  async listMissionEvents(params: {
    missionId: string;
    generation: number;
    limit: number;
    afterSeq?: number;
  }): Promise<{ items: StoredEventRecord[]; hasMore: boolean }> {
    const startSk =
      params.afterSeq !== undefined
        ? `EVENT#${params.generation}#${String(params.afterSeq + 1).padStart(6, '0')}`
        : `EVENT#${params.generation}#000000`;
    const endSk = `EVENT#${params.generation}#999999`;

    const res = await this.ddb.send(
      new QueryCommand({
        TableName: this.tableName,
        KeyConditionExpression: 'PK = :pk AND SK BETWEEN :start AND :end',
        ExpressionAttributeValues: {
          ':pk': `M#${params.missionId}`,
          ':start': startSk,
          ':end': endSk
        },
        Limit: params.limit + 1,
        ConsistentRead: true
      })
    );

    const all = (res.Items ?? []) as StoredEventRecord[];
    return {
      items: all.slice(0, params.limit),
      hasMore: all.length > params.limit
    };
  }

  async markMissionDeletingAtomic(params: {
    missionId: string;
    ownerSub: string;
    expectedGeneration: number;
    challengeId: string;
    now: number;
    cleanupJob: CleanupJobRecord;
  }): Promise<{ generation: number }> {
    const nextGen = params.expectedGeneration + 1;
    try {
      await this.ddb.send(
        new TransactWriteCommand({
          TransactItems: [
            {
              Update: {
                TableName: this.tableName,
                Key: { PK: `C#${params.challengeId}`, SK: 'META' },
                UpdateExpression: 'SET #consumed = :t',
                ConditionExpression: 'attribute_exists(PK) AND #consumed = :f AND expiresAt > :now',
                ExpressionAttributeNames: { '#consumed': 'consumed' },
                ExpressionAttributeValues: { ':t': true, ':f': false, ':now': params.now }
              }
            },
            {
              Update: {
                TableName: this.tableName,
                Key: { PK: `M#${params.missionId}`, SK: 'META' },
                UpdateExpression: 'SET #st = :del, generation = :nextGen, deletedAt = :now',
                ConditionExpression: 'ownerSub = :sub AND #st = :active AND generation = :expGen',
                ExpressionAttributeNames: { '#st': 'state' },
                ExpressionAttributeValues: {
                  ':del': 'DELETING',
                  ':active': 'ACTIVE',
                  ':nextGen': nextGen,
                  ':now': params.now,
                  ':sub': params.ownerSub,
                  ':expGen': params.expectedGeneration
                }
              }
            },
            {
              Put: {
                TableName: this.tableName,
                Item: {
                  PK: `CLEANUP#${params.missionId}`,
                  SK: 'JOB',
                  GSI1PK: 'DUE_CLEANUP',
                  GSI1SK: `${String(params.cleanupJob.dueAt).padStart(12, '0')}#${params.missionId}`,
                  ...params.cleanupJob,
                  generation: nextGen
                }
              }
            }
          ]
        })
      );
      return { generation: nextGen };
    } catch (err) {
      if (!isConditionalOrTxCanceled(err)) {
        rethrowClassifiedAwsError(err);
      }
      const meta = await this.getMissionMeta(params.missionId);
      if (!meta || meta.ownerSub !== params.ownerSub) {
        throw new AppError(403, 'FORBIDDEN', false, 'Forbidden');
      }
      if (meta.state === 'DELETED') {
        throw new AppError(410, 'DELETED', false, 'Mission already deleted');
      }
      if (meta.state === 'DELETING') {
        const consumed = await this.consumeChallenge(params.challengeId, params.now);
        if (!consumed) {
          throw new AppError(409, 'CONFLICT', false, 'Challenge already consumed or expired');
        }
        return { generation: meta.generation };
      }
      throw new AppError(409, 'CONFLICT', false, 'Generation or challenge conflict');
    }
  }

  async getDeletionStatus(missionId: string): Promise<CleanupJobRecord | null> {
    const res = await this.ddb.send(
      new GetCommand({
        TableName: this.tableName,
        Key: { PK: `CLEANUP#${missionId}`, SK: 'JOB' },
        ConsistentRead: true
      })
    );
    return (res.Item as CleanupJobRecord | undefined) ?? null;
  }

  async createOrGetErasureCase(params: {
    ownerSub: string;
    missionId: string;
    clientRequestId: string;
    newCase: ErasureCaseRecord;
  }): Promise<ErasureCaseRecord> {
    const dedupKey = `ERASURE_DEDUP#${params.ownerSub}#${params.missionId}#${params.clientRequestId}`;
    try {
      await this.ddb.send(
        new TransactWriteCommand({
          TransactItems: [
            {
              Put: {
                TableName: this.tableName,
                Item: {
                  PK: dedupKey,
                  SK: 'META',
                  caseId: params.newCase.caseId
                },
                ConditionExpression: 'attribute_not_exists(PK)'
              }
            },
            {
              Put: {
                TableName: this.tableName,
                Item: {
                  PK: `E#${params.newCase.caseId}`,
                  SK: 'META',
                  ...params.newCase
                }
              }
            }
          ]
        })
      );
      return params.newCase;
    } catch (err) {
      if (!isConditionalOrTxCanceled(err)) {
        rethrowClassifiedAwsError(err);
      }
      const existingDedup = await this.ddb.send(
        new GetCommand({
          TableName: this.tableName,
          Key: { PK: dedupKey, SK: 'META' },
          ConsistentRead: true
        })
      );
      if (existingDedup.Item?.caseId) {
        const existingCase = await this.getErasureCase(existingDedup.Item.caseId as string);
        if (existingCase) return existingCase;
      }
      throw new AppError(409, 'CONFLICT', false, 'Erasure request conflict');
    }
  }

  async getErasureCase(caseId: string): Promise<ErasureCaseRecord | null> {
    const res = await this.ddb.send(
      new GetCommand({
        TableName: this.tableName,
        Key: { PK: `E#${caseId}`, SK: 'META' },
        ConsistentRead: true
      })
    );
    return (res.Item as ErasureCaseRecord | undefined) ?? null;
  }

  async listDueCleanupJobs(now: number, limit: number): Promise<CleanupJobRecord[]> {
    const res = await this.ddb.send(
      new QueryCommand({
        TableName: this.tableName,
        IndexName: 'GSI1',
        KeyConditionExpression: 'GSI1PK = :pk AND GSI1SK <= :cutoff',
        ExpressionAttributeValues: {
          ':pk': 'DUE_CLEANUP',
          ':cutoff': `${String(now).padStart(12, '0')}#~`
        },
        Limit: limit
      })
    );
    return ((res.Items ?? []) as CleanupJobRecord[]).filter(
      (j) => j.status === 'PENDING' && j.leaseUntil <= now
    );
  }

  async claimCleanupJob(missionId: string, generation: number, now: number, leaseSeconds: number): Promise<boolean> {
    try {
      await this.ddb.send(
        new UpdateCommand({
          TableName: this.tableName,
          Key: { PK: `CLEANUP#${missionId}`, SK: 'JOB' },
          UpdateExpression: 'SET leaseUntil = :lease, attempts = attempts + :one',
          ConditionExpression: '#st = :pending AND generation = :gen AND leaseUntil <= :now',
          ExpressionAttributeNames: { '#st': 'status' },
          ExpressionAttributeValues: {
            ':lease': now + leaseSeconds,
            ':one': 1,
            ':pending': 'PENDING',
            ':gen': generation,
            ':now': now
          }
        })
      );
      return true;
    } catch (err) {
      if (isConditionalOrTxCanceled(err)) return false;
      rethrowClassifiedAwsError(err);
    }
  }

  async purgeMissionChunk(missionId: string, ownerSub: string, generation: number, now: number): Promise<{
    deletedCount: number;
    remaining: boolean;
  }> {
    const meta = await this.getMissionMeta(missionId);
    if (!meta || meta.generation !== generation) {
      return { deletedCount: 0, remaining: false };
    }
    if (meta.state === 'ACTIVE' && meta.expiresAt > now) {
      return { deletedCount: 0, remaining: false };
    }
    await this.ddb.send(
      new DeleteCommand({
        TableName: this.tableName,
        Key: {
          PK: `O#${ownerSub}`,
          SK: `MISSION#${String(meta.createdAt).padStart(12, '0')}#${missionId}`
        }
      })
    );

    const res = await this.ddb.send(
      new QueryCommand({
        TableName: this.tableName,
        KeyConditionExpression: 'PK = :pk',
        ExpressionAttributeValues: { ':pk': `M#${missionId}` },
        ConsistentRead: true,
        Limit: 26
      })
    );
    const nonMeta = (res.Items ?? []).filter((i) => i.SK !== 'META');
    if (nonMeta.length === 0) {
      return { deletedCount: 0, remaining: false };
    }

    const batch = nonMeta.slice(0, 25);
    let requestItems = {
      [this.tableName]: batch.map((i) => ({
        DeleteRequest: { Key: { PK: i.PK, SK: i.SK } }
      }))
    };

    let deletedCount = 0;
    for (let attempt = 0; attempt < 5; attempt++) {
      const out = await this.ddb.send(new BatchWriteCommand({ RequestItems: requestItems }));
      const unprocessed = out.UnprocessedItems?.[this.tableName] ?? [];
      deletedCount += requestItems[this.tableName].length - unprocessed.length;
      if (unprocessed.length === 0) {
        break;
      }
      requestItems = {
        [this.tableName]: unprocessed as typeof requestItems[string]
      };
      await new Promise((r) => setTimeout(r, 50 * (attempt + 1) + Math.floor(Math.random() * 50)));
    }

    const verify = await this.ddb.send(
      new QueryCommand({
        TableName: this.tableName,
        KeyConditionExpression: 'PK = :pk',
        ExpressionAttributeValues: { ':pk': `M#${missionId}` },
        ConsistentRead: true,
        Limit: 2
      })
    );
    const stillHasContent = (verify.Items ?? []).some((i) => i.SK !== 'META');
    return { deletedCount, remaining: stillHasContent };
  }

  async markCleanupCompleted(missionId: string, generation: number, now: number): Promise<void> {
    await this.ddb.send(
      new TransactWriteCommand({
        TransactItems: [
          {
            Update: {
              TableName: this.tableName,
              Key: { PK: `CLEANUP#${missionId}`, SK: 'JOB' },
              UpdateExpression: 'SET #st = :comp, completedAt = :now, #ttl = :ttl REMOVE GSI1PK, GSI1SK',
              ConditionExpression: '#st = :pending AND generation = :gen',
              ExpressionAttributeNames: { '#st': 'status', '#ttl': 'ttl' },
              ExpressionAttributeValues: {
                ':comp': 'COMPLETED',
                ':pending': 'PENDING',
                ':now': now,
                ':ttl': now + LIMITS.timingSeconds.cloudDeletionTombstoneDays * 86400,
                ':gen': generation
              }
            }
          },
          {
            Update: {
              TableName: this.tableName,
              Key: { PK: `M#${missionId}`, SK: 'META' },
              UpdateExpression: 'SET #st = :del, recoveryBlob = :empty, deletionCompletedAt = :now, #ttl = :ttl',
              ConditionExpression: 'generation = :gen',
              ExpressionAttributeNames: { '#st': 'state', '#ttl': 'ttl' },
              ExpressionAttributeValues: {
                ':del': 'DELETED',
                ':empty': '',
                ':now': now,
                ':ttl': now + LIMITS.timingSeconds.cloudDeletionTombstoneDays * 86400,
                ':gen': generation
              }
            }
          }
        ]
      })
    );
  }
}
