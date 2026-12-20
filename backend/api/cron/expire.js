'use strict';

const { verifyCronSecret } = require('../../lib/authMiddleware');
const { sendJson, sendError, methodNotAllowed } = require('../../lib/errors');
const { sweepAllActiveQueues } = require('../../lib/queueEngine');

module.exports = async (req, res) => {
  try {
    if (!['GET', 'POST'].includes(req.method)) {
      throw methodNotAllowed(['GET', 'POST']);
    }

    verifyCronSecret(req);
    const result = await sweepAllActiveQueues();
    return sendJson(res, 200, result);
  } catch (err) {
    return sendError(res, err);
  }
};
