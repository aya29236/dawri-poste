'use strict';

const admin = require('firebase-admin');

let initialized = false;

function getPrivateKey() {
  const raw = process.env.FIREBASE_PRIVATE_KEY || '';
  return raw.replace(/\\n/g, '\n');
}

function initFirebaseAdmin() {
  if (initialized && admin.apps.length > 0) {
    return admin;
  }

  const projectId = process.env.FIREBASE_PROJECT_ID;
  const clientEmail = process.env.FIREBASE_CLIENT_EMAIL;
  const privateKey = getPrivateKey();

  if (!projectId || !clientEmail || !privateKey) {
    throw new Error(
      'Missing Firebase Admin env vars (FIREBASE_PROJECT_ID, FIREBASE_CLIENT_EMAIL, FIREBASE_PRIVATE_KEY).'
    );
  }

  if (admin.apps.length === 0) {
    admin.initializeApp({
      credential: admin.credential.cert({
        projectId,
        clientEmail,
        privateKey
      }),
      projectId
    });
  }

  initialized = true;
  return admin;
}

function getDb() {
  return initFirebaseAdmin().firestore();
}

function getAuth() {
  return initFirebaseAdmin().auth();
}

function getAppCheck() {
  return initFirebaseAdmin().appCheck();
}

function getMessaging() {
  return initFirebaseAdmin().messaging();
}

module.exports = {
  initFirebaseAdmin,
  getDb,
  getAuth,
  getAppCheck,
  getMessaging,
  FieldValue: admin.firestore.FieldValue
};
