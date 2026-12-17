# AWS Integration Inputs for Yash (`docs/handoff/AWS_INPUTS.md`)

## Public Build Configuration Inputs (Non-Secret)

`android/app/build.gradle.kts` reads these four public properties from Gradle (`-P...` or `gradle.properties` locally, **never** committed with real values if private) or environment variables:

| Variable / Property Name | Purpose | Default When Unconfigured | Required Example Format |
|---|---|---|---|
| `LASTPULSE_CLOUD_BASE_URL` | API Gateway HTTP API base URL (must start with `https://`, no `/v1` suffix) | `""` (cloud disabled in `production`) | `https://abc123.execute-api.ap-south-1.amazonaws.com` |
| `LASTPULSE_COGNITO_DOMAIN` | Cognito Hosted/Managed Login domain | `""` | `lastpulse-dev.auth.ap-south-1.amazoncognito.com` |
| `LASTPULSE_COGNITO_CLIENT_ID` | Cognito public native App Client ID (no client secret) | `""` | `<cognito-public-client-id>` |
| `LASTPULSE_COGNITO_REDIRECT_URI` | PKCE OAuth redirect URI | `lastpulse://auth/callback` | `lastpulse://auth/callback` |

## Cognito & API Gateway Requirements

- **Preferred Region**: `ap-south-1` (confirm account service limits/budget first).
- **OAuth Flow**: Authorization Code + PKCE (`S256`), `state` verification, system browser / Custom Tabs (`androidx.browser`).
- **Scopes**: `openid`, `lp/read`, `lp/write`, `lp/admin`.
- **JWT Authorizer**: API Gateway validates `iss`, `aud`/`client_id`, expiry; Lambda verifies `token_use == "access"` and `sub == META.subject`.
- **SAM Stack Outputs Needed**:
  - `HttpApiBaseUrl` → maps to `LASTPULSE_CLOUD_BASE_URL`
  - `CognitoUserPoolDomain` → maps to `LASTPULSE_COGNITO_DOMAIN`
  - `CognitoPublicClientId` → maps to `LASTPULSE_COGNITO_CLIENT_ID`
  - `DynamoTableName`, `CleanupScheduleArn`, `CloudWatchLogGroup` (7-day retention, redacted logs only)

## Release Signing Plan

- Sahil provides unsigned `productionRelease` compilation checks only (`assembleProductionRelease`) and does **not** distribute any personal keystore.
- Yash provisions and holds the release signing keystore outside Git (`keystore.properties` / CI encrypted secrets) and signs the official distribution APK for `v1.2.0` before running live AWS & final two-phone regression checks.

## Placeholder Test Identities (Synthetic Only)

- Creator Subject Placeholder: `demo-creator-sub`
- Unrelated Foreign Subject Placeholder: `demo-foreign-sub`
- Mission ID Format: lowercase UUIDv4 (`11111111-1111-4111-8111-111111111111`)
