'use strict';

const crypto = require('crypto');
const { geohashForLocation } = require('geofire-common');
const { getDb, getAuth } = require('../../lib/firebaseAdmin');
const {
  applyCors,
  parseJsonBody,
  getIdempotencyKey,
  verifyAuthAndAppCheck,
  requireRole
} = require('../../lib/authMiddleware');
const { ApiError, sendJson, sendError, methodNotAllowed } = require('../../lib/errors');

const MAX_BODY_BYTES = 64 * 1024;
const VALID_ACTIONS = new Set([
  'roles',
  'users',
  'branches',
  'services',
  'branch-qr',
  'ticket-cancel',
  'config'
]);

const VALID_SERVICE_STATUSES = new Set(['AVAILABLE', 'LIMITED', 'UNAVAILABLE', 'UNCONFIRMED']);

function requireString(obj, key, minLen = 1, maxLen = 160) {
  const val = obj && typeof obj[key] === 'string' ? obj[key].trim() : '';
  if (val.length < minLen || val.length > maxLen) {
    throw new ApiError(400, 'INVALID_INPUT', `Field '${key}' must be ${minLen}-${maxLen} characters.`);
  }
  return val;
}

function optionalNumber(obj, key, fallback, min, max) {
  if (obj[key] === undefined || obj[key] === null || obj[key] === '') {
    return fallback;
  }
  const n = Number(obj[key]);
  if (!Number.isFinite(n) || n < min || n > max) {
    throw new ApiError(400, 'INVALID_INPUT', `Field '${key}' must be a number in [${min}, ${max}].`);
  }
  return n;
}

function sanitizeId(raw, fallbackPrefix) {
  const clean = String(raw || '')
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9-]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 64);
  if (clean.length >= 2) {
    return clean;
  }
  return `${fallbackPrefix}-${crypto.randomBytes(4).toString('hex')}`;
}

async function writeAuditLog(db, { action, actorUid, actorRole, targetType, targetId, reason, requestId, nowMs }) {
  await db.collection('auditLogs').add({
    action,
    actorUid,
    actorRole,
    targetType,
    targetId,
    reason: reason || null,
    requestId: requestId || null,
    atMs: nowMs
  });
}

async function handleBranches(req, res, db, user, body, requestId) {
  const nowMs = Date.now();
  if (req.method === 'GET') {
    const snap = await db.collection('branches').limit(50).get();
    const branches = snap.docs.map((doc) => ({ branchId: doc.id, ...doc.data() }));
    return sendJson(res, 200, { branches });
  }

  if (req.method === 'POST' || req.method === 'PUT') {
    const isUpdate = req.method === 'PUT' && body.branchId;
    const branchId = isUpdate
      ? sanitizeId(body.branchId, 'branch')
      : sanitizeId(body.branchId || body.name, 'branch');

    const name = requireString(body, 'name', 2, 120);
    const address = requireString(body, 'address', 3, 240);
    const lat = optionalNumber(body, 'lat', NaN, -90, 90);
    const lng = optionalNumber(body, 'lng', NaN, -180, 180);
    if (!Number.isFinite(lat) || !Number.isFinite(lng)) {
      throw new ApiError(400, 'INVALID_COORDS', 'Valid latitude and longitude are required.');
    }
    const phone = typeof body.phone === 'string' ? body.phone.trim().slice(0, 30) : '';
    const checkInRadiusMeters = Math.round(optionalNumber(body, 'checkInRadiusMeters', 120, 20, 1000));
    const active = body.active !== undefined ? Boolean(body.active) : true;
    const isDemoData = body.isDemoData !== undefined ? Boolean(body.isDemoData) : true;
    const geohash = geohashForLocation([lat, lng]);

    const ref = db.collection('branches').doc(branchId);
    const existing = await ref.get();
    const defaultOpeningHours = {
      mon: { open: '08:00', close: '17:00', closed: false },
      tue: { open: '08:00', close: '17:00', closed: false },
      wed: { open: '08:00', close: '17:00', closed: false },
      thu: { open: '08:00', close: '17:00', closed: false },
      fri: { open: '08:00', close: '17:00', closed: false },
      sat: { open: '08:00', close: '12:30', closed: false },
      sun: { closed: true }
    };

    const payload = {
      name,
      address,
      lat,
      lng,
      geohash,
      phone,
      checkInRadiusMeters,
      active,
      isDemoData,
      openingHours: (body.openingHours && typeof body.openingHours === 'object')
        ? body.openingHours
        : (existing.exists && existing.data().openingHours ? existing.data().openingHours : defaultOpeningHours),
      interruptionCount30d: existing.exists ? Number(existing.data().interruptionCount30d || 0) : 0,
      updatedAtMs: nowMs
    };

    await ref.set(payload, { merge: true });

    // Ensure branchSecrets QR token exists for newly created branches
    const secretRef = db.collection('branchSecrets').doc(branchId);
    const secretSnap = await secretRef.get();
    if (!secretSnap.exists) {
      await secretRef.set({
        qrToken: crypto.randomBytes(16).toString('base64url'),
        version: 1,
        rotatedAtMs: nowMs,
        rotatedBy: user.uid
      });
    }

    await writeAuditLog(db, {
      action: existing.exists ? 'BRANCH_UPDATED' : 'BRANCH_CREATED',
      actorUid: user.uid,
      actorRole: user.role,
      targetType: 'branch',
      targetId: branchId,
      reason: body.reason || null,
      requestId,
      nowMs
    });

    return sendJson(res, existing.exists ? 200 : 201, { branchId, ...payload });
  }

  throw methodNotAllowed(['GET', 'POST', 'PUT']);
}

