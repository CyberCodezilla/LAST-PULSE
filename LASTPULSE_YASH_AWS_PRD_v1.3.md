# LASTPULSE | Yash’s AWS implementation PRD

**Execution edition 1.3 · 18 December 2026 IST · Mobile and API contract 1.2.0 · Protocol 1**

**Owner** Yash — AWS account, backend, production integration, release and cloud evidence. **Partner** Sahil — Android baseline, two-phone verification and review of any compatibility change.

**Decision** Start from the pushed code below. Work on an independent branch. Target ₹0 out of pocket for an invitation-only synthetic demo. Leave cloud deployment pending until account coverage and Yash’s authorization are clear. Offline Android use must survive every cloud failure.

## Start here, Yash

1. Save this file next to your project folder. In Antigravity open your existing LAST-PULSE checkout or an empty parent folder. Attach this file to the agent. No need to copy Sahil’s build directory, debug key or Gradle cache.
2. Paste **Prompt A** below. It lets the agent verify Sahil’s work, build the backend locally and prepare the deployment while you check the AWS account. It gives no permission to spend, deploy, publish or merge.
3. Open Billing privately. Use the account checklist in Y2. Tell the agent only the plan type, whether credits cover the proposed use, the approved region and the name of a configured local profile. Never paste credentials or screenshots of secrets.
4. When the plan is reviewed and you are ready for one development deployment, use **Prompt B** at the end. After any restart use **Prompt C**. Use **Prompt D** for the final review.
5. Sahil can test nearby phones in parallel. If a new baseline appears, use the synchronization rules in Y0. Never silently switch revisions.

### Prompt A — paste into Antigravity first

```text
I am Yash, the AWS owner for LASTPULSE. Read the entire attached LASTPULSE_YASH_AWS_PRD_v1.3.md, including the test matrix and final prompts. Use the terminal and implement the work, not just a plan. Respect repository instructions. Preserve all existing changes and never operate on Sahil’s branch.

Use https://github.com/CyberCodezilla/LAST-PULSE.git and source branch sahil/mobile-v12, pinned H c95ef6424a67ec85c1595de1653c3d38c394a22c. Verify C, H, manifest and contracts with Y0 before modifying project files. Create or safely resume yash/aws-v12 from H. Read the actual Android source, examples and tests. Use the Git blob checksum, never the Windows working-tree hash. Do not trust old hashes in PR #1’s description.

Execute Y0 and Y1, then prepare Y2 locally. Implement the TypeScript backend, local adapters, tests, SAM template, cost estimate, deployment and cleanup instructions. Run all independent checks. Use an authorized named profile for read-only account checks only if I have identified it. If login is unavailable, keep working locally. No cloud mutations, SAM deployment, change-set creation on AWS, paid upgrades, public pushes, messages or destructive operations in this phase. Never request secrets. Keep logs and fixtures synthetic.

Give me a short plain-language update at each gate. At the end report exact worktree and branch, tested SHA or uncommitted diff, commands and outcomes, any contract discrepancies, local API coverage, projected usage and credit risks, mandatory human actions and the next prompt. Maintain the private progress record specified below. Do not mark anything live until verified.
```

## Product and acceptance criteria

On a winter trek, Phone A holds a return route. Phone B receives it nearby while both lack internet. A signed receipt means B stored that exact revision. Cold and battery indicators are advisory. A cloud receipt is a separate fact. When connectivity returns, the creator can explicitly upload eligible encrypted snapshots. If A is lost later, the same account plus a recovery code can read the last verified cloud snapshot on a clean installation. A route that never uploaded cannot be recovered this way.

| Person | Must be able to do | Boundary |
|---|---|---|
| Creator on original phone | Opt in, authenticate, create backup, sync, check status and sign deletion | Signed mutations require the pinned creator key |
| Nearby companion | Retain the shared route offline after A switches off | No automatic cloud rights, account access or upload |
| Creator on new installation | Discover missions without a remembered ID and restore to a separate read-only store | Cannot impersonate A, edit restored content or obtain peer-only history |
| Creator missing original signing key | Request supervised erasure and view its status | Request alone must never erase data |
| Unrelated account | Use its own missions only | No existence disclosure for someone else’s ID |
| Operator | Observe aggregate errors and retry cleanup | No recovery codes, plaintext inspection or automatic approval of cases |

**Ship the smallest real path first.** Login → register → signed upload → list → clean-device recovery → original-device deletion → scheduled cleanup. Keep offline verification in parallel. P1 recovery rotation, four devices, watch, analytics and polished media can wait. Never drop ownership checks, consent, encryption, deletion or truthful evidence to meet the deadline.

## Y0 · Accept the exact handoff

