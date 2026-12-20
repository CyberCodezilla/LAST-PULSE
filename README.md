# LASTPULSE

**If one phone dies on the trail, who still has the latest meeting point?**

LASTPULSE lets two nearby Android phones share a winter route offline and confirm which revision reached the other phone.

[Watch demo (2:57)](#watch-the-demo) · [Download APK](https://lastpulse-frostrelay.vercel.app) · [Release v1.2.0](https://github.com/CyberCodezilla/LAST-PULSE/releases/tag/v1.2.0) · [Evidence](#evidence)

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="docs/media/north-gate-still.webp">
  <img src="docs/media/north-gate.gif" width="800" alt="Illustrated handoff. A powers off. B still has North Gate in revision 2. A rewind shows B saving the route and sending a signed receipt before A adds a checkpoint.">
</picture>

*Illustrated protocol with fictional route data.*<br>
[Still image](docs/media/north-gate-still.webp) · [Transcript](#what-the-receipt-proves) · [Two-phone guide](docs/testing/PHYSICAL_TWO_PHONE_TEST.md)

## What the receipt proves

Sahil’s phone **A** goes dark. Yash opens the saved route offline on phone **B**. The meeting point is still **North Gate**. Did the extra checkpoint make it across, too?

Earlier, A changed the meeting point from Pine Fork to North Gate. B saved the encrypted route in its local database, then signed a receipt for the exact revision hash. A checked the signature and displayed `1 verified peer copy (rev 2)`.

**When A edits revision 3, revision 2 is still the last copy B has confirmed.** The meeting point stays the same. The extra checkpoint needs a new receipt.

<details>
<summary>Read the copy states and inspect the protocol</summary>

| What you see | What you know |
| --- | --- |
| Local only | A saved the route. A has no verified receipt from a peer. |
| 1 verified peer copy (rev 2) | B committed revision 2 before signing. |
| Peer unreachable | The receipt still records the earlier save. B’s current availability is unknown. |
| Latest revision awaiting peer backup | A needs a receipt matching the new revision. |
| Read-only restored backup | The installation can display eligible snapshots. It cannot edit, sign or replicate them. |

[Static receipt diagram](docs/media/route-receipt.svg) · [Peer transfer](android/app/src/main/kotlin/com/cybercodezilla/lastpulse/transport/ReplicationCoordinator.kt) · [Copy status logic](android/app/src/main/kotlin/com/cybercodezilla/lastpulse/domain/EventReducer.kt) · [Animation source](scripts/render_handoff.py)

</details>

## Which phone should stay active?

<img src="docs/media/winter-route-cover.webp" width="800" alt="Two hikers check a phone at a fork in a snowy mountain trail.">

*Winter scenario · generated illustration*

A warm phone inside a jacket and a cold one clipped to a pack can report very different battery conditions. LASTPULSE uses charge, battery temperature and recent voltage/temperature drift to calculate a **Cold-Stress Index** from 0 to 100 and suggest a coordinator.

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="docs/media/cold-phones-still.webp">
  <img src="docs/media/cold-phones.gif" width="800" alt="Weather-instrument console comparing synthetic battery temperatures on one calibrated scale from -5 to +25 °C: A at 3.0 °C and 34% charge (60/100 elevated), C as a third candidate at 8.0 °C and 82% charge with limited sampling (15/100), and B at 18.0 °C and 48% charge (0/100 normal). D (74%, missing temperature) is excluded. The annunciator suggests Phone B as coordinator, advisory only; the group decides.">
</picture>

The two phones report different battery conditions on the same walk, and the [synthetic replay](android/app/src/demo/kotlin/com/cybercodezilla/lastpulse/di/FlavorEnvironmentProvider.kt) recommends **B** (`U = 0.793`) over **A** (cooling, `60/100`) and a third candidate **C** (`82%` charge, `8.0 °C`, 1 sample, `U = 0.685`), while **D** (`74%`, missing temperature) is excluded from scoring.

*Synthetic replay · battery temperature, charge and advisory score* · [Still image](docs/media/cold-phones-still.webp) · [Animation source](scripts/render_chapter_redesign.py)

<details>
<summary>Inspect the synthetic timing plot</summary>

![Duration of five synthetic trials in milliseconds. The four cold-stress cases took 2, 2, 2 and 1 ms. Role selection took 3 ms.](docs/media/synthetic-replay-plot.svg)

The bars show [synthetic trial durations](docs/evidence/experiments.csv). They measure neither temperature history nor phone-to-phone transfer latency, which remain unmeasured in the cold.

</details>

## Inside an encrypted backup

Cloud backup is off until the creator signs in, verifies a recovery code and approves uploading eligible route revisions. Only the public route fields in [`CloudRouteV1`](contracts/schemas/cloud-route-v1.schema.json) leave the phone as client-encrypted ciphertext; private contacts, notes and manual coordinates stay strictly on the original device.

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="docs/media/backup-scope-still.webp">
  <img src="docs/media/backup-scope.gif" width="800" alt="Engineering cutaway showing an illustrative AWS encrypted backup sequence. Creator opt-in enables HTTPS upload after consent. Amazon Cognito sits in a separate auth plane and issues a JWT token only, with no path to storage. API Gateway accepts the JWT, API Lambda checks owner, ECDSA device proof and previous revision, and DynamoDB commits an opaque ciphertext envelope row alongside head and count atomically. A separate bottom time-cut section later shows EventBridge Scheduler triggering Cleanup Lambda to clear encrypted rows after a signed deletion request.">
</picture>

*Architecture walkthrough · illustrative sequence · cleanup is a separate later operation* · [Still image](docs/media/backup-scope-still.webp)

<details>
<summary>View the static architecture diagram</summary>

```mermaid
flowchart TD
    A["A · Creator"] <-->|Route and receipt| B["B · Companion"]
    A -.->|Optional opt-in backup| G["API Gateway"]
    C["Amazon Cognito (auth plane only)"] -->|JWT access token| G
    G --> L["API Lambda (owner, proof, prev revision)"] --> D[("DynamoDB (ciphertext + head/count)")]
    S["EventBridge Scheduler (later time cut)"] --> CL["Cleanup Lambda"] --> D
```

The [backup format](contracts/schemas/cloud-route-v1.schema.json) excludes private contact fields, notes and manual coordinates. Cognito issues access tokens only and does not store route data.

</details>

## What comes back after a phone is lost?

A replacement phone can sign into the creator account, fetch eligible unexpired snapshots and unlock them locally with the user-held recovery code. The restored mission opens in a separate read-only store without editable controls, peer-only history, contacts or manual coordinates.

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="docs/media/read-only-restore-still.webp">
  <img src="docs/media/read-only-restore.gif" width="800" alt="Overhead view of a folded cream route sheet with a clipped requirements slip listing Creator signed in and Recovery code entered locally, with no recovery code shown. After local verification completes, the sheet unfolds, a pencil traces the saved trail to North Gate Rev 2, and a teal READ ONLY ink stamp lands with no edit or signing rights.">
</picture>

*Illustrated protocol · requires an eligible, unexpired uploaded snapshot · signed-in Android restore remains unverified* · [Still image](docs/media/read-only-restore-still.webp)

If the creator never uploaded a snapshot, a new installation has nothing to restore. A companion can still open the revision it previously saved offline.

## Watch the demo

<a href="https://youtu.be/OK9AzPCjnZY">
  <img src="docs/media/demo-player-frame.webp" width="800" alt="LASTPULSE by FrostRelay 2:57 demo video thumbnail framed inside a slim cinema player with a play button, showing a gloved hand holding a rugged phone displaying Winter Ridge and North Gate above a snowy trail. Click to watch on YouTube.">
</a>

*Live demo (2:57 · 1080p · captions) · Recorded on two Android 12 phones + live AWS `ap-south-1` · Thumbnail illustration*<br>
**[Watch on YouTube](https://youtu.be/OK9AzPCjnZY)** · [0:54 SAS Pairing](https://youtu.be/OK9AzPCjnZY?t=54) · [1:32 Phone Dies](https://youtu.be/OK9AzPCjnZY?t=92) · [2:04 Live AWS](https://youtu.be/OK9AzPCjnZY?t=124) · [2:18 Read-Only Restore](https://youtu.be/OK9AzPCjnZY?t=138) · [2:32 Signed Delete](https://youtu.be/OK9AzPCjnZY?t=152)

<details>
<summary>Jump to any of the 13 chapters</summary>

| Time | Chapter |
| --- | --- |
| [`0:00`](https://youtu.be/OK9AzPCjnZY?t=0) | The cold-trail problem |
| [`0:13`](https://youtu.be/OK9AzPCjnZY?t=13) | Why plain Bluetooth and Quick Share fall short |
| [`0:32`](https://youtu.be/OK9AzPCjnZY?t=32) | Air-gapped setup (Airplane Mode, no internet) |
| [`0:44`](https://youtu.be/OK9AzPCjnZY?t=44) | Creating a route offline (cloud opt-in off by default) |
| [`0:54`](https://youtu.be/OK9AzPCjnZY?t=54) | Nearby Connections pairing and 4-digit SAS verification |
| [`1:07`](https://youtu.be/OK9AzPCjnZY?t=67) | SQLite commit first and signed ECDSA receipt |
| [`1:21`](https://youtu.be/OK9AzPCjnZY?t=81) | Live Cold-Stress Index (battery, temperature and voltage) |
| [`1:32`](https://youtu.be/OK9AzPCjnZY?t=92) | Survival test: Phone A dies, route survives offline |
| [`1:46`](https://youtu.be/OK9AzPCjnZY?t=106) | Optional zero-knowledge AWS architecture |
| [`2:04`](https://youtu.be/OK9AzPCjnZY?t=124) | Live AWS upload (`ap-south-1`, Cognito PKCE) |
| [`2:18`](https://youtu.be/OK9AzPCjnZY?t=138) | Clean-device read-only restore and restart persistence |
| [`2:32`](https://youtu.be/OK9AzPCjnZY?t=152) | Signed deletion (`DELETING`, Gen 2) |
| [`2:45`](https://youtu.be/OK9AzPCjnZY?t=165) | Recap and team credits |

</details>

## Download and install

**[Open the LASTPULSE launch page](https://lastpulse-frostrelay.vercel.app)** · [Direct APK (`v1.2.0`, 4.3 MB)](https://github.com/CyberCodezilla/LAST-PULSE/releases/download/v1.2.0/LASTPULSE-v1.2.0-release.apk) · [Release notes & SHA-256](https://github.com/CyberCodezilla/LAST-PULSE/releases/tag/v1.2.0) · [Demo video (2:57)](https://youtu.be/OK9AzPCjnZY)

<a href="https://lastpulse-frostrelay.vercel.app">
  <img src="docs/media/site/landing-desktop.webp" width="800" alt="LASTPULSE by FrostRelay landing page with live Download APK action and real Android Route Card capture inside a dimensional phone frame.">
</a>

Install the same `v1.2.0` edition on two [Android 10 or newer phones](docs/supported-devices.md) with Google Play services, Wi-Fi and Bluetooth. Open the downloaded APK from **Files → Downloads**, review Android's installation prompt (keep Play Protect enabled), and compare the pairing codes aloud in person.

<details>
<summary>Preview the two-phone field guide and interactive handoff</summary>

<img src="docs/media/site/first-mission.webp" width="800" alt="Two-phone field guide showing creator and companion steps with real sanitized Android screenshots.">

<p>
  <img src="docs/media/site/install-android.webp" width="390" alt="Mobile install steps for Android 10 and newer.">
  <img src="docs/media/site/verified-copy.webp" width="390" alt="Mobile interactive handoff showing confirmed revision 2 on Phone B.">
</p>

</details>

### Build from source (developers)

Use Java 21, Android SDK Platform 36 and platform-tools. Run this from the repository root in PowerShell.

```powershell
Push-Location android
.\gradlew.bat assembleDemoDebug
Pop-Location
```

Follow the [two-phone guide](docs/testing/PHYSICAL_TWO_PHONE_TEST.md) to install on both phones. Disconnect internet access, keep both radios on and compare the pairing codes in person. Change a fictional meeting point on A. Check the revision number on A’s receipt against the copy on B. The demo flavor uses a local cloud simulator.

## Evidence

On 18 December 2026, [mobile and contract checks](https://github.com/CyberCodezilla/LAST-PULSE/actions/runs/50350872128) and [backend CI](https://github.com/CyberCodezilla/LAST-PULSE/actions/runs/50350872057) passed on [merged commit `c61d04c`](https://github.com/CyberCodezilla/LAST-PULSE/commit/c61d04c6a48a089df41d16f8f9e6f091bac8ad9b).

| Check | Recorded outcome |
| --- | --- |
| Synthetic replay | 17 Dec 2026 · [Five cases passed](docs/evidence/experiments.csv). |
| Demo video & physical run | 20 Dec 2026 · Recorded on two Android 12 phones (offline Airplane Mode transfer, Phone A shutdown survival, live AWS `ap-south-1` upload, read-only restore, and signed deletion): [Watch on YouTube (2:57)](https://youtu.be/OK9AzPCjnZY). |
| Physical test ledger | [`docs/evidence/manual-tests.json`](docs/evidence/manual-tests.json) retains its pre-release checklist until the full formal matrix is updated per device. |
| Release binary | 20 Dec 2026 · [`v1.2.0`](https://github.com/CyberCodezilla/LAST-PULSE/releases/tag/v1.2.0) signed with FrostRelay RSA-4096 release key (v3 verified, anonymous download SHA-256 matched). |
| Database integration | 18 Dec 2026 · [PR #2](https://github.com/CyberCodezilla/LAST-PULSE/pull/2) reports one [live DynamoDB test](backend/test/live/dynamodb_live.test.ts) passed, including duplicate handling and cleanup. |
| Authenticated recovery | 19 Dec 2026 · The [AWS deployment report](docs/STATUS.md) records a health check (200) and a request without sign-in (401). [Signed-in Android restore](https://github.com/CyberCodezilla/LAST-PULSE/pull/2) remains unverified. |

<details>
<summary>Engineering references and test records</summary>

- [Architecture](docs/architecture.md) · [Threat model](docs/threat-model.md) · [Decisions](docs/DECISIONS.md) · [Shared limits](shared/limits.json)
- [User guide](docs/user-guide.md) · [Incident runbook](docs/incident-runbook.md) · [OpenAPI](contracts/openapi.yaml) · [Test vectors](contracts/vectors/public_vectors.json)
- [Android test report](docs/test-report.md) · [Handoff](docs/handoff/SAHIL_TO_YASH.md) · [AWS inputs](docs/handoff/AWS_INPUTS.md) · [Client map](docs/handoff/CLIENT_MAP.md)
- [Traceability](docs/handoff/TRACE.csv) · [Manifest](docs/handoff/manifest.json) · [Handoff verifier](scripts/verify_handoff.py)

</details>

## Privacy, limits and credits

Share routes only with people you trust. Missions last one to seven days. Deleting a route on your phone leaves copies already stored by companions on their devices. Carry independent navigation and emergency equipment. LASTPULSE cannot dispatch help or predict when a battery will fail.

**Sahil** built the Android client, offline replication, cryptography, cold-stress scoring and shared contracts. **Yash** built and deployed the AWS backend and integrated production sign-in. The team used Antigravity for coding assistance and the chapter animations, and Nano Banana for the winter illustration. Codex helped write the README and render the original protocol animation locally with Pillow.

Report security issues privately to **CyberCodezilla** using the [security policy](SECURITY.md). See the [privacy notice](PRIVACY.md), [third-party notices](THIRD_PARTY_NOTICES.md), [MIT license](LICENSE) and [full architecture](docs/architecture.md).
