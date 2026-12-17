# Client-to-Contract Map (`docs/handoff/CLIENT_MAP.md`)

## Screen → ViewModel → Port → OpenAPI Operation Mapping

| UI Screen | ViewModel Method | Repository / Coordinator | Adapter Method | API `operationId` | Server Validation Expected | Result Rendering | Test Coverage |
|---|---|---|---|---|---|---|---|
| `WelcomeScreen` / `CloudRestoreScreen` | `signInCloud()`, `handleAuthRedirect()` | `FlavorCloudEnvironment.authProvider` | `AuthProvider.launchSignIn()` / `handleAuthRedirect()` | Cognito OAuth2 PKCE S256 | Issuer, audience/client, `token_use=access`, scopes | Shows signed-in `subjectId` or error banner | `ProductionFlavorSafetyTest`, `DemoFlavorIsolationAndMockTest` |
| `CloudSettingsScreen` | `startRecoveryCodeSetup()`, `verifyRecoveryCodeGroups()`, `enableAndSyncCloud()` | `MissionRepository.prepareRecoveryBlobAndConfirm()`, `CloudSyncCoordinator.registerAndSyncMission()` | `CloudBackupPort.createChallenge()` + `registerMission()` | `createChallenge`, `registerMission` | One-use challenge `<=300s`, `REGISTER` proof signature, pins `creatorSignPub`, `409 KEY_MISMATCH` on conflict | `CloudBackupState.REGISTERED` or error banner; local/peer unaffected | `DomainAndCryptoTest`, `DemoFlavorIsolationAndMockTest` |
| `CloudSettingsScreen` / `CloudSyncWorker` | `enableAndSyncCloud()` | `MissionRepository.buildNextCloudBackupEnvelopes()`, `CloudSyncCoordinator.registerAndSyncMission()` | `CloudBackupPort.createChallenge()` + `uploadEventsBatch()` | `createChallenge`, `uploadEventsBatch` | `UPLOAD_BATCH` proof, `<=10` items, `<=196608` bytes, chain `seq`/`prevHash`, `CAP_REACHED` (`500` events / `4 MiB`), `DUPLICATE` idempotent, `409 CONFLICT` on same ID different hash | `CloudReceiptEntity` persisted only for `COMMITTED` / `DUPLICATE`; `CloudBackupState.SYNCED` | `CloudHttpClientTest`, `DemoFlavorIsolationAndMockTest` |
| `CloudRestoreScreen` | `discoverCloudMissions()` | `CloudSyncCoordinator.cloudPort.listMissions()` | `CloudBackupPort.listMissions()` | `listMissions` | Subject-bound sparse owner index (`limit <= 25`), cursor bound to subject | Lists opaque `missionId`, dates, `backupAvailable`, `recoveryVersion` | `CloudHttpClientTest`, `DemoFlavorIsolationAndMockTest` |
| `CloudRestoreScreen` | `restoreFromCloud(missionId, code)` | `CloudSyncCoordinator.restoreMissionReadOnly()`, `MissionRepository.saveReadOnlyRestoredMission()` | `CloudBackupPort.getMissionRecovery()`, `getMissionStatus()`, `listMissionEvents()` | `getMissionRecovery`, `getMissionStatus`, `listMissionEvents` | Owner read auth, `410` if deleted/expired, `generation` consistency across pages | Validates Crockford Base32 checksum locally before network; unwraps via HKDF-SHA256 + AES-256-GCM; verifies every sig/AEAD/seq/prevHash; stores `isReadOnlyRestored = true` | `DomainAndCryptoTest`, `DemoFlavorIsolationAndMockTest` |
| `CloudSettingsScreen` | `deleteCloudBackup(missionId)` | `CloudSyncCoordinator.deleteCloudMission()` | `CloudBackupPort.createChallenge()` + `deleteMission()` | `createChallenge`, `deleteMission` | `DELETE` proof signature, `confirm=true`, immediate read/write block, generation increment | `CloudBackupState.DELETING`, cancels cloud outbox | `DemoFlavorIsolationAndMockTest` |
| `CloudSettingsScreen` | `checkCloudDeletionStatus(missionId)` | `CloudSyncCoordinator.cloudPort.getDeletionStatus()` | `CloudBackupPort.getDeletionStatus()` | `getDeletionStatus` | Non-mutating GET for original subject | Displays `PENDING` or `COMPLETED` | `DemoFlavorIsolationAndMockTest` |
| `CloudSettingsScreen` | `requestLostKeyErasure(missionId)` | `CloudSyncCoordinator.requestLostKeyErasureReview()` | `CloudBackupPort.createErasureRequest()` | `createErasureRequest` | Owner admin scope, non-destructive review queue | Displays `caseId` + `PENDING_REVIEW` | `DemoFlavorIsolationAndMockTest` |

## Dependency Injection Seam & Flavor Exclusions

- **Interface**: `com.cybercodezilla.lastpulse.di.FlavorCloudEnvironment` (`android/app/src/main/kotlin/com/cybercodezilla/lastpulse/di/EnvironmentPort.kt`)
- **Demo Flavor** (`android/app/src/demo/kotlin/.../FlavorEnvironmentProvider.kt`): injects `InMemoryMockAuthProvider`, `InMemoryMockCloudAdapter`, and `DemoSyntheticColdHarness`.
- **Production Flavor** (`android/app/src/production/kotlin/.../FlavorEnvironmentProvider.kt`): injects `CognitoPkceAuthProvider` and `HttpCloudBackupClient`; `syntheticColdHarness = null` and `mockFaultControl = null` (enforced by `ProductionFlavorSafetyTest`).

## Redirect Scheme, Retry & Cancellation

- **Redirect URI**: Default `lastpulse://auth/callback`, declared in `AndroidManifest.xml` via `manifestPlaceholders` (`authRedirectScheme = "lastpulse"`, `authRedirectHost = "auth"`).
- **Retry Policy**: `CloudSyncCoordinator.withRetry` uses jittered exponential backoff (`2s` base, `60s` cap, `5` attempts per cycle) and honors `Retry-After` on `429`. Silent JWT refresh runs once on `401`.
- **Background Sync & Cancellation**: `CloudSyncWorker` uses WorkManager `NetworkType.CONNECTED` and unique work `lp_cloud_sync_<missionId>` with `ExistingWorkPolicy.KEEP`. `deleteLocalMission` / `deleteCloudMission` / `setPaused` cancel pending outbox work.
