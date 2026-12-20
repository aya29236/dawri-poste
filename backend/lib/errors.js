'use strict';

class ApiError extends Error {
  constructor(status, code, message, details = null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

function sendJson(res, status, payload) {
  res.statusCode = status;
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  res.setHeader('Cache-Control', 'no-store');
  res.end(JSON.stringify(payload));
}

function sendError(res, err) {
  if (err instanceof ApiError) {
    const body = { error: err.code, message: err.message };
    if (err.details) {
      body.details = err.details;
    }
    return sendJson(res, err.status, body);
  }
  console.error('[API_ERROR]', err);
  return sendJson(res, 500, {
    error: 'INTERNAL_ERROR',
    message: 'An unexpected server error occurred.'
  });
}

function methodNotAllowed(allowed) {
  return new ApiError(405, 'METHOD_NOT_ALLOWED', `Allowed methods: ${allowed.join(', ')}`);
}

module.exports = {
  ApiError,
  sendJson,
  sendError,
  methodNotAllowed
};