async function handleServices(req, res, db, user, body, requestId) {
  const nowMs = Date.now();
  if (req.method === 'GET') {
    const branchId = req.query && typeof req.query.branchId === 'string' ? req.query.branchId.trim() : '';
    if (!branchId) {
      throw new ApiError(400, 'MISSING_BRANCH_ID', 'Query parameter branchId is required.');
    }
    const snap = await db.collection('branches').doc(branchId).collection('services').limit(50).get();
    const services = snap.docs.map((d) => ({ serviceId: d.id, branchId, ...d.data() }));
    return sendJson(res, 200, { services });
  }

  if (req.method === 'POST' || req.method === 'PUT') {
    const branchId = requireString(body, 'branchId', 2, 64);
    const branchSnap = await db.collection('branches').doc(branchId).get();
    if (!branchSnap.exists) {
      throw new ApiError(404, 'BRANCH_NOT_FOUND', `Branch '${branchId}' does not exist.`);
    }

    const serviceId = sanitizeId(body.serviceId || body.name, 'svc');
    const name = requireString(body, 'name', 2, 80);
    const ticketPrefix = requireString(body, 'ticketPrefix', 1, 4).toUpperCase().replace(/[^A-Z0-9]/g, '');
    if (!ticketPrefix) {
      throw new ApiError(400, 'INVALID_PREFIX', 'ticketPrefix must contain letters or digits.');
    }
    const activeCounters = Math.round(optionalNumber(body, 'activeCounters', 1, 1, 30));
    const defaultDurationSeconds = Math.round(optionalNumber(body, 'defaultDurationSeconds', 300, 30, 3600));
    const rawStatus = typeof body.status === 'string' ? body.status.toUpperCase() : 'UNCONFIRMED';
    const status = VALID_SERVICE_STATUSES.has(rawStatus) ? rawStatus : 'UNCONFIRMED';

    const ref = db.collection('branches').doc(branchId).collection('services').doc(serviceId);
    const existing = await ref.get();

    const payload = {
      name,
      ticketPrefix,
      activeCounters,
      defaultDurationSeconds,
      avgDurationSeconds: existing.exists ? Number(existing.data().avgDurationSeconds || defaultDurationSeconds) : defaultDurationSeconds,
      status,
      lastConfirmedAtMs: nowMs,
      timelineSlots: Array.isArray(body.timelineSlots) && body.timelineSlots.length === 4
        ? body.timelineSlots.map((s) => (VALID_SERVICE_STATUSES.has(String(s)) ? String(s) : status))
        : [status, status, status, status]
    };

    await ref.set(payload, { merge: true });
    await writeAuditLog(db, {
      action: existing.exists ? 'SERVICE_UPDATED' : 'SERVICE_CREATED',
      actorUid: user.uid,
      actorRole: user.role,
      targetType: 'service',
      targetId: `${branchId}/${serviceId}`,
      reason: body.reason || null,
      requestId,
      nowMs
    });

    return sendJson(res, existing.exists ? 200 : 201, { branchId, serviceId, ...payload });
  }

  throw methodNotAllowed(['GET', 'POST', 'PUT']);
}

