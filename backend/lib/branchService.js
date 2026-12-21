'use strict';

const { ApiError } = require('./errors');
const { getTunisDateKey, computeEffectiveStatus } = require('./timeUtils');
const {
  orderQueueEntries,
  sanitizeQueueEntry,
  computeFreshResumeDeadlineMs
} = require('./queueEngine');

function getDb() {
  return require('./firebaseAdmin').getDb();
}

function getFieldValue() {
  return require('./firebaseAdmin').FieldValue;
}

function sendUserNotification(uid, payload) {
  return require('./notificationService').sendUserNotification(uid, payload);
}

const VALID_STATUSES = new Set(['AVAILABLE', 'LIMITED', 'UNAVAILABLE', 'UNCONFIRMED']);

/**
 * Pure helper evaluating commitment transition and ticket interruption/resume rules.
 */
function evaluateServiceStatusTransition({
  previousStatus,
  previousLastConfirmedAtMs,
  newStatus,
  staleMinutes = 30,
  nowMs = Date.now()
}) {
  const prevEffective = computeEffectiveStatus(previousStatus, previousLastConfirmedAtMs, staleMinutes, nowMs);
  const brokenCommitment =
    prevEffective === 'AVAILABLE' && (newStatus === 'LIMITED' || newStatus === 'UNAVAILABLE');
  const shouldInterrupt = newStatus === 'UNAVAILABLE' && previousStatus !== 'UNAVAILABLE';
  const shouldResume =
    previousStatus === 'UNAVAILABLE' && (newStatus === 'AVAILABLE' || newStatus === 'LIMITED');

  return {
    prevEffective,
    brokenCommitment,
    shouldInterrupt,
    shouldResume
  };
}

function buildInterruptedPriorityKey(ticket) {
  if (ticket.interruptedOriginalKey) {
    return ticket.interruptedOriginalKey;
  }
  return {
    windowStartEpoch10s: Number(ticket.windowStartEpoch10s || 0),
    joinDistanceMeters:
      typeof ticket.joinDistanceMeters === 'number' && Number.isFinite(ticket.joinDistanceMeters)
        ? ticket.joinDistanceMeters
        : null,
    joinedAtMs: Number(ticket.joinedAtMs || 0)
  };
}

