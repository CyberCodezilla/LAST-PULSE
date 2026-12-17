# LASTPULSE Architecture (`docs/architecture.md`)

## Dual-Plane Design

1. **Local Continuity Plane (Offline-First)**:
   - Single-module Kotlin + Jetpack Compose app (`android/app/`) with strict package boundaries: `domain/`, `crypto/`, `data/`, `protocol/`, `transport/`, `telemetry/`, `cloud/`, `di/`, `ui/`.
   - Authoritative readable state lives in Room (`lastpulse_mission.db`) with Google Tink AEAD encrypted event payloads and per-mission Android Keystore AES-256-GCM wrapping keys stored in `filesDir/mission_keys/`.
   - Direct two-phone replication uses Google Play services Nearby Connections (`Strategy.P2P_POINT_TO_POINT`), mandatory human connection-code comparison, fresh challenge proofs signed by Android Keystore ECDSA P-256 (`SHA256withECDSA`), and exact-hash durable receipts (`PeerReceiptV1`).

2. **Optional Cloud Persistence Plane (Yash AWS Scope)**:
   - Strictly optional and creator-only in P0 (`contracts/openapi.yaml`).
   - Uses an independent 256-bit AES-GCM backup key wrapped under a user-held Crockford Base32 recovery code via HKDF-SHA256 (`lastpulse/recovery/v1`).
   - In `demo` flavor, `InMemoryMockCloudAdapter` and `InMemoryMockAuthProvider` allow offline verification of every HTTP state (`LOCAL TEST`).
   - In `production` flavor, `HttpCloudBackupClient` and `CognitoPkceAuthProvider` consume injected endpoint/Cognito configuration and stay disabled when unconfigured, with zero synthetic replay entry points.
