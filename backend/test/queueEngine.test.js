'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');

process.env.RECORD_SIGNING_KEY_ID = 'k1';
process.env.RECORD_SIGNING_SECRET = 'phase4-test-signing-secret-32-chars-minimum';

const {
  DEFAULT_RULES,
  orderQueueEntries,
  sanitizeQueueEntry,
  parseBranchQr,
  validateCheckInGps,
  computeCheckInDeadlineMs,
  computeFreshResumeDeadlineMs,
  computeEstimatedWaitSeconds,
  computeRollingAverageSeconds,
  buildSignedServiceRecord,
  evaluateSweep
} = require('../lib/queueEngine');
const { verifyPayload } = require('../lib/signingService');

test('10-second window ordering: nearer passes first ONLY within same window; unknown distance last', () => {
  const ordered = orderQueueEntries([
    { ticketId: 't1', code: 'P-001', status: 'WAITING', windowStartEpoch10s: 100, joinDistanceMeters: 1500, joinedAtMs: 1_000_000, ticketNumber: 1 },
    { ticketId: 't2', code: 'P-002', status: 'WAITING', windowStartEpoch10s: 100, joinDistanceMeters: 300, joinedAtMs: 1_000_500, ticketNumber: 2 },
    { ticketId: 't3', code: 'P-003', status: 'WAITING', windowStartEpoch10s: 100, joinDistanceMeters: null, joinedAtMs: 1_000_100, ticketNumber: 3 },
    { ticketId: 't4', code: 'P-004', status: 'WAITING', windowStartEpoch10s: 101, joinDistanceMeters: 10, joinedAtMs: 1_010_000, ticketNumber: 4 }
  ]);

  assert.deepEqual(ordered.map((e) => e.ticketId), ['t2', 't1', 't3', 't4']);
  assert.deepEqual(ordered.map((e) => e.position), [1, 2, 3, 4]);
  assert.deepEqual(ordered.map((e) => e.peopleAhead), [0, 1, 2, 3]);
});

test('Preemption lock: WAITING tickets never overtake locked active states', () => {
  const ordered = orderQueueEntries([
    { ticketId: 'wait-early', code: 'P-002', status: 'WAITING', windowStartEpoch10s: 50, joinDistanceMeters: 5, joinedAtMs: 500_000, ticketNumber: 2 },
    { ticketId: 'arr-req', code: 'P-005', status: 'ARRIVAL_REQUIRED', windowStartEpoch10s: 90, position: 3, ticketNumber: 5 },
    { ticketId: 'checked', code: 'P-004', status: 'CHECKED_IN', windowStartEpoch10s: 80, position: 2, ticketNumber: 4 },
    { ticketId: 'called', code: 'P-003', status: 'CALLED', windowStartEpoch10s: 70, position: 1, ticketNumber: 3 },
    { ticketId: 'serving', code: 'P-001', status: 'IN_SERVICE', windowStartEpoch10s: 60, position: 1, ticketNumber: 1 }
  ]);

  assert.deepEqual(
    ordered.map((e) => e.ticketId),
    ['serving', 'called', 'checked', 'arr-req', 'wait-early']
  );
});

test('Interrupted ticket retains original priority key and gets fresh resume deadline', () => {
  const ordered = orderQueueEntries([
    { ticketId: 'newcomer', code: 'P-010', status: 'WAITING', windowStartEpoch10s: 200, joinDistanceMeters: 50, joinedAtMs: 2_000_000, ticketNumber: 10 },
    {
      ticketId: 'resumed',
      code: 'P-003',
      status: 'WAITING',
      windowStartEpoch10s: 210,
      joinDistanceMeters: 800,
      joinedAtMs: 2_100_000,
      ticketNumber: 3,
      interruptedOriginalKey: { windowStartEpoch10s: 150, joinDistanceMeters: 900, joinedAtMs: 1_500_000 }
    }
  ]);
  assert.equal(ordered[0].ticketId, 'resumed');

  const now = 5_000_000;
  const freshDeadline = computeFreshResumeDeadlineMs({ nowMs: now, distanceMeters: 2000, rules: DEFAULT_RULES });
  assert.ok(freshDeadline > now + 5 * 60_000);
});

