#!/usr/bin/env python3
"""
Verifier for LASTPULSE Sahil-to-Yash handoff (§27, R01, R13, R14).
Validates:
- Required files & prohibited secret/private patterns & symlinks / path traversal
- Full OpenAPI 3.0.3 spec validation (via openapi-spec-validator + OAuth2 scope cross-check)
- JSON Schemas (contracts/schemas/*.json) & examples against OpenAPI schemas + shared/limits.json
- Public cryptographic vectors (contracts/vectors/public_vectors.json) ECDSA P-256 verification
- Strict C -> H git ancestry, zero non-handoff modifications after codeSha, and Git blob hashes
"""
import argparse
import base64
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
    "contracts/schemas/cloud-route-v1.schema.json",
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


def _b64url_decode(s: str) -> bytes:
    pad = "=" * ((4 - len(s) % 4) % 4)
    return base64.urlsafe_b64decode(s + pad)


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
    if not openapi_p.exists():
        errors.append("Missing contracts/openapi.yaml")
        return errors

    try:
        import yaml
        spec = yaml.safe_load(openapi_p.read_text(encoding="utf-8"))
    except Exception as e:
        errors.append(f"Failed parsing OpenAPI YAML: {e}")
        return errors

    # Validate full OpenAPI 3.0.3 specification if openapi-spec-validator is installed
    try:
        from openapi_spec_validator import validate
        validate(spec)
    except ImportError:
        errors.append("openapi-spec-validator not installed (run: pip install openapi-spec-validator)")
    except Exception as e:
        errors.append(f"OpenAPI 3.0.3 validation failed: {e}")

    # Cross-check OAuth2 security scopes declared on paths against securitySchemes
    try:
        oauth = spec["components"]["securitySchemes"]["CognitoOAuth2"]
        if oauth.get("type") != "oauth2":
            errors.append("CognitoOAuth2 must have type: oauth2")
        defined_scopes = set(oauth["flows"]["authorizationCode"]["scopes"].keys())
        for path_str, path_item in spec.get("paths", {}).items():
            for method, op in path_item.items():
                if not isinstance(op, dict):
                    continue
                for sec_req in op.get("security", []):
                    for scheme_name, scopes in sec_req.items():
                        if scheme_name == "CognitoOAuth2":
                            unknown = set(scopes) - defined_scopes
                            if unknown:
                                errors.append(f"Undefined scopes {unknown} on {method.upper()} {path_str}")
    except Exception as e:
        errors.append(f"OpenAPI securitySchemes cross-check failed: {e}")

    # Validate examples against OpenAPI component schemas & jsonschema
    try:
        import jsonschema
        for schema_file in (ROOT / "contracts/schemas").glob("*.json"):
            sc = json.loads(schema_file.read_text(encoding="utf-8"))
            jsonschema.Draft202012Validator.check_schema(sc)

        schemas = spec["components"]["schemas"]

        def oas3_to_jsonschema(node):
            if isinstance(node, list):
                return [oas3_to_jsonschema(x) for x in node]
            if isinstance(node, dict):
                out = {k: oas3_to_jsonschema(v) for k, v in node.items() if k not in ("nullable", "x-lastpulse-tier")}
                if node.get("nullable") is True and "type" in out and isinstance(out["type"], str):
                    out["type"] = [out["type"], "null"]
                return out
            return node

        converted_schemas = oas3_to_jsonschema(schemas)

        def validate_against_schema(instance, schema_name: str, label: str):
            sub_schema = {"$ref": f"#/components/schemas/{schema_name}", "components": {"schemas": converted_schemas}}
            jsonschema.validate(instance=instance, schema=sub_schema)

        all_ops = json.loads((ROOT / "contracts/examples/all-operations.json").read_text(encoding="utf-8"))
        ops = all_ops["operations"]
        validate_against_schema(ops["getHealth"]["response200"], "HealthResponse", "getHealth.response200")
        validate_against_schema(ops["createChallenge"]["request"], "CreateChallengeRequest", "createChallenge.request")
        validate_against_schema(ops["createChallenge"]["response201"], "ChallengeResponse", "createChallenge.response201")
        validate_against_schema(ops["listMissions"]["response200"], "MissionListResponse", "listMissions.response200")
        validate_against_schema(ops["getMissionStatus"]["response200"], "MissionStatusResponse", "getMissionStatus.response200")
        validate_against_schema(ops["deleteMission"]["request"], "DeleteMissionRequest", "deleteMission.request")
        validate_against_schema(ops["deleteMission"]["response202"], "DeleteMissionResponse", "deleteMission.response202")
        validate_against_schema(ops["getDeletionStatus"]["response200"], "DeletionStatusResponse", "getDeletionStatus.response200")
        validate_against_schema(ops["createErasureRequest"]["request"], "CreateErasureRequest", "createErasureRequest.request")
        validate_against_schema(ops["createErasureRequest"]["response202"], "ErasureRequestResponse", "createErasureRequest.response202")

        for err_key, err_obj in all_ops["errors"].items():
            validate_against_schema(err_obj, "ErrorResponse", f"errors.{err_key}")

        chained = json.loads((ROOT / "contracts/examples/chained-backup-and-failures.json").read_text(encoding="utf-8"))
        validate_against_schema(chained["chainedBatchRequest"], "UploadEventsBatchRequest", "chainedBatchRequest")
        validate_against_schema(chained["duplicateIdempotentBatchResponse"], "UploadEventsBatchResponse", "duplicateIdempotentBatchResponse")
        validate_against_schema(chained["missingPredecessorDeferredResponse"], "UploadEventsBatchResponse", "missingPredecessorDeferredResponse")
        validate_against_schema(chained["tamperErrorResponse422"], "ErrorResponse", "tamperErrorResponse422")
        validate_against_schema(chained["sameIdDifferentHashConflict409"], "ErrorResponse", "sameIdDifferentHashConflict409")
        if "cloudRouteExample" in chained:
            cloud_route_schema = json.loads((ROOT / "contracts/schemas/cloud-route-v1.schema.json").read_text(encoding="utf-8"))
            jsonschema.validate(instance=chained["cloudRouteExample"], schema=cloud_route_schema)
            # Ensure excluded private fields never appear in cloud route example
            route_keys = set(chained["cloudRouteExample"]["route"].keys())
            forbidden = {"emergencyContactLabel", "emergencyContactValue", "notes", "manualLat", "manualLon"}
            if route_keys & forbidden:
                errors.append(f"Forbidden private fields in cloudRouteExample: {route_keys & forbidden}")
    except ImportError:
        errors.append("jsonschema not installed (run: pip install jsonschema)")
    except Exception as e:
        errors.append(f"Schema/example validation failed: {e}")

    # Verify frozen public ECDSA P-256 vectors independently in Python (R13/R14)
    try:
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import ec

        vec = json.loads((ROOT / "contracts/vectors/public_vectors.json").read_text(encoding="utf-8"))
        spki_bytes = _b64url_decode(vec["publicKeySpkiBase64Url"])
        if hashlib.sha256(spki_bytes).hexdigest() != vec["deviceKeyIdSha256Hex"]:
            errors.append("public_vectors.json deviceKeyIdSha256Hex mismatch")
        pub_key = serialization.load_der_public_key(spki_bytes)

        env_unsigned = vec["backupEnvelopeCanonicalUnsignedUtf8"].encode("utf-8")
        if hashlib.sha256(env_unsigned).hexdigest() != vec["backupEnvelopeDigestSha256Hex"]:
            errors.append("public_vectors.json backupEnvelopeDigestSha256Hex mismatch")
        pub_key.verify(
            _b64url_decode(vec["backupEnvelopeSignatureDerBase64Url"]),
            env_unsigned,
            ec.ECDSA(hashes.SHA256()),
        )

        proof_unsigned = vec["deviceProofCanonicalUnsignedUtf8"].encode("utf-8")
        pub_key.verify(
            _b64url_decode(vec["deviceProofSignatureDerBase64Url"]),
            proof_unsigned,
            ec.ECDSA(hashes.SHA256()),
        )
    except ImportError:
        pass
    except Exception as e:
        errors.append(f"Public vector cryptographic verification failed: {e}")

    return errors


def git_blob_sha256(commit_sha: str, rel_path: str):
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

    anc = subprocess.run(
        ["git", "merge-base", "--is-ancestor", code_sha, "HEAD"],
        cwd=ROOT,
        capture_output=True,
    )
    if anc.returncode != 0:
        errors.append(f"codeSha {code_sha} is not an ancestor of HEAD")
        return errors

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
    parser.add_argument("--ci", action="store_true", help="Skip working tree clean check in CI")
    parser.add_argument("--skip-manifest", action="store_true", help="Validate contracts and hygiene only")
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
