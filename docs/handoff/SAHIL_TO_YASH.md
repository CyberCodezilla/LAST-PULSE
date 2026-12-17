# Sahil → Yash Handoff Package (`docs/handoff/SAHIL_TO_YASH.md`)

- **Repository**: `https://github.com/CyberCodezilla/LAST-PULSE`
- **Branch**: `sahil/mobile-v12`
- **Immutable Code Commit (`C`)**: `9ef8961b2078b45ca452a16c71085b8a62ec0afa`
- **Contract Version**: `1.2.0` (`contracts/openapi.yaml` + `contracts/schemas/cloud-route-v1.schema.json` + `shared/limits.json`)
- **Application IDs**:
  - `production`: `com.cybercodezilla.lastpulse` (`IS_DEMO_BUILD = false`)
  - `demo`: `com.cybercodezilla.lastpulse.demo` (`IS_DEMO_BUILD = true`)
- **Version**: `1.2.0` (`versionCode = 1`), `minSdk = 29`, `targetSdk = 35`, `compileSdk = 36`

## Tested Build & Toolchain Versions (Observed on Sahil's Host)

- **JDK**: Java 21 LTS (`21.0.7`)
- **Android SDK**: `platform-tools 37.0.3`, `platforms/android-35`, `platforms/android-36`, `build-tools 35.0.0 & 36.0.0`
- **Gradle / AGP / Kotlin**: Gradle Wrapper `9.1.0`, AGP `9.0.1`, Kotlin `2.3.20`, KSP `2.3.16`
- **Verified Local Gradle Tasks** (all passed on `C` with `--max-workers=2 --no-daemon`):
  - `.\gradlew.bat :app:syncRobolectricOfflineDeps :app:testDemoDebugUnitTest --max-workers=2 --no-daemon` → `PASS` (`26/26` unit tests, `0` failures, `0` skipped, `robolectric.offline=true` via Gradle `robolectricSdk14`/`robolectricSdk15`)
  - `.\gradlew.bat :app:testProductionDebugUnitTest --max-workers=2 --no-daemon` → `PASS` (`14/14` unit tests, `0` failures, `0` skipped, incl. `ProductionFlavorSafetyTest`)
  - `.\gradlew.bat :app:assembleDemoDebug :app:lintDemoDebug :app:assembleProductionRelease --max-workers=2 --no-daemon` → `PASS` (`app-demo-debug.apk` `70.14 MB`, `app-production-release-unsigned.apk` `3.99 MB`, `lintDemoDebug` & `lintVitalProductionRelease` `0` fatal errors)
  - `python scripts/verify_handoff.py` → Verified with `openapi-spec-validator`, `jsonschema` (`CloudRouteV1`), ECDSA P-256 vector checks, and clean-worktree `C -> H` gate
  - `gitleaks detect --no-git --source . --verbose` → `PASS` (`144.95 MB` scanned, `0` leaks)

## Feature & Stage Status

| Item | Status | Owner | Notes |
|---|---|---|---|
| Offline Route Card, Room DB `v2`, Tink AEAD, Keystore ECDSA (`S1`) | Complete (local build & unit-tested) | Sahil | Room schema `v2` (`MIGRATION_1_2`) exported (`schemas/.../2.json`); isolated `RestoredMissionEntity` store + `RegressionSuiteTest` |
| Nearby Connections `P2P_POINT_TO_POINT` & Replication (`S2`) | Code complete; physical 2-phone test `BLOCKED` on hardware | Sahil / Yash regression | Multi-stage peer auth + `ROSTER_ACK` + per-peer grant isolation tested via `FakePeerTransport`; `0` physical phones attached via `adb` during build session |
| Cold-Stress Index (`csi-v1`) & `RANK_POLICY_2` (`S3`) | Complete & unit-tested | Sahil | Real `PING`/`PONG` RTT probes, signed monotonic `PeerStatusPayload`, live dwell tracking, separated poll/broadcast (`T47`); demo isolation (`T27`/`T40`) |
| Cloud Client Contract, Cognito PKCE, Recovery Code & Mock Adapter (`S4`) | Complete offline | Sahil (client) → Yash (AWS) | OpenAPI 3.0.3 `CognitoOAuth2` scopes, strict `CloudRouteV1` allowlist, single-flight `Mutex` + fresh challenge/proof per retry, server commit reconciliation; `production` disabled if unconfigured |
| Evidence, CI, Plots & Handoff Verifier (`S5–S6`) | Complete offline | Sahil | Full-depth CI handoff gate + PR contract check + offline Robolectric SDK cache/retries + diagnostic reports, `PHYSICAL_TWO_PHONE_TEST.md`, report-driven `TRACE.csv`, `verify_handoff.py` |
| AWS SAM Stack, Cognito Setup, Live Recovery/Cleanup, Release Signing & Video (`CP3–CP6`) | Queued (`backend/` not yet created) | Yash | Only frozen contracts (`contracts/`), `shared/limits.json`, Android client & mock adapter exist; Yash implements `backend/` SAM/Lambda/DynamoDB/Cognito/EventBridge from scratch |

## First Three Actions for Yash

1. **Verify Handoff Integrity from Clean Checkout**:
   ```powershell
   git checkout <H_SHA>
   python scripts/verify_handoff.py
   Push-Location android
   .\gradlew.bat :app:testProductionDebugUnitTest :app:assembleProductionRelease --no-daemon
   Pop-Location
   ```
2. **Deploy AWS SAM Backend (`backend/`) Matching Frozen Contract**:
   - Implement `contracts/openapi.yaml` + `shared/limits.json` against `contracts/vectors/public_vectors.json` (verify ECDSA P-256 DER signatures over RFC 8785 canonical JSON).
   - Provision Cognito User Pool (public native client, PKCE `S256`, scopes `openid`, `lp/read`, `lp/write`, `lp/admin`, redirect `lastpulse://auth/callback`), API Gateway HTTP API JWT authorizer, DynamoDB table (`M#id`), and EventBridge scheduled cleanup (`ap-south-1`).
3. **Inject Public Endpoints, Sign Release APK & Run Live Matrix**:
   - Pass `-PLASTPULSE_CLOUD_BASE_URL=... -PLASTPULSE_COGNITO_DOMAIN=... -PLASTPULSE_COGNITO_CLIENT_ID=...` at build time (see `docs/handoff/AWS_INPUTS.md`), sign `productionRelease` with Yash's securely provisioned release keystore, run live AWS tests (`T15–T21`, `T31–T39`, `T43–T45`, `T48–T52`) and physical two-phone regression (`T01–T04`, `T26`, `<3:00` video, `README.md` live proof).

## Open Blockers & Limitations

- **Physical Devices**: `adb devices -l` showed 0 devices during Sahil's laptop session; physical two-phone Nearby pairing, power-off proof, and screenrecord clips remain `NOT RUN` (step-by-step synthetic guide in `docs/testing/PHYSICAL_TWO_PHONE_TEST.md`).
- **Published Branch**: `sahil/mobile-v12` pushed to `https://github.com/CyberCodezilla/LAST-PULSE` (`CyberCodezilla` account) in clean logical commits.
