import type { APIGatewayProxyEventV2WithJWTAuthorizer, APIGatewayProxyResultV2 } from 'aws-lambda';
import { AppError, formatErrorResponse } from '../domain/errors.js';
import { LIMITS } from '../domain/limits.js';
import { AuthContext, LastPulseService } from '../domain/service.js';
import { parseJsonStrict } from '../domain/validation.js';
import { DynamoDbMissionRepository } from '../store/dynamoRepository.js';

let cachedService: LastPulseService | undefined;

function getDefaultService(): LastPulseService {
  if (!cachedService) {
    const tableName = process.env.TABLE_NAME;
    if (!tableName) {
      throw new Error('TABLE_NAME environment variable is required');
    }
    cachedService = new LastPulseService({
      repo: new DynamoDbMissionRepository(tableName)
    });
  }
  return cachedService;
}

function jsonResponse(statusCode: number, body: unknown, extraHeaders?: Record<string, string>): APIGatewayProxyResultV2 {
  return {
    statusCode,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-store',
      ...extraHeaders
    },
    body: JSON.stringify(body)
  };
}

function extractAuthContext(event: APIGatewayProxyEventV2WithJWTAuthorizer): AuthContext {
  const claims = event.requestContext.authorizer?.jwt?.claims;
  if (!claims) {
    throw new AppError(401, 'UNAUTHORIZED', false, 'Missing JWT claims');
  }
  const tokenUse = claims['token_use'];
  if (tokenUse !== 'access') {
    throw new AppError(401, 'UNAUTHORIZED', false, 'Invalid token_use');
  }
  const expectedClientId = process.env.ALLOWED_CLIENT_ID;
  if (expectedClientId && claims['client_id'] !== expectedClientId) {
    throw new AppError(401, 'UNAUTHORIZED', false, 'Invalid client_id');
  }
  const sub = claims['sub'];
  if (typeof sub !== 'string' || sub.trim().length === 0) {
    throw new AppError(401, 'UNAUTHORIZED', false, 'Missing sub claim');
  }
  const scopeRaw = typeof claims['scope'] === 'string' ? claims['scope'] : '';
  const scopes = new Set(scopeRaw.split(/\s+/).filter(Boolean));
  return { sub, scopes };
}

function decodeBody(event: APIGatewayProxyEventV2WithJWTAuthorizer): unknown {
  if (event.body === undefined || event.body === null) {
    throw new AppError(400, 'BAD_REQUEST', false, 'Missing request body');
  }
  const rawBuf = event.isBase64Encoded
    ? Buffer.from(event.body, 'base64')
    : Buffer.from(event.body, 'utf8');
  if (rawBuf.byteLength > LIMITS.bytes.cloudBatchMaxBytes) {
    throw new AppError(413, 'PAYLOAD_TOO_LARGE', false, 'Request body exceeds 196608 bytes');
  }
  return parseJsonStrict(rawBuf.toString('utf8'));
}

export function createApiHandler(service: LastPulseService) {
  return async function handler(event: APIGatewayProxyEventV2WithJWTAuthorizer): Promise<APIGatewayProxyResultV2> {
    const requestId = event.requestContext.requestId || 'unknown';
    const method = event.requestContext.http.method.toUpperCase();
    const path = event.rawPath;

    try {
      if (method === 'GET' && path === '/v1/health') {
        return jsonResponse(200, service.getHealth());
      }

      const auth = extractAuthContext(event);

      if (method === 'POST' && path === '/v1/challenges') {
        const res = await service.createChallenge(auth, decodeBody(event));
        return jsonResponse(201, res);
      }

      if (method === 'POST' && path === '/v1/missions') {
        const res = await service.registerMission(auth, decodeBody(event));
        return jsonResponse(res.statusCode, res.body);
      }

      if (method === 'GET' && path === '/v1/missions') {
        const qs = event.queryStringParameters ?? {};
        const res = await service.listMissions(auth, qs.limit, qs.cursor);
        return jsonResponse(200, res);
      }

      const statusMatch = path.match(/^\/v1\/missions\/([^/]+)\/status$/);
      if (method === 'GET' && statusMatch) {
        const res = await service.getMissionStatus(auth, statusMatch[1]);
        return jsonResponse(200, res);
      }

      const recoveryMatch = path.match(/^\/v1\/missions\/([^/]+)\/recovery$/);
      if (method === 'GET' && recoveryMatch) {
        const res = await service.getMissionRecovery(auth, recoveryMatch[1]);
        return jsonResponse(200, res);
      }

      const batchMatch = path.match(/^\/v1\/missions\/([^/]+)\/events:batch$/);
      if (method === 'POST' && batchMatch) {
        const res = await service.uploadEventsBatch(auth, batchMatch[1], decodeBody(event));
        return jsonResponse(200, res);
      }

      const eventsMatch = path.match(/^\/v1\/missions\/([^/]+)\/events$/);
      if (method === 'GET' && eventsMatch) {
        const qs = event.queryStringParameters ?? {};
        const res = await service.listMissionEvents(auth, eventsMatch[1], qs.limit, qs.cursor);
        return jsonResponse(200, res);
      }

      const deletionMatch = path.match(/^\/v1\/missions\/([^/]+)\/deletion$/);
      if (method === 'GET' && deletionMatch) {
        const res = await service.getDeletionStatus(auth, deletionMatch[1]);
        return jsonResponse(200, res);
      }

      const erasureCreateMatch = path.match(/^\/v1\/missions\/([^/]+)\/erasure-requests$/);
      if (method === 'POST' && erasureCreateMatch) {
        const res = await service.createErasureRequest(auth, erasureCreateMatch[1], decodeBody(event));
        return jsonResponse(202, res);
      }

      const erasureGetMatch = path.match(/^\/v1\/erasure-requests\/([^/]+)$/);
      if (method === 'GET' && erasureGetMatch) {
        const res = await service.getErasureRequest(auth, erasureGetMatch[1]);
        return jsonResponse(200, res);
      }

      const missionDeleteMatch = path.match(/^\/v1\/missions\/([^/]+)$/);
      if (method === 'DELETE' && missionDeleteMatch) {
        const res = await service.deleteMission(auth, missionDeleteMatch[1], decodeBody(event));
        return jsonResponse(202, res);
      }

      throw new AppError(404, 'BAD_REQUEST', false, `Unsupported route: ${method} ${path}`);
    } catch (err) {
      if (err instanceof AppError) {
        const extraHeaders = err.retryAfterSeconds !== undefined
          ? { 'retry-after': String(err.retryAfterSeconds) }
          : undefined;
        console.log(JSON.stringify({ requestId, route: event.routeKey ?? method, statusCode: err.statusCode, errorCode: err.code }));
        return jsonResponse(err.statusCode, formatErrorResponse(requestId, err), extraHeaders);
      }
      console.error(JSON.stringify({ requestId, route: event.routeKey ?? method, statusCode: 500, errorCode: 'INTERNAL_ERROR' }));
      return jsonResponse(500, formatErrorResponse(requestId, new AppError(500, 'INTERNAL_ERROR', true)));
    }
  };
}

export const handler = (event: APIGatewayProxyEventV2WithJWTAuthorizer) =>
  createApiHandler(getDefaultService())(event);
