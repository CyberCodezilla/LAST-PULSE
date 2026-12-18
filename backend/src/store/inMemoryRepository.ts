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

export class InMemoryMissionRepository implements MissionRepository {
  private challenges = new Map<string, ChallengeRecord>();
  private missions = new Map<string, MissionMetaRecord>();
  private events = new Map<string, Map<string, StoredEventRecord>>(); // missionId -> eventId -> record
  private cleanupJobs = new Map<string, CleanupJobRecord>(); // missionId -> job
  private erasureCases = new Map<string, ErasureCaseRecord>(); // caseId -> case
  private erasureDedup = new Map<string, string>(); // `${ownerSub}:${missionId}:${clientRequestId}` -> caseId

  async saveChallenge(challenge: ChallengeRecord): Promise<void> {
    this.challenges.set(challenge.challengeId, { ...challenge });
  }

  async getChallenge(challengeId: string): Promise<ChallengeRecord | null> {
    const c = this.challenges.get(challengeId);
    return c ? { ...c } : null;
  }

  async consumeChallenge(challengeId: string): Promise<boolean> {
    const c = this.challenges.get(challengeId);
    if (!c || c.consumed) return false;
    c.consumed = true;
    return true;
  }

  async getMissionMeta(missionId: string): Promise<MissionMetaRecord | null> {
    const m = this.missions.get(missionId);
    return m ? { ...m } : null;
  }