test('Sanitized queue entry strips ownerUid, name, phone, and user coordinates', () => {
  const clean = sanitizeQueueEntry({
    ticketId: 't1',
    ownerUid: 'SECRET_UID',
    displayName: 'Amira',
    phone: '+21612345678',
    joinDistanceMeters: 420,
    lat: 36.8,
    lng: 10.18,
    code: 'P-001',
    status: 'WAITING',
    position: 1,
    peopleAhead: 0,
    windowStartEpoch10s: 100,
    ticketNumber: 1,
    joinedAtMs: 1_000_000
  });
  assert.equal('ownerUid' in clean, false);
  assert.equal('displayName' in clean, false);
  assert.equal('phone' in clean, false);
  assert.equal('joinDistanceMeters' in clean, false);
  assert.equal('lat' in clean, false);
  assert.equal('lng' in clean, false);
  assert.equal(clean.code, 'P-001');
});

test('Check-in validation rejects invalid QR, mock GPS, poor accuracy, stale fix, and out-of-radius (120 m)', () => {
  assert.equal(parseBranchQr('BAD_QR'), null);
  assert.deepEqual(parseBranchQr('DAWRI:v3:demo-tunis-centre:xyzToken'), {
    version: 3,
    branchId: 'demo-tunis-centre',
    token: 'xyzToken'
  });

  const now = 1_700_000_000_000;
  const branchLat = 36.8002;
  const branchLng = 10.1815;

  assert.equal(
    validateCheckInGps({ lat: branchLat, lng: branchLng, accuracyMeters: 15, isMock: true, fixTimestampMs: now }, branchLat, branchLng, 120, DEFAULT_RULES, now).code,
    'MOCK_LOCATION_DETECTED'
  );
  assert.equal(
    validateCheckInGps({ lat: branchLat, lng: branchLng, accuracyMeters: 150, isMock: false, fixTimestampMs: now }, branchLat, branchLng, 120, DEFAULT_RULES, now).code,
    'LOW_GPS_ACCURACY'
  );
  assert.equal(
    validateCheckInGps({ lat: branchLat, lng: branchLng, accuracyMeters: 0, isMock: false, fixTimestampMs: now }, branchLat, branchLng, 120, DEFAULT_RULES, now).code,
    'LOW_GPS_ACCURACY'
  );
  assert.equal(
    validateCheckInGps({ lat: branchLat, lng: branchLng, accuracyMeters: 15, isMock: false, fixTimestampMs: now - 120_000 }, branchLat, branchLng, 120, DEFAULT_RULES, now).code,
    'STALE_GPS_FIX'
  );
  assert.equal(
    validateCheckInGps({ lat: 36.8050, lng: 10.1815, accuracyMeters: 15, isMock: false, fixTimestampMs: now }, branchLat, branchLng, 120, DEFAULT_RULES, now).code,
    'OUT_OF_RADIUS'
  );
  assert.equal(
    validateCheckInGps({ lat: branchLat + 0.0003, lng: branchLng, accuracyMeters: 15, isMock: false, fixTimestampMs: now }, branchLat, branchLng, 120, DEFAULT_RULES, now).ok,
    true
  );
});

