'use strict';

const crypto = require('crypto');
const { getAuth, getAppCheck } = require('./firebaseAdmin');
const { ApiError } = require('./errors');

function applyCors(req, res) {
  const origin = req.headers.origin;
  const allowedRaw = process.env.ALLOWED_ORIGINS || '';
  const allowed = allowedRaw
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);

  // Never emit wildcard CORS (*). Android native clients send no Origin header.
  if (origin && allowed.includes(origin)) {
    res.setHeader('Access-Control-Allow-Origin', origin);
    res.setHeader('Vary', 'Origin');
    res.setHeader('Access-Control-Allow-Methods', 'GET,POST,PUT,OPTIONS');
    res.setHeader(
      'Access-Control-Allow-Headers',
      'Authorization,Content-Type,X-Firebase-AppCheck,Idempotency-Key'
    );
  }
}

function parseJsonBody(req, maxBytes = 16 * 1024) {
  return new Promise((resolve, reject) => {
    if (req.body && typeof req.body === 'object') {
      const serialized = JSON.stringify(req.body);
      if (Buffer.byteLength(serialized, 'utf8') > maxBytes) {
        return reject(
          new ApiError(413, 'PAYLOAD_TOO_LARGE', `Request body exceeds ${maxBytes} bytes.`)
        );
      }
      return resolve(req.body);
    }
    if (typeof req.body === 'string') {
      if (Buffer.byteLength(req.body, 'utf8') > maxBytes) {
        return reject(
          new ApiError(413, 'PAYLOAD_TOO_LARGE', `Request body exceeds ${maxBytes} bytes.`)
        );
      }
      try {
        return resolve(req.body ? JSON.parse(req.body) : {});
      } catch (_) {
        return reject(new ApiError(400, 'INVALID_JSON', 'Request body must be valid JSON.'));
      }
    }

    let size = 0;
    const chunks = [];
    req.on('data', (chunk) => {
      size += chunk.length;
      if (size > maxBytes) {
        req.destroy();
        reject(
          new ApiError(413, 'PAYLOAD_TOO_LARGE', `Request body exceeds ${maxBytes} bytes.`)
        );
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      const raw = Buffer.concat(chunks).toString('utf8').trim();
      if (!raw) {
        return resolve({});
      }
      try {
        return resolve(JSON.parse(raw));
      } catch (_) {
        return reject(new ApiError(400, 'INVALID_JSON', 'Request body must be valid JSON.'));
      }
    });
    req.on('error', (err) => reject(err));
  });
}

function getIdempotencyKey(req, body) {
  const headerKey = req.headers['idempotency-key'];
  const key =
    (typeof headerKey === 'string' && headerKey.trim()) ||
    (body && typeof body.requestId === 'string' && body.requestId.trim()) ||
    '';
  if (key.length > 128) {
    throw new ApiError(400, 'INVALID_REQUEST_ID', 'Idempotency key is too long.');
  }
  return key || null;
}

async function verifyAuthAndAppCheck(req) {
  const authHeader = req.headers.authorization || '';
  if (!authHeader.startsWith('Bearer ')) {
    throw new ApiError(401, 'UNAUTHENTICATED', 'Missing Bearer Firebase ID token.');
  }
  const idToken = authHeader.slice(7).trim();
  if (!idToken) {
    throw new ApiError(401, 'UNAUTHENTICATED', 'Empty Bearer Firebase ID token.');
  }

  let decodedToken;
  try {
    decodedToken = await getAuth().verifyIdToken(idToken, true);
  } catch (err) {
    throw new ApiError(401, 'INVALID_AUTH_TOKEN', 'Invalid or expired Firebase ID token.');
  }

  const appCheckToken = req.headers['x-firebase-appcheck'];
  if (!appCheckToken || typeof appCheckToken !== 'string') {
    throw new ApiError(401, 'MISSING_APP_CHECK', 'Missing X-Firebase-AppCheck header.');
  }

  try {
    // Do NOT pass { consume: true } on retryable idempotent endpoints
    await getAppCheck().verifyToken(appCheckToken);
  } catch (err) {
    throw new ApiError(401, 'INVALID_APP_CHECK', 'Invalid or expired Firebase App Check token.');
  }

  const role = decodedToken.role || 'customer';
  const branchId = typeof decodedToken.branchId === 'string' ? decodedToken.branchId : null;

  return {
    uid: decodedToken.uid,
    email: decodedToken.email || null,
    role,
    branchId,
    claims: decodedToken
  };
}

function requireRole(user, allowedRoles) {
  if (!allowedRoles.includes(user.role)) {
    throw new ApiError(403, 'FORBIDDEN', 'Your account role cannot perform this action.');
  }
}

function requireAgentBranch(user, targetBranchId) {
  if (user.role === 'admin') {
    return;
  }
  if (user.role !== 'agent' || !user.branchId) {
    throw new ApiError(403, 'FORBIDDEN', 'Agent branch claim is missing.');
  }
  if (targetBranchId && user.branchId !== targetBranchId) {
    throw new ApiError(403, 'WRONG_BRANCH_CLAIM', 'You are not assigned to this branch.');
  }
}

function verifyCronSecret(req) {
  const expected = process.env.CRON_SECRET || '';
  if (!expected || expected.length < 16) {
    throw new ApiError(500, 'SERVER_MISCONFIGURED', 'CRON_SECRET is not configured.');
  }
  const authHeader = req.headers.authorization || '';
  const provided = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';
  const a = Buffer.from(provided, 'utf8');
  const b = Buffer.from(expected, 'utf8');
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
    throw new ApiError(401, 'INVALID_CRON_SECRET', 'Unauthorized cron invocation.');
  }
}

module.exports = {
  applyCors,
  parseJsonBody,
  getIdempotencyKey,
  verifyAuthAndAppCheck,
  requireRole,
  requireAgentBranch,
  verifyCronSecret
};