async function handleBranchQr(req, res, db, user, body, requestId) {
  const nowMs = Date.now();
  if (req.method === 'GET') {
    const branchId = req.query && typeof req.query.branchId === 'string' ? req.query.branchId.trim() : '';
    if (!branchId) {
      throw new ApiError(400, 'MISSING_BRANCH_ID', 'Query parameter branchId is required.');
    }
    const secretSnap = await db.collection('branchSecrets').doc(branchId).get();
    if (!secretSnap.exists) {
      throw new ApiError(404, 'QR_NOT_FOUND', `No QR secret found for branch '${branchId}'.`);
    }
    const data = secretSnap.data();
    return sendJson(res, 200, {
      branchId,
      version: data.version || 1,
      rotatedAtMs: data.rotatedAtMs || nowMs,
      qrPayload: `DAWRI:v${data.version || 1}:${branchId}:${data.qrToken}`
    });
  }

  if (req.method === 'POST') {
    const branchId = requireString(body, 'branchId', 2, 64);
    const branchSnap = await db.collection('branches').doc(branchId).get();
    if (!branchSnap.exists) {
      throw new ApiError(404, 'BRANCH_NOT_FOUND', `Branch '${branchId}' does not exist.`);
    }

    const secretRef = db.collection('branchSecrets').doc(branchId);
    let nextVersion = 1;
    let newToken = '';

    await db.runTransaction(async (tx) => {
      const snap = await tx.get(secretRef);
      nextVersion = snap.exists ? Number(snap.data().version || 1) + 1 : 1;
      newToken = crypto.randomBytes(16).toString('base64url');
      tx.set(secretRef, {
        qrToken: newToken,
        version: nextVersion,
        rotatedAtMs: nowMs,
        rotatedBy: user.uid
      });
    });

    await writeAuditLog(db, {
      action: 'BRANCH_QR_ROTATED',
      actorUid: user.uid,
      actorRole: user.role,
      targetType: 'branchSecret',
      targetId: branchId,
      reason: body.reason || 'Manual admin rotation',
      requestId,
      nowMs
    });

    return sendJson(res, 200, {
      branchId,
      version: nextVersion,
      rotatedAtMs: nowMs,
      qrPayload: `DAWRI:v${nextVersion}:${branchId}:${newToken}`
    });
  }

  throw methodNotAllowed(['GET', 'POST']);
}

async function handleRoles(req, res, db, user, body, requestId) {
  if (req.method !== 'POST') {
    throw methodNotAllowed(['POST']);
  }
  const nowMs = Date.now();
  const targetUid = requireString(body, 'uid', 4, 128);
  const role = requireString(body, 'role', 4, 16);
  if (!['customer', 'agent', 'admin'].includes(role)) {
    throw new ApiError(400, 'INVALID_ROLE', "Role must be 'customer', 'agent', or 'admin'.");
  }
  const claims = { role };
  if (role === 'agent') {
    const branchId = requireString(body, 'branchId', 2, 64);
    const branchSnap = await db.collection('branches').doc(branchId).get();
    if (!branchSnap.exists) {
      throw new ApiError(404, 'BRANCH_NOT_FOUND', `Branch '${branchId}' does not exist.`);
    }
    claims.branchId = branchId;
  }
  const auth = getAuth();
  await auth.setCustomUserClaims(targetUid, claims);
  await auth.revokeRefreshTokens(targetUid);
  await writeAuditLog(db, {
    action: 'ROLE_UPDATED',
    actorUid: user.uid,
    actorRole: user.role,
    targetType: 'user',
    targetId: targetUid,
    reason: JSON.stringify(claims),
    requestId,
    nowMs
  });
  return sendJson(res, 200, { ok: true, uid: targetUid, claims });
}

