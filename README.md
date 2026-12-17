![LASTPULSE Ridgeline Hero](docs/media/ridgeline-hero.svg)

# LASTPULSE · One phone goes dark. The route stays with the group.

**Cold-aware cooperative mission continuity for small, trusted Android groups.**
Two Android phones, one winter route card, independently verified encrypted copies—without needing an internet connection for local continuity.

> **Honest Scope & Status (2026-12-17):** Sahil's offline-first Android client, cryptography, frozen OpenAPI contract, and `demo`/`production` flavor separation are implemented on branch `sahil/mobile-v12`. Physical two-phone Nearby captures (`S2`), accessibility/usability walkthroughs on hardware, and live AWS deployment/recovery (`Yash`) are queued next. This repository makes **no claims** of rescue capability, battery-life prediction, or unexecuted physical tests.

---

## Navigation

- [Architecture](docs/architecture.md) · [Frozen Cloud Contract](contracts/openapi.yaml) · [Shared Limits](shared/limits.json)
- [Threat Model](docs/threat-model.md) · [Privacy Notice](PRIVACY.md) · [Security Policy](SECURITY.md)
- [Supported Devices](docs/supported-devices.md) · [Physical Two-Phone Test Guide](docs/testing/PHYSICAL_TWO_PHONE_TEST.md) · [User Guide](docs/user-guide.md) · [Incident Runbook](docs/incident-runbook.md)
- [Sahil → Yash Handoff](docs/handoff/SAHIL_TO_YASH.md) · [Status](docs/STATUS.md) · [Decisions](docs/DECISIONS.md)

---

## What LASTPULSE Does (and Does Not Do)

| Capability | Implemented Behavior | Explicit Boundary |
|---|---|---|
| **Offline Route Card** | Create, edit, and recover encrypted route revisions in Room after process restart | Not a turn-by-turn map engine; keep independent navigation |
| **Two-Phone Continuity** | Nearby Connections (`P2P_POINT_TO_POINT`), human digit code verification, Tink AEAD, exact-hash ECDSA receipts | Requires supported Android radios & GMS; local-only mode if denied |
| **Cold-Stress Heuristic (CSI)** | Transparent rule score (`csi-v1`) + `COMPLETE` / `LIMITED` / `UNKNOWN` quality + separated poll/broadcast timestamps | **Not** a shutdown countdown or safety certification |
| **Advisory Role Ranking** | Orthogonal `RANK_POLICY_2` utility with 60 s dwell and 0.10 margin | Advisory only; humans retain navigation and safety authority |
| **Optional Creator Cloud Backup** | Separate 256-bit AES-GCM backup key wrapped under 20-byte Crockford Base32 recovery code (`HKDF-SHA256`), uploading only `CloudRouteV1` public fields (`contracts/schemas/cloud-route-v1.schema.json`) | Excludes contacts/notes/coordinates; disabled in `production` until Yash deploys AWS & injects Cognito/API endpoints |

---

## Architecture Overview

```mermaid
flowchart LR
  subgraph EDGE[Trusted Android Group — Offline Local Plane]
    A[Phone A: Tink AEAD + Keystore ECDSA] <-->|Nearby P2P_POINT_TO_POINT + Signed Receipts| B[Phone B: Durable Room Replica]
  end
  subgraph AWS[Optional Cloud Plane — Yash AWS Scope]
    I[Amazon Cognito PKCE] -->|JWT| G[API Gateway HTTP API]
    G --> L[AWS Lambda]
    L --> D[(DynamoDB Ciphertext + Metadata)]
    E[EventBridge Cleanup] --> L
  end
  A -.->|Opt-in Signed BackupEnvelopeV1| G
  R[Creator Clean Install] -.->|Read-Only Recovery| G
```

---

## Experiments & Synthetic Replay Evidence

- **Synthetic vs Measured Separation**: The plot below reflects deterministic `demo`-flavor replay of the §9.5 / §10.3 worked example (`docs/evidence/experiments.csv`). Physical on-device latency measurements will be plotted separately in `docs/media/measured-latency.svg` once two physical Android devices are attached.

![Synthetic Cold-Stress & Rank-Policy-2 Replay Plot](docs/media/synthetic-replay-plot.svg)

| Trial ID | Mode | Scenario | Result | Source |
|---|---|---|---|---|
| `SYN-CSI-01` | `synthetic-replay` | Phone A (34%, 3.0 °C cooling) → `CSI 60`, `ELEVATED`, excluded | `PASS` | Synthetic |
| `SYN-CSI-02` | `synthetic-replay` | Phone B (48%, 18.0 °C) → `CSI 0`, `NORMAL`, `U = 0.793` | `PASS` | Synthetic |
| `SYN-CSI-03` | `synthetic-replay` | Phone C (82%, 8.0 °C, limited) → `CSI 15`, `U = 0.685` | `PASS` | Synthetic |
| `SYN-CSI-04` | `synthetic-replay` | Phone D (temp unavailable) → `UNKNOWN`, manual only | `PASS` | Synthetic |
| `SYN-RANK-01` | `synthetic-replay` | `RANK_POLICY_2` selects B over C (`ΔU ≥ 0.10`) | `PASS` | Synthetic |

---

## Trust & Status Truth Table

| Local Condition | UI Status | What It Does Not Imply |
|---|---|---|
| Route saved only on origin phone | `Local only — no verified peer copy` (amber) | No protection if origin phone shuts down |
| Peer durably committed exact revision hash | `1 verified peer copy (rev N)` (green) | Does not imply peer remains online or physically safe |
| New edit saved after prior peer ACK | `Latest revision awaiting peer backup` (amber) | Prior peer copy does not cover new revision |
| Clean install restored from cloud | `READ-ONLY RESTORED` | No device signing rights or peer transfer authority |

---

## Build & Test Reproduction

### Prerequisites
- **JDK**: Java 21 LTS (`JAVA_HOME` pointing to JDK 21)
- **Android SDK**: `platform-tools`, `platforms/android-36`, `build-tools/36.0.0` (configured via `ANDROID_HOME` or `android/local.properties`)
- **Python**: 3.13+ (for `scripts/generate_plots.py` and `scripts/verify_handoff.py`)

### Commands (Windows PowerShell)

```powershell
Push-Location android
.\gradlew.bat :app:assembleDemoDebug :app:testDemoDebugUnitTest :app:lintDemoDebug --no-daemon
.\gradlew.bat :app:testProductionDebugUnitTest :app:assembleProductionRelease --no-daemon
Pop-Location
python scripts/verify_handoff.py
```

> Memory note: `android/gradle.properties` is tuned for 8 GB RAM hosts (`-Xmx1536m`, `workers.max=2`, `parallel=false`, `in-process` Kotlin compiler).

---

## Credits, AI Tools & Notices

- **Sahil (`CyberCodezilla`)**: Android client, cryptography, Room persistence, Nearby Connections protocol, cold-stress/role engines, frozen OpenAPI contract, and handoff package.
- **Yash**: AWS SAM stack (`Cognito`, `API Gateway`, `Lambda`, `DynamoDB`, `EventBridge`, `CloudWatch`), production injection, release signing, live cloud verification, and final demo video.
- **AI Assistance Disclosure**: Built with Antigravity AI coding assistance; all cryptographic primitives rely on Android Keystore, Google Tink (`tink-android`), and standard JCA/HKDF-SHA256. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
