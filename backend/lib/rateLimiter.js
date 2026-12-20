'use strict';

const { ApiError } = require('./errors');

/**
 * Transaction-safe per-user rate limiter stored in rateLimits/{uid}.
 * Works cleanly across serverless cold starts without Redis.
 */
function enforceJoinRateLimitInTx(tx, db, uid, maxPerMin = 5, nowMs = Date.now()) {
  const ref = db.collection('rateLimits').doc(uid);
  return tx.get(ref).then((snap) => {
    const data = snap.exists ? snap.data() : {};
    const recent = Array.isArray(data.recentJoinTimestamps) ? data.recentJoinTimestamps : [];
    const cutoff = nowMs - 60_000;
    const kept = recent.filter((ts) => typeof ts === 'number' && ts >= cutoff);

    if (kept.length >= maxPerMin) {
      throw new ApiError(
        429,
        'RATE_LIMITED',
        'Too many ticket requests. Please wait a minute and try again.'
      );
    }

    kept.push(nowMs);
    tx.set(
      ref,
      {
        recentJoinTimestamps: kept,
        lastActionAtMs: nowMs
      },
      { merge: true }
    );
  });
}

module.exports = {
  enforceJoinRateLimitInTx
};
