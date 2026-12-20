'use strict';

const { getDb, getMessaging, FieldValue } = require('./firebaseAdmin');

const INVALID_TOKEN_CODES = new Set([
  'messaging/invalid-registration-token',
  'messaging/registration-token-not-registered'
]);

/**
 * Respects user notification preferences, writes users/{uid}/notifications,
 * sends FCM push messages via firebase-admin, and prunes invalid/unregistered tokens.
 */
async function sendUserNotification(uid, { title, body, type = 'QUEUE', ticketId = null, data = {} }) {
  if (!uid) {
    return { sent: 0, pruned: 0 };
  }
  const db = getDb();
  const nowMs = Date.now();

  await db
    .collection('users')
    .doc(uid)
    .collection('notifications')
    .add({
      title: String(title || 'DAWRI POSTE'),
      body: String(body || ''),
      type: String(type),
      ticketId: ticketId || null,
      createdAtMs: nowMs,
      read: false
    });

  const userSnap = await db.collection('users').doc(uid).get();
  if (!userSnap.exists) {
    return { sent: 0, pruned: 0 };
  }
  const userData = userSnap.data() || {};
  const prefs = userData.preferences || {};
  if (prefs.notificationsEnabled === false || prefs.pushEnabled === false) {
    return { sent: 0, pruned: 0, skippedByPreference: true };
  }

  const tokens = Array.isArray(userData.fcmTokens)
    ? userData.fcmTokens.filter((t) => typeof t === 'string' && t.length >= 10)
    : [];
  if (tokens.length === 0) {
    return { sent: 0, pruned: 0 };
  }

  const stringData = {
    type: String(type),
    title: String(title || 'DAWRI POSTE'),
    body: String(body || '')
  };
  if (ticketId) {
    stringData.ticketId = String(ticketId);
  }
  for (const [k, v] of Object.entries(data)) {
    stringData[k] = String(v);
  }

  let sent = 0;
  const staleTokens = [];
  try {
    const messaging = getMessaging();
    const response = await messaging.sendEachForMulticast({
      tokens,
      notification: {
        title: String(title || 'DAWRI POSTE'),
        body: String(body || '')
      },
      data: stringData,
      android: {
        priority: type === 'SERVICE' ? 'normal' : 'high',
        notification: {
          channelId: type === 'SERVICE' ? 'service_updates' : 'queue_alerts'
        }
      }
    });

    response.responses.forEach((res, idx) => {
      if (res.success) {
        sent++;
      } else if (res.error && INVALID_TOKEN_CODES.has(res.error.code)) {
        staleTokens.push(tokens[idx]);
      }
    });
  } catch (err) {
    console.error('[FCM_DISPATCH_ERROR]', err.message);
  }

  if (staleTokens.length > 0) {
    try {
      await db
        .collection('users')
        .doc(uid)
        .update({
          fcmTokens: FieldValue.arrayRemove(...staleTokens)
        });
    } catch (err) {
      console.error('[FCM_PRUNE_ERROR]', err.message);
    }
  }

  return { sent, pruned: staleTokens.length };
}

module.exports = {
  sendUserNotification
};