async function updateBranchServiceStatus({ user, body, requestId }) {
  const db = getDb();
  const FieldValue = getFieldValue();
  const nowMs = Date.now();
  const branchId = String(body.branchId || user.branchId || '').trim();
  const serviceId = String(body.serviceId || '').trim();
  const newStatus = String(body.status || '').trim().toUpperCase();

  if (!branchId || !serviceId || !VALID_STATUSES.has(newStatus) || newStatus === 'UNCONFIRMED') {
    throw new ApiError(
      400,
      'INVALID_INPUT',
      "branchId, serviceId, and status ('AVAILABLE' | 'LIMITED' | 'UNAVAILABLE') are required."
    );
  }

  let timelineSlots = [newStatus, newStatus, newStatus, newStatus];
  if (Array.isArray(body.timelineSlots) && body.timelineSlots.length === 4) {
    timelineSlots = body.timelineSlots.map((s) => {
      const upper = String(s || '').toUpperCase();
      return VALID_STATUSES.has(upper) && upper !== 'UNCONFIRMED' ? upper : newStatus;
    });
  }

  const branchRef = db.collection('branches').doc(branchId);
  const serviceRef = branchRef.collection('services').doc(serviceId);
  const dateKey = getTunisDateKey(nowMs);
  const queueRef = db.collection('queues').doc(`${branchId}_${serviceId}_${dateKey}`);

  let result;
  const notifyJobs = [];

  await db.runTransaction(async (tx) => {
    const [branchSnap, serviceSnap, queueSnap] = await Promise.all([
      tx.get(branchRef),
      tx.get(serviceRef),
      tx.get(queueRef)
    ]);

    if (!branchSnap.exists || !serviceSnap.exists) {
      throw new ApiError(404, 'NOT_FOUND', 'Branch or service not found.');
    }

    const service = serviceSnap.data();
    const transition = evaluateServiceStatusTransition({
      previousStatus: service.status || 'UNCONFIRMED',
      previousLastConfirmedAtMs: service.lastConfirmedAtMs || 0,
      newStatus,
      nowMs
    });

    const queueData = queueSnap.exists ? queueSnap.data() : null;
    const entries = queueData && Array.isArray(queueData.entries)
      ? queueData.entries.map((e) => ({ ...e }))
      : [];

    // Execute ALL Firestore reads before ANY writes in this transaction
    let interruptPairs = [];
    let resumePairs = [];
    if (queueData && transition.shouldInterrupt) {
      const targets = entries.filter(
        (e) => e.status === 'WAITING' || e.status === 'ARRIVAL_REQUIRED' || e.status === 'CHECKED_IN'
      );
      interruptPairs = await Promise.all(
        targets.map(async (e) => {
          const tRef = db.collection('tickets').doc(e.ticketId);
          const tSnap = await tx.get(tRef);
          return { e, tRef, tSnap };
        })
      );
    } else if (queueData && transition.shouldResume) {
      const targets = entries.filter((e) => e.status === 'INTERRUPTED');
      resumePairs = await Promise.all(
        targets.map(async (e) => {
          const tRef = db.collection('tickets').doc(e.ticketId);
          const tSnap = await tx.get(tRef);
          return { e, tRef, tSnap };
        })
      );
    }

    // Now perform ALL writes
    tx.update(serviceRef, {
      status: newStatus,
      timelineSlots,
      lastConfirmedAtMs: nowMs,
      updatedBy: user.uid
    });

    if (transition.brokenCommitment) {
      tx.update(branchRef, {
        interruptionCount30d: FieldValue.increment(1),
        updatedAtMs: nowMs
      });
      tx.set(db.collection('incidents').doc(), {
        type: 'BROKEN_COMMITMENT',
        branchId,
        serviceId,
        severity: 'HIGH',
        message: `Service '${service.name || serviceId}' shifted from AVAILABLE to ${newStatus} inside the 2-hour window.`,
        reportedBy: user.uid,
        createdAtMs: nowMs,
        resolved: false
      });
    }

    let interruptedCount = 0;
    let resumedCount = 0;

    if (queueData && transition.shouldInterrupt) {
      for (const { e, tRef, tSnap } of interruptPairs) {
        if (!tSnap.exists) continue;
        const t = tSnap.data();
        const originalKey = buildInterruptedPriorityKey(t);
        e.status = 'INTERRUPTED';
        e.interruptedOriginalKey = originalKey;
        e.checkInDeadlineAtMs = null;
        tx.update(tRef, {
          status: 'INTERRUPTED',
          interruptedOriginalKey: originalKey,
          checkInDeadlineAtMs: null,
          updatedAtMs: nowMs
        });
        tx.set(tRef.collection('events').doc(), {
          type: 'INTERRUPTED',
          actorRole: user.role,
          atMs: nowMs,
          reason: `Service became ${newStatus}; original priority preserved`
        });
        notifyJobs.push({
          uid: t.ownerUid,
          title: 'Service temporarily unavailable',
          body: `Your place for ${t.code} (${service.name || serviceId}) is saved while the service is down.`,
          type: 'SERVICE',
          ticketId: e.ticketId
        });
        interruptedCount++;
      }
      tx.update(queueRef, {
        state: 'INTERRUPTED',
        entries: entries.map(sanitizeQueueEntry),
        updatedAtMs: nowMs
      });
    } else if (queueData && transition.shouldResume) {
      for (const { e, tRef, tSnap } of resumePairs) {
        if (!tSnap.exists) continue;
        const t = tSnap.data();
        const freshDeadline = computeFreshResumeDeadlineMs({
          nowMs,
          distanceMeters: t.joinDistanceMeters
        });
        e.status = 'WAITING';
        e.checkInDeadlineAtMs = freshDeadline;
        e.noticeAtMs = null;
        tx.update(tRef, {
          status: 'WAITING',
          checkInDeadlineAtMs: freshDeadline,
          noticeAtMs: null,
          updatedAtMs: nowMs
        });
        tx.set(tRef.collection('events').doc(), {
          type: 'RESUMED',
          actorRole: user.role,
          atMs: nowMs,
          reason: `Service recovered (${newStatus}); priority preserved with fresh deadline`
        });
        notifyJobs.push({
          uid: t.ownerUid,
          title: 'Service is back!',
          body: `Ticket ${t.code} resumed with your original priority and a fresh check-in window.`,
          type: 'SERVICE',
          ticketId: e.ticketId
        });
        resumedCount++;
      }
      tx.update(queueRef, {
        state: 'OPEN',
        entries: orderQueueEntries(entries).map(sanitizeQueueEntry),
        updatedAtMs: nowMs
      });
    }

    tx.set(db.collection('auditLogs').doc(), {
      action: 'SERVICE_STATUS_CONFIRMED',
      actorUid: user.uid,
      actorRole: user.role,
      targetType: 'service',
      targetId: `${branchId}/${serviceId}`,
      reason: `status=${newStatus}, brokenCommitment=${transition.brokenCommitment}`,
      requestId,
      atMs: nowMs
    });

    result = {
      ok: true,
      branchId,
      serviceId,
      status: newStatus,
      timelineSlots,
      lastConfirmedAtMs: nowMs,
      brokenCommitment: transition.brokenCommitment,
      interruptedCount,
      resumedCount
    };
  });

  for (const job of notifyJobs) {
    try {
      await sendUserNotification(job.uid, job);
    } catch (_) { /* best-effort */ }
  }

  return result;
}

async function reportManualIncident({ user, body, requestId }) {
  const db = getDb();
  const nowMs = Date.now();
  const branchId = String(body.branchId || user.branchId || '').trim();
  const serviceId = body.serviceId ? String(body.serviceId).trim() : null;
  const severity = String(body.severity || 'MEDIUM').trim().toUpperCase();
  const message = String(body.message || '').trim().slice(0, 300);

  if (!branchId || message.length < 5) {
    throw new ApiError(400, 'INVALID_INPUT', 'branchId and a message (min 5 chars) are required.');
  }
  const safeSeverity = ['LOW', 'MEDIUM', 'HIGH'].includes(severity) ? severity : 'MEDIUM';

  const incidentRef = db.collection('incidents').doc();
  await incidentRef.set({
    type: 'MANUAL',
    branchId,
    serviceId,
    severity: safeSeverity,
    message,
    reportedBy: user.uid,
    createdAtMs: nowMs,
    resolved: false
  });
  await db.collection('auditLogs').doc().set({
    action: 'INCIDENT_REPORTED_MANUAL',
    actorUid: user.uid,
    actorRole: user.role,
    targetType: 'incident',
    targetId: incidentRef.id,
    reason: message,
    requestId,
    atMs: nowMs
  });

  return { ok: true, incidentId: incidentRef.id, severity: safeSeverity };
}

module.exports = {
  evaluateServiceStatusTransition,
  buildInterruptedPriorityKey,
  updateBranchServiceStatus,
  reportManualIncident
};
