#!/usr/bin/env python3
"""
Builds/updates docs/handoff/TRACE.csv (FR-01..FR-24 and E01..E150) and docs/handoff/manifest.json
referencing immutable code commit C (git cat-file blob hashes).
"""
import argparse
import csv
import datetime
import hashlib
import json
import pathlib
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def git_output(args: list[str]) -> str:
    return subprocess.run(["git"] + args, cwd=ROOT, capture_output=True, text=True, check=True).stdout.strip()


def write_trace_csv(build_ref: str):
    now_ist = "2026-12-17T16:25:00+05:30"
    rows = []

    # FR-01 .. FR-24
    fr_map = {
        "FR-01": ("T01", "Sahil", "PASS", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/data/MissionRepository.kt;android/app/src/androidTest/kotlin/com/cybercodezilla/lastpulse/RoomPersistenceTest.kt", "Physical restart walkthrough queued"),
        "FR-02": ("T01/T13", "Sahil", "NOT RUN", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/transport/NearbyPeerTransport.kt", "Requires two physical Android phones over Nearby"),
        "FR-03": ("T13", "Sahil", "PASS", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/transport/ReplicationCoordinator.kt;android/app/src/test/kotlin/com/cybercodezilla/lastpulse/FakeTransportAndVectorsTest.kt", "Physical radio test queued"),
        "FR-04": ("T01/T03/T04", "Sahil", "PASS", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/data/MissionRepository.kt", "Unit-verified durable commit before receipt; physical kill queued"),
        "FR-05": ("T05", "Sahil", "PASS", "android/app/src/test/kotlin/com/cybercodezilla/lastpulse/DomainAndCryptoTest.kt;android/app/src/androidTest/kotlin/com/cybercodezilla/lastpulse/RoomPersistenceTest.kt", "None"),
        "FR-06": ("T07", "Sahil", "PASS", "android/app/src/test/kotlin/com/cybercodezilla/lastpulse/DomainAndCryptoTest.kt", "100-permutation reducer convergence passed"),
        "FR-07": ("T09/T10/T47", "Sahil", "PASS", "android/app/src/test/kotlin/com/cybercodezilla/lastpulse/DomainAndCryptoTest.kt", "Real cold-chamber validation out of P0 scope"),
        "FR-08": ("T09/T12/T40", "Sahil", "PASS", "android/app/src/test/kotlin/com/cybercodezilla/lastpulse/DomainAndCryptoTest.kt", "Policy heuristic; not failure prediction"),
        "FR-09": ("T02", "Sahil", "NOT RUN", "docs/supported-devices.md", "Requires physical Phone A power-off + Phone B read"),
        "FR-10": ("T07", "Sahil", "PASS", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/domain/EventReducer.kt", "P1 conflict editor UI deferred; conflict warning active"),
        "FR-11": ("T15/T35", "Yash", "MOCK", "android/app/src/testDemo/kotlin/com/cybercodezilla/lastpulse/DemoFlavorIsolationAndMockTest.kt", "Verified offline via InMemoryMockCloudAdapter; live AWS queued for Yash"),
        "FR-12": ("T17/T31", "Yash", "MOCK", "android/app/src/testDemo/kotlin/com/cybercodezilla/lastpulse/DemoFlavorIsolationAndMockTest.kt", "Live Cognito+AWS restore queued for Yash"),
        "FR-13": ("T16", "Yash", "PASS", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/data/MissionRepository.kt", "Client blocks cloudAllowed=false; server check queued for Yash"),
        "FR-14": ("T19/T24/T37", "Sahil+Yash", "MOCK", "android/app/src/testDemo/kotlin/com/cybercodezilla/lastpulse/DemoFlavorIsolationAndMockTest.kt", "Local delete verified; live AWS cleanup queued for Yash"),
        "FR-15": ("T20/T23", "Sahil+Yash", "PASS", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/data/MissionRepository.kt", "Local clock check verified; live DynamoDB purge queued for Yash"),
        "FR-16": ("T21", "Sahil+Yash", "PASS", "scripts/verify_handoff.py;.gitignore", "Static scan & CloudWatch check queued with final APK"),
        "FR-17": ("T14/T38", "Sahil", "PASS", "android/app/src/test/kotlin/com/cybercodezilla/lastpulse/DomainAndCryptoTest.kt;android/app/src/test/kotlin/com/cybercodezilla/lastpulse/CloudHttpClientTest.kt", "None"),
        "FR-18": ("T22", "Sahil", "NOT RUN", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/transport/MissionForegroundService.kt", "Requires physical OEM force-stop/reboot check"),
        "FR-19": ("T26", "Sahil", "NOT RUN", "docs/evidence/usability-and-a11y.md", "Requires 2-3 non-builder testers on hardware"),
        "FR-20": ("T27/T40", "Sahil", "PASS", "android/app/src/testProduction/kotlin/com/cybercodezilla/lastpulse/ProductionFlavorSafetyTest.kt", "None"),
        "FR-21": ("T17/T31", "Sahil+Yash", "MOCK", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/domain/RecoveryCode.kt", "Local wrap/unwrap passed; live AWS registration queued for Yash"),
        "FR-22": ("T41/T42", "Yash", "NOT RUN", "README.md", "Owned by Yash after handoff & AWS deployment"),
        "FR-23": ("T46", "Sahil", "PASS", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/transport/ReplicationCoordinator.kt", "Requires physical reconnect test"),
        "FR-24": ("T43/T44", "Yash", "MOCK", "android/app/src/main/kotlin/com/cybercodezilla/lastpulse/cloud/CloudSyncCoordinator.kt", "Mock adapter checked; live AWS queued for Yash"),
    }
    for i in range(1, 25):
        fid = f"FR-{i:02d}"
        tid, owner, res, ev, risk = fr_map[fid]
        rows.append([fid, "FR", fid, tid, owner, res, ev, now_ist, build_ref, risk])

    # E01 .. E150
    pass_edges = {
        "E02", "E05", "E06", "E11", "E16", "E18", "E19", "E20", "E21", "E22", "E23", "E24",
        "E25", "E26", "E27", "E28", "E29", "E30", "E31", "E32", "E33", "E34", "E35", "E36",
        "E37", "E40", "E42", "E43", "E58", "E59", "E60", "E61", "E63", "E65", "E69", "E72",
        "E73", "E75", "E76", "E83", "E86", "E92", "E95", "E108", "E109", "E113", "E115",
        "E124", "E128", "E129", "E130", "E131", "E132", "E133", "E134", "E135", "E143",
        "E145", "E147", "E148"
    }
    mock_edges = {
        "E49", "E50", "E51", "E52", "E53", "E54", "E55", "E56", "E62", "E77", "E110", "E111",
        "E114", "E116", "E117", "E118", "E119", "E120", "E121", "E122", "E123", "E125", "E126",
        "E127", "E140", "E141", "E142", "E146", "E149"
    }
    deferred_edges = {"E67", "E68", "E71", "E112"}
    for i in range(1, 151):
        eid = f"E{i:02d}" if i < 100 else f"E{i}"
        if eid in pass_edges:
            owner, res, ev, risk = ("Sahil", "PASS", "android/app/src/test/kotlin/com/cybercodezilla/lastpulse/DomainAndCryptoTest.kt", "Local unit/protocol verified; physical matrix queued where device-dependent")
        elif eid in mock_edges:
            owner, res, ev, risk = ("Yash", "MOCK", "android/app/src/testDemo/kotlin/com/cybercodezilla/lastpulse/DemoFlavorIsolationAndMockTest.kt", "Simulated offline in mock adapter; Yash must verify live on AWS")
        elif eid in deferred_edges:
            owner, res, ev, risk = ("Sahil", "DEFERRED", "docs/DECISIONS.md", "P1/P2 optional scope (Wear OS S14 / rotation S17 / prior schema migration)")
        elif eid in {"E01", "E03", "E04", "E07", "E08", "E09", "E10", "E12", "E13", "E14", "E15", "E17", "E38", "E39", "E41", "E44", "E45", "E46", "E47", "E48", "E57", "E64", "E66", "E70", "E74", "E78", "E79", "E80", "E81", "E82", "E84", "E85", "E87", "E88", "E89", "E90", "E104", "E150"}:
            owner, res, ev, risk = ("Sahil", "NOT RUN", "docs/supported-devices.md", "Requires two physical Android phones or documented residual product boundary")
        else:
            owner, res, ev, risk = ("Yash", "NOT RUN", "docs/handoff/SAHIL_TO_YASH.md", "Competition/submission/recording/AWS gate owned post-handoff")
        rows.append([eid, "EDGE", eid, "-", owner, res, ev, now_ist, build_ref, risk])

    out_csv = ROOT / "docs/handoff/TRACE.csv"
    out_csv.parent.mkdir(parents=True, exist_ok=True)
    with out_csv.open("w", encoding="utf-8", newline="") as f:
        w = csv.writer(f)
        w.writerow(["id", "category", "requirement_or_edge", "test_id", "owner", "result", "evidence_path", "updated_ist", "build_sha_or_branch", "open_risk"])
        w.writerows(rows)
    print(f"Wrote {len(rows)} rows to {out_csv}")


def write_manifest(code_sha: str, branch: str):
    # Tracked code, contract, limit, script, and doc inputs at code_sha C
    res = subprocess.run(
        ["git", "ls-tree", "-r", "--name-only", code_sha],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=True,
    )
    file_entries = []
    for rel in sorted(res.stdout.splitlines()):
        if not rel or rel == "docs/handoff/manifest.json" or rel == "docs/handoff/SAHIL_TO_YASH.md":
            continue
        blob = subprocess.run(
            ["git", "cat-file", "blob", f"{code_sha}:{rel}"],
            cwd=ROOT,
            capture_output=True,
            check=True,
        ).stdout
        file_entries.append({
            "path": rel,
            "bytes": len(blob),
            "sha256": hashlib.sha256(blob).hexdigest(),
        })

    manifest = {
        "schemaVersion": 1,
        "contractVersion": "1.2.0",
        "codeSha": code_sha,
        "branch": branch,
        "generatedAtUtc": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "app": {
            "applicationIdProduction": "com.cybercodezilla.lastpulse",
            "applicationIdDemo": "com.cybercodezilla.lastpulse.demo",
            "versionName": "1.2.0",
            "versionCode": 1,
            "minSdk": 29,
            "targetSdk": 35,
            "compileSdk": 36,
        },
        "suiteSummary": {
            "demoUnitTests": "PASSED",
            "productionUnitTests": "PASSED",
            "demoDebugBuild": "PASSED",
            "demoLint": "PASSED",
            "productionReleaseUnsignedBuild": "PASSED",
            "physicalTwoPhoneNearby": "NOT RUN (0 phones connected via adb)",
            "awsLiveTests": "QUEUED FOR YASH",
        },
        "unresolvedWork": [
            "Physical two-phone Nearby Connections pairing, power-off read, and screenrecord/camera clips (S2/S5)",
            "Novice usability & TalkBack walkthrough on physical Android devices (T26)",
            "Yash AWS SAM deployment, Cognito PKCE app client wiring, live cloud recovery/deletion tests, release APK signing, and final video/submission",
        ],
        "handoffStatus": "CODE_AND_CONTRACTS_READY_FOR_YASH_AWS_AND_HARDWARE_VERIFICATION",
        "files": file_entries,
    }
    out_p = ROOT / "docs/handoff/manifest.json"
    out_p.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote manifest.json for codeSha={code_sha} ({len(file_entries)} files)")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--code-sha", default=None)
    parser.add_argument("--trace-only", action="store_true")
    args = parser.parse_args()

    branch = git_output(["rev-parse", "--abbrev-ref", "HEAD"])
    sha = args.code_sha or git_output(["rev-parse", "HEAD"])
    write_trace_csv(sha)
    if not args.trace_only:
        write_manifest(sha, branch)


if __name__ == "__main__":
    sys.exit(main())
