import { AppError } from './errors.js';
import { LIMITS } from './limits.js';
import {
  BackupEnvelopeV1,
  BackupHeaderV1,
  ChallengeAction,
  SignedDeviceProof
} from './types.js';

const UUID_V4_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const SHA256_HEX_RE = /^[0-9a-f]{64}$/;
const BASE64URL_RE = /^[A-Za-z0-9_-]+$/;
const MIN_UNIX_S = 1700000000;

export function assertUuidV4(val: unknown, field: string): string {
  if (typeof val !== 'string' || !UUID_V4_RE.test(val)) {
    throw new AppError(400, 'BAD_REQUEST', false, `Invalid ${field}: expected lowercase UUIDv4`);
  }
  return val;
}

export function assertSha256Hex(val: unknown, field: string): string {
  if (typeof val !== 'string' || !SHA256_HEX_RE.test(val)) {
    throw new AppError(400, 'BAD_REQUEST', false, `Invalid ${field}: expected 64-char lowercase hex`);
  }
  return val;
}

export function assertBase64Url(val: unknown, field: string, maxLen?: number): string {
  if (typeof val !== 'string' || !BASE64URL_RE.test(val)) {
    throw new AppError(400, 'BAD_REQUEST', false, `Invalid ${field}: expected unpadded base64url`);
  }
  if (maxLen !== undefined && val.length > maxLen) {
    throw new AppError(413, 'PAYLOAD_TOO_LARGE', false, `${field} exceeds max length ${maxLen}`);
  }
  return val;
}

export function assertUnixSeconds(val: unknown, field: string): number {
  if (typeof val !== 'number' || !Number.isInteger(val) || val < MIN_UNIX_S) {
    throw new AppError(400, 'BAD_REQUEST', false, `Invalid ${field}: expected integer Unix seconds >= ${MIN_UNIX_S}`);
  }
  return val;
}

export function assertAllowedKeys(obj: Record<string, unknown>, allowed: readonly string[], context: string): void {
  const allowedSet = new Set(allowed);
  for (const key of Object.keys(obj)) {
    if (!allowedSet.has(key)) {
      throw new AppError(400, 'BAD_REQUEST', false, `Unexpected property '${key}' in ${context}`);
    }
  }
}

export function assertPlainObject(val: unknown, context: string): Record<string, unknown> {
  if (typeof val !== 'object' || val === null || Array.isArray(val)) {
    throw new AppError(400, 'BAD_REQUEST', false, `Expected JSON object for ${context}`);
  }
  return val as Record<string, unknown>;
}

/**
 * Parses UTF-8 JSON and rejects duplicate keys at any nesting depth.
 */
export function parseJsonStrict(raw: string): unknown {
  if (!raw || raw.trim().length === 0) {
    throw new AppError(400, 'BAD_REQUEST', false, 'Empty request body');
  }
  // Check for duplicate keys using a lightweight scanner over JSON tokens
  let pos = 0;
  const len = raw.length;

  function skipWs(): void {
    while (pos < len && (raw[pos] === ' ' || raw[pos] === '\t' || raw[pos] === '\n' || raw[pos] === '\r')) {
      pos++;
    }
  }

  function readString(): string {
    pos++; // skip opening "
    let out = '';
    while (pos < len) {
      const ch = raw[pos];
      if (ch === '"') {
        pos++;
        return out;
      }
      if (ch === '\\') {
        pos++;
        if (pos >= len) throw new AppError(400, 'BAD_REQUEST', false, 'Malformed JSON string');
        const esc = raw[pos];
        if (esc === 'u') {
          const hex = raw.slice(pos + 1, pos + 5);
          if (!/^[0-9a-fA-F]{4}$/.test(hex)) throw new AppError(400, 'BAD_REQUEST', false, 'Invalid unicode escape');
          out += String.fromCharCode(parseInt(hex, 16));
          pos += 5;
        } else {
          const map: Record<string, string> = { '"': '"', '\\': '\\', '/': '/', b: '\b', f: '\f', n: '\n', r: '\r', t: '\t' };
          out += map[esc] ?? esc;
          pos++;
        }
      } else {
        out += ch;
        pos++;
      }
    }
    throw new AppError(400, 'BAD_REQUEST', false, 'Unterminated JSON string');
  }

  function checkValue(): void {
    skipWs();
    if (pos >= len) throw new AppError(400, 'BAD_REQUEST', false, 'Unexpected end of JSON');
    const ch = raw[pos];
    if (ch === '{') {
      pos++;
      skipWs();
      const keys = new Set<string>();
      if (raw[pos] === '}') {
        pos++;
        return;
      }
      while (true) {
        skipWs();
        if (raw[pos] !== '"') throw new AppError(400, 'BAD_REQUEST', false, 'Expected object key');
        const k = readString();
        if (keys.has(k)) {
          throw new AppError(400, 'BAD_REQUEST', false, `Duplicate JSON key: ${k}`);
        }
        keys.add(k);
        skipWs();
        if (raw[pos] !== ':') throw new AppError(400, 'BAD_REQUEST', false, 'Expected colon');
        pos++;
        checkValue();
        skipWs();
        if (raw[pos] === ',') {
          pos++;
        } else if (raw[pos] === '}') {
          pos++;
          return;
        } else {
          throw new AppError(400, 'BAD_REQUEST', false, 'Malformed JSON object');
        }
      }
    } else if (ch === '[') {
      pos++;
      skipWs();
      if (raw[pos] === ']') {
        pos++;
        return;
      }
      while (true) {
        checkValue();
        skipWs();
        if (raw[pos] === ',') {
          pos++;
        } else if (raw[pos] === ']') {
          pos++;
          return;
        } else {
          throw new AppError(400, 'BAD_REQUEST', false, 'Malformed JSON array');
        }
      }
    } else if (ch === '"') {
      readString();
    } else {
      // number, true, false, null
      const start = pos;
      while (pos < len && !',]} \t\n\r'.includes(raw[pos])) {
        pos++;
      }
      if (pos === start) throw new AppError(400, 'BAD_REQUEST', false, 'Invalid JSON token');
    }
  }

  try {
    checkValue();
    skipWs();
    if (pos !== len) {
      throw new AppError(400, 'BAD_REQUEST', false, 'Trailing characters after JSON');
    }
    return JSON.parse(raw);
  } catch (e) {
    if (e instanceof AppError) throw e;
    throw new AppError(400, 'BAD_REQUEST', false, 'Malformed JSON');
  }
}

