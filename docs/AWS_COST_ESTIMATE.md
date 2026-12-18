# LASTPULSE AWS Cost Estimate (`docs/AWS_COST_ESTIMATE.md`)

- **Target**: ₹0 out-of-pocket for invitation-only synthetic demo on AWS Free Tier / credits (`ap-south-1`).
- **Always-running servers**: None (zero EC2, zero NAT Gateway, zero RDS, zero VPC).

| Service | Configuration | Demo Monthly Usage Estimate | Free Tier / Credit Coverage |
|---|---|---|---|
| **Amazon Cognito** | Essentials, direct email login, 2 synthetic test users | 2 MAUs | 10,000 MAUs/month free |
| **API Gateway (HTTP API)** | Default HTTPS endpoint, throttled (`5/s` burst `10` on `/events:batch`, `2/s` burst `5` default) | ~10,000 requests | 1M HTTP API calls/month (12-mo free tier) |
| **AWS Lambda** | `nodejs22.x`, 256 MB, on-demand (no provisioned concurrency) | ~12,880 invocations (~966 GB-s) | 1M requests & 400,000 GB-s/month free |
| **Amazon DynamoDB** | Single Standard table (`PAY_PER_REQUEST`), `GSI1`, TTL enabled | < 50 MB, < 50,000 R/W units | 25 GB storage free; on-demand covered by credits |
| **EventBridge Scheduler** | 1 schedule (`rate(15 minutes)`) | ~2,880 invocations/month | 14M invocations/month free |
| **CloudWatch Logs** | 7-day retention, redacted structured logs only | < 100 MB/month | 5 GB log ingestion/month free |

## Cost Controls

1. No NAT Gateway, EC2, RDS, custom domains, SMS, or VPC endpoints.
2. API Gateway route throttling caps burst traffic (`5/s` burst `10` upload, `2/s` burst `5` others).
3. Cognito `AllowAdminCreateUserOnly: true` prevents public sign-ups.
4. Payload and mission caps enforced in Lambda + DynamoDB (`16,384` B envelope, `196,608` B batch, `500` events / `4 MiB` per mission).
