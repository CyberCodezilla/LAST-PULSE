![Two hikers consult a glowing phone on a snowy ridgeline.](docs/media/winter-route-cover.webp)

# LASTPULSE

**A winter route can outlast the phone that created it.**

Sahil and Yash are walking back to the trailhead. Sahil changes their meeting point while both phones are offline. LASTPULSE lets Yash keep the update and gives Sahil a signed receipt once Yash’s phone has stored that revision.

> **Status at merged `main` (`f672ecd` / handoff `c95ef64`):** **Illustrated scenario** — offline Android client, Room storage, cryptography, unit suites (`26/26` demo, `14/14` production), and CI checks pass; two-phone hardware captures (`0` phones attached) and live AWS deployment remain pending.

[**Try it**](#try-lastpulse) · [**How a receipt works**](#what-a-receipt-proves) · [**Evidence**](#evidence)

---

## When the first phone switches off

Two companions carry Android phones configured for peer-to-peer continuity without cell service or internet. When the creator updates the route card offline, the companion phone commits the encrypted update locally and returns a cryptographic signature covering that exact revision hash. Only after verifying that signature does the creator's screen treat the copy as confirmed—so the route stays readable on the surviving phone even if the creator's battery dies or the device powers off.

Because approved physical device recordings are still awaiting two-phone execution, the sequence below shows an **illustrated protocol** using fictional route data (`"Meeting point · North Gate"`).

![Illustrated protocol animation showing Revision 2 saved on Phone A, stored in encrypted Room storage on Phone B, acknowledged by signed receipt on Phone A, and a subsequent edit updating only Phone A's badge](docs/media/receipt-explainer.gif)

**Illustrated protocol.** Motion paused? [View the static diagram](docs/media/route-receipt.svg) · [Read the physical two-phone test procedure](docs/testing/PHYSICAL_TWO_PHONE_TEST.md)

---

## What a receipt proves

![Three illustrated steps showing revision 2 saved on A, stored on B and acknowledged on A](docs/media/route-receipt.svg)

*Protocol illustration with fictional route data.*

1. **Saved on A**: Creator Phone A writes encrypted **Revision 2** (`"Meeting point · North Gate"`) into local storage and marks it *Pending peer verification*.
2. **Stored on B**: Offline Nearby Connections transfers the revision to Companion Phone B, which decrypts via Tink AEAD and commits **Revision 2** to its Room database before signing a durable receipt binding that exact SHA-256 envelope hash.
3. **Receipt verified on A**: Phone A verifies Phone B's ECDSA P-256 receipt signature and displays `1 verified peer copy (rev 2)`.
4. **Later edit on A**: If Phone A subsequently saves **Revision 3**, only Phone A's status clears to pending verification; Phone B continues holding verified **Revision 2** safely until a new receipt returns.

| What happened | What a reader can conclude |
|---|---|
| Saved on A | Phone A holds this route revision locally; no peer durability is implied yet. |
| A verified B’s receipt for revision 2 | Phone B durably stored Revision 2 when it signed that exact revision hash. |
| A saved revision 3 | Revision 2 remains the last confirmed copy on Phone B until a new receipt arrives. |
| A fresh install restored a cloud snapshot | It holds a **read-only** verified copy of public route revisions eligible for cloud backup. |

---

## What the cold changes

Winter conditions affect battery behavior unevenly across devices. LASTPULSE samples local `BatteryManager` telemetry using rule-based Cold-Stress Index scoring (`csi-v1`, `0–100`) combined with peer link probes under `RANK_POLICY_2` to advise which companion phone is better suited to remain active coordinator—separating sample collection freshness from broadcast staleness (`T47`). Missing temperature readings degrade quality to `UNKNOWN` and disable automatic role recommendations cleanly.

![Synthetic Cold-Stress and Rank-Policy-2 Replay Latency](docs/media/synthetic-replay-plot.svg)

*Synthetic replay (`n = 5`, deterministic CSV fixture in [`docs/evidence/experiments.csv`](docs/evidence/experiments.csv), not physical hardware cooling). In simulated case `SYN-CSI-01`, Phone A reaches an `ELEVATED` advisory score (`CSI 60`) at 34% charge and 3.0 °C **battery temperature** (cooling), recommending Phone B (`SYN-CSI-02`, 48% charge, 18.0 °C battery temperature, `CSI 0`).*

---

## On the trail and back online

```mermaid
flowchart TD
    A["Creator phone"] <-->|"Nearby transfer and signed receipt"| B["Companion phone"]
    A <-->|"Optional sign-in"| C["Cognito"]
    A -->|"Approved encrypted snapshots"| G["HTTP API with JWT authorizer"]
    R["Clean Android installation"] -->|"Owner recovery after sign-in"| G
    G --> L["API Lambda"]
    L <--> D[("DynamoDB")]
    S["EventBridge Scheduler"] --> P["Cleanup Lambda"]
    P --> D
```

**Text alternative.** The companion phone can open its saved route completely offline. Separately and optionally, the creator can enable encrypted cloud backup containing public route fields only ([`CloudRouteV1`](contracts/schemas/cloud-route-v1.schema.json) excludes private contacts, notes, and manual coordinates) encrypted under a 256-bit backup key wrapped with a user-held Crockford Base32 recovery code. An authorized clean installation can sign in and retrieve eligible snapshots read-only. Cloud sync plays no part in nearby peer receipts. Live AWS backend deployment (`backend/`) and live cloud verification are **Awaiting live AWS test** (exercised offline against `InMemoryMockCloudAdapter` in `demo` builds; `production` keeps cloud sync disabled until Yash injects AWS endpoints).

---

## Evidence

| Verification Scope | Outcome | Details & Primary Sources |
|---|---|---|
| **Local Android & CI Automation** | **PASS** (offline) | `26/26` `demoDebug` unit tests (incl. `11/11` `RegressionSuiteTest`), `14/14` `productionDebug` unit tests (`ProductionFlavorSafetyTest`), Demo Lint, unsigned `productionRelease` R8 (`3.99 MB`), and dual GitHub Actions runs on `c95ef64` ([PR #1 CI](https://github.com/CyberCodezilla/LAST-PULSE/actions/runs/50152964977), [Push CI](https://github.com/CyberCodezilla/LAST-PULSE/actions/runs/50152954543)) at merged `main` (`f672ecd`). |
| **Synthetic Cold & Role Replay** | **Synthetic (`n = 5`)** | [`experiments.csv`](docs/evidence/experiments.csv), [`synthetic-replay-plot.svg`](docs/media/synthetic-replay-plot.svg), and `DemoFlavorIsolationAndMockTest` (isolated from `production`). |
| **Two-Phone Physical Hardware** | **Awaiting two-phone run** | `0` physical phones connected during laptop verification. Procedure documented in [`PHYSICAL_TWO_PHONE_TEST.md`](docs/testing/PHYSICAL_TWO_PHONE_TEST.md); measured hardware chart (`docs/media/measured-latency.svg`) omitted until real observations exist. |
| **Live AWS Stack & Recovery** | **Awaiting live AWS test** | Contracts and schemas frozen in [`openapi.yaml`](contracts/openapi.yaml), [`cloud-route-v1.schema.json`](contracts/schemas/cloud-route-v1.schema.json), and [`public_vectors.json`](contracts/vectors/public_vectors.json); backend implementation owned by Yash (`₹0` out-of-pocket target, subject to AWS account coverage). |

<details>
<summary>Contracts, handoff index, schemas, and project documentation</summary>

- **Architecture & Threat Model**: [Architecture](docs/architecture.md) · [Threat Model](docs/threat-model.md) · [Shared Limits](shared/limits.json) · [Supported Devices](docs/supported-devices.md)
- **User & Operations Docs**: [User Guide](docs/user-guide.md) · [Physical Two-Phone Test Guide](docs/testing/PHYSICAL_TWO_PHONE_TEST.md) · [Incident Runbook](docs/incident-runbook.md)
- **Sahil → Yash Handoff**: [SAHIL_TO_YASH.md](docs/handoff/SAHIL_TO_YASH.md) · [AWS_INPUTS.md](docs/handoff/AWS_INPUTS.md) · [CLIENT_MAP.md](docs/handoff/CLIENT_MAP.md) · [TRACE.csv](docs/handoff/TRACE.csv) · [manifest.json](docs/handoff/manifest.json) · [manual-tests.json](docs/evidence/manual-tests.json)
- **Verification Reports**: [Test Report](docs/test-report.md) · [Status](docs/STATUS.md) · [Decisions](docs/DECISIONS.md) · [Clean Handoff Verifier](scripts/verify_handoff.py)

</details>

---

## Try LASTPULSE

Requires Java 21 LTS (`JAVA_HOME`), Android SDK (`platform-tools`, API `35`/`36`), and Python 3.13+ (`gradle.properties` is tuned for 8 GB RAM laptops). Unsigned release builds verify R8 shrinking only; no signed public APK release has been published yet. From the repository root on Windows PowerShell:

```powershell
Push-Location android
.\gradlew.bat :app:assembleDemoDebug --max-workers=2 --no-daemon
Pop-Location
```

Then install `android/app/build/outputs/apk/demo/debug/app-demo-debug.apk` (`com.cybercodezilla.lastpulse.demo`) onto two Android 10+ devices with Google Play services by following the [Physical Two-Phone Test Guide](docs/testing/PHYSICAL_TWO_PHONE_TEST.md).

---

## Privacy, limits and credits

- **Radios, Permissions & Local Fallback**: Nearby transfer requires Bluetooth and Wi-Fi radios plus runtime Nearby permissions (`P2P_POINT_TO_POINT`). Denying Nearby permissions or missing Google Play services falls back cleanly to local-only route cards.
- **Data Boundaries**: No contact-book scraping, background location tracking, or gallery access. Missions expire in 1–7 days and cannot extend indefinitely. Deleting locally removes local wrapped keys and Room records, but cannot remotely erase approved copies already stored on trusted peers. Cloud backup requires opt-in consent and strips private contacts, notes, and coordinates.
- **Advisory Boundaries**: Cold-stress scores and role scheduling are engineering heuristics only—never rescue equipment, emergency SOS dispatch, or battery-shutdown time predictions.
- **Documents & Policies**: [Privacy Notice](PRIVACY.md) · [Security Policy](SECURITY.md) · [Third-Party Notices](THIRD_PARTY_NOTICES.md) · [MIT License](LICENSE)

**Team & AI Attribution:** Built for Winter Hacks (Dec 2026) by **Sahil (`CyberCodezilla`)** (Android client, offline cryptography, Room persistence, Nearby replication, cold-stress/role engines, frozen contracts, and README/illustrations) and **Yash** (AWS SAM stack, Cognito/API endpoints, keystore release signing, hardware capture, and live cloud verification). Code was written with Antigravity AI assistance; cryptography relies on Android Keystore, Google Tink, and JCA/HKDF-SHA256; the cover artwork (`docs/media/winter-route-cover.webp`) is AI-generated concept art created with Antigravity (`Nano Banana`).
