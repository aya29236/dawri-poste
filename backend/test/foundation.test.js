'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');

process.env.RECORD_SIGNING_KEY_ID = 'k1';
process.env.RECORD_SIGNING_SECRET = 'test-secret-value-at-least-32-chars-long';
process.env.RECORD_SIGNING_PREVIOUS_SECRETS = JSON.stringify({
  k0: 'old-retired-secret-value-32-chars-long'
});

const { signPayload, verifyPayload } = require('../lib/signingService');
const { computeEffectiveStatus, getWindowStartEpoch10s, getTunisDateKey } = require('../lib/timeUtils');

test('HMAC signing round-trip and tampering detection', () => {
  const payload = signPayload({
    referenceCode: 'REF-1001',
    branchId: 'demo-tunis-centre',
    outcome: 'COMPLETED',
    endedAtMs: 1700000000000
  });
  assert.ok(payload.startsWith('DW1:k1:'));

  const ok = verifyPayload(payload);
  assert.equal(ok.valid, true);
  assert.equal(ok.keyId, 'k1');
  assert.equal(ok.record.referenceCode, 'REF-1001');

  const tampered = payload.slice(0, -2) + (payload.endsWith('AA') ? 'BB' : 'AA');
  const bad = verifyPayload(tampered);
  assert.equal(bad.valid, false);
  assert.equal(bad.reason, 'SIGNATURE_MISMATCH');
});

test('HMAC verification rejects malformed strings', () => {
  assert.equal(verifyPayload('INVALID').valid, false);
  assert.equal(verifyPayload('').valid, false);
  assert.equal(verifyPayload('DW1:unknown:abc:def').reason, 'UNKNOWN_KEY_ID');
});

test('Stale service status turns UNCONFIRMED after 30 minutes', () => {
  const now = 2_000_000_000;
  assert.equal(computeEffectiveStatus('AVAILABLE', now - 29 * 60_000, 30, now), 'AVAILABLE');
  assert.equal(computeEffectiveStatus('AVAILABLE', now - 31 * 60_000, 30, now), 'UNCONFIRMED');
  assert.equal(computeEffectiveStatus('LIMITED', null, 30, now), 'UNCONFIRMED');
});

test('10-second window bucket and Africa/Tunis date key', () => {
  assert.equal(getWindowStartEpoch10s(19_999), 1);
  assert.equal(getWindowStartEpoch10s(20_000), 2);
  assert.match(getTunisDateKey(Date.UTC(2026, 11, 18, 22, 0, 0)), /^\d{4}-\d{2}-\d{2}$/);
});
