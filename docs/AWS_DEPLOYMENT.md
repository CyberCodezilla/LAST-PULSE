# LASTPULSE AWS Deployment Guide (`docs/AWS_DEPLOYMENT.md`)

- **Stack Name**: `lastpulse-dev`
- **Region**: `ap-south-1` (Mumbai)
- **IaC Template**: `backend/template.yaml` (AWS SAM, `nodejs22.x`, `x86_64`, 256 MB)

## Deployed Stack Outputs (Public Non-Secret)

| Output Key | Value | Android Build Property |
|---|---|---|
| `HttpApiBaseUrl` | `https://t75f80qgy9.execute-api.ap-south-1.amazonaws.com` | `LASTPULSE_CLOUD_BASE_URL` |
| `CognitoUserPoolDomain` | `lastpulse-dev-663972508924.auth.ap-south-1.amazoncognito.com` | `LASTPULSE_COGNITO_DOMAIN` |
| `CognitoPublicClientId` | `4roap3544klnm95328ov20lmeh` | `LASTPULSE_COGNITO_CLIENT_ID` |
| `DynamoTableName` | `lastpulse-dev-LastPulseTable-OCWUFJ9S59W0` | Backend `TABLE_NAME` |
| `CleanupScheduleArn` | `arn:aws:scheduler:ap-south-1:663972508924:schedule/default/lastpulse-dev-cleanup-15m` | EventBridge 15m |
| `CloudWatchLogGroup` | `/aws/lambda/lastpulse-dev-api` | 7-day retention |

## Build & Deploy Commands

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
sam deploy --stack-name lastpulse-dev --region ap-south-1 --resolve-s3 --capabilities CAPABILITY_IAM --no-confirm-changeset --parameter-overrides "CognitoDomainPrefix=lastpulse-dev-<account-id>"
Set-Location ..
```

## Live Smoke Verification

```powershell
curl.exe -sS https://t75f80qgy9.execute-api.ap-south-1.amazonaws.com/v1/health
# Expected: {"status":"ok","protocolVersion":1,"timestamp":...} (HTTP 200)

curl.exe -sS https://t75f80qgy9.execute-api.ap-south-1.amazonaws.com/v1/missions
# Expected: {"message":"Unauthorized"} (HTTP 401)
```

## Android Production Build Injection

```powershell
Push-Location android
.\gradlew.bat :app:assembleProductionRelease `
  "-PLASTPULSE_CLOUD_BASE_URL=https://t75f80qgy9.execute-api.ap-south-1.amazonaws.com" `
  "-PLASTPULSE_COGNITO_DOMAIN=lastpulse-dev-663972508924.auth.ap-south-1.amazoncognito.com" `
  "-PLASTPULSE_COGNITO_CLIENT_ID=4roap3544klnm95328ov20lmeh" `
  "-PLASTPULSE_COGNITO_REDIRECT_URI=lastpulse://auth/callback" `
  --max-workers=1 --no-daemon
Pop-Location
```