| Item | Frozen value |
|---|---|
| [PR #1](https://github.com/CyberCodezilla/LAST-PULSE/pull/1) | Open when this guide was written. Read current head before work. |
| Tested code C | `9ef8961b2078b45ca452a16c71085b8a62ec0afa` |
| [Handoff H](https://github.com/CyberCodezilla/LAST-PULSE/tree/c95ef6424a67ec85c1595de1653c3d38c394a22c) | `c95ef6424a67ec85c1595de1653c3d38c394a22c` |
| SHA-256 of `docs/handoff/manifest.json` as stored by Git | `eff97a5e368b16e16dffbb825d1a4f99af06d0af2eb45f9981b85ddffdf18346` |
| Baseline CI | [PR run](https://github.com/CyberCodezilla/LAST-PULSE/actions/runs/50152964977) · [push run](https://github.com/CyberCodezilla/LAST-PULSE/actions/runs/50152954543) |
| Evidence at H | 26 demo and 14 production unit test executions with overlaps. Manifest records 27 distinct cases, zero failures. Hardware unverified, live AWS pending, production APK unsigned. |

### Safe checkout and validation

Use PowerShell 7 with Git, Python 3.13 and a clean folder. For an existing checkout first check `git status --short --branch` and `git remote -v` privately. Never discard changes. The block below is for a **fresh checkout only**. Use a sibling worktree when a local copy already exists. Stop on any failed command. Do not rerun branch creation when resuming.

```powershell
$ErrorActionPreference = "Stop"
$PSNativeCommandUseErrorActionPreference = $true
$H = "c95ef6424a67ec85c1595de1653c3d38c394a22c"
$C = "9ef8961b2078b45ca452a16c71085b8a62ec0afa"
git clone --no-single-branch https://github.com/CyberCodezilla/LAST-PULSE.git LAST-PULSE-YASH
Set-Location LAST-PULSE-YASH
git fetch origin --prune
if ((git rev-parse origin/sahil/mobile-v12) -ne $H) { throw "Source moved. Compare before adopting revisions." }
git switch --detach $H
if ((git rev-parse HEAD) -ne $H) { throw "Wrong handoff" }
git merge-base --is-ancestor $C $H
git diff --name-status $C $H
if (git status --porcelain) { throw "Use a clean worktree" }
@'
import hashlib, json, subprocess
raw = subprocess.check_output(["git","show","HEAD:docs/handoff/manifest.json"])
digest = hashlib.sha256(raw).hexdigest()
print("Committed manifest SHA-256",digest)
if digest != "eff97a5e368b16e16dffbb825d1a4f99af06d0af2eb45f9981b85ddffdf18346":
    raise SystemExit("Wrong Git blob")
m = json.loads(raw)
if m["codeSha"] != "9ef8961b2078b45ca452a16c71085b8a62ec0afa" or m["contractVersion"] != "1.2.0":
    raise SystemExit("Wrong baseline")
'@ | python -
python -m venv ../lp-yash-tools
$Py = (Resolve-Path ../lp-yash-tools/Scripts/python.exe).Path
& $Py -m pip install pyyaml jsonschema openapi-spec-validator cryptography
& $Py scripts/verify_handoff.py --ci
git switch -c yash/aws-v12 $H
```

Confirm the C→H diff is handoff documentation only. PowerShell before 7.3 may require explicit `$LASTEXITCODE` checks after native commands. Linux/macOS can use the same Git commands, `python3` and the virtual environment’s `bin/python`. The Windows CRLF digest beginning `ff20ea1a` is unsuitable for comparison. Keep Sahil’s manifest, history and vectors unchanged. If the checkout validator alone fails on Windows, reproduce in a clean LF worktree and diagnose before proceeding.

**If the branch moved or was merged** fetch, inspect the diff and ancestry, and verify any new H independently. Preserve the pinned reference as a baseline. If the source branch was deleted after merge, find the exact commit in fetched history or fetch `refs/pull/1/head`. If unavailable, request the updated handoff. On resume ensure H is an ancestor of Yash’s branch and check for divergent remote work. Never reset, force-push, overwrite a collaborator’s changes or assume a squash merge preserves ancestry. After a squash, integrate only Yash’s commits onto a fresh branch from updated main and compare the effective mobile tree. Keep the original branch intact.

### Read in this order

- `docs/handoff/SAHIL_TO_YASH.md`, `AWS_INPUTS.md`, `manifest.json` and `TRACE.csv` in that same directory. Check `docs/testing/PHYSICAL_TWO_PHONE_TEST.md` and `docs/evidence/manual-tests.json`.
- `contracts/openapi.yaml`, `contracts/schemas/`, `contracts/examples/all-operations.json`, `contracts/examples/chained-backup-and-failures.json`, `contracts/vectors/public_vectors.json` and `shared/limits.json`.
- Under `android/app/src/main/kotlin/com/cybercodezilla/lastpulse/` inspect `cloud/CloudPorts.kt`, `CloudContractModels.kt`, `HttpCloudBackupClient.kt`, `CloudSyncCoordinator.kt` and `CloudSyncWorker.kt` in that cloud directory. Review `EnvelopeCodec`, `CanonicalJson`, the activity callback and the production and demo `di/FlavorEnvironmentProvider.kt` files.
- Read `android/app/build.gradle.kts`, manifests, Gradle catalog, tests and `.github/workflows/mobile-ci.yml`. Use `git ls-files backend` to establish what exists. Implement missing backend files. Never assume an existing deployable SAM template.

The pinned OpenAPI describes wire behavior. Actual Android serialization and public vectors must match it. If they disagree, record a minimal failing example, affected field and proposed compatible correction. Coordinate with Sahil before changing the shared contract. This guide supersedes older operating prompts only. Keep independent work moving while a mismatch is resolved.

### Reproduce the baseline

Use JDK 21, Android SDK platform 36, platform tools, and the repository Gradle wrapper. H uses minSdk 29, targetSdk 35, compileSdk 36. Run the unconfigured tests without live Gradle properties or cloud variables first. Check the workflow for setup. Let Gradle prefetch the Robolectric Android 14 and 15 artifacts on the first connected run.

```powershell
Push-Location android
.\gradlew.bat :app:syncRobolectricOfflineDeps :app:testDemoDebugUnitTest --max-workers=2 --no-daemon
.\gradlew.bat :app:testProductionDebugUnitTest --max-workers=2 --no-daemon
.\gradlew.bat :app:lintDemoDebug :app:assembleDemoDebug :app:assembleProductionRelease --max-workers=2 --no-daemon
Pop-Location
git diff --exit-code -- contracts/vectors/public_vectors.json
```

If the Android toolchain is unavailable, mark local Android reproduction blocked, retain the pinned CI evidence and continue backend-only work. Require configured production verification before release. Run strict verification at H. For subsequent Yash commits use `python scripts/verify_handoff.py --skip-manifest --ci` in the prepared environment and compare all frozen files against H. The workflow intentionally limits strict handoff validation to Sahil’s head. Never regenerate his evidence to make a later branch pass.

## Y1 · Implement and test the backend locally

Use TypeScript, a supported Node.js Lambda runtime (prefer `nodejs24.x` if available in the selected region and installed SAM version), AWS SDK v3 and SAM ZIP builds with esbuild. Pin dependencies with a lockfile. Keep handlers thin and inject the clock, token claims, random source and repository. Use an in-memory transactional fake for normal unit tests. Docker is optional for local emulation. Never expose a fake login or bypass in the deployed package.

```mermaid
flowchart TD
    A[Creator Android] <-->|Nearby encrypted handoff| B[Companion Android]
    A <-->|Browser PKCE| C[Cognito]
    A -->|Opt-in HTTPS| G[HTTP API]
    C -. issuer and scopes .-> G
    G --> L[API Lambda]
    L <-->|Scoped transactions| D[(DynamoDB)]
    E[EventBridge Scheduler] --> P[Cleanup Lambda]
    P --> D
    L --> M[CloudWatch]
    P --> M
```

| Proposed deliverable | Responsibility |
|---|---|
| `backend/template.yaml` | HTTP API, authorizer, Cognito, functions, table and indexes, scheduler, permissions, log groups, alarms and outputs |
| `backend/src/handlers/` | HTTP API payload v2 normalization, error mapping and separate scheduled handler |
| `backend/src/domain/` | Challenge, registration, uploads, status, paging, deletion and erasure state machines |
| `backend/src/crypto/` | Byte canonicalization, public-key and proof verification. No route decryption |
| `backend/src/store/` | Repository interface, DynamoDB implementation, bounded paging, atomic conditions |
| `backend/test/` | Synthetic adapters, Android golden fixtures, negative cases, concurrency tests and opt-in live smoke |
| `backend/scripts/` | Reproducible environment checks, costs, redacted test outputs and cleanup verification |
| `.github/workflows/backend-ci.yml` | Least-privilege local-only builds and tests. No AWS secrets, deploys or untrusted PR execution with privileged tokens |

Define npm commands `typecheck`, `lint`, `test`, `test:contract`, `build` and an explicitly opt-in `test:live`. Generate a lockfile first, then prove a clean `npm ci`. Include runtime dependencies in the Lambda build and test packaged handlers with a representative API Gateway event. Keep tests deterministic. Use disposable synthetic P-256 keys only in memory. A successful local run cannot establish actual IAM, JWT or transaction behavior on AWS.

### Route inventory generated from the pushed OpenAPI

These are all 13 operations at H. Implement 12 for P0. Omit the rotation route from the P0 stack and advertise it as deferred. Paths include `/v1` exactly once. Scope names use the resource server identifier `lp`. HTTP status columns include documented failures. Inspect the referenced schemas for nullability and optional fields.

| Operation | Method and path | Scope | Request | Success body | HTTP |
|---|---|---|---|---|---|
| getHealth | `GET /v1/health` | public | — | HealthResponse | 200 |
| createChallenge | `POST /v1/challenges` | lp/write or lp/admin | CreateChallengeRequest | ChallengeResponse | 201, 400, 401, 403, 422, 429 |
| registerMission | `POST /v1/missions` | lp/admin | RegisterMissionRequest | RegisterMissionResponse | 201, 200, 400, 401, 403, 409, 413, 422, 429 |
| listMissions | `GET /v1/missions` | lp/read | limit, cursor | MissionListResponse | 200, 400, 401, 403, 429 |
| getMissionStatus | `GET /v1/missions/{id}/status` | lp/read | — | MissionStatusResponse | 200, 401, 403, 410, 429 |
| getMissionRecovery | `GET /v1/missions/{id}/recovery` | lp/read | — | RecoveryBlobResponse | 200, 401, 403, 410, 429 |
| rotateMissionRecovery (P1) | `PUT /v1/missions/{id}/recovery` | lp/admin | RotateRecoveryRequest | RotateRecoveryResponse | 200, 400, 401, 403, 409, 410, 413, 422 |
| uploadEventsBatch | `POST /v1/missions/{id}/events:batch` | lp/write | UploadEventsBatchRequest | UploadEventsBatchResponse | 200, 400, 401, 403, 409, 410, 413, 422, 429 |
| listMissionEvents | `GET /v1/missions/{id}/events` | lp/read | limit, cursor | MissionEventsPageResponse | 200, 400, 401, 403, 410, 429 |
| deleteMission | `DELETE /v1/missions/{id}` | lp/admin | DeleteMissionRequest | DeleteMissionResponse | 202, 400, 401, 403, 409, 410, 422 |
| getDeletionStatus | `GET /v1/missions/{id}/deletion` | lp/read | — | DeletionStatusResponse | 200, 401, 403 |
| createErasureRequest | `POST /v1/missions/{id}/erasure-requests` | lp/admin | CreateErasureRequest | ErasureRequestResponse | 202, 400, 401, 403, 422 |
| getErasureRequest | `GET /v1/erasure-requests/{caseId}` | lp/read | — | ErasureRequestResponse | 200, 401, 403 |

### Wire and authorization rules

1. Accept UTF-8 JSON and the actual HTTP method, including a JSON body on DELETE. Test through the deployed gateway. Normalize payload v2 and base64 bodies once, reject invalid encodings, duplicate JSON keys, non-integer signed numeric values, extra properties forbidden by the schema and oversized bodies. Resolve references in OpenAPI 3.0.3 with compatible tooling. Do not blindly treat nullable OpenAPI types as JSON Schema. Enforce canonical lowercase UUIDv4 IDs and Unix seconds where specified.
2. Only health is public. Gateway checks issuer, app client audience or client_id, expiry and required route scope. Lambda reads trusted authorizer claims, requires access token type, valid subject and the intended client. Enforce owner from stored META against sub. Never use a client-supplied owner. An admin scope is still owner-scoped. Treat foreign and unknown IDs consistently. Registration establishes owner only on conditional first creation.
3. HTTP API accepts any one configured route scope. For challenges check the requested action again in Lambda. `REGISTER` and `DELETE` need `lp/admin`. `UPLOAD_BATCH` needs `lp/write`. Reject deferred `ROTATE_RECOVERY`. Never issue a mutation challenge authorizing arbitrary actions. Reject reads from expired or deleting missions after checking ownership. Allow owner-only deletion progress independently.
4. Use RFC 8785 canonical JSON and unpadded base64url. Verify P-256 DER SPKI public keys, lowercase SHA-256 hex fingerprint and DER ECDSA signatures over canonical bytes with SHA-256 exactly once. Compare Android fixtures by verification, not randomized signature equality. Reproduce vectors in Node before AWS. Never print fixture private keys or live request data.
5. Generate an unpredictable one-use challenge with expiry no later than 300 seconds. Bind `challengeId, nonce, sub, missionId, action, deviceKeyId, bodyHash, expiresAt` from authoritative state. Hash the canonical request with proof omitted. Reproduce the exact Kotlin unsigned registration, events wrapper and `{"confirm":true}` deletion body. Verify with submitted creator key at registration and pinned key afterwards. Consume conditionally in the mutation transaction. For a batch, claim the nonce and request digest once before per-item commits. After interruption require fresh proof over identical event bytes. A replay never commits twice.
6. Sign and hash the canonical unsigned object `{header,ciphertext}`. Verify signature, mission, creator fingerprint, domain `route-v1`, protocol 1, allowed flag true, expiry, sequence and previous digest. The server cannot inspect encrypted ancestry or plaintext. Phone enforces public-route fields, private ancestry and meaningful consent. Never upload contact fields, notes, raw coordinates, telemetry, signing keys, peer keys or recovery codes. Even allowed text may contain private details. Show the user the approved fields and keep demos synthetic.
7. Return the contract error shape `{"requestId":"opaque-id","error":{"code":"BAD_REQUEST","retryable":false}}` for application errors. Check exact allowed enums in OpenAPI. Test gateway-generated 401, 403, 413, 429 and non-JSON errors against Android fallback. Document any difference. Never loosen the authorizer to customize an error.

### Storage design and transaction invariants

Suggested single Standard table. Use opaque keys and minimize identifying metadata. Review actual projected item sizes and access paths before committing this design.

| Key family | Contents and access |
|---|---|
| Mission partition, META | Owner sub, creator SPKI, state, generation, head, count, byte sum, expiry, recovery version. Strongly consistent keyed reads |
| Mission partition, RECOVERY | Encrypted wrapped backup blob. Protect with the same state and ownership check |
| Mission partition, EVENT#padded-seq and ID#uuid | Query in order. Save immutable envelope, server timestamp and digest. Unique ID lookup supports deduplication |
| Owner partition, MISSION#date#id | Minimal listing reference created transactionally. Recheck authoritative metadata before returning each page |
| Challenge partition | Bound fields, expiry, consumed state and TTL. Logical expiry checked at use time |
| Due-time partitions | Sparse indexed cleanup jobs by time bucket or bounded due-key queries. Include overdue buckets, leases, cursor and retry time. No full-table polling |
| Case and tombstone records | Owner-restricted review progress, minimal deletion proof, separate retention from content |

**Register.** Initialize count and bytes at zero, null head and generation per the examples. Write metadata, owner reference, recovery, expiry job and proof consumption atomically. An exact replay with fresh proof may return 200. Changed key or metadata cannot replace a mission. Do not silently reuse an expired ID.

**Upload.** Hard limits at H are 8,192 plaintext bytes on the client, 16,384 envelope bytes, 196,608 batch bytes, 10 events per batch, 2,048 encoded recovery blob bytes, 25 results per page, 500 events and 4,194,304 cloud bytes per mission. Retention is 1–7 days, default 1. Load the shared values and assert them in CI. Measure bytes, not string length.

- For each event compute the canonical envelope size n. Derive maxExisting = 4,194,304 − n outside DynamoDB. In one transaction conditionally insert the event and ID and update META **once**. Put owner, state ACTIVE, matching generation, unexpired timestamp, expected head, previous count, count below cap and bytes ≤ maxExisting into that update’s condition. Initialize and compare the root’s null head explicitly. Increment counters and advance head together. Never condition-check and update the same item twice in one transaction.
- Reauthorize after transaction conflicts. Exact ID plus digest returns DUPLICATE even at the cap. Different bytes for that ID yield conflict. Handle races through strong reads. Preserve ordered per-item results and halt dependent commits after a gap. Return DEFERRED for successors according to examples. Never imply batch-wide atomicity. Android must reconcile by ID and digest after timeout, never by array position alone.
- On read, scope opaque cursors to owner, mission, ordering, generation and snapshot. Use validated server-side random handles with expiry or an equivalent protected cursor. Reject cross-owner reuse. Recheck head, generation and state before returning sensitive content. Test a head change during paging. Restart or fail closed on mismatch. Never display an incomplete chain as current.

**Delete and expire.** Signed delete atomically consumes proof, blocks content, increments generation and persists a cleanup job. Return 202 before physical deletion. Expiry blocks access immediately even if the scheduler is late. Preserve minimal authorized status. Query due work every 15 minutes initially. Use bounded leases, recheck generation, remove records in chunks of ≤25, retry unprocessed items with jitter and save progress. Verify no events, mappings, owner references or recovery content remain before COMPLETED. Keep a minimal opaque tombstone for 30 days. Do not let TTL erase job state before cleanup. Alarm on overdue jobs and repeated failures.

**Lost signing device.** Require confirmed owner request and deduplicate clientRequestId. Return PENDING_REVIEW. Provide a documented restricted operator process with identity review, an audit record, denial and approved cleanup. Do not expose a public approval shortcut. Mark APPROVED_COMPLETED only after verified removal. If no reviewer is available, report that limitation and keep the case pending.

### Local gate

```powershell
Set-Location backend
npm ci
npm run typecheck
npm run lint
npm test
npm run test:contract
npm run build
sam validate --lint --template-file template.yaml
sam build --template-file template.yaml
Set-Location ..
```

Use local validation without cloud credentials where possible. If SAM needs account access, record that check separately. Prove every P0 route has positive and negative tests. Validate all response bodies and challenge bytes against fixtures. Add tests for duplicate keys, nulls, Unicode, duplicate IDs, wrong action, nonce expiry, concurrent upload and delete, exact caps, interrupted purge and paginated recovery. Fail builds on drift or test-vector changes.

## Y2 · AWS readiness and controlled deployment

**First decision for Yash.** Open [Billing](https://console.aws.amazon.com/billing/home) privately and check the account plan, remaining credits, eligible services, expiry date, current gross charges, active resources and other projects using the allowances. AWS Builder student verification alone does not establish cloud access. For an Academy lab check permitted use, session lifetime, available roles, region and resource persistence through judging. Never bypass restrictions. If the account only offers guided labs, keep the real AWS gate blocked until an authorized environment is available.

### Minimum local setup

Check `git --version`, `python --version`, `java -version`, `node --version`, `npm --version`, `aws --version`, `sam --version`, `adb version` and `gitleaks version`. Install missing tools through official packages with Yash’s permission. GitHub CLI is optional. If needed, Yash authenticates privately through the browser. Use an existing short-lived AWS profile. For SSO only, use `aws sso login --profile NAME` and complete the browser interaction personally. Avoid long-lived access keys.

```powershell
$env:AWS_PROFILE = Read-Host "Authorized AWS profile name"
$env:AWS_REGION = "ap-south-1"
$env:AWS_DEFAULT_REGION = $env:AWS_REGION
aws sts get-caller-identity --query Arn --output text
if ($LASTEXITCODE -ne 0) { throw "No authorized session" }
```

Run identity verification in a private terminal. Confirm intended account, role and region without including identifiers in evidence. Never dump environment variables or credential files. If region or role is restricted, stop provisioning and report which permission is missing. Successful list operations do not prove create permissions. Check CloudFormation deployment permissions, scoped IAM role creation or approved existing roles, PassRole, scheduler trust, artifact access, Cognito domain support and account quotas. Recheck before executing a change set.

### ₹0 plan and cost ledger

Eligible new AWS Free Plan users can receive $100 initially and earn up to another $100. The plan ends when credits run out or after six months, whichever comes first. Confirm actual account terms. On a Paid Plan uncovered usage can incur a charge. Do not activate a paid plan, buy add-ons or assume prize credits. The following figures are published general allowances and illustrative estimates. Verify regional prices, plan eligibility and shared consumption before deployment.

| Component | Demo design | Coverage and what to count |
|---|---|---|
| [Cognito](https://aws.amazon.com/cognito/pricing/) | Essentials, direct email login, two synthetic test accounts, no SMS or M2M | 10,000 eligible direct/social MAUs monthly. Check email quotas and delivery |
| [API Gateway](https://aws.amazon.com/api-gateway/pricing/) | HTTP API, default HTTPS hostname, no custom domain | Confirm qualifying 1M monthly HTTP calls offer for up to 12 months or model calls and data transfer against credits |
| [Lambda](https://aws.amazon.com/lambda/pricing/) | Start at 256 MB on demand, measure actual duration. No provisioned concurrency | General monthly 1M requests and 400,000 GB-s. Count cleanup, retries and failures |
| [DynamoDB](https://aws.amazon.com/dynamodb/pricing/) | One Standard table in one region, small projected indexes | 25 GB and 25 provisioned read / 25 write capacity units under the applicable offer. On-demand requests are priced separately |
| [EventBridge](https://aws.amazon.com/eventbridge/pricing/) | One Scheduler invocation every 15 minutes with bounded retries | 2,880 runs in 30 days versus 14M eligible monthly invocations. Include Lambda costs |
| [CloudWatch](https://aws.amazon.com/cloudwatch/pricing/) | Seven-day redacted logs, four to six standard alarm metrics, at most one dashboard | Check 5 GB eligible logs, 10 custom or detailed metrics, 10 eligible alarm metrics, three dashboards. Some queries and API calls cost extra |
| IAM, STS, SAM and [CloudFormation](https://aws.amazon.com/cloudformation/pricing/) | Separate least-privilege roles. AWS resource types only | Standard orchestration and identity operations have no separate baseline fee. Underlying resources may cost money |
| [S3](https://aws.amazon.com/s3/pricing/) | Private deployment ZIPs and templates only, block public access | Budget requests, storage and transfer. Retain rollback packages until reviewed |
| [Budgets](https://aws.amazon.com/aws-cost-management/aws-budgets/pricing/) | Email monitoring, no automated paid actions | Basic notifications are free. Monitor gross usage and credits separately |

**Worked sizing example.** At 100 missions × 100 eligible events × 4 KiB, 39.06 MiB of raw ciphertext is generated. Three reads per event mean up to 30,000 logical deliveries. These are not billable unit counts. Estimate metadata, larger encoded items, index writes, failed requests, storage duration and transfers. With 10,000 API executions plus 2,880 cleanup runs at 256 MB and 0.3 s each, compute would be 966 GB-s. Replace assumptions with measured calls and durations. Keep the [pricing calculator](https://calculator.aws/) estimate and actual usage as separate columns.

**DynamoDB decision.** Calculate transactional cost from the stored item size rounded up to KiB, including attribute names. An exactly 16 KiB transactional event item consumes 32 write units before metadata, indexes and ID writes. A 25 WCU configuration cannot sustain even one such write per second. Test short bursts, throttling and queue recovery. Prefer provisioned only if measured peak handling is adequate and capacity including indexes stays covered. Otherwise show the regional on-demand estimate with credit coverage and obtain Yash’s approval before switching. Preserve atomic writes and accepted payload sizes. See [AWS capacity rules](https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/read-write-operations.html).

**Controls.** Start with a $0.01 gross usage alert where supported, then $1 review, $3 investigate, $5 pause unnecessary traffic and $15 reassess. These are alert suggestions, never a spending authorization. Monitor billing daily and during traffic spikes. Use invitation-only users, deny public sign-up for the demo, cap request rates, bound batch and page sizes, avoid polling, limit retries and monitor cleanup separately. No NAT Gateway, EC2, RDS, custom domains, paid ML, SMS, VPC infrastructure or paid key options unless separately justified and approved. On a cost incident pause uploads, preserve offline operation and maintain deletion obligations. Alerts and throttles cannot guarantee a hard bill cap.

### SAM resources and deployment order

1. Use one stack `lastpulse-dev` in Mumbai if permitted. Tag resources with project, environment, owner and review date. Use [supported runtimes](https://docs.aws.amazon.com/lambda/latest/dg/lambda-runtimes.html). Separate deployment permissions from API execution, scheduler invocation and cleanup. Limit access to exact table, indexes, functions and log groups. No general administrator policy for application roles.
2. Create Cognito User Pool with email recovery and two owner-approved test users. Resource server identifier `lp`, scopes `read`, `write`, `admin`. Public native app client with no secret. Enable authorization code grant, `openid lp/read lp/write lp/admin`, exact callback `lastpulse://auth/callback` and only implemented logout URLs. Configure managed login branding and domain. Ensure test users can complete first sign-in privately. Validate [S256 PKCE](https://docs.aws.amazon.com/cognito/latest/developerguide/authorization-endpoint.html).
3. Create a regional HTTP API with default stage and an explicit list of P0 methods. Set the [JWT authorizer](https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-jwt-authorizer.html) issuer to the actual user pool issuer and audience to the public client ID. The login domain is not the issuer. Apply operation scopes. Exempt only GET health. Compare deployed route keys with the contract, especially the literal `events:batch` path. Use no wildcard anonymous proxy. Initial upload throttle 5/s burst 10, others 2/s burst 5, plus owner quotas and measured database limits.
4. Add the table, IAM roles, two handlers, due jobs and Scheduler with a distinct invoke-only role. Limit function timeouts and processor work. CloudWatch metrics should cover API 5xx, Lambda errors, throttling, stale deletion and cleanup failure. Configure an alarm delivery path that Yash verifies. Avoid request or response logging, URL identifiers, tokens and high-cardinality dimensions.
5. Output `HttpApiBaseUrl`, `CognitoUserPoolDomain`, `CognitoPublicClientId`, `DynamoTableName`, `CleanupScheduleArn` and `CloudWatchLogGroup` as specified at H. Also record region and issuer privately. Never output access tokens, codes, private keys, raw records or email addresses.
6. Write `docs/AWS_FEASIBILITY.md`, `docs/AWS_COST_ESTIMATE.md`, `docs/AWS_FREE_TIER_LIMITS.md` and a resource summary. Show Yash the chosen billing mode, forecast, permissions, endpoint exposure, retained data and rollback. **Stop before the first cloud mutation** until Yash approves that plan. Even packaging or creating a change set can upload files or provision supporting resources.

After approval, from `backend/` use the installed SAM version’s supported options. Keep credentials out of shell history and local config out of Git. Prefer a reviewed private artifact bucket if one is available.

```powershell
sam build --template-file template.yaml
sam deploy --guided --stack-name lastpulse-dev --region $env:AWS_REGION --confirm-changeset
aws cloudformation describe-stacks --stack-name lastpulse-dev --region $env:AWS_REGION --query "Stacks[0].StackStatus" --output text
```

Review change set before execution. If it contains unexpected replacement, deletion, excessive permissions or extra cost, decline and correct the template. A named IAM capability does not grant permissions. Never disable rollback to conceal failure. Keep Yash’s account identifiers private. If deployment fails inspect redacted CloudFormation events and fix the first failed resource. Test health, anonymous denial and real sign-in before adding cloud success badges.

## Y3 · Connect the existing Android client

At H the production provider already constructs `CognitoPkceAuthProvider` and `HttpCloudBackupClient`. Finish and verify these. Keep demo mock and production separated. The production application ID is `com.cybercodezilla.lastpulse`. Demo adds `.demo`. Default production cloud configuration is disabled.

| Stack output or constant | Gradle property or environment variable | Format |
|---|---|---|
| HttpApiBaseUrl | `LASTPULSE_CLOUD_BASE_URL` | HTTPS base with no trailing /v1 |
| CognitoUserPoolDomain | `LASTPULSE_COGNITO_DOMAIN` | Actual hosted domain hostname only |
| CognitoPublicClientId | `LASTPULSE_COGNITO_CLIENT_ID` | Public app client ID |
| Registered callback | `LASTPULSE_COGNITO_REDIRECT_URI` | `lastpulse://auth/callback` |

Gradle properties override environment variables at H. Remove stale local overrides from the test context only with permission. Run the following in a fresh private PowerShell session from the repository root after a successful deployment. Use only the three public outputs. Do not print the full stack.

```powershell
$raw = aws cloudformation describe-stacks --stack-name lastpulse-dev --region $env:AWS_REGION --query "Stacks[0].Outputs" --output json
if ($LASTEXITCODE -ne 0) { throw "Read stack outputs failed" }
$out = @{}
($raw | ConvertFrom-Json) | ForEach-Object { $out[$_.OutputKey] = $_.OutputValue }
foreach ($key in "HttpApiBaseUrl","CognitoUserPoolDomain","CognitoPublicClientId") {
  if ([string]::IsNullOrWhiteSpace($out[$key])) { throw "Missing $key" }
}
$env:LASTPULSE_CLOUD_BASE_URL = $out.HttpApiBaseUrl.TrimEnd('/')
$env:LASTPULSE_COGNITO_DOMAIN = $out.CognitoUserPoolDomain
$env:LASTPULSE_COGNITO_CLIENT_ID = $out.CognitoPublicClientId
$env:LASTPULSE_COGNITO_REDIRECT_URI = "lastpulse://auth/callback"
if ($env:LASTPULSE_CLOUD_BASE_URL -notmatch '^https://[^/]+$') { throw "Review API hostname and stage" }
if ($env:LASTPULSE_COGNITO_DOMAIN -match '[:/]') { throw "Use the login hostname only" }
Invoke-RestMethod "$env:LASTPULSE_CLOUD_BASE_URL/v1/health"
Push-Location android
.\gradlew.bat :app:assembleProductionDebug :app:assembleProductionRelease --max-workers=2 --no-daemon
Pop-Location
```

### Integration risks to resolve before live acceptance

- At H, `CloudPorts.kt` uses an in-memory session and pending verifier/state. Inspect the activity and provider together. Enforce exact callback scheme, host and path, single-use state, one code, rejection of ambiguous inputs and fail-closed handling of cancellation, replay or process death. Test cold-start and warm callbacks. Check for competing demo and production intent filters.
- Replace the observed `unknown-sub` fallback with an explicit authentication failure. Never authorize using a locally decoded token. Ensure refresh cannot install a different subject or revive a signed-out session. Refresh once on 401, then require sign-in. Handle token rotation or short-session reauthentication explicitly. If persistence is added, use protected local storage with backup exclusions. Logout cancels work and clears sensitive session state.
- Match the shared retry policy, base 2 seconds, cap 60 seconds, at most five attempts per cycle with jitter. Retry transient errors only. Do not loop on 403, invalid proof, policy refusal or expiry. Never turn a timeout into a confirmed receipt without reconciliation. Stop transfer after pause, consent withdrawal or account change.
- Test `ProductionFlavorSafetyTest` in its unconfigured context. Add configured-production coverage separately. No demo flags, mock tokens, replay harness, cleartext transport or fake endpoints in a distributable APK. Check release shrinker and manifest behavior on device.
- Use production debug first for integration. For the release, Yash owns an external keystore and password entry. Inspect whether signing is configured. If unsigned, use a reviewed Gradle signing configuration or Android build-tools zipalign followed by apksigner, then verify the signature and SHA-256 of the signed file. Never share a keystore. Debug and release with the same package but different signers cannot update each other. Use separate test profiles and preserve the creator installation until deletion has been demonstrated. No automatic uninstall or data wipe.

## Y4 · Prove the entire service

Use synthetic route names, no personal contact data and two separate test identities. Keep A intact until cleanup is proven. Use two Android 10+ phones with Google Play services. For a fresh recovery target use a separate clean installation or approved profile without disturbing B’s offline copy. Record exact build and redacted outcomes. Never record a QR invitation, recovery code, real location, token, notification or console identity.

| Step | Action | Required observable result |
|---|---|---|
| 1 | Run the repository two-phone guide with internet disconnected and Bluetooth and Wi-Fi enabled | B durably stores the exact route before ACK. Switch off A after ACK and reopen B. Verify revision after restart. Use a normal shutdown, no deliberate battery draining or chilling |
| 2 | Bring A back online, opt in and sign in through browser | Callback returns to correct app. No cloud traffic before opt-in. Health succeeds and unauthenticated mission listing fails |
| 3 | Confirm code locally and upload five eligible revisions | One owner registration, five unique ordered events, exact head and receipt hashes. Only ciphertext and approved metadata reach AWS |
| 4 | Interrupt after commit, retry and submit same ID with changed bytes | No counter inflation. Valid duplicate recognized, altered data rejected. Lost response reconciled |
| 5 | Sign in as unrelated account, reuse cursor, then try owner token without creator signer | No foreign discovery or content. Owner read access alone grants no signed mutation |
| 6 | Clean target signs into owner account with no known mission ID | Listing discovers backup. Typo fails locally. Well-formed wrong code fails safely. Correct code restores the verified chain read-only and survives reopening |
| 7 | Interrupt paging, alter test generation or a synthetic ciphertext in an isolated fixture | No false current status, partial overwrite or unsafe fallback. Never corrupt a live user record |
| 8 | Request supervised erasure on a separate disposable mission | Report case status, reject foreign access and prove no automatic deletion. Exercise operator path if available |
| 9 | Sign deletion on A while another upload is pending | Owner content reads return 410 and stale writes fail. Authorized deletion status remains readable. Simulated partial cleanup retries without app traffic |
| 10 | Inspect table through a private diagnostic with aggregate counts only | No ciphertext, wrapped blob or orphan mappings after completion. Expiry also denies data before cleanup. Keep only authorized minimal retention records |
| 11 | Disable network or sign out and restart | Core local use survives. UI distinguishes local, peer verified, cloud pending, cloud verified, expired and removed states |

Use `adb devices -l` privately. Target a single authorized device using `adb -s SERIAL`. Install only the intended signed APK on a consenting test profile. Run `.\gradlew.bat :app:connectedDemoDebugAndroidTest --max-workers=2 --no-daemon` from android for device instrumentation. That command does not prove real peer transfer or production AWS integration. Repeat the key paths with the signed production build. Retain only sanitized evidence.

### If something fails

| Symptom | First checks |
|---|---|
| No authorized AWS session | Confirm profile and SSO expiry privately. Do not ask for keys |
| AccessDenied or unsupported region | Identify failed action and resource. Request minimum authorized role or lab alternative. Continue local tests |
| Redirect mismatch or browser loop | Check domain versus issuer, exact redirect, app client, scopes, intent filter and one-use state |
| 401 or 403 | Check access token type, issuer, client, expiry, scope, owner and action. Do not log JWTs |
| 404 or unexpected 405 | Compare stage, /v1 prefix, colon in events:batch, verb and deployed routes |
| Proof fails | Compare public fixture bytes, null handling, JCS, unsigned body, DER, SPKI, challenge expiry and sub |
| 429 or transaction canceled | Inspect redacted capacity metrics, hot partitions and conditional conflicts. Reauthorize and reconcile before retry |
| Restore appears empty | Check account, last committed head, wrapped blob, page order and read-only store. Preserve original phone |
| Cleanup stuck | Check scheduler target role, invocation metric, time bucket, lease, retries and unprocessed items. Keep PENDING |
| Unexpected cost | Stop optional ingress, investigate billing and credits, keep deletion obligations. No automatic account upgrade |

## Y5 · Release, synchronization and evidence

- Keep changes on `yash/aws-v12`. Make small local commits by concern when authorized. Before publication compare `git diff --stat $H...HEAD`, `git diff --check` and `git diff $H -- contracts shared docs/handoff`. Recheck frozen vector immutability and scan tracked files, staged changes, history, reports, screenshots and APK for secrets. Use redaction. Resolve unexplained drift before promotion.
- Maintain `docs/AWS_DEPLOYMENT.md`, `docs/AWS_SECURITY.md`, `docs/AWS_MONITORING.md`, `docs/AWS_TEARDOWN.md` and an evidence matrix specific to Yash. Record environment, exact SHA, test ID, expected and observed outcome, reviewer, UTC time, redacted artifact and blocker. Use PASS, FAIL, MOCK, BLOCKED, NOT RUN or DEFERRED. Do not overwrite Sahil’s baseline evidence.
- Store a private `LASTPULSE_YASH_PROGRESS.md` outside the repository with current gate, branch, H, latest tested SHA, dirty files, paths, decisions, commands, sanitized results, account plan category, authorization scope, remaining credits category, blockers, next action and rollback plan. Record no account identifiers, tokens, contact details or credentials. Update after every gate and before pausing.
- Only if publication is authorized, push Yash’s branch. While PR #1 is open, a stacked PR against `sahil/mobile-v12` isolates Yash’s diff. The current mobile workflow triggers PR checks against main only, so check push CI and explicitly run backend tests. After Sahil lands, reconcile main, review the effective diff and retarget or open the integration PR. Never merge automatically. If GitHub permissions are missing, keep commits locally and prepare the exact PR text.
- Roll back to the last compatible version using reviewed deployment artifacts. Preserve owner data, privacy restrictions and cleanup jobs. For a disposable demo only, inventory resources, verify deletion status and secure owner approval before teardown. Inspect residual tables, log groups, retained buckets, SAM support resources, alarms, scheduled jobs and billing. Do not delete shared resources. A lasting service needs an owner, privacy and support contacts, incident response and confirmed ongoing funding.

## Y6 · Demo and final delivery

[Winter Hacks](https://www.wemakedevs.org/aws/winter) lists December 20 at midnight IST as the closing time. Target completion by 20 December 2026 at 21:00 IST for buffer. Confirm the live form, eligibility and submission rules. Plan for Dec 18 baseline, local contracts and cost review, Dec 19 AWS integration and recovery, Dec 20 verification, evidence and submission. If late, drop optional scope first.

| Video time | Show with genuine evidence |
|---|---|
| 0:00–0:20 | Winter route, cold battery risk, no connectivity and the last verified revision |
| 0:20–0:58 | Two nearby phones, consent, exact receipt, A shuts down and B reopens route |
| 0:58–1:35 | A returns online, opt-in and cloud receipt. Show redacted AWS function activity and encrypted record counts |
| 1:35–2:15 | Clean-install discovery and read-only restore. Keep code entry off camera |
| 2:15–2:45 | Signed deletion, blocked reads, time-labeled later cleanup result, limits and team |

Update README with a real demonstration GIF, architecture, AWS service and cost table, quick start, privacy boundaries, limitations, reproducible tests and signed APK checksum. Generate a latency chart only from real measurements with sample count, phone context and units. Label mocks and time cuts. If the service is unverified label it a limited demo. Prepare short writeup, AI tool and dependency disclosures, public repository and signed-out accessible video under three minutes. Check links in a private browser. Publishing, sending and submission require explicit authorization.

## Appendix · Original v1.2 acceptance matrix

These are requirements, not proof of execution. Yash owns the live cloud cases, T41–42 and final signed-build regression. Sahil supplies offline evidence. Repeat T15–21, T23–24, T28, T31–39, T43–45 and T48–52 where applicable. T08 and T33 stay deferred in P0. T29 applies because H includes a Room migration. For T34 never present a chain with a gap as successfully restored. For T41 do not create a second stack on the one-stack authorization. Record partial reproducibility until separately authorized. Use the frozen schema where older test wording is abbreviated.

| Test ID | Procedure | Pass condition | Maps to |
|---|---|---|---|
| T01 | Disable internet; create route on A, pair B, verify exact hash | B can read without AWS; receipt after commit | FR01–04 |
| T02 | Power off A after ACK; open B route | Exact revision survives; no rescue/safety claim | FR09, E01–03 |
| T03 | Interrupt transfer before B commit | A does not show verified receipt; B retains prior card | FR04, E02 |
| T04 | Force B process kill immediately after durable ACK; restart B | Exact revision still present | FR04, E12 |
| T05 | Send identical event 100 times and altered same-ID event | One logical event; altered bytes rejected | FR05, E33–34 |
| T06 | Replay old receipt for new route revision | Latest revision remains unconfirmed | E83 |
| T07 | Reorder/drop messages and reconnect | Valid event set converges; unresolved parent warning clears when fetched | FR06, E35 |
| T08 | Split three-phone network into two subgroups; reconnect | Local roles only; no destructive transfer; converge event set | E09, E28 |
| T09 | Feed labelled synthetic cold trace with high-charge cold A and warmer B | Explained state and eligible B recommended | FR07–08 |
| T10 | Feed missing/invalid/stale readings and battery health warning | Unknown or known warning, never false normal | E18–26 |
| T11 | Alternate scores near threshold for 10min trace | Hysteresis prevents excessive switching | E27 |
| T12 | Candidate lacks latest revision or declines | No automatic ready claim; alternate/manual path | E29–31 |
| T13 | Pair unapproved device or mismatch code | No inventory/key/content disclosed | FR02–03, E40–42 |
| T14 | Tamper header, cipher, signature, nonce; send oversized JSON | Reject before commit; bounded resource use | FR17, E43/E60 |
| T15 | Wrong subject and wrong signer | Wrong account denied. Owner may fetch ciphertext only. Wrong signing key cannot mutate. | FR11 |
| T16 | Upload cloud event with author cloudAllowed=false | Backend rejects; local data unchanged | FR13 |
| T17 | Register and upload valid synthetic chain. Creator retrieves on new device. | Every eligible revision verified after code entry | FR12 |
| T18 | Simulate AWS outage/timeout after commit; resend | Local works; cloud duplicate idempotent | E06, E54–55 |
| T19 | Race deletion with upload; retry stale event | Server blocks content access/writes; cleanup reaches verified deleted | FR14, E52/E77 |
| T20 | Expired item physically remains in DynamoDB | API refuses read/write before physical purge | FR15, E53 |
| T21 | Inspect DB, backup rules, CloudWatch, logcat, APK/repo | No prohibited plaintext/keys/tokens | FR16, E73 |
| T22 | Deny permissions; no GMS; force-stop; reboot | Local route works where installed; no unsupported background claim | FR18 |
| T23 | Clock rollback, expired mission, old protocol | No new unauthorized transfer; clear error/expiry | E58–59/E76 |
| T24 | Local leave/delete then reconnect | No future sends; local purge verified; old peer copies disclosed | FR14, E47/E62 |
| T25 | Test storage cap, write failure and queue exhaustion | No ACK on failed commit; old valid route retained | E37/E75 |
| T26 | New users follow setup without developer coaching | Core journey completed; comprehension questions correct | FR19 |
| T27 | Run release build, attempt synthetic replay entry point | Simulation unavailable; separate demo artifact visibly marked | FR20 |
| T28 | Cold-risk event while cloud token expired | Peer replication and route access continue | E49 |
| T29 | App update from previous schema version | No loss of existing valid event; compatibility tested | E71 |
| T30 | All peers and internet unavailable | UI says no reachable copy; no invented recovery or dispatch | E04/E69 |
| T31 | Restore five eligible revisions on a clean second installation, retaining original for deletion | Verify entire chain and no write privileges | FR12 |
| T32 | Typo in the code, then a well-formed wrong code, ≥ 6 times | Typo rejected locally with no network call; wrong code rejected; cooldown applies | E108, E109 |
| T33 | P1 wrapper change | Old code fails against new wrapper. Retained old wrappers remain a risk. | E111 |
| T34 | Restore offline; interrupt paging; flip one byte of a stored ciphertext; delete the blob | Clear errors; resume works; tampered event skipped and counted; no blob → honest message | E113–E115, E110 |
| T35 | Other user's JWT; stolen token without the device key; expired token mid-restore; second device with another creator key | 403 identical to "missing"; reads return only ciphertext; no upload/delete/rotate; refresh then resume; `KEY_MISMATCH` | FR-11, E117–E120, E127 |
| T36 | Upload up to the cap, then one more; retry duplicates; same ID with different hash | `CAP_REACHED`; `DUPLICATE` without count change; `409 CONFLICT` | E121, E122 |
| T37 | 500 events, forced interruption, racing upload | Access denied, scheduled cleanup completes, verify empty content | FR14 |
| T38 | Inject throttling/5xx; send oversized and malformed bodies | Backoff, outbox persists, local app works; 413/400, no partial write | E123, E124 |
| T39 | Restored identity tries writes. Private ancestor present. | No writes, no upload, new mission offered. | E129 |
| T40 | Ranking vectors (the §10.3 table); property tests: `U` non-decreasing in charge and in temperature (no system warning); `chargeHeadroom` = 0 at 35 %, 1 at 100 %; `thermalHeadroom` = 0 at 10 °C, 1 at ≥ 25 °C; release build has no replay entry | All pass | FR-08, E130–E135, FR-20 |
| T41 | Yash runs the README alone from a fresh clone in a second approved dev stack. Independent reviewer checks reproducibility when available. | Record observed outcome and any reviewer limitation | FR22 |
| T42 | Submission dry run: repo/video/README links signed out; video < 3:00; commit dates 17–20 Dec; `gitleaks` clean; form fields complete; AI tools listed | All green | FR-22, E93–E98, E100 |
| T43 | Fresh sign-in with no stored ID. Query as creator and unrelated account. Replay cursor across subjects. | Only owned metadata appears. | E140/E149 |
| T44 | Lost device erasure request, forged case ID, then operator-approved test case | No automatic destructive action. Verified path reaches complete purge. | E141 |
| T45 | Retain an old synthetic wrapper, simulate compromise and new mission | Old key cannot open new mission. Document old data exposure. | E142 |
| T46 | Return A with outdated card after B posts a check-in, then stale telemetry | Reconcile authorized data before advisory eligibility. No automatic reclaim. | E143 |
| T47 | Poll cached values for 180s, then independent equal-value broadcasts | Polling alone never refreshes sensor evidence. | E132 |
| T48 | Race concurrent 4 MiB boundary writes and duplicate at cap | No overcount, no invalid condition syntax, duplicates idempotent. | E121 |
| T49 | Force partial purge with no further user traffic | Scheduled cleanup completes and independently verified. | E126 |
| T50 | Tamper manifest and build release | Detect drift, reject fake endpoint, replay UI, secret or test credential. | E144/E145/E148 |
| T51 | Drop one cloud parent, roll back head during paging, try wrong domain key | No current badge or peer-only decryption. | E146 |
| T52 | Start without Nearby availability or cloud, source off before upload | Accurate local status, no insecure transport or invented cloud recovery. | E147/E150 |

## Continuation prompts

### Prompt B — use only after reviewing the cost plan

```text
I am Yash. I approve one synthetic lastpulse-dev deployment in the reviewed account and region using the approved profile, resource list and billing mode. Target zero out-of-pocket expenditure. This approval covers only the reviewed plan and test traffic, including reviewed private packaging and monitoring. It does not authorize an upgrade, a second stack, uncovered spending, deletion of shared resources, publication or merging.

Read the PRD, private progress note and current git diff. Recheck account, region, remaining coverage, H ancestry, tests, planned permissions and CloudFormation change set. If materially different, pause only the affected cloud action and show the discrepancy. If within the approved plan, execute Y2–Y6 using the CLI. Work through recoverable errors. Keep secrets local and give me one short human action at a time for browser login, test accounts, phone consent, typed recovery code and release signing. Never request those values in chat.

Verify real production sign-in, all P0 routes, negative tests, owner isolation, exact receipts, clean-device restore and scheduled purge. Preserve the original creator installation through deletion. Document all evidence, limits and actual usage. No physical or live check may pass on simulated evidence. Prepare a reviewed release and PR draft. Report remaining blockers and do not publish.
```

### Prompt C — after a restart, interruption or handoff change

```text
Resume LASTPULSE as Yash. Read LASTPULSE_YASH_AWS_PRD_v1.3.md, the private progress record outside Git, repository instructions, git status, log, pending diff and test evidence. Identify the exact worktree, pinned baseline, current branch and last successful gate. Compare origin/sahil/mobile-v12 and main with the adopted baseline. Preserve uncommitted work. Do not recreate a branch, regenerate Sahil’s manifest, overwrite local configuration, repeat a deployment blindly or reset either phone.

Reconcile any source drift before changing shared code. Reproduce failures from evidence. Check existing stack status read-only if authorized. Resume the earliest unfinished requirement and continue all authorized independent work. If no cloud authorization exists, remain local. Summarize what changed, what was proven, what is blocked and the next physical or account action.
```

### Prompt D — final independent acceptance and return to Sahil

```text
Audit the actual Yash branch against H, the frozen APIs, shared limits, test matrix and AWS cost plan. Check every P0 route, Android production wiring, signing, privacy, cleanup, negative tests, CI evidence, redacted cost report, screenshots and README claims. Explicitly distinguish local, mock, hardware and deployed results. Fix reproducible defects within authorization and rerun the affected tests. Do not alter test expectations merely to pass.

Prepare a message for Sahil with branch and commit hashes, baseline H, diff summary, real service status, public configuration names, API deviations, test IDs and outcomes, signed APK checksum if available, cost observations, risks, rollback, outstanding actions, PR target and a justified merge recommendation. Include the exact commands for Sahil to verify independently without AWS credentials. Give a separate private release checklist. Never publish, merge, submit, disclose access material or tear down cloud resources without explicit approval.
```
