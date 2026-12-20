'use strict';

const { applyCors } = require('../../lib/authMiddleware');
const { verifyPayload } = require('../../lib/signingService');
const { ApiError, sendJson, sendError, methodNotAllowed } = require('../../lib/errors');

module.exports = async (req, res) => {
  applyCors(req, res);
  if (req.method === 'OPTIONS') {
    res.statusCode = 204;
    return res.end();
  }

  try {
    if (req.method !== 'GET') {
      throw methodNotAllowed(['GET']);
    }

    const payload = req.query && typeof req.query.payload === 'string' ? req.query.payload : '';
    if (!payload) {
      throw new ApiError(400, 'MISSING_PAYLOAD', 'Query parameter ?payload=... is required.');
    }
    if (payload.length > 4096) {
      throw new ApiError(400, 'PAYLOAD_TOO_LARGE', 'Verification payload exceeds maximum length.');
    }

    const result = verifyPayload(payload);
    if (!result.valid) {
      return sendJson(res, 200, {
        valid: false,
        reason: result.reason,
        keyId: result.keyId || null
      });
    }

    return sendJson(res, 200, {
      valid: true,
      keyId: result.keyId,
      record: result.record,
      note: 'Traceable service record signed by DAWRI POSTE server. Not automatic legal proof.'
    });
  } catch (err) {
    return sendError(res, err);
  }
};
