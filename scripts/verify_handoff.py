#!/usr/bin/env python3
"""
Standard-library verifier for LASTPULSE Sahil-to-Yash handoff (§27).
Rejects missing files, prohibited secret/private artifacts, path traversal, symlinks,
modified hashes, or uncommitted hidden code changes between codeSha (C) and HEAD (H).
"""
import argparse
import hashlib
import json
import pathlib
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent

REQUIRED_HANDOFF_FILES = [
    "shared/limits.json",
    "contracts/openapi.yaml",
    "contracts/schemas/backup-envelope-v1.schema.json",
    "contracts/schemas/error-response.schema.json",
    "contracts/examples/all-operations.json",
    "contracts/examples/chained-backup-and-failures.json",
    "contracts/vectors/public_vectors.json",
    "docs/handoff/SAHIL_TO_YASH.md",
    "docs/handoff/CLIENT_MAP.md",
    "docs/handoff/AWS_INPUTS.md",
    "docs/handoff/TRACE.csv",
    "docs/handoff/manifest.json",
    "docs/STATUS.md",
    "docs/DECISIONS.md",
    "README.md",
]

PROHIBITED_PATTERNS = [
    ".private/",
    "local.properties",
    "keystore.properties",
    ".keystore",
    ".jks",
    ".p12",
    ".pem",
    ".key",
    ".mp4",
    ".mov",
    ".env",
]


def check_no_symlinks_and_prohibited():
    errors = []
    # Check git tracked files
    res = subprocess.run(
        ["git", "ls-files", "-z"],
        cwd=ROOT,
        capture_output=True,
        check=True,
    )
    tracked = [p for p in res.stdout.decode("utf-8").split("\x00") if p]
    for rel in tracked:
        norm = rel.replace("\\", "/")
        if ".." in pathlib.PurePosixPath(norm).parts:
            errors.append(f"Path traversal in tracked path: {norm}")
        full = ROOT / norm
        if full.is_symlink():
            errors.append(f"Prohibited symlink tracked: {norm}")
        lower = norm.lower()
        for pat in PROHIBITED_PATTERNS:
            if pat in lower and not lower.endswith(".kt") and not lower.endswith(".xml") and not lower.endswith(".md"):
                errors.append(f"Prohibited sensitive/raw artifact tracked: {norm}")
    return errors


def check_json_and_contracts():
    errors = []
    limits_p = ROOT / "shared/limits.json"
    if not limits_p.exists():
        return ["Missing shared/limits.json"]
    limits = json.loads(limits_p.read_text(encoding="utf-8"))
    if limits.get("protocolVersion") != 1:
        errors.append("shared/limits.json protocolVersion != 1")

    for p in ROOT.glob("contracts/**/*.json"):
        try:
            json.loads(p.read_text(encoding="utf-8"))
        except Exception as e:
            errors.append(f"Invalid JSON in {p.relative_to(ROOT)}: {e}")

    openapi_p = ROOT / "contracts/openapi.yaml"
    if not openapi_p.exists() or "openapi: 3.0.3" not in openapi_p.read_text(encoding="utf-8"):
        errors.append("contracts/openapi.yaml missing or not OpenAPI 3.0.3")
    return errors


def git_blob_sha256(commit_sha: str, rel_path: str) -> str:
    res = subprocess.run(
        ["git", "cat-file", "blob", f"{commit_sha}:{rel_path}"],
        cwd=ROOT,
        capture_output=True,
    )
    if res.returncode != 0:
        raise RuntimeError(f"git cat-file failed for {commit_sha}:{rel_path}")
    return hashlib.sha256(res.stdout).hexdigest(), len(res.stdout)


def verify_manifest(ci_mode: bool):
    errors = []
    manifest_p = ROOT / "docs/handoff/manifest.json"
    if not manifest_p.exists():
        return ["Missing docs/handoff/manifest.json"]
    manifest = json.loads(manifest_p.read_text(encoding="utf-8"))
    if manifest.get("schemaVersion") != 1:
        errors.append("manifest.json schemaVersion != 1")
    if manifest.get("contractVersion") != "1.2.0":
        errors.append("manifest.json contractVersion != 1.2.0")

    code_sha = manifest.get("codeSha", "")
    if not code_sha or len(code_sha) != 40:
        errors.append(f"Invalid codeSha in manifest.json: {code_sha}")
        return errors

    # Verify codeSha is an ancestor of HEAD
    anc = subprocess.run(
        ["git", "merge-base", "--is-ancestor", code_sha, "HEAD"],
        cwd=ROOT,
        capture_output=True,
    )
    if anc.returncode != 0:
        errors.append(f"codeSha {code_sha} is not an ancestor of HEAD")
        return errors

    # Reject any code/contract/script changes between codeSha (C) and HEAD (H)
    diff_res = subprocess.run(
        ["git", "diff", "--name-only", code_sha, "HEAD"],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=True,
    )
    changed_after_c = [p.strip() for p in diff_res.stdout.splitlines() if p.strip()]
    for p in changed_after_c:
        if not (p.startswith("docs/handoff/") or p in ("docs/STATUS.md", "docs/DECISIONS.md")):
            errors.append(f"Non-handoff file modified after codeSha C: {p}")

    # Verify exact Git blob hashes at codeSha C
    for entry in manifest.get("files", []):
        rel = entry["path"]
        if ".." in pathlib.PurePosixPath(rel).parts or rel.startswith("/"):
            errors.append(f"Illegal path in manifest: {rel}")
            continue
        try:
            digest, size = git_blob_sha256(code_sha, rel)
            if digest != entry["sha256"] or size != entry["bytes"]:
                errors.append(f"Blob mismatch at {code_sha} for {rel}")
        except Exception as e:
            errors.append(str(e))

    if not ci_mode:
        # Also verify clean working tree
        st = subprocess.run(
            ["git", "status", "--porcelain"],
            cwd=ROOT,
            capture_output=True,
            text=True,
            check=True,
        )
        if st.stdout.strip():
            errors.append("Working tree is not clean:\n" + st.stdout.strip())

    return errors


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--ci", action="store_true", help="Allow uncommitted check skip in CI")
    parser.add_argument("--skip-manifest", action="store_true", help="Only validate contracts and hygiene pre-commit")
    args = parser.parse_args()

    errors = []
    for req in REQUIRED_HANDOFF_FILES:
        if not (ROOT / req).exists() and not args.skip_manifest:
            errors.append(f"Missing required file: {req}")

    errors.extend(check_no_symlinks_and_prohibited())
    errors.extend(check_json_and_contracts())
    if not args.skip_manifest:
        errors.extend(verify_manifest(ci_mode=args.ci))

    if errors:
        print("HANDOFF VERIFICATION FAILED:", file=sys.stderr)
        for err in errors:
            print(f" - {err}", file=sys.stderr)
        return 1

    print("HANDOFF VERIFICATION PASSED.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
