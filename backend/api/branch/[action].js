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
const { updateBranchServiceStatus, reportManualIncident } = require('../../lib/branchService');

const MAX_BODY_BYTES = 16 * 1024;
const VALID_ACTIONS = new Set(['status', 'incident']);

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
      throw new ApiError(404, 'UNKNOWN_ACTION', `Unsupported branch action: ${action || '(empty)'}`);
    }

    const body = await parseJsonBody(req, MAX_BODY_BYTES);
    const user = await verifyAuthAndAppCheck(req);
    requireRole(user, ['agent', 'admin']);
    requireAgentBranch(user, body.branchId || user.branchId);

    const requestId = getIdempotencyKey(req, body);
    if (!requestId) {
      throw new ApiError(
        400,
        'MISSING_IDEMPOTENCY_KEY',
        'Header Idempotency-Key or body requestId is required.'
      );
    }

    if (action === 'status') {
      const result = await updateBranchServiceStatus({ user, body, requestId });
      return sendJson(res, 200, result);
    }
    const result = await reportManualIncident({ user, body, requestId });
    return sendJson(res, 201, result);
  } catch (err) {
    return sendError(res, err);
  }
};