export function validateSignedDeviceProof(raw: unknown): SignedDeviceProof {
  const obj = assertPlainObject(raw, 'proof');
  assertAllowedKeys(obj, ['challengeId', 'nonce', 'deviceKeyId', 'bodyHash', 'signature'], 'proof');
  return {
    challengeId: assertUuidV4(obj.challengeId, 'proof.challengeId'),
    nonce: assertBase64Url(obj.nonce, 'proof.nonce'),
    deviceKeyId: assertSha256Hex(obj.deviceKeyId, 'proof.deviceKeyId'),
    bodyHash: assertSha256Hex(obj.bodyHash, 'proof.bodyHash'),
    signature: assertBase64Url(obj.signature, 'proof.signature')
  };
}

export function validateChallengeAction(val: unknown): ChallengeAction {
  if (val !== 'REGISTER' && val !== 'UPLOAD_BATCH' && val !== 'DELETE' && val !== 'ROTATE_RECOVERY') {
    throw new AppError(400, 'BAD_REQUEST', false, 'Invalid challenge action');
  }
  return val;
}

export function validateBackupEnvelope(raw: unknown, expectedMissionId: string): BackupEnvelopeV1 {
  const obj = assertPlainObject(raw, 'BackupEnvelopeV1');
  assertAllowedKeys(obj, ['header', 'ciphertext', 'signature'], 'BackupEnvelopeV1');

  const envelopeBytes = Buffer.byteLength(JSON.stringify(obj), 'utf8');
  if (envelopeBytes > LIMITS.bytes.envelopeMax) {
    throw new AppError(413, 'PAYLOAD_TOO_LARGE', false, `Envelope exceeds ${LIMITS.bytes.envelopeMax} bytes`);
  }

  const hObj = assertPlainObject(obj.header, 'BackupHeaderV1');
  assertAllowedKeys(
    hObj,
    ['v', 'missionId', 'seq', 'eventId', 'prevHash', 'authorKeyId', 'cloudAllowed', 'expiresAt', 'recoveryDomain'],
    'BackupHeaderV1'
  );

  if (hObj.v !== 1) {
    throw new AppError(422, 'VALIDATION_FAILED', false, 'Unsupported envelope version');
  }
  const missionId = assertUuidV4(hObj.missionId, 'header.missionId');
  if (missionId !== expectedMissionId) {
    throw new AppError(422, 'VALIDATION_FAILED', false, 'Envelope missionId mismatch');
  }
  if (typeof hObj.seq !== 'number' || !Number.isInteger(hObj.seq) || hObj.seq < 1 || hObj.seq > LIMITS.counts.cloudMissionMaxEvents) {
    throw new AppError(422, 'VALIDATION_FAILED', false, 'Invalid header.seq');
  }
  const eventId = assertUuidV4(hObj.eventId, 'header.eventId');
  let prevHash: string | null = null;
  if (hObj.prevHash !== null) {
    prevHash = assertSha256Hex(hObj.prevHash, 'header.prevHash');
  }
  const authorKeyId = assertSha256Hex(hObj.authorKeyId, 'header.authorKeyId');
  if (hObj.cloudAllowed !== true) {
    throw new AppError(422, 'VALIDATION_FAILED', false, 'cloudAllowed must be true');
  }
  const expiresAt = assertUnixSeconds(hObj.expiresAt, 'header.expiresAt');
  if (hObj.recoveryDomain !== LIMITS.recoveryDomain) {
    throw new AppError(422, 'VALIDATION_FAILED', false, 'Invalid recoveryDomain');
  }

  const header: BackupHeaderV1 = {
    v: 1,
    missionId,
    seq: hObj.seq,
    eventId,
    prevHash,
    authorKeyId,
    cloudAllowed: true,
    expiresAt,
    recoveryDomain: 'route-v1'
  };

  return {
    header,
    ciphertext: assertBase64Url(obj.ciphertext, 'ciphertext'),
    signature: assertBase64Url(obj.signature, 'signature')
  };
}
