'use strict';

const crypto = require('crypto');

const PREFIX = 'DW1';

function getActiveKey() {
  const keyId = (process.env.RECORD_SIGNING_KEY_ID || 'k1').trim();
  const secret = process.env.RECORD_SIGNING_SECRET || '';
  if (!secret || secret.length < 16) {
    throw new Error('RECORD_SIGNING_SECRET must be set (min 16 characters).');
  }
  return { keyId, secret };
}

function getSecretByKeyId(keyId) {
  const activeKeyId = (process.env.RECORD_SIGNING_KEY_ID || 'k1').trim();
  if (keyId === activeKeyId) {
    return process.env.RECORD_SIGNING_SECRET || null;
  }
  if (process.env.RECORD_SIGNING_PREVIOUS_SECRETS) {
    try {
      const map = JSON.parse(process.env.RECORD_SIGNING_PREVIOUS_SECRETS);
      if (map && typeof map[keyId] === 'string' && map[keyId].length >= 16) {
        return map[keyId];
      }
    } catch (_) {
      return null;
    }
  }
  return null;
}

function canonicalize(obj) {
  if (obj === null || typeof obj !== 'object') {
    return JSON.stringify(obj);
  }
  if (Array.isArray(obj)) {
    return '[' + obj.map(canonicalize).join(',') + ']';
  }
  const keys = Object.keys(obj).sort();
  return '{' + keys.map((k) => JSON.stringify(k) + ':' + canonicalize(obj[k])).join(',') + '}';
}

function signPayload(recordFields) {
  const { keyId, secret } = getActiveKey();
  const canonicalJson = canonicalize(recordFields);
  const dataB64 = Buffer.from(canonicalJson, 'utf8').toString('base64url');
  const signingInput = `${PREFIX}:${keyId}:${dataB64}`;
  const sigB64 = crypto
    .createHmac('sha256', secret)
    .update(signingInput, 'utf8')
    .digest('base64url');
  return `${signingInput}:${sigB64}`;
}

function verifyPayload(payload) {
  if (typeof payload !== 'string') {
    return { valid: false, reason: 'INVALID_FORMAT' };
  }
  const parts = payload.trim().split(':');
  if (parts.length !== 4 || parts[0] !== PREFIX) {
    return { valid: false, reason: 'INVALID_FORMAT' };
  }
  const [, keyId, dataB64, sigB64] = parts;
  const secret = getSecretByKeyId(keyId);
  if (!secret) {
    return { valid: false, reason: 'UNKNOWN_KEY_ID', keyId };
  }
  const signingInput = `${PREFIX}:${keyId}:${dataB64}`;
  const expectedSig = crypto
    .createHmac('sha256', secret)
    .update(signingInput, 'utf8')
    .digest();

  let providedSig;
  try {
    providedSig = Buffer.from(sigB64, 'base64url');
  } catch (_) {
    return { valid: false, reason: 'INVALID_SIGNATURE_ENCODING', keyId };
  }

  if (
    expectedSig.length !== providedSig.length ||
    !crypto.timingSafeEqual(expectedSig, providedSig)
  ) {
    return { valid: false, reason: 'SIGNATURE_MISMATCH', keyId };
  }

  try {
    const decoded = JSON.parse(Buffer.from(dataB64, 'base64url').toString('utf8'));
    return { valid: true, keyId, record: decoded };
  } catch (_) {
    return { valid: false, reason: 'INVALID_PAYLOAD_JSON', keyId };
  }
}

module.exports = {
  PREFIX,
  canonicalize,
  signPayload,
  verifyPayload
};
