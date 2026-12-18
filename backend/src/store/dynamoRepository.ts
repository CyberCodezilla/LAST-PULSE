import { DynamoDBClient } from '@aws-sdk/client-dynamodb';
import {
  BatchWriteCommand,
  DynamoDBDocumentClient,
  GetCommand,
  PutCommand,
  QueryCommand,
  TransactWriteCommand,
  UpdateCommand
} from '@aws-sdk/lib-dynamodb';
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

export class DynamoDbMissionRepository implements MissionRepository {
  private readonly ddb: DynamoDBDocumentClient;
  private readonly tableName: string;

  constructor(tableName: string, client?: DynamoDBClient) {
    this.tableName = tableName;
    this.ddb = DynamoDBDocumentClient.from(client ?? new DynamoDBClient({}), {
      marshallOptions: { removeUndefinedValues: true }
    });
  }

  async saveChallenge(challenge: ChallengeRecord): Promise<void> {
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

  async consumeChallenge(challengeId: string): Promise<boolean> {
    try {
      await this.ddb.send(
        new UpdateCommand({
          TableName: this.tableName,
          Key: { PK: `C#${challengeId}`, SK: 'META' },
          UpdateExpression: 'SET consumed = :t',
          ConditionExpression: 'attribute_exists(PK) AND consumed = :f',
          ExpressionAttributeValues: { ':t': true, ':f': false }
        })
      );
      return true;
    } catch {
      return false;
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
    cleanupJob: CleanupJobRecord;
  }): Promise<'CREATED' | 'IDEMPOTENT' | 'CONFLICT'> {
    try {
      await this.ddb.send(
        new TransactWriteCommand({
          TransactItems: [
            {
              Update: {
                TableName: this.tableName,
                Key: { PK: `C#${params.challengeId}`, SK: 'META' },
                UpdateExpression: 'SET consumed = :t',
                ConditionExpression: 'attribute_exists(PK) AND consumed = :f',
                ExpressionAttributeValues: { ':t': true, ':f': false }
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
      return 'CREATED';
    } catch {
      await this.consumeChallenge(params.challengeId);
      const existing = await this.getMissionMeta(params.meta.missionId);
      if (
        existing &&
        existing.ownerSub === params.meta.ownerSub &&
        existing.creatorSignPub === params.meta.creatorSignPub &&
        existing.createdAt === params.meta.createdAt &&
        existing.expiresAt === params.meta.expiresAt &&
        existing.recoveryBlob === params.meta.recoveryBlob &&
        existing.recoveryVersion === params.meta.recoveryVersion &&
        existing.state === 'ACTIVE'
      ) {
        return 'IDEMPOTENT';
      }
      if (existing && existing.creatorSignPub !== params.meta.creatorSignPub) {
        throw new AppError(409, 'KEY_MISMATCH', false, 'Mission already registered with different key');
      }
      return 'CONFLICT';
    }
  }

  async listOwnerMissions(ownerSub: string, limit: number, cursor?: string): Promise<{
    items: MissionMetaRecord[];
    nextCursor: string | null;
  }> {
    const res = await this.ddb.send(
      new QueryCommand({
        TableName: this.tableName,
        KeyConditionExpression: 'PK = :pk AND begins_with(SK, :prefix)',
        ExpressionAttributeValues: { ':pk': `O#${ownerSub}`, ':prefix': 'MISSION#' },
        ScanIndexForward: false,
        Limit: limit,
        ExclusiveStartKey: cursor ? JSON.parse(Buffer.from(cursor, 'base64url').toString('utf8')) : undefined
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
    now: number;
    event: StoredEventRecord;
  }): Promise<CommitEventResult> {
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
                  'ownerSub = :sub AND #st = :active AND generation = :gen AND expiresAt > :now AND eventCount = :cnt AND eventCount < :maxCnt AND bytesTotal <= :maxBytes AND headHash = :expHead',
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
        bytesTotal: 0
      };
    } catch {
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
    await this.ddb.send(
      new TransactWriteCommand({
        TransactItems: [
          {
            Update: {
              TableName: this.tableName,
              Key: { PK: `C#${params.challengeId}`, SK: 'META' },
              UpdateExpression: 'SET consumed = :t',
              ConditionExpression: 'attribute_exists(PK) AND consumed = :f',
              ExpressionAttributeValues: { ':t': true, ':f': false }
            }
          },
          {
            Update: {
              TableName: this.tableName,
              Key: { PK: `M#${params.missionId}`, SK: 'META' },
              UpdateExpression: 'SET #st = :del, generation = :nextGen, deletedAt = :now',
              ConditionExpression: 'ownerSub = :sub AND generation = :expGen',
              ExpressionAttributeNames: { '#st': 'state' },
              ExpressionAttributeValues: {
                ':del': 'DELETING',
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
    } catch {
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
    return ((res.Items ?? []) as CleanupJobRecord[]).filter((j) => j.status === 'PENDING');
  }

  async purgeMissionChunk(missionId: string, _generation: number, _now: number): Promise<{
    deletedCount: number;
    remaining: boolean;
  }> {
    const res = await this.ddb.send(
      new QueryCommand({
        TableName: this.tableName,
        KeyConditionExpression: 'PK = :pk',
        ExpressionAttributeValues: { ':pk': `M#${missionId}` },
        Limit: 25
      })
    );
    const items = (res.Items ?? []).filter((i) => i.SK !== 'META');
    if (items.length === 0) {
      return { deletedCount: 0, remaining: false };
    }
    await this.ddb.send(
      new BatchWriteCommand({
        RequestItems: {
          [this.tableName]: items.map((i) => ({
            DeleteRequest: { Key: { PK: i.PK, SK: i.SK } }
          }))
        }
      })
    );
    return { deletedCount: items.length, remaining: true };
  }

  async markCleanupCompleted(missionId: string, generation: number, now: number): Promise<void> {
    await this.ddb.send(
      new UpdateCommand({
        TableName: this.tableName,
        Key: { PK: `CLEANUP#${missionId}`, SK: 'JOB' },
        UpdateExpression: 'SET #st = :comp, completedAt = :now REMOVE GSI1PK, GSI1SK',
        ConditionExpression: 'generation = :gen',
        ExpressionAttributeNames: { '#st': 'state' },
        ExpressionAttributeValues: {
          ':comp': 'COMPLETED',
          ':now': now,
          ':gen': generation
        }
      })
    );
    await this.ddb.send(
      new UpdateCommand({
        TableName: this.tableName,
        Key: { PK: `M#${missionId}`, SK: 'META' },
        UpdateExpression: 'SET #st = :del, recoveryBlob = :empty, deletionCompletedAt = :now, ttl = :ttl',
        ConditionExpression: 'generation = :gen',
        ExpressionAttributeNames: { '#st': 'state' },
        ExpressionAttributeValues: {
          ':del': 'DELETED',
          ':empty': '',
          ':now': now,
          ':ttl': now + LIMITS.timingSeconds.cloudDeletionTombstoneDays * 86400,
          ':gen': generation
        }
      })
    );
  }
}
