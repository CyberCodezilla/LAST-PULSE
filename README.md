# LASTPULSE

**If one phone dies on the trail, who still has the latest meeting point?**

LASTPULSE lets two nearby Android phones share a winter route offline and confirm which revision reached the other phone.

[Watch](docs/media/north-gate.gif) · [Try](#try-lastpulse) · [Evidence](#evidence)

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

A warm phone inside a jacket and a cold one clipped to a pack can report very different battery conditions. LASTPULSE uses charge, battery temperature and recent changes in temperature and voltage to calculate a **Cold-Stress Index** from 0 to 100. The group can use that score and link quality to choose a coordinator.

In the [synthetic replay](android/app/src/demo/kotlin/com/cybercodezilla/lastpulse/di/FlavorEnvironmentProvider.kt), B holds steady at **48% charge** and **18 °C battery temperature**. Its advisory score is **0 out of 100**. The replay recommends B over a third phone with 82% charge and a cooler battery at 8 °C.

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="docs/media/cold-phones-still.webp">
  <img src="docs/media/cold-phones.gif" width="800" alt="Synthetic replay comparing two battery readings and the advisory coordinator choice.">
</picture>

*Synthetic replay · battery temperature, charge and advisory score* · [Still image](docs/media/cold-phones-still.webp)

<details>
<summary>Inspect the synthetic timing plot</summary>

![Duration of five synthetic trials in milliseconds. The four cold-stress cases took 2, 2, 2 and 1 ms. Role selection took 3 ms.](docs/media/synthetic-replay-plot.svg)

The bars show [synthetic trial durations](docs/evidence/experiments.csv). Phone-to-phone transfer time and battery life in the cold remain unmeasured.

</details>

## Optional recovery

### What leaves the creator’s phone?

Cloud backup is off until the creator signs in, verifies a recovery code and approves uploading eligible route revisions. Only the public route fields in [`CloudRouteV1`](contracts/schemas/cloud-route-v1.schema.json) — alias, meeting point, return time, timezone and checkpoints — leave the phone as client-encrypted ciphertext, while private contacts, notes and manual coordinates stay strictly on the original device.

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="docs/media/backup-scope-still.webp">
  <img src="docs/media/backup-scope.gif" width="800" alt="The creator approves eligible route fields for an encrypted backup. Private notes remain on the creator’s phone.">
</picture>

*Illustrated protocol · cloud backup is optional* · [Still image](docs/media/backup-scope-still.webp)

### What can a clean installation recover?

A replacement phone can sign into the creator account, download eligible unexpired snapshots and unlock them locally with the user-held recovery code. The restored mission opens in a separate read-only store — it cannot edit the route, replicate to peers or impersonate the original device’s signing key.

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="docs/media/read-only-restore-still.webp">
  <img src="docs/media/read-only-restore.gif" width="800" alt="The creator signs in, unlocks a previously uploaded snapshot locally and opens North Gate read-only.">
</picture>

*Illustrated protocol · requires an eligible, unexpired uploaded snapshot* · [Still image](docs/media/read-only-restore-still.webp)

If A shuts down before its first successful upload, **there is no cloud snapshot to restore**. B can still use the revision it saved over Nearby.

```mermaid
flowchart TD
    A["A · Creator"] <-->|Route and receipt| B["B · Companion"]
    A -.->|Optional backup| C["Cognito sign-in"]
    C -->|Authenticated request| G["API Gateway"]
    G --> L["Lambda"] --> D[("DynamoDB")]
```

With internet access, the creator can opt in to encrypted backup. The recovery flow requires an unexpired upload, the creator’s account and the recovery code. It opens a read-only copy on a clean installation. The [backup format](contracts/schemas/cloud-route-v1.schema.json) excludes private contact fields, notes and manual coordinates.

## Try LASTPULSE

Use Java 21, Android SDK Platform 36 and platform-tools. To try Nearby, use two [Android 10 or newer phones](docs/supported-devices.md) with Google Play services, Wi-Fi and Bluetooth. Run this from the repository root in PowerShell.

```powershell
Push-Location android
.\gradlew.bat assembleDemoDebug
Pop-Location
```

Follow the [two-phone guide](docs/testing/PHYSICAL_TWO_PHONE_TEST.md) to install the demo APK on both phones. Disconnect internet access, keep both radios on and compare the pairing codes in person. Change a fictional meeting point on A. Check the revision number on A’s receipt against the copy on B. The demo uses a local cloud simulator.

## Evidence

On 18 December 2026, [mobile and contract checks](https://github.com/CyberCodezilla/LAST-PULSE/actions/runs/50350872128) and [backend CI](https://github.com/CyberCodezilla/LAST-PULSE/actions/runs/50350872057) passed on [merged commit `c61d04c`](https://github.com/CyberCodezilla/LAST-PULSE/commit/c61d04c6a48a089df41d16f8f9e6f091bac8ad9b).

| Check | Recorded outcome |
| --- | --- |
| Synthetic replay | 17 Dec 2026 · [Five cases passed](docs/evidence/experiments.csv). |
| Physical phones | 19 Dec 2026 · Pairing and shutdown [await a two-phone test](docs/evidence/manual-tests.json). |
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

**Sahil** built the Android client, offline replication, cryptography, cold-stress scoring and shared contracts. **Yash** built and deployed the AWS backend and integrated production sign-in. The team used Antigravity for coding assistance and Nano Banana for the winter illustration. Codex helped write the README and render the original protocol animation locally with Pillow.

Report security issues privately to **CyberCodezilla** using the [security policy](SECURITY.md). See the [privacy notice](PRIVACY.md), [third-party notices](THIRD_PARTY_NOTICES.md), [MIT license](LICENSE) and [full architecture](docs/architecture.md).
