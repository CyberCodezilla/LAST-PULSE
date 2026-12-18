import crypto from 'node:crypto';
import canonicalizeLib from 'canonicalize';

const canonicalizeFn = canonicalizeLib as unknown as (input: unknown) => string | undefined;

export function canonicalJson(value: unknown): string {
  const out = canonicalizeFn(value);
  if (out === undefined) {
    throw new Error('Cannot canonicalize undefined value');
  }
  return out;
}

export function sha256Hex(data: string | Uint8Array): string {
  return crypto.createHash('sha256').update(data).digest('hex');
}

export function base64UrlDecode(input: string): Buffer {
  if (!/^[A-Za-z0-9_-]+$/.test(input)) {
    throw new Error('Invalid base64url characters');
  }
  const padLen = (4 - (input.length % 4)) % 4;
  const padded = input + '='.repeat(padLen);
  return Buffer.from(padded.replace(/-/g, '+').replace(/_/g, '/'), 'base64');
}

export function base64UrlEncode(buf: Uint8Array): string {
  return Buffer.from(buf)
    .toString('base64')
    .replace(/\+/g, '-')
    .replace(/\//g, '_')
    .replace(/=+$/g, '');
}

/**
 * Verifies a P-256 DER SPKI public key encoded as unpadded base64url
 * and returns its lowercase SHA-256 hex fingerprint (deviceKeyId).
 */
export function parseAndHashP256Spki(spkiBase64Url: string): {
  keyObject: crypto.KeyObject;
  deviceKeyId: string;
} {
  const der = base64UrlDecode(spkiBase64Url);
  const keyObject = crypto.createPublicKey({
    key: der,
    format: 'der',
    type: 'spki'
  });
  if (keyObject.asymmetricKeyType !== 'ec') {
    throw new Error('Public key is not EC');
  }
  const details = keyObject.asymmetricKeyDetails;
  if (details?.namedCurve !== 'prime256v1') {
    throw new Error(`Unsupported EC curve: ${details?.namedCurve ?? 'unknown'}`);
  }
  return {
    keyObject,
    deviceKeyId: sha256Hex(der)
  };
}

/**
 * Verifies a SHA256withECDSA DER signature (unpadded base64url)
 * over the exact UTF-8 bytes of `canonicalUtf8`.
 */
export function verifyEcdsaP256Der(
  spkiBase64Url: string,
  canonicalUtf8: string,
  signatureDerBase64Url: string
): boolean {
  try {
    const { keyObject } = parseAndHashP256Spki(spkiBase64Url);
    const sig = base64UrlDecode(signatureDerBase64Url);
    return crypto.verify(
      'sha256',
      Buffer.from(canonicalUtf8, 'utf8'),
      { key: keyObject, dsaEncoding: 'der' },
      sig
    );
  } catch {
    return false;
  }
}

export interface SignedDeviceProofPayload {
  action: string;
  bodyHash: string;
  challengeId: string;
  deviceKeyId: string;
  expiresAt: number;
  missionId: string;
  nonce: string;
  sub: string;
}

export function buildDeviceProofCanonical(payload: SignedDeviceProofPayload): string {
  return canonicalJson({
    action: payload.action,
    bodyHash: payload.bodyHash,
    challengeId: payload.challengeId,
    deviceKeyId: payload.deviceKeyId,
    expiresAt: payload.expiresAt,
    missionId: payload.missionId,
    nonce: payload.nonce,
    sub: payload.sub
  });
}

export function buildBackupEnvelopeUnsignedCanonical(header: unknown, ciphertext: string): string {
  return canonicalJson({
    ciphertext,
    header
  });
}
