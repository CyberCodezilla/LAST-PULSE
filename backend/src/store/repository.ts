import {
  ChallengeRecord,
  CleanupJobRecord,
  ErasureCaseRecord,
  MissionMetaRecord,
  StoredEventRecord
} from '../domain/types.js';

export interface CommitEventResult {
  status: 'COMMITTED' | 'DUPLICATE' | 'CONFLICT';
  storedAt: number | null;
  headHash: string | null;
  eventCount: number;
  bytesTotal: number;
}

export interface MissionRepository {
  saveChallenge(challenge: ChallengeRecord): Promise<void>;
  getChallenge(challengeId: string): Promise<ChallengeRecord | null>;
  consumeChallenge(challengeId: string, now: number): Promise<boolean>;

  getMissionMeta(missionId: string): Promise<MissionMetaRecord | null>;
  registerMissionAtomic(params: {
    meta: MissionMetaRecord;
    challengeId: string;
    now: number;
    cleanupJob: CleanupJobRecord;
  }): Promise<{ outcome: 'CREATED' | 'IDEMPOTENT' | 'CONFLICT'; registeredAt: number }>;

  listOwnerMissions(ownerSub: string, limit: number, cursor?: string): Promise<{
    items: MissionMetaRecord[];
    nextCursor: string | null;
  }>;

  commitEventAtomic(params: {
    missionId: string;
    ownerSub: string;
    expectedGeneration: number;
    expectedHeadHash: string | null;
    expectedEventCount: number;
    expectedBytesTotal: number;
    now: number;
    event: StoredEventRecord;
  }): Promise<CommitEventResult>;

  listMissionEvents(params: {
    missionId: string;
    generation: number;
    limit: number;
    afterSeq?: number;
  }): Promise<{
    items: StoredEventRecord[];
    hasMore: boolean;
  }>;

  markMissionDeletingAtomic(params: {
    missionId: string;
    ownerSub: string;
    expectedGeneration: number;
    challengeId: string;
    now: number;
    cleanupJob: CleanupJobRecord;
  }): Promise<{ generation: number }>;

  getDeletionStatus(missionId: string): Promise<CleanupJobRecord | null>;

  createOrGetErasureCase(params: {
    ownerSub: string;
    missionId: string;
    clientRequestId: string;
    newCase: ErasureCaseRecord;
  }): Promise<ErasureCaseRecord>;

  getErasureCase(caseId: string): Promise<ErasureCaseRecord | null>;

  listDueCleanupJobs(now: number, limit: number): Promise<CleanupJobRecord[]>;
  claimCleanupJob(missionId: string, generation: number, now: number, leaseSeconds: number): Promise<boolean>;
  purgeMissionChunk(missionId: string, ownerSub: string, generation: number, now: number): Promise<{
    deletedCount: number;
    remaining: boolean;
  }>;
  markCleanupCompleted(missionId: string, generation: number, now: number): Promise<void>;
}
