'use strict';

const { ApiError } = require('./errors');

/**
 * Transaction-safe per-user rate limiter stored in rateLimits/{uid}.
 * Split into read + write phases so callers execute ALL Firestore tx.get() reads before ANY tx.set().
 */
async function readJoinRateLimitInTx(tx, db, uid, maxPerMin = 5, nowMs = Date.now()) {
  const ref = db.collection('rateLimits').doc(uid);
  const snap = await tx.get(ref);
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
  return { ref, kept, nowMs };
}

function writeJoinRateLimitInTx(tx, state) {
  tx.set(
    state.ref,
    {
      recentJoinTimestamps: state.kept,
      lastActionAtMs: state.nowMs
    },
    { merge: true }
  );
}

async function enforceJoinRateLimitInTx(tx, db, uid, maxPerMin = 5, nowMs = Date.now()) {
  const state = await readJoinRateLimitInTx(tx, db, uid, maxPerMin, nowMs);
  writeJoinRateLimitInTx(tx, state);
}

module.exports = {
  readJoinRateLimitInTx,
  writeJoinRateLimitInTx,
  enforceJoinRateLimitInTx
};
