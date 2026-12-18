import type { APIGatewayProxyEventV2WithJWTAuthorizer, APIGatewayProxyStructuredResultV2 } from 'aws-lambda';
import { describe, expect, it } from 'vitest';
import { LastPulseService } from '../../src/domain/service.js';
import { createApiHandler } from '../../src/handlers/api.js';
import { InMemoryMissionRepository } from '../../src/store/inMemoryRepository.js';

function makeEvent(
  method: string,
  rawPath: string,
  body?: unknown,
  jwt?: { sub: string; scope: string }
): APIGatewayProxyEventV2WithJWTAuthorizer {
  return {
    version: '2.0',
    routeKey: `${method} ${rawPath}`,
    rawPath,
    rawQueryString: '',
    headers: { 'content-type': 'application/json' },
    isBase64Encoded: false,
    body: body !== undefined ? JSON.stringify(body) : undefined,
    requestContext: {
      accountId: '000000000000',
      apiId: 'local',
      domainName: 'local',
      domainPrefix: 'local',
      http: {
        method,
        path: rawPath,
        protocol: 'HTTP/1.1',
        sourceIp: '127.0.0.1',
        userAgent: 'vitest'
      },
      requestId: 'req-test-1',
      routeKey: `${method} ${rawPath}`,
      stage: '$default',
      time: '18/Dec/2026:00:00:00 +0000',
      timeEpoch: 1766000000000,
      authorizer: jwt
        ? {
            jwt: {
              claims: {
                sub: jwt.sub,
                token_use: 'access',
                scope: jwt.scope
              },
              scopes: jwt.scope.split(' ')
            },
            principalId: jwt.sub
          }
        : undefined
    } as unknown as APIGatewayProxyEventV2WithJWTAuthorizer['requestContext']
  };
}

describe('API Gateway Handler Contract', () => {
  it('serves GET /v1/health publicly and rejects unauthenticated /v1/missions', async () => {
    const svc = new LastPulseService({ repo: new InMemoryMissionRepository(), now: () => 1766000000 });
    const handler = createApiHandler(svc);

    const health = (await handler(makeEvent('GET', '/v1/health'))) as APIGatewayProxyStructuredResultV2;
    expect(health.statusCode).toBe(200);
    expect(JSON.parse(health.body!)).toEqual({
      status: 'ok',
      protocolVersion: 1,
      timestamp: 1766000000
    });

    const unauth = (await handler(makeEvent('GET', '/v1/missions'))) as APIGatewayProxyStructuredResultV2;
    expect(unauth.statusCode).toBe(401);
    expect(JSON.parse(unauth.body!)).toEqual({
      requestId: 'req-test-1',
      error: { code: 'UNAUTHORIZED', retryable: false }
    });
  });
});
