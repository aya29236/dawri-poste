'use strict';

const {
  applyCors,
  parseJsonBody,
  getIdempotencyKey,
  verifyAuthAndAppCheck,
  requireRole,
  requireAgentBranch
} = require('../../lib/authMiddleware');
const { ApiError, sendJson, sendError, methodNotAllowed } = require('../../lib/errors');
const {
  joinTicket,
  checkInTicket,
  callNextTicket,
  startService,
  completeService,
  markAbsent,
  extendTicket,
  cancelTicket,
  tickQueue
} = require('../../lib/queueEngine');

const MAX_BODY_BYTES = 16 * 1024;
const VALID_ACTIONS = new Set([
  'join',
  'checkin',
  'call-next',
  'start',
  'complete',
  'absent',
  'extend',
  'cancel',
  'tick'
]);

const AGENT_ONLY_ACTIONS = new Set(['call-next', 'start', 'complete', 'absent']);

module.exports = async (req, res) => {
  applyCors(req, res);
  if (req.method === 'OPTIONS') {
    res.statusCode = 204;
    return res.end();
  }

  try {
    if (req.method !== 'POST') {
      throw methodNotAllowed(['POST']);
    }

    const action = String((req.query && req.query.action) || '').trim();
    if (!VALID_ACTIONS.has(action)) {
      throw new ApiError(404, 'UNKNOWN_ACTION', `Unsupported queue action: ${action || '(empty)'}`);
    }

    const body = await parseJsonBody(req, MAX_BODY_BYTES);
    const user = await verifyAuthAndAppCheck(req);
    const requestId = getIdempotencyKey(req, body);

    if (AGENT_ONLY_ACTIONS.has(action)) {
      requireRole(user, ['agent', 'admin']);
      requireAgentBranch(user, body.branchId || user.branchId);
    }

    if (action !== 'tick' && !requestId) {
      throw new ApiError(
        400,
        'MISSING_IDEMPOTENCY_KEY',
        'Header Idempotency-Key or body requestId is required.'
      );
    }

    let result;
    switch (action) {
      case 'join':
        result = await joinTicket({ user, body, requestId });
        return sendJson(res, result.replayed ? 200 : 201, result);
      case 'checkin':
        result = await checkInTicket({ user, body, requestId });
        return sendJson(res, 200, result);
      case 'call-next':
        result = await callNextTicket({ user, body });
        return sendJson(res, 200, result);
      case 'start':
        result = await startService({ user, body });
        return sendJson(res, 200, result);
      case 'complete':
        result = await completeService({ user, body });
        return sendJson(res, 200, result);
      case 'absent':
        result = await markAbsent({ user, body });
        return sendJson(res, 200, result);
      case 'extend':
        result = await extendTicket({ user, body });
        return sendJson(res, 200, result);
      case 'cancel':
        result = await cancelTicket({ user, body });
        return sendJson(res, 200, result);
      case 'tick':
        result = await tickQueue({ body });
        return sendJson(res, 200, result);
      default:
        throw new ApiError(404, 'UNKNOWN_ACTION', `Unsupported queue action: ${action}`);
    }
  } catch (err) {
    return sendError(res, err);
  }
};