  async registerMissionAtomic(params: {
    meta: MissionMetaRecord;
    challengeId: string;
    cleanupJob: CleanupJobRecord;
  }): Promise<'CREATED' | 'IDEMPOTENT' | 'CONFLICT'> {
    const c = this.challenges.get(params.challengeId);
    if (!c || c.consumed) {
      throw new AppError(409, 'CONFLICT', false, 'Challenge already consumed');
    }

    const existing = this.missions.get(params.meta.missionId);
    if (existing) {
      c.consumed = true;
      if (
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
      if (existing.creatorSignPub !== params.meta.creatorSignPub) {
        throw new AppError(409, 'KEY_MISMATCH', false, 'Mission already registered with different key');
      }
      return 'CONFLICT';
    }

    c.consumed = true;
    this.missions.set(params.meta.missionId, { ...params.meta });
    this.events.set(params.meta.missionId, new Map());
    this.cleanupJobs.set(params.meta.missionId, { ...params.cleanupJob });
    return 'CREATED';
  }

  async listOwnerMissions(ownerSub: string, limit: number, cursor?: string): Promise<{
    items: MissionMetaRecord[];
    nextCursor: string | null;
  }> {
    const all = Array.from(this.missions.values())
      .filter((m) => m.ownerSub === ownerSub)
      .sort((a, b) => (b.createdAt - a.createdAt) || a.missionId.localeCompare(b.missionId));

    let startIdx = 0;
    if (cursor) {
      const idx = all.findIndex((m) => m.missionId === cursor);
      if (idx >= 0) startIdx = idx + 1;
    }

    const slice = all.slice(startIdx, startIdx + limit).map((m) => ({ ...m }));
    const hasMore = startIdx + limit < all.length;
    return {
      items: slice,
      nextCursor: hasMore && slice.length > 0 ? slice[slice.length - 1].missionId : null
    };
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
    const meta = this.missions.get(params.missionId);
    if (!meta || meta.ownerSub !== params.ownerSub) {
      throw new AppError(403, 'FORBIDDEN', false, 'Forbidden');
    }
    if (meta.state === 'DELETING' || meta.state === 'DELETED') {
      throw new AppError(410, 'DELETED', false, 'Mission deleted');
    }
    if (meta.state === 'EXPIRED' || meta.expiresAt <= params.now) {
      throw new AppError(410, 'EXPIRED', false, 'Mission expired');
    }

    const missionEvents = this.events.get(params.missionId) ?? new Map<string, StoredEventRecord>();
    const existing = missionEvents.get(params.event.eventId);
    if (existing) {
      if (existing.hash === params.event.hash) {
        return {
          status: 'DUPLICATE',
          storedAt: existing.storedAt,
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

    if (
      meta.generation !== params.expectedGeneration ||
      meta.headHash !== params.expectedHeadHash ||
      meta.eventCount !== params.expectedEventCount
    ) {
      return {
        status: 'CONFLICT',
        storedAt: null,
        headHash: meta.headHash,
        eventCount: meta.eventCount,
        bytesTotal: meta.bytesTotal
      };
    }

    if (meta.eventCount >= LIMITS.counts.cloudMissionMaxEvents) {
      throw new AppError(409, 'CAP_REACHED', false, 'Event count cap reached');
    }
    if (meta.bytesTotal + params.event.byteSize > LIMITS.bytes.cloudMissionMaxBytes) {
      throw new AppError(409, 'CAP_REACHED', false, 'Mission byte cap reached');
    }

    missionEvents.set(params.event.eventId, { ...params.event });
    this.events.set(params.missionId, missionEvents);
    meta.headHash = params.event.hash;
    meta.eventCount += 1;
    meta.bytesTotal += params.event.byteSize;

    return {
      status: 'COMMITTED',
      storedAt: params.event.storedAt,
      headHash: meta.headHash,
      eventCount: meta.eventCount,
      bytesTotal: meta.bytesTotal
    };
  }

  async listMissionEvents(params: {
    missionId: string;
    generation: number;
    limit: number;
    afterSeq?: number;
  }): Promise<{ items: StoredEventRecord[]; hasMore: boolean }> {
    const missionEvents = this.events.get(params.missionId);
    if (!missionEvents) return { items: [], hasMore: false };
    const filtered = Array.from(missionEvents.values())
      .filter((e) => e.generation === params.generation && (params.afterSeq === undefined || e.seq > params.afterSeq))
      .sort((a, b) => a.seq - b.seq);
    const items = filtered.slice(0, params.limit).map((e) => ({ ...e }));
    return {
      items,
      hasMore: filtered.length > params.limit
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
    const c = this.challenges.get(params.challengeId);
    if (!c || c.consumed) {
      throw new AppError(409, 'CONFLICT', false, 'Challenge already consumed');
    }
    const meta = this.missions.get(params.missionId);
    if (!meta || meta.ownerSub !== params.ownerSub) {
      throw new AppError(403, 'FORBIDDEN', false, 'Forbidden');
    }
    if (meta.generation !== params.expectedGeneration) {
      throw new AppError(409, 'CONFLICT', false, 'Generation mismatch');
    }
    c.consumed = true;
    meta.state = 'DELETING';
    meta.generation += 1;
    meta.deletedAt = params.now;
    this.cleanupJobs.set(params.missionId, { ...params.cleanupJob, generation: meta.generation });
    return { generation: meta.generation };
  }

  async getDeletionStatus(missionId: string): Promise<CleanupJobRecord | null> {
    const j = this.cleanupJobs.get(missionId);
    return j ? { ...j } : null;
  }

  async createOrGetErasureCase(params: {
    ownerSub: string;
    missionId: string;
    clientRequestId: string;
    newCase: ErasureCaseRecord;
  }): Promise<ErasureCaseRecord> {
    const dedupKey = `${params.ownerSub}:${params.missionId}:${params.clientRequestId}`;
    const existingId = this.erasureDedup.get(dedupKey);
    if (existingId) {
      const existing = this.erasureCases.get(existingId);
      if (existing) return { ...existing };
    }
    this.erasureDedup.set(dedupKey, params.newCase.caseId);
    this.erasureCases.set(params.newCase.caseId, { ...params.newCase });
    return { ...params.newCase };
  }

  async getErasureCase(caseId: string): Promise<ErasureCaseRecord | null> {
    const c = this.erasureCases.get(caseId);
    return c ? { ...c } : null;
  }

  async listDueCleanupJobs(now: number, limit: number): Promise<CleanupJobRecord[]> {
    return Array.from(this.cleanupJobs.values())
      .filter((j) => j.status === 'PENDING' && j.dueAt <= now && j.leaseUntil <= now)
      .slice(0, limit)
      .map((j) => ({ ...j }));
  }

  async purgeMissionChunk(missionId: string, _generation: number, _now: number): Promise<{
    deletedCount: number;
    remaining: boolean;
  }> {
    const missionEvents = this.events.get(missionId);
    let deletedCount = 0;
    if (missionEvents && missionEvents.size > 0) {
      const keys = Array.from(missionEvents.keys()).slice(0, 25);
      for (const k of keys) {
        missionEvents.delete(k);
        deletedCount++;
      }
      if (missionEvents.size > 0) {
        return { deletedCount, remaining: true };
      }
    }
    const meta = this.missions.get(missionId);
    if (meta) {
      meta.recoveryBlob = '';
      meta.state = 'DELETED';
    }
    return { deletedCount, remaining: false };
  }

  async markCleanupCompleted(missionId: string, generation: number, now: number): Promise<void> {
    const job = this.cleanupJobs.get(missionId);
    if (job && job.generation === generation) {
      job.status = 'COMPLETED';
      job.completedAt = now;
    }
    const meta = this.missions.get(missionId);
    if (meta && meta.generation === generation) {
      meta.state = 'DELETED';
      meta.deletionCompletedAt = now;
    }
  }
}
