# Test Report (`docs/test-report.md`)

## Measured Build, Test & Static Verification Evidence (2026-12-17 IST)

| Check / Suite | Command | Result | Observed Details |
|---|---|---|---|
| Demo Debug Unit Tests | `.\gradlew.bat :app:testDemoDebugUnitTest --no-daemon` | `PASS` | `DomainAndCryptoTest`, `CloudHttpClientTest`, `FakeTransportAndVectorsTest`, `DemoFlavorIsolationAndMockTest` all passed; generated `contracts/vectors/public_vectors.json` |
| Demo Debug APK Build | `.\gradlew.bat :app:assembleDemoDebug --no-daemon` | `PASS` | `app-demo-debug.apk` (`69.86 MB`) |
| Demo Debug Lint | `.\gradlew.bat :app:lintDemoDebug --no-daemon` | `PASS` | `lint-results-demoDebug.html` generated with 0 fatal errors |
| Production Debug Unit Tests | `.\gradlew.bat :app:testProductionDebugUnitTest --no-daemon` | `PASS` | Includes `ProductionFlavorSafetyTest` (`T27`/`T40`: confirms zero replay harness, zero mock cloud adapter, `IS_DEMO_BUILD=false`) |
| Production Release Unsigned Build + R8 | `.\gradlew.bat :app:assembleProductionRelease --no-daemon` | `PASS` | `app-production-release-unsigned.apk` (`3.9 MB`), `lintVitalProductionRelease` passed |
| Secret Scan | `gitleaks detect --no-git --source . --verbose` | `PASS` | Scanned `141.29 MB` in `21.4s`, `0` leaks found |
| Plot Generator | `python scripts/generate_plots.py` | `PASS` | Processed 5 synthetic rows; generated `docs/media/synthetic-replay-plot.svg` (no measured plot rendered because `measured=0`) |
| Physical Two-Phone Instrumentation & Nearby | `adb devices -l` / `:app:connectedDemoDebugAndroidTest` | `NOT RUN` | `List of devices attached` was empty (0 physical phones attached during laptop build session) |
| Live AWS Stack & Recovery | — | `QUEUED FOR YASH` | Deferred to Yash post-handoff (`CP3–CP4`) |