const { ACTIVE_STATUSES, orderQueueEntries, sanitizeQueueEntry } = require('../../lib/queueEngine');
const { sendUserNotification } = require('../../lib/notificationService');

async function handleUsers(req, res, db, user, body, requestId) {
  const nowMs = Date.now();
  const auth = getAuth();
  if (req.method === 'GET') {
    const listed = await auth.listUsers(50);
    const users = listed.users.map((u) => ({
      uid: u.uid,
      email: u.email || '',
      displayName: u.displayName || '',
      disabled: Boolean(u.disabled),
      role: (u.customClaims && u.customClaims.role) || 'customer',
      branchId: (u.customClaims && u.customClaims.branchId) || null
    }));
    return sendJson(res, 200, { users });
  }
  if (req.method === 'POST' || req.method === 'PUT') {
    const targetUid = requireString(body, 'uid', 4, 128);
    if (body.disabled === undefined) {
      throw new ApiError(400, 'INVALID_INPUT', 'Boolean field disabled is required.');
    }
    const disabled = Boolean(body.disabled);
    if (targetUid === user.uid && disabled) {
      throw new ApiError(400, 'CANNOT_DISABLE_SELF', 'You cannot disable your own admin account.');
    }
    await auth.updateUser(targetUid, { disabled });
    if (disabled) {
      await auth.revokeRefreshTokens(targetUid);
    }
    await writeAuditLog(db, {
      action: disabled ? 'USER_DISABLED' : 'USER_ENABLED',
      actorUid: user.uid,
      actorRole: user.role,
      targetType: 'user',
      targetId: targetUid,
      reason: body.reason || null,
      requestId,
      nowMs
    });
    return sendJson(res, 200, { ok: true, uid: targetUid, disabled });
  }
  throw methodNotAllowed(['GET', 'POST', 'PUT']);
}

async function handleTicketCancel(req, res, db, user, body, requestId) {
  if (req.method !== 'POST') {
    throw methodNotAllowed(['POST']);
  }
  const nowMs = Date.now();
  const ticketId = requireString(body, 'ticketId', 4, 128);
  const reason = requireString(body, 'reason', 5, 240);
  const ticketRef = db.collection('tickets').doc(ticketId);
  let notifyJob = null;

  await db.runTransaction(async (tx) => {
    const snap = await tx.get(ticketRef);
    if (!snap.exists) {
      throw new ApiError(404, 'TICKET_NOT_FOUND', 'Ticket not found.');
    }
    const ticket = snap.data();
    if (!ACTIVE_STATUSES.includes(ticket.status)) {
      throw new ApiError(409, 'INVALID_STATE', `Cannot cancel ticket in state ${ticket.status}.`);
    }
    const queueRef = db.collection('queues').doc(ticket.queueId);
    const queueSnap = await tx.get(queueRef);
    if (queueSnap.exists) {
      const remaining = (queueSnap.data().entries || []).filter((e) => e.ticketId !== ticketId);
      tx.update(queueRef, {
        entries: orderQueueEntries(remaining).map(sanitizeQueueEntry),
        updatedAtMs: nowMs
      });
    }
    tx.update(ticketRef, {
      status: 'CANCELLED',
      failureReason: reason,
      endedAtMs: nowMs,
      updatedAtMs: nowMs
    });
    tx.set(ticketRef.collection('events').doc(), {
      type: 'ADMIN_CANCELLED',
      actorRole: 'admin',
      atMs: nowMs,
      reason
    });
    tx.set(db.collection('auditLogs').doc(), {
      action: 'TICKET_CANCELLED_EXCEPTIONAL',
      actorUid: user.uid,
      actorRole: user.role,
      targetType: 'ticket',
      targetId: ticketId,
      reason,
      requestId,
      atMs: nowMs
    });
    notifyJob = {
      uid: ticket.ownerUid,
      title: 'Ticket cancelled by administrator',
      body: `Ticket ${ticket.code}: ${reason}`,
      type: 'QUEUE',
      ticketId
    };
  });

  if (notifyJob) {
    try {
      await sendUserNotification(notifyJob.uid, notifyJob);
    } catch (_) { /* best-effort */ }
  }
  return sendJson(res, 200, { ok: true, ticketId, status: 'CANCELLED', reason });
}

