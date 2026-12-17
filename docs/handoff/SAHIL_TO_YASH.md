# Sahil → Yash Handoff Package (`docs/handoff/SAHIL_TO_YASH.md`)

- **Repository**: `https://github.com/CyberCodezilla/LAST-PULSE`
- **Branch**: `sahil/mobile-v12`
- **Immutable Code Commit (`C`)**: `2d10589b40708ab151fab6f13fe9b2513e9db27c`
- **Contract Version**: `1.2.0` (`contracts/openapi.yaml` + `shared/limits.json`)
- **Application IDs**:
  - `production`: `com.cybercodezilla.lastpulse` (`IS_DEMO_BUILD = false`)
  - `demo`: `com.cybercodezilla.lastpulse.demo` (`IS_DEMO_BUILD = true`)
- **Version**: `1.2.0` (`versionCode = 1`), `minSdk = 29`, `targetSdk = 35`, `compileSdk = 36`

## Tested Build & Toolchain Versions (Observed on Sahil's Host)

- **JDK**: Java 21 LTS (`21.0.7`)
- **Android SDK**: `platform-tools 37.0.3`, `platforms/android-35`, `platforms/android-36`, `build-tools 35.0.0 & 36.0.0`
- **Gradle / AGP / Kotlin**: Gradle Wrapper `9.1.0`, AGP `9.0.1`, Kotlin `2.3.20`, KSP `2.3.16`
- **Verified Local Gradle Tasks** (all passed on `C` with `--no-daemon`):
  - `.\gradlew.bat :app:testDemoDebugUnitTest :app:assembleDemoDebug :app:lintDemoDebug --no-daemon` → `PASS` (`app-demo-debug.apk`, `69.86 MB`)
  - `.\gradlew.bat :app:testProductionDebugUnitTest :app:assembleProductionRelease --no-daemon` → `PASS` (`app-production-release-unsigned.apk`, `3.9 MB`)
  - `gitleaks detect --no-git --source . --verbose` → `PASS` (`141.29 MB`, 0 leaks)

## Feature & Stage Status

| Item | Status | Owner | Notes |
|---|---|---|---|
| Offline Route Card, Room DB, Tink AEAD, Keystore ECDSA (`S1`) | Complete (local build & unit-tested) | Sahil | Room schema exported (`schemas/.../1.json`); instrumentation test in `RoomPersistenceTest.kt` |
| Nearby Connections `P2P_POINT_TO_POINT` & Replication (`S2`) | Code complete; physical 2-phone test `BLOCKED` on hardware | Sahil / Yash regression | Tested via `FakePeerTransport`; `0` physical phones attached via `adb` during build session |
| Cold-Stress Index (`csi-v1`) & `RANK_POLICY_2` (`S3`) | Complete & unit-tested | Sahil | Separated poll vs broadcast timestamps (`T47`); demo-only synthetic replay isolated from `production` (`T27`/`T40`) |
| Cloud Client Contract, Cognito PKCE, Recovery Code & Mock Adapter (`S4`) | Complete offline | Sahil (client) → Yash (AWS) | All §16 HTTP statuses reproducible via `InMemoryMockCloudAdapter` (`LOCAL TEST`); `production` disabled if unconfigured |
| Evidence, CI, Plots & Handoff Verifier (`S5–S6`) | Complete offline | Sahil | `README.md`, `experiments.csv`, `synthetic-replay-plot.svg`, `ridgeline-hero.svg`, `verify_handoff.py` |
| AWS SAM Stack, Cognito Setup, Live Recovery/Cleanup, Release Signing & Video (`CP3–CP6`) | Queued | Yash | Zero AWS console/CLI actions performed by Sahil |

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

- **Physical Devices**: `adb devices -l` showed 0 devices during Sahil's laptop session; physical two-phone Nearby pairing, power-off proof, and screenrecord clips remain `NOT RUN`.
- **Published Branch**: `sahil/mobile-v12` pushed to `https://github.com/CyberCodezilla/LAST-PULSE` (`CyberCodezilla` account) in clean logical commits.
