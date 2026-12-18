# LASTPULSE AWS Security & Privacy Architecture (`docs/AWS_SECURITY.md`)

## Zero-Plaintext Cloud Boundary

- **Client-Side Encryption**: All route payloads (`CloudRouteV1`) are encrypted on-device with AES-256-GCM using a 256-bit random Mission Key (`MK`). The backend only receives `BackupEnvelopeV1` (`header`, `ciphertext`, `signature`) and `recoveryBlob` (wrapped with a key derived from the user's 20-byte Crockford Base32 recovery code via HKDF-SHA256).
- **No Recovery Codes or Keys on Server**: Neither `MK`, the recovery code, nor the creator's ECDSA P-256 private signing key ever leaves the device.
- **No Private Fields in Cloud**: `CloudRouteV1` strips emergency contacts, private notes, and raw coordinates on-device before encryption.

## Authentication & Authorization

- **Cognito OAuth2 PKCE (`S256`)**: Public native client (`GenerateSecret: false`) with exact callback `lastpulse://auth/callback`, scopes `openid`, `lp/read`, `lp/write`, `lp/admin`.
- **API Gateway JWT Authorizer**: Validates `iss`, `aud`/`client_id`, expiry, and route scopes on every route except `GET /v1/health`.
- **Lambda Enforcement**:
  - Verifies `token_use == "access"` and `client_id == ALLOWED_CLIENT_ID`.
  - Enforces `sub == META.ownerSub` on all mission, event, recovery, deletion, and erasure operations.
  - Returns identical `403 FORBIDDEN` for missing or foreign-owned mission IDs (no existence disclosure).
  - Verifies one-use, action-bound (`REGISTER`, `UPLOAD_BATCH`, `DELETE`) challenges (`<= 300s`) and SHA256withECDSA DER signatures over RFC 8785 canonical JSON.

## Least-Privilege IAM & Logging

- `ApiFunction` and `CleanupFunction` have `DynamoDBCrudPolicy` scoped strictly to `LastPulseTable` (and its `GSI1` index).
- `SchedulerInvokeRole` grants `lambda:InvokeFunction` strictly on `CleanupFunction.Arn`.
- CloudWatch Logs (`7-day` retention) log only `requestId`, `method`, `path`, `statusCode`, and `errorCode` — never JWTs, recovery codes, keys, or request bodies.
- `gitleaks detect --no-git --source .` passed with `0` leaks across `96.79 MB`.
