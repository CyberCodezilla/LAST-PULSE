# Test Report (`docs/test-report.md`)

## Measured Build, Test & Static Verification Evidence (2026-12-17 IST — Post R01–R14 Fixes)

| Check / Suite | Command | Result | Observed Details |
|---|---|---|---|
| Demo Debug Unit Tests | `.\gradlew.bat :app:testDemoDebugUnitTest --max-workers=2 --no-daemon` | `PASS` | `26` tests executed (`0` failures, `0` skipped): `DomainAndCryptoTest` (8), `CloudHttpClientTest` (3), `FakeTransportAndVectorsTest` (2, read-only vector verification), `DemoFlavorIsolationAndMockTest` (2), `RegressionSuiteTest` (11 covering `R02–R12`) |
| Production Debug Unit Tests | `.\gradlew.bat :app:testProductionDebugUnitTest --max-workers=2 --no-daemon` | `PASS` | `14` tests executed (`0` failures, `0` skipped): `DomainAndCryptoTest` (8), `CloudHttpClientTest` (3), `FakeTransportAndVectorsTest` (2), `ProductionFlavorSafetyTest` (1, `T27`/`T40` flavor safety) |
| Demo Debug APK Build | `.\gradlew.bat :app:assembleDemoDebug --max-workers=2 --no-daemon` | `PASS` | `app-demo-debug.apk` (`70.14 MB`); Room schema `v2` (`2.json`) exported cleanly |
| Demo Debug Lint | `.\gradlew.bat :app:lintDemoDebug --max-workers=2 --no-daemon` | `PASS` | `lint-results-demoDebug.html` generated with 0 fatal errors |
| Production Release Unsigned Build + R8 | `.\gradlew.bat :app:assembleProductionRelease --max-workers=2 --no-daemon` | `PASS` | `app-production-release-unsigned.apk` (`3.99 MB`), R8 minify + `lintVitalProductionRelease` passed |
| Contract, Schema & Vector Validator | `python scripts/verify_handoff.py` | Verified on `H` | `openapi-spec-validator`, OAuth2 scope check, `CloudRouteV1` schema check, ECDSA P-256 vector verification, and clean-worktree `C -> H` gate |
| Robolectric Offline Dependency Sync | `.\gradlew.bat :app:syncRobolectricOfflineDeps --max-workers=2 --no-daemon` | `PASS` | Prefetched & verified `14-robolectric-10818077-i7` (`151.1 MB`) & `15-robolectric-12650502-i7` (`199.5 MB`) into `build/robolectric-deps/` (`robolectric.offline=true`) |
| Physical Two-Phone Instrumentation & Nearby | `adb devices -l` / `:app:connectedDemoDebugAndroidTest` | `NOT RUN` | `List of devices attached` was empty (0 physical phones attached); see `docs/testing/PHYSICAL_TWO_PHONE_TEST.md` |
| Live AWS Stack & Recovery | — | `QUEUED FOR YASH` | Deferred to Yash post-handoff (`CP3–CP4`) |
