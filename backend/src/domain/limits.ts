export const LIMITS = {
  protocolVersion: 1,
  recoveryDomain: 'route-v1',
  missionRetentionDays: {
    min: 1,
    default: 1,
    max: 7
  },
  bytes: {
    plaintextMax: 8192,
    envelopeMax: 16384,
    cloudBatchMaxBytes: 196608,
    recoveryBlobEncodedMax: 2048,
    cloudMissionMaxBytes: 4194304
  },
  counts: {
    cloudBatchMaxItems: 10,
    cloudPageMaxItems: 25,
    cloudMissionMaxEvents: 500
  },
  timingSeconds: {
    cloudChallengeExpiry: 300,
    cloudDeletionTombstoneDays: 30
  }
} as const;