async function handleConfig(req, res, db, user, body, requestId) {
  const nowMs = Date.now();
  const ref = db.collection('config').doc('queueRules');
  if (req.method === 'GET') {
    const snap = await ref.get();
    return sendJson(res, 200, { rules: snap.exists ? snap.data() : {} });
  }
  if (req.method === 'POST' || req.method === 'PUT') {
    const allowedNumeric = {
      windowSeconds: [5, 60],
      travelSpeedKmh: [5, 80],
      unknownTravelMinutes: [5, 60],
      noticeAheadCount: [0, 10],
      noticeWaitMinutes: [2, 30],
      arrivalGraceMinutes: [2, 30],
      recallMinutes: [1, 10],
      staleMinutes: [10, 120],
      idleIncidentMinutes: [5, 60],
      maxActiveTicketsPerUser: [1, 5],
      extensionMinMinutes: [1, 15],
      extensionMaxMinutes: [5, 30],
      maxGpsAccuracyMeters: [15, 150],
      maxGpsAgeSeconds: [15, 300],
      joinRateLimitPerMin: [1, 20]
    };
    const update = {};
    for (const [k, [min, max]] of Object.entries(allowedNumeric)) {
      if (body[k] !== undefined) {
        update[k] = Math.round(optionalNumber(body, k, min, min, max));
      }
    }
    if (Object.keys(update).length === 0) {
      throw new ApiError(400, 'EMPTY_UPDATE', 'No valid rule fields supplied.');
    }
    await ref.set(update, { merge: true });
    await writeAuditLog(db, {
      action: 'CONFIG_UPDATED',
      actorUid: user.uid,
      actorRole: user.role,
      targetType: 'config',
      targetId: 'queueRules',
      reason: JSON.stringify(update),
      requestId,
      nowMs
    });
    return sendJson(res, 200, { ok: true, updated: update });
  }
  throw methodNotAllowed(['GET', 'POST', 'PUT']);
}

module.exports = async (req, res) => {
  applyCors(req, res);
  if (req.method === 'OPTIONS') {
    res.statusCode = 204;
    return res.end();
  }

  try {
    if (!['GET', 'POST', 'PUT'].includes(req.method)) {
      throw methodNotAllowed(['GET', 'POST', 'PUT']);
    }

    const action = String((req.query && req.query.action) || '').trim();
    if (!VALID_ACTIONS.has(action)) {
      throw new ApiError(404, 'UNKNOWN_ACTION', `Unsupported admin action: ${action || '(empty)'}`);
    }

    const body = req.method === 'GET' ? {} : await parseJsonBody(req, MAX_BODY_BYTES);
    const user = await verifyAuthAndAppCheck(req);
    requireRole(user, ['admin']);

    const requestId = req.method === 'GET' ? null : getIdempotencyKey(req, body);
    if (req.method !== 'GET' && !requestId) {
      throw new ApiError(
        400,
        'MISSING_IDEMPOTENCY_KEY',
        'Header Idempotency-Key or body requestId is required for admin mutations.'
      );
    }

    const db = getDb();
    if (action === 'branches') {
      return await handleBranches(req, res, db, user, body, requestId);
    }
    if (action === 'services') {
      return await handleServices(req, res, db, user, body, requestId);
    }
    if (action === 'branch-qr') {
      return await handleBranchQr(req, res, db, user, body, requestId);
    }
    if (action === 'roles') {
      return await handleRoles(req, res, db, user, body, requestId);
    }
    if (action === 'users') {
      return await handleUsers(req, res, db, user, body, requestId);
    }
    if (action === 'ticket-cancel') {
      return await handleTicketCancel(req, res, db, user, body, requestId);
    }
    if (action === 'config') {
      return await handleConfig(req, res, db, user, body, requestId);
    }

    throw new ApiError(404, 'UNKNOWN_ACTION', `Unsupported admin action: ${action}`);
  } catch (err) {
    return sendError(res, err);
  }
};
