# LASTPULSE AWS Teardown & Rollback Guide (`docs/AWS_TEARDOWN.md`)

## Rollback

To roll back to a previous template or code version without deleting DynamoDB data:

```powershell
Set-Location backend
# Checkout previous commit, then:
npm ci && npm run build
sam build --template-file template.yaml
sam deploy --stack-name lastpulse-dev --region ap-south-1 --resolve-s3 --capabilities CAPABILITY_IAM
```

## Full Teardown (Disposable Dev Stack Only)

> **Warning**: Deleting `lastpulse-dev` permanently deletes the DynamoDB table, Cognito User Pool, API Gateway, Lambdas, and EventBridge Schedule. Only run after all live tests and evidence capture are complete.

```powershell
aws cloudformation delete-stack --stack-name lastpulse-dev --region ap-south-1
aws cloudformation wait stack-delete-complete --stack-name lastpulse-dev --region ap-south-1
```

Verify no residual resources remain:
```powershell
aws cloudformation describe-stacks --stack-name lastpulse-dev --region ap-south-1
# Expected: Stack with id lastpulse-dev does not exist
```