test('Lazy sweep expires NO_SHOW and 2-min recalls, respects extensionUntilMs, promotes WAITING, and raises 10-min idle incident', () => {
  const now = 10_000_000;
  const result = evaluateSweep({
    entries: [
      { ticketId: 'exp-recall', code: 'P-001', status: 'CALLED', position: 1, recallDeadlineAtMs: now - 1000, windowStartEpoch10s: 1, joinedAtMs: now - 600_000 },
      { ticketId: 'exp-checkin', code: 'P-002', status: 'ARRIVAL_REQUIRED', position: 2, checkInDeadlineAtMs: now - 500, extensionUntilMs: null, windowStartEpoch10s: 2, joinedAtMs: now - 600_000 },
      { ticketId: 'extended-safe', code: 'P-003', status: 'ARRIVAL_REQUIRED', position: 3, checkInDeadlineAtMs: now - 500, extensionUntilMs: now + 300_000, windowStartEpoch10s: 3, joinedAtMs: now - 600_000 },
      { ticketId: 'checked-idle', code: 'P-004', status: 'CHECKED_IN', position: 4, checkedInAtMs: now - 11 * 60_000, windowStartEpoch10s: 4, joinedAtMs: now - 15 * 60_000 },
      { ticketId: 'wait-promote', code: 'P-005', status: 'WAITING', windowStartEpoch10s: 5, joinedAtMs: now - 60_000, joinDistanceMeters: 500 }
    ],
    activeCounters: 1,
    avgDurationSeconds: 300,
    lastServiceStartedAtMs: now - 12 * 60_000,
    lastIdleIncidentAtMs: 0,
    rules: DEFAULT_RULES,
    nowMs: now
  });

  assert.deepEqual(result.expiredNoShows.map((e) => e.ticketId), ['exp-recall', 'exp-checkin']);
  assert.equal(result.expiredNoShows[0].reason, 'RECALL_TIMEOUT');
  assert.equal(result.expiredNoShows[1].reason, 'CHECKIN_DEADLINE_EXPIRED');
  assert.equal(result.promotedToArrival.some((e) => e.ticketId === 'wait-promote'), true);
  assert.equal(result.shouldRaiseIdleIncident, true);
  assert.equal(result.entries.some((e) => e.ticketId === 'extended-safe'), true);
});

test('Estimated wait, rolling average (last 20), and check-in deadline math', () => {
  const durations = Array.from({ length: 25 }, (_, i) => (i < 5 ? 600 : 200));
  assert.equal(computeRollingAverageSeconds(durations, 300), 200);
  assert.equal(computeRollingAverageSeconds([], 360), 360);

  assert.equal(
    computeEstimatedWaitSeconds({ peopleAhead: 4, activeCounters: 2, avgDurationSeconds: 300, remainingCurrentServiceSeconds: 60 }),
    660
  );

  const deadline = computeCheckInDeadlineMs({ noticeAtMs: 1_000_000, joinedAtMs: 900_000, distanceMeters: null, rules: DEFAULT_RULES });
  // Unknown location travel fallback = 20m + 5m grace from join = 25m
  assert.equal(deadline, 900_000 + 25 * 60_000);
});

test('Signed service record verifies cleanly with HMAC-SHA256', () => {
  const rec = buildSignedServiceRecord({
    ticket: {
      ticketId: 'tk-1',
      ownerUid: 'u-1',
      branchId: 'demo-tunis-centre',
      serviceId: 'parcels',
      dateKey: '2026-12-19',
      code: 'P-007',
      joinedAtMs: 1_700_000_000_000,
      checkedInAtMs: 1_700_000_100_000,
      calledAtMs: 1_700_000_200_000,
      serviceStartedAtMs: 1_700_000_250_000,
      counterId: 'Counter 2'
    },
    branchName: '[DEMO] Centre-Ville Tunis',
    serviceName: 'Parcels & Registered Mail',
    outcome: 'COMPLETED',
    endedAtMs: 1_700_000_500_000
  });

  const verified = verifyPayload(rec.signedPayload);
  assert.equal(verified.valid, true);
  assert.equal(verified.record.ticketCode, 'P-007');
  assert.equal(verified.record.outcome, 'COMPLETED');
  assert.equal(verified.record.referenceCode, rec.referenceCode);
});
