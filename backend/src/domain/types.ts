export type ChallengeAction = 'REGISTER' | 'UPLOAD_BATCH' | 'DELETE' | 'ROTATE_RECOVERY';
export type MissionCloudState = 'ACTIVE' | 'DELETING' | 'DELETED' | 'EXPIRED';
export type BatchItemStatus = 'COMMITTED' | 'DUPLICATE' | 'DEFERRED' | 'REJECTED';
export type DeletionStatus = 'PENDING' | 'COMPLETED';
export type ErasureStatus = 'PENDING_REVIEW' | 'APPROVED_COMPLETED' | 'DENIED';

export interface SignedDeviceProof {
  challengeId: string;
  nonce: string;
  deviceKeyId: string;
  bodyHash: string;
  signature: string;
}

export interface BackupHeaderV1 {
  v: 1;
  missionId: string;
  seq: number;
  eventId: string;
  prevHash: string | null;
  authorKeyId: string;
  cloudAllowed: true;
  expiresAt: number;
  recoveryDomain: 'route-v1';
}

export interface BackupEnvelopeV1 {
  header: BackupHeaderV1;
  ciphertext: string;
  signature: string;
}

export interface MissionMetaRecord {
  missionId: string;
  ownerSub: string;
  creatorSignPub: string;
  creatorKeyId: string;
  state: MissionCloudState;
  generation: number;
  headHash: string | null;
  eventCount: number;
  bytesTotal: number;
  createdAt: number;
  expiresAt: number;
  registeredAt: number;
  recoveryBlob: string;
  recoveryVersion: number;
  deletedAt: number | null;
  deletionCompletedAt: number | null;
}

export interface ChallengeRecord {
  challengeId: string;
  nonce: string;
  sub: string;
  missionId: string;
  action: ChallengeAction;
  deviceKeyId: string;
  bodyHash: string;
  expiresAt: number;
  consumed: boolean;
}

export interface StoredEventRecord {
  missionId: string;
  generation: number;
  seq: number;
  eventId: string;
  hash: string;
  storedAt: number;
  byteSize: number;
  envelope: BackupEnvelopeV1;
}

export interface ErasureCaseRecord {
  caseId: string;
  missionId: string;
  ownerSub: string;
  clientRequestId: string;
  status: ErasureStatus;
  createdAt: number;
  updatedAt: number | null;
}

export interface CleanupJobRecord {
  missionId: string;
  ownerSub: string;
  generation: number;
  reason: 'DELETED' | 'EXPIRED';
  dueAt: number;
  status: 'PENDING' | 'COMPLETED';
  attempts: number;
  leaseUntil: number;
  requestedAt: number;
  completedAt: number | null;
}
