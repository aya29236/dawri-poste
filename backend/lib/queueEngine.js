'use strict';

const crypto = require('crypto');
const { ApiError } = require('./errors');
const { readJoinRateLimitInTx, writeJoinRateLimitInTx } = require('./rateLimiter');
const { signPayload } = require('./signingService');
const {
  getTunisDateKey,
  getWindowStartEpoch10s,
  isBranchOpenNow,
  computeEffectiveStatus
} = require('./timeUtils');

function getDb() {
  return require('./firebaseAdmin').getDb();
}

function sendUserNotification(uid, payload) {
  return require('./notificationService').sendUserNotification(uid, payload);
}

const DEFAULT_RULES = {
  windowSeconds: 10,
  travelSpeedKmh: 20,
  unknownTravelMinutes: 20,
  noticeAheadCount: 2,
  noticeWaitMinutes: 10,
  arrivalGraceMinutes: 5,
  recallMinutes: 2,
  staleMinutes: 30,
  idleIncidentMinutes: 10,
  maxActiveTicketsPerUser: 2,
  extensionMinMinutes: 5,
  extensionMaxMinutes: 15,
  maxGpsAccuracyMeters: 75,
  maxGpsAgeSeconds: 60,
  joinRateLimitPerMin: 5
};

const ACTIVE_STATUSES = [
  'WAITING',
  'ARRIVAL_REQUIRED',
  'CHECKED_IN',
  'CALLED',
  'IN_SERVICE',
  'INTERRUPTED'
];

const EARTH_RADIUS_METERS = 6_371_000;

function haversineMeters(lat1, lng1, lat2, lng2) {
  const toRad = (d) => (d * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) *
    Math.sin(dLng / 2) * Math.sin(dLng / 2);
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return EARTH_RADIUS_METERS * c;
}

function estimateTravelMinutes(distanceMeters, rules = DEFAULT_RULES) {
  if (typeof distanceMeters !== 'number' || !Number.isFinite(distanceMeters) || distanceMeters < 0) {
    return rules.unknownTravelMinutes;
  }
  const speedMPerMin = (rules.travelSpeedKmh * 1000) / 60;
  return Math.max(1, Math.ceil(distanceMeters / speedMPerMin));
}

function computeCheckInDeadlineMs({ noticeAtMs, joinedAtMs, distanceMeters, rules = DEFAULT_RULES }) {
  const graceMs = rules.arrivalGraceMinutes * 60_000;
  const travelMs = estimateTravelMinutes(distanceMeters, rules) * 60_000;
  return Math.max(noticeAtMs + graceMs, joinedAtMs + travelMs + graceMs);
}

function computeFreshResumeDeadlineMs({ nowMs, distanceMeters, rules = DEFAULT_RULES }) {
  const graceMs = rules.arrivalGraceMinutes * 60_000;
  const travelMs = estimateTravelMinutes(distanceMeters, rules) * 60_000;
  return Math.max(nowMs + graceMs, nowMs + travelMs + graceMs);
}

function computeEstimatedWaitSeconds({
  peopleAhead,
  activeCounters,
  avgDurationSeconds,
  remainingCurrentServiceSeconds = 0
}) {
  const counters = Math.max(1, Number(activeCounters) || 1);
  const avg = Math.max(30, Number(avgDurationSeconds) || 300);
  const ahead = Math.max(0, Number(peopleAhead) || 0);
  return Math.max(0, Math.round(remainingCurrentServiceSeconds + (ahead / counters) * avg));
}

function computeRollingAverageSeconds(recentDurations, defaultDurationSeconds) {
  const valid = Array.isArray(recentDurations)
    ? recentDurations.filter((n) => typeof n === 'number' && Number.isFinite(n) && n >= 15 && n <= 7200)
    : [];
  if (valid.length === 0) {
    return Math.max(30, Number(defaultDurationSeconds) || 300);
  }
  const slice = valid.slice(-20);
  const sum = slice.reduce((acc, n) => acc + n, 0);
  return Math.round(sum / slice.length);
}

/**
 * Pure comparator enforcing the exact DAWRI POSTE priority rule:
 * 1) 10-second join window ASC (nobody overtakes an earlier window)
 * 2) shorter distance ASC within the same 10-second window (unknown = Infinity)
 * 3) exact server joinedAtMs ASC
 * 4) ticketNumber ASC
 * Interrupted tickets keep their original interruptedOriginalKey so they resume ahead of newer joins.
 */
function compareWaitingEntries(a, b) {
  const keyA = a.interruptedOriginalKey || a;
  const keyB = b.interruptedOriginalKey || b;

  const wA = Number(keyA.windowStartEpoch10s || 0);
  const wB = Number(keyB.windowStartEpoch10s || 0);
  if (wA !== wB) return wA - wB;

  const dA =
    typeof keyA.joinDistanceMeters === 'number' && Number.isFinite(keyA.joinDistanceMeters)
      ? keyA.joinDistanceMeters
      : Number.POSITIVE_INFINITY;
  const dB =
    typeof keyB.joinDistanceMeters === 'number' && Number.isFinite(keyB.joinDistanceMeters)
      ? keyB.joinDistanceMeters
      : Number.POSITIVE_INFINITY;
  if (dA !== dB) return dA - dB;

  const tA = Number(keyA.joinedAtMs || 0);
  const tB = Number(keyB.joinedAtMs || 0);
  if (tA !== tB) return tA - tB;

  return Number(a.ticketNumber || 0) - Number(b.ticketNumber || 0);
}

/**
 * Preemption lock: ONLY WAITING entries are sorted by window/distance.
 * IN_SERVICE, CALLED, CHECKED_IN, and ARRIVAL_REQUIRED stay strictly locked ahead.
 */
function orderQueueEntries(entries) {
  const locked = [];
  const waiting = [];
  for (const e of entries) {
    if (e.status === 'WAITING') {
      waiting.push(e);
    } else if (
      e.status === 'IN_SERVICE' ||
      e.status === 'CALLED' ||
      e.status === 'CHECKED_IN' ||
      e.status === 'ARRIVAL_REQUIRED'
    ) {
      locked.push(e);
    }
  }
  const rank = { IN_SERVICE: 0, CALLED: 1, CHECKED_IN: 2, ARRIVAL_REQUIRED: 3 };
  locked.sort((a, b) => {
    const rDiff = (rank[a.status] ?? 9) - (rank[b.status] ?? 9);
    if (rDiff !== 0) return rDiff;
    return Number(a.position || 0) - Number(b.position || 0);
  });
  waiting.sort(compareWaitingEntries);

  const combined = [...locked, ...waiting];
  return combined.map((entry, idx) => ({
    ...entry,
    position: idx + 1,
    peopleAhead: idx
  }));
}

/**
 * Strips all PII — zero ownerUid, zero name/phone, zero user coordinates.
 */
function sanitizeQueueEntry(entry) {
  return {
    ticketId: entry.ticketId,
    code: entry.code,
    status: entry.status,
    position: entry.position,
    peopleAhead: entry.peopleAhead,
    counterId: entry.counterId || null,
    windowStartEpoch10s: entry.windowStartEpoch10s,
    ticketNumber: entry.ticketNumber,
    noticeAtMs: entry.noticeAtMs || null,
    checkInDeadlineAtMs: entry.checkInDeadlineAtMs || null,
    recallDeadlineAtMs: entry.recallDeadlineAtMs || null,
    extensionUntilMs: entry.extensionUntilMs || null,
    serviceStartedAtMs: entry.serviceStartedAtMs || null,
    joinedAtMs: entry.joinedAtMs,
    interruptedOriginalKey: entry.interruptedOriginalKey || null
  };
}

