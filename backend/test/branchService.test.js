'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');

const {
  evaluateServiceStatusTransition,
  buildInterruptedPriorityKey
} = require('../lib/branchService');

test('Broken commitment detected when fresh AVAILABLE turns LIMITED or UNAVAILABLE', () => {
  const now = 5_000_000;
  const toRed = evaluateServiceStatusTransition({
    previousStatus: 'AVAILABLE',
    previousLastConfirmedAtMs: now - 5 * 60_000,
    newStatus: 'UNAVAILABLE',
    nowMs: now
  });
  assert.equal(toRed.brokenCommitment, true);
  assert.equal(toRed.shouldInterrupt, true);
  assert.equal(toRed.shouldResume, false);

  const toOrange = evaluateServiceStatusTransition({
    previousStatus: 'AVAILABLE',
    previousLastConfirmedAtMs: now - 5 * 60_000,
    newStatus: 'LIMITED',
    nowMs: now
  });
  assert.equal(toOrange.brokenCommitment, true);
  assert.equal(toOrange.shouldInterrupt, false);

  // Stale (>30m) AVAILABLE is effectively UNCONFIRMED — not a broken commitment
  const staleToRed = evaluateServiceStatusTransition({
    previousStatus: 'AVAILABLE',
    previousLastConfirmedAtMs: now - 45 * 60_000,
    newStatus: 'UNAVAILABLE',
    nowMs: now
  });
  assert.equal(staleToRed.brokenCommitment, false);
  assert.equal(staleToRed.shouldInterrupt, true);

  const resume = evaluateServiceStatusTransition({
    previousStatus: 'UNAVAILABLE',
    previousLastConfirmedAtMs: now - 10 * 60_000,
    newStatus: 'AVAILABLE',
    nowMs: now
  });
  assert.equal(resume.shouldResume, true);
  assert.equal(resume.brokenCommitment, false);
});

test('Interrupted priority key preserves original window/distance/join time', () => {
  const key = buildInterruptedPriorityKey({
    windowStartEpoch10s: 123,
    joinDistanceMeters: 420,
    joinedAtMs: 1_230_000
  });
  assert.deepEqual(key, {
    windowStartEpoch10s: 123,
    joinDistanceMeters: 420,
    joinedAtMs: 1_230_000
  });

  // Subsequent interruption keeps original key
  const existing = { windowStartEpoch10s: 99, joinDistanceMeters: 100, joinedAtMs: 990_000 };
  assert.deepEqual(
    buildInterruptedPriorityKey({ interruptedOriginalKey: existing, windowStartEpoch10s: 200 }),
    existing
  );
});