function parseBranchQr(raw) {
  if (typeof raw !== 'string') {
    return null;
  }
  const parts = raw.trim().split(':');
  if (parts.length !== 4 || parts[0] !== 'DAWRI' || !/^v\d+$/.test(parts[1])) {
    return null;
  }
  const version = Number(parts[1].slice(1));
  if (!Number.isInteger(version) || version <= 0 || !parts[2] || !parts[3]) {
    return null;
  }
  return { version, branchId: parts[2], token: parts[3] };
}

/**
 * Strictly validates check-in GPS quality before checking radius.
 * Refuses mock locations, poor accuracy (> maxGpsAccuracyMeters), or stale fixes (> maxGpsAgeSeconds).
 */
function validateCheckInGps(gps, branchLat, branchLng, radiusMeters, rules = DEFAULT_RULES, nowMs = Date.now()) {
  if (!gps || typeof gps !== 'object') {
    return { ok: false, code: 'MISSING_LOCATION', message: 'Location fix is required for check-in.' };
  }
  if (gps.isMock === true) {
    return { ok: false, code: 'MOCK_LOCATION_DETECTED', message: 'Mock or simulated location is not allowed for check-in.' };
  }
  const lat = Number(gps.lat);
  const lng = Number(gps.lng);
  if (!Number.isFinite(lat) || !Number.isFinite(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
    return { ok: false, code: 'INVALID_LOCATION', message: 'Invalid GPS coordinates.' };
  }
  const accuracy = Number(gps.accuracyMeters);
  if (!Number.isFinite(accuracy) || accuracy <= 0) {
    return {
      ok: false,
      code: 'LOW_GPS_ACCURACY',
      message: 'GPS accuracy unavailable. Move near a window or outdoors and retry.'
    };
  }
  if (accuracy > rules.maxGpsAccuracyMeters) {
    return {
      ok: false,
      code: 'LOW_GPS_ACCURACY',
      message: `GPS accuracy too low (${Math.round(accuracy)} m > ${rules.maxGpsAccuracyMeters} m). Please retry with a clearer GPS signal.`
    };
  }
  if (gps.fixTimestampMs !== undefined && gps.fixTimestampMs !== null) {
    const ageMs = nowMs - Number(gps.fixTimestampMs);
    if (!Number.isFinite(ageMs) || ageMs < -30_000 || ageMs > rules.maxGpsAgeSeconds * 1000) {
      return {
        ok: false,
        code: 'STALE_GPS_FIX',
        message: 'GPS location fix is too old. Please refresh your location and retry.'
      };
    }
  }
  const distanceMeters = haversineMeters(lat, lng, branchLat, branchLng);
  if (distanceMeters > radiusMeters) {
    return {
      ok: false,
      code: 'OUT_OF_RADIUS',
      distanceMeters: Math.round(distanceMeters),
      message: `You are ${Math.round(distanceMeters)} m away (allowed radius: ${radiusMeters} m).`
    };
  }
  return { ok: true, distanceMeters: Math.round(distanceMeters) };
}

function buildQueueDocId(branchId, serviceId, dateKey) {
  return `${branchId}_${serviceId}_${dateKey}`;
}

function formatTicketCode(prefix, number) {
  return `${prefix}-${String(number).padStart(3, '0')}`;
}

function buildSignedServiceRecord({
  ticket,
  branchName,
  serviceName,
  outcome,
  failureReason = null,
  counterId = null,
  endedAtMs
}) {
  const referenceCode = `DWP-${ticket.dateKey.replace(/-/g, '')}-${ticket.code}-${crypto
    .randomBytes(2)
    .toString('hex')
    .toUpperCase()}`;

  const coreFields = {
    referenceCode,
    branchId: ticket.branchId,
    branchName: branchName || ticket.branchId,
    serviceId: ticket.serviceId,
    serviceName: serviceName || ticket.serviceId,
    ticketId: ticket.ticketId,
    ticketCode: ticket.code,
    outcome,
    counterId: counterId || ticket.counterId || null,
    failureReason: failureReason || null,
    joinedAtMs: ticket.joinedAtMs,
    checkedInAtMs: ticket.checkedInAtMs || null,
    calledAtMs: ticket.calledAtMs || null,
    startedAtMs: ticket.serviceStartedAtMs || null,
    endedAtMs
  };

  const signedPayload = signPayload(coreFields);
  return {
    ownerUid: ticket.ownerUid,
    ...coreFields,
    signedPayload
  };
}

async function loadQueueRules(db) {
  try {
    const snap = await db.collection('config').doc('queueRules').get();
    if (!snap.exists) {
      return { ...DEFAULT_RULES };
    }
    return { ...DEFAULT_RULES, ...snap.data() };
  } catch (_) {
    return { ...DEFAULT_RULES };
  }
}

function computeQueueRemainingCurrentSeconds(entries, avgSec, nowMs) {
  const inService = entries.filter((e) => e.status === 'IN_SERVICE');
  if (inService.length === 0) return 0;
  let minRemaining = avgSec;
  for (const e of inService) {
    const elapsedSec = e.serviceStartedAtMs ? Math.max(0, (nowMs - e.serviceStartedAtMs) / 1000) : 0;
    const rem = Math.max(0, avgSec - elapsedSec);
    if (rem < minRemaining) minRemaining = rem;
  }
  return Math.round(minRemaining);
}

/**
 * Pure lazy-sweep evaluation over a queue's entries:
 * - Expires ARRIVAL_REQUIRED past checkInDeadlineAtMs (and past extensionUntilMs) -> NO_SHOW
 * - Expires CALLED with recallDeadlineAtMs past due -> NO_SHOW
 * - Promotes WAITING entries to ARRIVAL_REQUIRED when <= noticeAheadCount or ETA <= noticeWaitMinutes
 * - Detects 10-min idle condition (checked-in customers waiting, zero IN_SERVICE starts for >= 10 min)
 */
function evaluateSweep({
  entries,
  activeCounters,
  avgDurationSeconds,
  lastServiceStartedAtMs,
  lastIdleIncidentAtMs,
  rules = DEFAULT_RULES,
  nowMs = Date.now()
}) {
  const kept = [];
  const expiredNoShows = [];
  const promotedToArrival = [];
  const remainingCurrentSec = computeQueueRemainingCurrentSeconds(entries, avgDurationSeconds, nowMs);

  const ordered = orderQueueEntries(entries);
  for (const entry of ordered) {
    if (entry.status === 'CALLED' && entry.recallDeadlineAtMs && nowMs >= entry.recallDeadlineAtMs) {
      expiredNoShows.push({ ...entry, reason: 'RECALL_TIMEOUT' });
      continue;
    }
    if (entry.status === 'ARRIVAL_REQUIRED') {
      const effectiveDeadline = Math.max(
        entry.checkInDeadlineAtMs || 0,
        entry.extensionUntilMs || 0
      );
      if (effectiveDeadline > 0 && nowMs >= effectiveDeadline) {
        expiredNoShows.push({ ...entry, reason: 'CHECKIN_DEADLINE_EXPIRED' });
        continue;
      }
    }
    kept.push({ ...entry });
  }

  const reordered = orderQueueEntries(kept);
  for (let i = 0; i < reordered.length; i++) {
    const entry = reordered[i];
    if (entry.status !== 'WAITING') continue;
    if (entry.extensionUntilMs && nowMs < entry.extensionUntilMs) continue;

    const etaSec = computeEstimatedWaitSeconds({
      peopleAhead: entry.peopleAhead,
      activeCounters,
      avgDurationSeconds,
      remainingCurrentServiceSeconds: remainingCurrentSec
    });
    const shouldNotify =
      entry.peopleAhead <= rules.noticeAheadCount || etaSec <= rules.noticeWaitMinutes * 60;

    if (shouldNotify) {
      const noticeAtMs = entry.noticeAtMs || nowMs;
      const checkInDeadlineAtMs = computeCheckInDeadlineMs({
        noticeAtMs,
        joinedAtMs: entry.joinedAtMs,
        distanceMeters: entry.joinDistanceMeters,
        rules
      });
      entry.status = 'ARRIVAL_REQUIRED';
      entry.noticeAtMs = noticeAtMs;
      entry.checkInDeadlineAtMs = checkInDeadlineAtMs;
      promotedToArrival.push({ ...entry, etaSec });
    }
  }

  const finalEntries = orderQueueEntries(reordered);

  const hasCheckedIn = finalEntries.some((e) => e.status === 'CHECKED_IN');
  const hasInService = finalEntries.some((e) => e.status === 'IN_SERVICE');
  const oldestCheckedInMs = finalEntries
    .filter((e) => e.status === 'CHECKED_IN')
    .reduce((min, e) => Math.min(min, e.checkedInAtMs || e.joinedAtMs || nowMs), Number.POSITIVE_INFINITY);
  const idleRefMs = Math.max(lastServiceStartedAtMs || 0, oldestCheckedInMs === Number.POSITIVE_INFINITY ? 0 : oldestCheckedInMs);
  const idleThresholdMs = rules.idleIncidentMinutes * 60_000;
  const incidentCooldownOk = !lastIdleIncidentAtMs || nowMs - lastIdleIncidentAtMs >= idleThresholdMs;
  const shouldRaiseIdleIncident =
    hasCheckedIn && !hasInService && idleRefMs > 0 && nowMs - idleRefMs >= idleThresholdMs && incidentCooldownOk;

  return {
    entries: finalEntries,
    expiredNoShows,
    promotedToArrival,
    shouldRaiseIdleIncident
  };
}

/**
 * Applies lazy sweep inside a Firestore transaction and returns follow-up notification jobs.
 */
async function applySweepInTx(tx, db, queueRef, queueData, rules, nowMs) {
  const rawEntries = Array.isArray(queueData.entries) ? queueData.entries : [];
  const avgSec = queueData.rollingAvgSeconds || 300;
  const activeCounters = queueData.activeCounters || 1;

  const sweep = evaluateSweep({
    entries: rawEntries,
    activeCounters,
    avgDurationSeconds: avgSec,
    lastServiceStartedAtMs: queueData.lastServiceStartedAtMs || 0,
    lastIdleIncidentAtMs: queueData.lastIdleIncidentAtMs || 0,
    rules,
    nowMs
  });

  // Execute ALL Firestore reads before ANY writes inside the transaction
  const expiredPairs = await Promise.all(
    sweep.expiredNoShows.map(async (exp) => {
      const ticketRef = db.collection('tickets').doc(exp.ticketId);
      const ticketSnap = await tx.get(ticketRef);
      return { exp, ticketRef, ticketSnap };
    })
  );
  const promotedPairs = await Promise.all(
    sweep.promotedToArrival.map(async (prom) => {
      const ticketRef = db.collection('tickets').doc(prom.ticketId);
      const ticketSnap = await tx.get(ticketRef);
      return { prom, ticketRef, ticketSnap };
    })
  );

  const notifications = [];
  for (const { exp, ticketRef, ticketSnap } of expiredPairs) {
    if (ticketSnap.exists) {
      const t = ticketSnap.data();
      if (ACTIVE_STATUSES.includes(t.status)) {
        tx.update(ticketRef, {
          status: 'NO_SHOW',
          recallDeadlineAtMs: null,
          failureReason: exp.reason,
          updatedAtMs: nowMs
        });
        tx.set(ticketRef.collection('events').doc(), {
          type: 'NO_SHOW',
          actorRole: 'system',
          atMs: nowMs,
          reason: exp.reason
        });
        notifications.push({
          uid: t.ownerUid,
          title: 'Ticket marked No-Show',
          body: `Ticket ${t.code} expired (${exp.reason}).`,
          type: 'QUEUE',
          ticketId: exp.ticketId
        });
      }
    }
  }

  for (const { prom, ticketRef, ticketSnap } of promotedPairs) {
    if (ticketSnap.exists) {
      const t = ticketSnap.data();
      if (t.status === 'WAITING') {
        tx.update(ticketRef, {
          status: 'ARRIVAL_REQUIRED',
          noticeAtMs: prom.noticeAtMs,
          checkInDeadlineAtMs: prom.checkInDeadlineAtMs,
          updatedAtMs: nowMs
        });
        tx.set(ticketRef.collection('events').doc(), {
          type: 'ARRIVAL_REQUIRED',
          actorRole: 'system',
          atMs: nowMs,
          reason: 'Turn approaching — please check in at branch QR'
        });
        notifications.push({
          uid: t.ownerUid,
          title: 'Time to head in!',
          body: `Ticket ${t.code}: ${prom.peopleAhead} ahead (~${Math.max(1, Math.round(prom.etaSec / 60))} min). Check in before deadline.`,
          type: 'QUEUE',
          ticketId: prom.ticketId
        });
      }
    }
  }

  if (sweep.shouldRaiseIdleIncident) {
    tx.set(db.collection('incidents').doc(), {
      type: 'IDLE_10M',
      branchId: queueData.branchId,
      serviceId: queueData.serviceId,
      severity: 'HIGH',
      message: `Checked-in customers waited >= ${rules.idleIncidentMinutes} min with no service started.`,
      createdAtMs: nowMs,
      resolved: false
    });
  }

  return {
    entries: sweep.entries,
    lastIdleIncidentAtMs: sweep.shouldRaiseIdleIncident ? nowMs : (queueData.lastIdleIncidentAtMs || 0),
    expiredCount: sweep.expiredNoShows.length,
    promotedCount: sweep.promotedToArrival.length,
    idleIncidentCreated: sweep.shouldRaiseIdleIncident,
    notifications
  };
}

async function flushNotifications(list) {
  for (const n of list) {
    try {
      await sendUserNotification(n.uid, n);
    } catch (err) {
      console.error('[NOTIFY_FLUSH_ERROR]', err.message);
    }
  }
}

async function joinTicket({ user, body, requestId }) {
  const db = getDb();
  const nowMs = Date.now();
  const rules = await loadQueueRules(db);
  const branchId = String(body.branchId || '').trim();
  const serviceId = String(body.serviceId || '').trim();
  if (!branchId || !serviceId) {
    throw new ApiError(400, 'INVALID_INPUT', 'branchId and serviceId are required.');
  }

  // Idempotency replay check before transaction
  const existingByReq = await db
    .collection('tickets')
    .where('ownerUid', '==', user.uid)
    .where('requestId', '==', requestId)
    .limit(1)
    .get();
  if (!existingByReq.empty) {
    const doc = existingByReq.docs[0];
    return { replayed: true, ticketId: doc.id, ...doc.data() };
  }

  const branchRef = db.collection('branches').doc(branchId);
  const serviceRef = branchRef.collection('services').doc(serviceId);
  const dateKey = getTunisDateKey(nowMs);
  const queueId = buildQueueDocId(branchId, serviceId, dateKey);
  const queueRef = db.collection('queues').doc(queueId);

  let resultPayload;
  let pendingNotifications = [];

  await db.runTransaction(async (tx) => {
    // Perform ALL reads first (rate limit + branch + service + queue + active tickets)
    const [rateLimitState, branchSnap, serviceSnap, queueSnap, userActiveSnap] = await Promise.all([
      readJoinRateLimitInTx(tx, db, user.uid, rules.joinRateLimitPerMin, nowMs),
      tx.get(branchRef),
      tx.get(serviceRef),
      tx.get(queueRef),
      tx.get(
        db
          .collection('tickets')
          .where('ownerUid', '==', user.uid)
          .where('status', 'in', ACTIVE_STATUSES)
          .limit(5)
      )
    ]);

    if (!branchSnap.exists || branchSnap.data().active === false) {
      throw new ApiError(404, 'BRANCH_UNAVAILABLE', 'This branch is not active.');
    }
    const branch = branchSnap.data();
    if (!isBranchOpenNow(branch.openingHours, nowMs)) {
      throw new ApiError(400, 'BRANCH_CLOSED', 'This branch is currently closed.');
    }

    if (!serviceSnap.exists) {
      throw new ApiError(404, 'SERVICE_NOT_FOUND', 'Service not found at this branch.');
    }
    const service = serviceSnap.data();
    const effectiveStatus = computeEffectiveStatus(
      service.status,
      service.lastConfirmedAtMs,
      rules.staleMinutes,
      nowMs
    );
    if (effectiveStatus !== 'AVAILABLE' && effectiveStatus !== 'LIMITED') {
      throw new ApiError(
        409,
        'SERVICE_NOT_AVAILABLE',
        effectiveStatus === 'UNCONFIRMED'
          ? 'Service availability is stale (> 30 min) and cannot accept new tickets.'
          : 'Service is currently unavailable.'
      );
    }

    const activeDocs = userActiveSnap.docs.map((d) => d.data());
    if (activeDocs.length >= rules.maxActiveTicketsPerUser) {
      throw new ApiError(
        409,
        'MAX_ACTIVE_TICKETS',
        `You already have ${activeDocs.length} active tickets (max ${rules.maxActiveTicketsPerUser}).`
      );
    }
    if (activeDocs.some((t) => t.branchId === branchId && t.serviceId === serviceId)) {
      throw new ApiError(
        409,
        'DUPLICATE_ACTIVE_SERVICE',
        'You already have an active ticket for this service.'
      );
    }

    const queueData = queueSnap.exists
      ? queueSnap.data()
      : {
          branchId,
          serviceId,
          dateKey,
          state: 'OPEN',
          lastNumber: 0,
          activeCounters: service.activeCounters || 1,
          recentDurations: [],
          rollingAvgSeconds: service.avgDurationSeconds || service.defaultDurationSeconds || 300,
          lastServiceStartedAtMs: 0,
          lastIdleIncidentAtMs: 0,
          entries: []
        };

    const swept = await applySweepInTx(tx, db, queueRef, queueData, rules, nowMs);
    pendingNotifications = swept.notifications;

    // Optional join coordinates (used ONLY for 10s window distance tie-break; ignored if mock)
    let joinDistanceMeters = null;
    let joinLocationKnown = false;
    if (body.location && body.location.isMock !== true) {
      const lat = Number(body.location.lat);
      const lng = Number(body.location.lng);
      const acc = Number(body.location.accuracyMeters);
      if (
        Number.isFinite(lat) &&
        Number.isFinite(lng) &&
        (!Number.isFinite(acc) || acc <= rules.maxGpsAccuracyMeters * 2)
      ) {
        joinDistanceMeters = Math.round(haversineMeters(lat, lng, branch.lat, branch.lng));
        joinLocationKnown = true;
      }
    }

    const nextNumber = Number(queueData.lastNumber || 0) + 1;
    const prefix = service.ticketPrefix || 'T';
    const code = formatTicketCode(prefix, nextNumber);
    const windowStartEpoch10s = getWindowStartEpoch10s(nowMs);
    const ticketRef = db.collection('tickets').doc();

    const newEntry = {
      ticketId: ticketRef.id,
      code,
      status: 'WAITING',
      ticketNumber: nextNumber,
      windowStartEpoch10s,
      joinDistanceMeters,
      joinedAtMs: nowMs,
      position: 0,
      peopleAhead: 0,
      counterId: null,
      noticeAtMs: null,
      checkInDeadlineAtMs: null,
      recallDeadlineAtMs: null,
      extensionUntilMs: null,
      serviceStartedAtMs: null,
      interruptedOriginalKey: null
    };

    const updatedOrdered = orderQueueEntries([...swept.entries, newEntry]);
    const myEntry = updatedOrdered.find((e) => e.ticketId === ticketRef.id);
    const avgSec = queueData.rollingAvgSeconds || service.defaultDurationSeconds || 300;
    const remainingCurrent = computeQueueRemainingCurrentSeconds(updatedOrdered, avgSec, nowMs);
    const etaSec = computeEstimatedWaitSeconds({
      peopleAhead: myEntry.peopleAhead,
      activeCounters: queueData.activeCounters || service.activeCounters || 1,
      avgDurationSeconds: avgSec,
      remainingCurrentServiceSeconds: remainingCurrent
    });

    let initialStatus = 'WAITING';
    let noticeAtMs = null;
    let checkInDeadlineAtMs = null;
    if (myEntry.peopleAhead <= rules.noticeAheadCount || etaSec <= rules.noticeWaitMinutes * 60) {
      initialStatus = 'ARRIVAL_REQUIRED';
      noticeAtMs = nowMs;
      checkInDeadlineAtMs = computeCheckInDeadlineMs({
        noticeAtMs,
        joinedAtMs: nowMs,
        distanceMeters: joinDistanceMeters,
        rules
      });
      myEntry.status = initialStatus;
      myEntry.noticeAtMs = noticeAtMs;
      myEntry.checkInDeadlineAtMs = checkInDeadlineAtMs;
    }

    const sanitizedEntries = updatedOrdered.map(sanitizeQueueEntry);
    // Write rate limit only after all reads (including applySweepInTx reads) have completed
    writeJoinRateLimitInTx(tx, rateLimitState);
    tx.set(queueRef, {
      branchId,
      serviceId,
      dateKey,
      state: 'OPEN',
      lastNumber: nextNumber,
      activeCounters: service.activeCounters || queueData.activeCounters || 1,
      recentDurations: queueData.recentDurations || [],
      rollingAvgSeconds: avgSec,
      lastServiceStartedAtMs: queueData.lastServiceStartedAtMs || 0,
      lastIdleIncidentAtMs: swept.lastIdleIncidentAtMs,
      entries: sanitizedEntries,
      updatedAtMs: nowMs
    });

    const ticketDoc = {
      ownerUid: user.uid,
      branchId,
      branchName: branch.name,
      serviceId,
      serviceName: service.name,
      dateKey,
      queueId,
      code,
      ticketNumber: nextNumber,
      status: initialStatus,
      queuePosition: myEntry.position,
      peopleAhead: myEntry.peopleAhead,
      peopleAheadAtJoin: myEntry.peopleAhead,
      progressBaselineAhead: myEntry.peopleAhead,
      estimatedWaitSeconds: etaSec,
      joinedAtMs: nowMs,
      windowStartEpoch10s,
      joinDistanceMeters,
      joinLocationKnown,
      noticeAtMs,
      checkInDeadlineAtMs,
      recallDeadlineAtMs: null,
      extensionUsed: false,
      extensionUntilMs: null,
      counterId: null,
      requestId,
      updatedAtMs: nowMs
    };

    tx.set(ticketRef, ticketDoc);
    tx.set(ticketRef.collection('events').doc(), {
      type: 'JOINED',
      actorRole: user.role,
      atMs: nowMs,
      reason: `Joined window ${windowStartEpoch10s}`
    });

    resultPayload = { ticketId: ticketRef.id, ...ticketDoc };
  });

  await flushNotifications(pendingNotifications);
  return resultPayload;
}

async function checkInTicket({ user, body, requestId }) {
  const db = getDb();
  const nowMs = Date.now();
  const rules = await loadQueueRules(db);
  const ticketId = String(body.ticketId || '').trim();
  const qrRaw = String(body.qrPayload || '').trim();

  if (!ticketId) {
    throw new ApiError(400, 'INVALID_INPUT', 'ticketId is required.');
  }
  const parsedQr = parseBranchQr(qrRaw);
  if (!parsedQr) {
    throw new ApiError(400, 'INVALID_QR', 'Malformed branch QR code.');
  }

  const ticketRef = db.collection('tickets').doc(ticketId);
  let out;
  let pendingNotifications = [];

  await db.runTransaction(async (tx) => {
    const ticketSnap = await tx.get(ticketRef);
    if (!ticketSnap.exists) {
      throw new ApiError(404, 'TICKET_NOT_FOUND', 'Ticket not found.');
    }
    const ticket = ticketSnap.data();
    if (ticket.ownerUid !== user.uid && user.role !== 'admin') {
      throw new ApiError(403, 'FORBIDDEN', 'Only the ticket owner can check in.');
    }
    if (ticket.status === 'CHECKED_IN') {
      out = { replayed: true, ticketId, ...ticket };
      return;
    }
    if (ticket.status !== 'WAITING' && ticket.status !== 'ARRIVAL_REQUIRED') {
      throw new ApiError(409, 'INVALID_STATE', `Cannot check in from state ${ticket.status}.`);
    }
    if (parsedQr.branchId !== ticket.branchId) {
      tx.set(db.collection('auditLogs').doc(), {
        action: 'CHECKIN_REJECTED_WRONG_BRANCH',
        actorUid: user.uid,
        actorRole: user.role,
        targetType: 'ticket',
        targetId: ticketId,
        reason: `Scanned branch ${parsedQr.branchId} for ticket at ${ticket.branchId}`,
        requestId,
        atMs: nowMs
      });
      throw new ApiError(400, 'WRONG_BRANCH', 'This QR code belongs to a different branch.');
    }

    const [branchSnap, secretSnap, queueSnap] = await Promise.all([
      tx.get(db.collection('branches').doc(ticket.branchId)),
      tx.get(db.collection('branchSecrets').doc(ticket.branchId)),
      tx.get(db.collection('queues').doc(ticket.queueId))
    ]);

    if (!branchSnap.exists || !secretSnap.exists || !queueSnap.exists) {
      throw new ApiError(404, 'BRANCH_NOT_FOUND', 'Branch, secret, or queue missing.');
    }
    const branch = branchSnap.data();
    const secret = secretSnap.data();
    if (parsedQr.version !== Number(secret.version || 1) || parsedQr.token !== secret.qrToken) {
      throw new ApiError(400, 'EXPIRED_QR', 'This branch QR code has been rotated or expired.');
    }

    const gpsCheck = validateCheckInGps(
      body.location,
      branch.lat,
      branch.lng,
      branch.checkInRadiusMeters || 120,
      rules,
      nowMs
    );
    if (!gpsCheck.ok) {
      if (gpsCheck.code === 'MOCK_LOCATION_DETECTED') {
        tx.set(db.collection('incidents').doc(), {
          type: 'MOCK_LOCATION',
          branchId: ticket.branchId,
          serviceId: ticket.serviceId,
          severity: 'MEDIUM',
          message: 'Check-in rejected due to simulated/mock GPS detection.',
          createdAtMs: nowMs,
          resolved: false
        });
      }
      tx.set(db.collection('auditLogs').doc(), {
        action: `CHECKIN_REJECTED_${gpsCheck.code}`,
        actorUid: user.uid,
        actorRole: user.role,
        targetType: 'ticket',
        targetId: ticketId,
        reason: gpsCheck.message,
        requestId,
        atMs: nowMs
      });
      throw new ApiError(400, gpsCheck.code, gpsCheck.message);
    }

    const queueData = queueSnap.data();
    const swept = await applySweepInTx(tx, db, queueSnap.ref, queueData, rules, nowMs);
    pendingNotifications = swept.notifications;

    const target = swept.entries.find((e) => e.ticketId === ticketId);
    if (!target) {
      throw new ApiError(409, 'TICKET_EXPIRED', 'Ticket is no longer active in the queue.');
    }
    target.status = 'CHECKED_IN';
    target.checkedInAtMs = nowMs;
    target.recallDeadlineAtMs = null;

    const finalEntries = orderQueueEntries(swept.entries).map(sanitizeQueueEntry);
    tx.update(queueSnap.ref, {
      entries: finalEntries,
      lastIdleIncidentAtMs: swept.lastIdleIncidentAtMs,
      updatedAtMs: nowMs
    });
    tx.update(ticketRef, {
      status: 'CHECKED_IN',
      checkedInAtMs: nowMs,
      recallDeadlineAtMs: null,
      updatedAtMs: nowMs
    });
    tx.set(ticketRef.collection('events').doc(), {
      type: 'CHECKED_IN',
      actorRole: user.role,
      atMs: nowMs,
      reason: 'QR + GPS verified within branch radius'
    });

    out = { ticketId, status: 'CHECKED_IN', checkedInAtMs: nowMs, code: ticket.code };
  });

  await flushNotifications(pendingNotifications);
  return out;
}

async function callNextTicket({ user, body }) {
  const db = getDb();
  const nowMs = Date.now();
  const rules = await loadQueueRules(db);
  const branchId = body.branchId || user.branchId;
  const serviceId = String(body.serviceId || '').trim();
  const counterId = String(body.counterId || 'Counter 1').trim().slice(0, 32);
  if (!branchId || !serviceId) {
    throw new ApiError(400, 'INVALID_INPUT', 'branchId and serviceId are required.');
  }

  const queueRef = db.collection('queues').doc(buildQueueDocId(branchId, serviceId, getTunisDateKey(nowMs)));
  let called = null;
  let pendingNotifications = [];

  await db.runTransaction(async (tx) => {
    const queueSnap = await tx.get(queueRef);
    if (!queueSnap.exists) {
      throw new ApiError(404, 'QUEUE_EMPTY', 'No active queue for today.');
    }
    const queueData = queueSnap.data();
    const swept = await applySweepInTx(tx, db, queueRef, queueData, rules, nowMs);
    pendingNotifications = swept.notifications;

    // Server strictly picks the FIRST CHECKED_IN ticket — agent cannot supply a ticketId
    const nextEntry = swept.entries.find((e) => e.status === 'CHECKED_IN');
    if (!nextEntry) {
      tx.update(queueRef, {
        entries: swept.entries.map(sanitizeQueueEntry),
        lastIdleIncidentAtMs: swept.lastIdleIncidentAtMs,
        updatedAtMs: nowMs
      });
      throw new ApiError(409, 'NO_CHECKED_IN_CUSTOMERS', 'No checked-in customer is waiting right now.');
    }

    const ticketRef = db.collection('tickets').doc(nextEntry.ticketId);
    const ticketSnap = await tx.get(ticketRef);
    if (!ticketSnap.exists) {
      throw new ApiError(404, 'TICKET_NOT_FOUND', 'Next ticket document missing.');
    }
    const ticket = ticketSnap.data();

    nextEntry.status = 'CALLED';
    nextEntry.counterId = counterId;
    nextEntry.calledAtMs = nowMs;
    nextEntry.recallDeadlineAtMs = null;

    tx.update(queueRef, {
      entries: orderQueueEntries(swept.entries).map(sanitizeQueueEntry),
      lastIdleIncidentAtMs: swept.lastIdleIncidentAtMs,
      updatedAtMs: nowMs
    });
    tx.update(ticketRef, {
      status: 'CALLED',
      counterId,
      calledAtMs: nowMs,
      recallDeadlineAtMs: null,
      updatedAtMs: nowMs
    });
    tx.set(ticketRef.collection('events').doc(), {
      type: 'CALLED',
      actorRole: user.role,
      atMs: nowMs,
      reason: `Called to ${counterId}`
    });

    pendingNotifications.push({
      uid: ticket.ownerUid,
      title: 'Your turn!',
      body: `Ticket ${ticket.code} is called to ${counterId}.`,
      type: 'QUEUE',
      ticketId: nextEntry.ticketId
    });
    called = { ticketId: nextEntry.ticketId, code: ticket.code, counterId, status: 'CALLED' };
  });

  await flushNotifications(pendingNotifications);
  return called;
}

async function startService({ user, body }) {
  const db = getDb();
  const nowMs = Date.now();
  const rules = await loadQueueRules(db);
  const ticketId = String(body.ticketId || '').trim();
  if (!ticketId) {
    throw new ApiError(400, 'INVALID_INPUT', 'ticketId is required.');
  }

  const ticketRef = db.collection('tickets').doc(ticketId);
  let out;
  let pendingNotifications = [];

  await db.runTransaction(async (tx) => {
    const ticketSnap = await tx.get(ticketRef);
    if (!ticketSnap.exists) throw new ApiError(404, 'TICKET_NOT_FOUND', 'Ticket not found.');
    const ticket = ticketSnap.data();
    if (user.role === 'agent' && user.branchId !== ticket.branchId) {
      throw new ApiError(403, 'WRONG_BRANCH_CLAIM', 'Not assigned to this branch.');
    }
    if (ticket.status !== 'CALLED') {
      throw new ApiError(409, 'INVALID_STATE', `Cannot start service from state ${ticket.status}.`);
    }

    const queueRef = db.collection('queues').doc(ticket.queueId);
    const queueSnap = await tx.get(queueRef);
    const queueData = queueSnap.data();
    const swept = await applySweepInTx(tx, db, queueRef, queueData, rules, nowMs);
    pendingNotifications = swept.notifications;

    const entry = swept.entries.find((e) => e.ticketId === ticketId);
    if (entry) {
      entry.status = 'IN_SERVICE';
      entry.serviceStartedAtMs = nowMs;
      entry.recallDeadlineAtMs = null;
    }

    tx.update(queueRef, {
      entries: orderQueueEntries(swept.entries).map(sanitizeQueueEntry),
      lastServiceStartedAtMs: nowMs,
      lastIdleIncidentAtMs: swept.lastIdleIncidentAtMs,
      updatedAtMs: nowMs
    });
    tx.update(ticketRef, {
      status: 'IN_SERVICE',
      serviceStartedAtMs: nowMs,
      recallDeadlineAtMs: null,
      updatedAtMs: nowMs
    });
    tx.set(ticketRef.collection('events').doc(), {
      type: 'IN_SERVICE',
      actorRole: user.role,
      atMs: nowMs,
      reason: 'Service started'
    });

    out = { ticketId, code: ticket.code, status: 'IN_SERVICE', serviceStartedAtMs: nowMs };
  });

  await flushNotifications(pendingNotifications);
  return out;
}

async function completeService({ user, body }) {
  const db = getDb();
  const nowMs = Date.now();
  const rules = await loadQueueRules(db);
  const ticketId = String(body.ticketId || '').trim();
  const outcome = String(body.outcome || 'COMPLETED').toUpperCase();
  const reason = typeof body.reason === 'string' ? body.reason.trim().slice(0, 240) : '';

  if (!ticketId || !['COMPLETED', 'FAILED'].includes(outcome)) {
    throw new ApiError(400, 'INVALID_INPUT', "ticketId and outcome ('COMPLETED' | 'FAILED') required.");
  }
  if (outcome === 'FAILED' && reason.length < 3) {
    throw new ApiError(400, 'REASON_REQUIRED', 'A failure reason is required when outcome is FAILED.');
  }

  const ticketRef = db.collection('tickets').doc(ticketId);
  let out;
  let pendingNotifications = [];

  await db.runTransaction(async (tx) => {
    const ticketSnap = await tx.get(ticketRef);
    if (!ticketSnap.exists) throw new ApiError(404, 'TICKET_NOT_FOUND', 'Ticket not found.');
    const ticket = ticketSnap.data();
    if (user.role === 'agent' && user.branchId !== ticket.branchId) {
      throw new ApiError(403, 'WRONG_BRANCH_CLAIM', 'Not assigned to this branch.');
    }
    if (ticket.status !== 'IN_SERVICE') {
      throw new ApiError(409, 'INVALID_STATE', `Cannot finish service from state ${ticket.status}.`);
    }

    const queueRef = db.collection('queues').doc(ticket.queueId);
    const serviceRef = db.collection('branches').doc(ticket.branchId).collection('services').doc(ticket.serviceId);
    const [queueSnap, serviceSnap] = await Promise.all([tx.get(queueRef), tx.get(serviceRef)]);
    const queueData = queueSnap.data();
    const swept = await applySweepInTx(tx, db, queueRef, queueData, rules, nowMs);
    pendingNotifications = swept.notifications;

    const remainingEntries = swept.entries.filter((e) => e.ticketId !== ticketId);
    const recent = Array.isArray(queueData.recentDurations) ? [...queueData.recentDurations] : [];
    if (outcome === 'COMPLETED' && ticket.serviceStartedAtMs) {
      const dur = Math.round((nowMs - ticket.serviceStartedAtMs) / 1000);
      if (dur >= 15 && dur <= 7200) {
        recent.push(dur);
      }
    }
    const trimmedRecent = recent.slice(-20);
    const rollingAvgSeconds = computeRollingAverageSeconds(
      trimmedRecent,
      serviceSnap.exists ? serviceSnap.data().defaultDurationSeconds : 300
    );

    const recordData = buildSignedServiceRecord({
      ticket: { ...ticket, ticketId },
      branchName: ticket.branchName,
      serviceName: ticket.serviceName,
      outcome,
      failureReason: outcome === 'FAILED' ? reason : null,
      counterId: ticket.counterId,
      endedAtMs: nowMs
    });
    const recordRef = db.collection('serviceRecords').doc();

    tx.set(recordRef, recordData);
    tx.update(queueRef, {
      entries: orderQueueEntries(remainingEntries).map(sanitizeQueueEntry),
      recentDurations: trimmedRecent,
      rollingAvgSeconds,
      lastIdleIncidentAtMs: swept.lastIdleIncidentAtMs,
      updatedAtMs: nowMs
    });
    tx.update(ticketRef, {
      status: outcome,
      failureReason: outcome === 'FAILED' ? reason : null,
      serviceRecordId: recordRef.id,
      endedAtMs: nowMs,
      updatedAtMs: nowMs
    });
    tx.set(ticketRef.collection('events').doc(), {
      type: outcome,
      actorRole: user.role,
      atMs: nowMs,
      reason: outcome === 'FAILED' ? reason : 'Completed successfully'
    });

    pendingNotifications.push({
      uid: ticket.ownerUid,
      title: outcome === 'COMPLETED' ? 'Service completed' : 'Service could not be completed',
      body:
        outcome === 'COMPLETED'
          ? `Your signed record for ${ticket.code} is ready.`
          : `Ticket ${ticket.code}: ${reason}`,
      type: 'QUEUE',
      ticketId
    });

    out = { ticketId, outcome, recordId: recordRef.id, referenceCode: recordData.referenceCode, signedPayload: recordData.signedPayload };
  });

  await flushNotifications(pendingNotifications);
  return out;
}

async function markAbsent({ user, body }) {
  const db = getDb();
  const nowMs = Date.now();
  const rules = await loadQueueRules(db);
  const ticketId = String(body.ticketId || '').trim();
  if (!ticketId) throw new ApiError(400, 'INVALID_INPUT', 'ticketId is required.');

  const ticketRef = db.collection('tickets').doc(ticketId);
  let out;
  let pendingNotifications = [];

  await db.runTransaction(async (tx) => {
    const ticketSnap = await tx.get(ticketRef);
    if (!ticketSnap.exists) throw new ApiError(404, 'TICKET_NOT_FOUND', 'Ticket not found.');
    const ticket = ticketSnap.data();
    if (user.role === 'agent' && user.branchId !== ticket.branchId) {
      throw new ApiError(403, 'WRONG_BRANCH_CLAIM', 'Not assigned to this branch.');
    }
    if (ticket.status !== 'CALLED') {
      throw new ApiError(409, 'INVALID_STATE', `Cannot mark absent from state ${ticket.status}.`);
    }

    const queueRef = db.collection('queues').doc(ticket.queueId);
    const queueSnap = await tx.get(queueRef);
    const swept = await applySweepInTx(tx, db, queueRef, queueSnap.data(), rules, nowMs);
    pendingNotifications = swept.notifications;

    // First press starts 2-minute recall deadline; second press after expiry confirms NO_SHOW
    if (!ticket.recallDeadlineAtMs) {
      const recallDeadlineAtMs = nowMs + rules.recallMinutes * 60_000;
      const entry = swept.entries.find((e) => e.ticketId === ticketId);
      if (entry) entry.recallDeadlineAtMs = recallDeadlineAtMs;

      tx.update(queueRef, {
        entries: orderQueueEntries(swept.entries).map(sanitizeQueueEntry),
        updatedAtMs: nowMs
      });
      tx.update(ticketRef, { recallDeadlineAtMs, updatedAtMs: nowMs });
      tx.set(ticketRef.collection('events').doc(), {
        type: 'RECALLED',
        actorRole: user.role,
        atMs: nowMs,
        reason: `Absent at counter — ${rules.recallMinutes}-min recall started`
      });
      pendingNotifications.push({
        uid: ticket.ownerUid,
        title: 'Recall — 2 minutes left!',
        body: `Please step up to ${ticket.counterId || 'the counter'} for ticket ${ticket.code}.`,
        type: 'QUEUE',
        ticketId
      });
      out = { ticketId, status: 'CALLED', recallDeadlineAtMs };
    } else if (nowMs >= ticket.recallDeadlineAtMs) {
      const remaining = swept.entries.filter((e) => e.ticketId !== ticketId);
      tx.update(queueRef, {
        entries: orderQueueEntries(remaining).map(sanitizeQueueEntry),
        updatedAtMs: nowMs
      });
      tx.update(ticketRef, {
        status: 'NO_SHOW',
        failureReason: 'ABSENT_AFTER_RECALL',
        updatedAtMs: nowMs
      });
      tx.set(ticketRef.collection('events').doc(), {
        type: 'NO_SHOW',
        actorRole: user.role,
        atMs: nowMs,
        reason: 'Absent after 2-minute recall'
      });
      out = { ticketId, status: 'NO_SHOW' };
    } else {
      throw new ApiError(409, 'RECALL_STILL_ACTIVE', 'Wait until the 2-minute recall timer expires.');
    }
  });

  await flushNotifications(pendingNotifications);
  return out;
}

async function extendTicket({ user, body }) {
  const db = getDb();
  const nowMs = Date.now();
  const rules = await loadQueueRules(db);
  const ticketId = String(body.ticketId || '').trim();
  const minutes = Math.round(Number(body.minutes));

  if (!ticketId || !Number.isFinite(minutes) || minutes < rules.extensionMinMinutes || minutes > rules.extensionMaxMinutes) {
    throw new ApiError(
      400,
      'INVALID_EXTENSION',
      `Extension must be between ${rules.extensionMinMinutes} and ${rules.extensionMaxMinutes} minutes.`
    );
  }

  const ticketRef = db.collection('tickets').doc(ticketId);
  let out;
  let pendingNotifications = [];

  await db.runTransaction(async (tx) => {
    const ticketSnap = await tx.get(ticketRef);
    if (!ticketSnap.exists) throw new ApiError(404, 'TICKET_NOT_FOUND', 'Ticket not found.');
    const ticket = ticketSnap.data();
    if (ticket.ownerUid !== user.uid) {
      throw new ApiError(403, 'FORBIDDEN', 'Only the ticket owner can extend.');
    }
    if (ticket.extensionUsed === true) {
      throw new ApiError(409, 'EXTENSION_ALREADY_USED', 'Each ticket can only be extended once.');
    }
    if (ticket.status !== 'WAITING' && ticket.status !== 'ARRIVAL_REQUIRED') {
      throw new ApiError(409, 'INVALID_STATE', `Cannot extend from state ${ticket.status}.`);
    }

    const queueRef = db.collection('queues').doc(ticket.queueId);
    const serviceRef = db.collection('branches').doc(ticket.branchId).collection('services').doc(ticket.serviceId);
    const [queueSnap, serviceSnap] = await Promise.all([tx.get(queueRef), tx.get(serviceRef)]);
    const queueData = queueSnap.data();
    const swept = await applySweepInTx(tx, db, queueRef, queueData, rules, nowMs);
    pendingNotifications = swept.notifications;

    const others = swept.entries.filter((e) => e.ticketId !== ticketId);
    const nextNumber = Number(queueData.lastNumber || 0) + 1;
    const prefix = serviceSnap.exists ? (serviceSnap.data().ticketPrefix || 'T') : 'T';
    const newCode = formatTicketCode(prefix, nextNumber);
    const extensionUntilMs = nowMs + minutes * 60_000;
    const maxExistingWindow = others.reduce(
      (max, e) => Math.max(max, Number(e.windowStartEpoch10s || 0)),
      getWindowStartEpoch10s(nowMs)
    );
    const windowStartEpoch10s = Math.max(maxExistingWindow + 1, getWindowStartEpoch10s(nowMs + 10_000));

    const movedEntry = {
      ticketId,
      code: newCode,
      status: 'WAITING',
      ticketNumber: nextNumber,
      windowStartEpoch10s,
      joinDistanceMeters: ticket.joinDistanceMeters,
      joinedAtMs: nowMs,
      position: 0,
      peopleAhead: 0,
      counterId: null,
      noticeAtMs: null,
      checkInDeadlineAtMs: null,
      recallDeadlineAtMs: null,
      extensionUntilMs,
      serviceStartedAtMs: null,
      interruptedOriginalKey: null
    };

    const reordered = orderQueueEntries([...others, movedEntry]);
    const mine = reordered.find((e) => e.ticketId === ticketId);

    tx.update(queueRef, {
      lastNumber: nextNumber,
      entries: reordered.map(sanitizeQueueEntry),
      updatedAtMs: nowMs
    });
    tx.update(ticketRef, {
      code: newCode,
      previousCode: ticket.code,
      ticketNumber: nextNumber,
      status: 'WAITING',
      extensionUsed: true,
      extensionUntilMs,
      checkInDeadlineAtMs: null,
      noticeAtMs: null,
      queuePosition: mine.position,
      peopleAhead: mine.peopleAhead,
      progressBaselineAhead: mine.peopleAhead, // resets ProgressBar baseline!
      updatedAtMs: nowMs
    });
    tx.set(ticketRef.collection('events').doc(), {
      type: 'EXTENDED',
      actorRole: user.role,
      atMs: nowMs,
      reason: `Extended +${minutes}m (reissued ${ticket.code} -> ${newCode})`
    });

    out = { ticketId, oldCode: ticket.code, code: newCode, extensionUntilMs, queuePosition: mine.position, peopleAhead: mine.peopleAhead };
  });

  await flushNotifications(pendingNotifications);
  return out;
}

async function cancelTicket({ user, body }) {
  const db = getDb();
  const nowMs = Date.now();
  const rules = await loadQueueRules(db);
  const ticketId = String(body.ticketId || '').trim();
  if (!ticketId) throw new ApiError(400, 'INVALID_INPUT', 'ticketId is required.');

  const ticketRef = db.collection('tickets').doc(ticketId);
  let out;
  let pendingNotifications = [];

  await db.runTransaction(async (tx) => {
    const ticketSnap = await tx.get(ticketRef);
    if (!ticketSnap.exists) throw new ApiError(404, 'TICKET_NOT_FOUND', 'Ticket not found.');
    const ticket = ticketSnap.data();
    if (ticket.ownerUid !== user.uid) {
      throw new ApiError(403, 'FORBIDDEN', 'Only the ticket owner can cancel.');
    }
    if (ticket.status === 'IN_SERVICE' || !ACTIVE_STATUSES.includes(ticket.status)) {
      throw new ApiError(409, 'INVALID_STATE', `Cannot cancel ticket in state ${ticket.status}.`);
    }

    const queueRef = db.collection('queues').doc(ticket.queueId);
    const queueSnap = await tx.get(queueRef);
    if (queueSnap.exists) {
      const swept = await applySweepInTx(tx, db, queueRef, queueSnap.data(), rules, nowMs);
      pendingNotifications = swept.notifications;
      const remaining = swept.entries.filter((e) => e.ticketId !== ticketId);
      tx.update(queueRef, {
        entries: orderQueueEntries(remaining).map(sanitizeQueueEntry),
        updatedAtMs: nowMs
      });
    }
    tx.update(ticketRef, { status: 'CANCELLED', endedAtMs: nowMs, updatedAtMs: nowMs });
    tx.set(ticketRef.collection('events').doc(), {
      type: 'CANCELLED',
      actorRole: user.role,
      atMs: nowMs,
      reason: 'Cancelled by customer'
    });
    out = { ticketId, status: 'CANCELLED' };
  });

  await flushNotifications(pendingNotifications);
  return out;
}

async function tickQueue({ body }) {
  const db = getDb();
  const nowMs = Date.now();
  const rules = await loadQueueRules(db);
  const queueId = String(body.queueId || '').trim();
  if (!queueId) {
    return { ok: true, skipped: true };
  }
  const queueRef = db.collection('queues').doc(queueId);
  let stats = { expiredCount: 0, promotedCount: 0, idleIncidentCreated: false };
  let pendingNotifications = [];

  await db.runTransaction(async (tx) => {
    const snap = await tx.get(queueRef);
    if (!snap.exists) return;
    const swept = await applySweepInTx(tx, db, queueRef, snap.data(), rules, nowMs);
    pendingNotifications = swept.notifications;
    stats = {
      expiredCount: swept.expiredCount,
      promotedCount: swept.promotedCount,
      idleIncidentCreated: swept.idleIncidentCreated
    };
    tx.update(queueRef, {
      entries: swept.entries.map(sanitizeQueueEntry),
      lastIdleIncidentAtMs: swept.lastIdleIncidentAtMs,
      updatedAtMs: nowMs
    });
  });

  await flushNotifications(pendingNotifications);
  return { ok: true, queueId, ...stats };
}

async function sweepAllActiveQueues() {
  const db = getDb();
  const nowMs = Date.now();
  const dateKey = getTunisDateKey(nowMs);
  const rules = await loadQueueRules(db);

  const snap = await db.collection('queues').where('dateKey', '==', dateKey).limit(50).get();
  let expiredTickets = 0;
  let promotedTickets = 0;
  let idleIncidentsCreated = 0;
  const allNotifications = [];

  for (const doc of snap.docs) {
    await db.runTransaction(async (tx) => {
      const qSnap = await tx.get(doc.ref);
      if (!qSnap.exists) return;
      const swept = await applySweepInTx(tx, db, doc.ref, qSnap.data(), rules, nowMs);
      expiredTickets += swept.expiredCount;
      promotedTickets += swept.promotedCount;
      if (swept.idleIncidentCreated) idleIncidentsCreated++;
      allNotifications.push(...swept.notifications);
      tx.update(doc.ref, {
        entries: swept.entries.map(sanitizeQueueEntry),
        lastIdleIncidentAtMs: swept.lastIdleIncidentAtMs,
        updatedAtMs: nowMs
      });
    });
  }

  await flushNotifications(allNotifications);
  return {
    ok: true,
    dateKey,
    sweptQueues: snap.size,
    expiredTickets,
    promotedTickets,
    idleIncidentsCreated
  };
}

module.exports = {
  DEFAULT_RULES,
  ACTIVE_STATUSES,
  haversineMeters,
  estimateTravelMinutes,
  computeCheckInDeadlineMs,
  computeFreshResumeDeadlineMs,
  computeEstimatedWaitSeconds,
  computeRollingAverageSeconds,
  compareWaitingEntries,
  orderQueueEntries,
  sanitizeQueueEntry,
  parseBranchQr,
  validateCheckInGps,
  buildSignedServiceRecord,
  evaluateSweep,
  joinTicket,
  checkInTicket,
  callNextTicket,
  startService,
  completeService,
  markAbsent,
  extendTicket,
  cancelTicket,
  tickQueue,
  sweepAllActiveQueues
};
