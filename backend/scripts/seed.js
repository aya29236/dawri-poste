'use strict';

/**
 * Idempotent seed script for DAWRI POSTE demo environment (Greater Tunis).
 * Safety guards:
 *   1. ALLOW_SEED=true must be set explicitly.
 *   2. --confirm-prod CLI flag must be passed explicitly.
 * Never run automatically in CI/Vercel builds.
 */

const crypto = require('crypto');
const { geohashForLocation } = require('geofire-common');
const { getDb, getAuth } = require('../lib/firebaseAdmin');

if (process.env.ALLOW_SEED !== 'true') {
  console.error('Refusing to seed: set ALLOW_SEED=true to confirm.');
  process.exit(1);
}
if (!process.argv.includes('--confirm-prod')) {
  console.error('Refusing to seed: pass --confirm-prod flag explicitly.');
  process.exit(1);
}

const DEFAULT_OPENING_HOURS = {
  mon: { open: '08:00', close: '17:00', closed: false },
  tue: { open: '08:00', close: '17:00', closed: false },
  wed: { open: '08:00', close: '17:00', closed: false },
  thu: { open: '08:00', close: '17:00', closed: false },
  fri: { open: '08:00', close: '17:00', closed: false },
  sat: { open: '08:00', close: '12:30', closed: false },
  sun: { closed: true }
};

const DEMO_BRANCHES = [
  {
    id: 'demo-tunis-centre',
    name: '[DEMO] Centre-Ville Tunis',
    address: 'Avenue Habib Bourguiba, 1000 Tunis (DEMO DATA)',
    lat: 36.8002,
    lng: 10.1815,
    phone: '+21671000101',
    checkInRadiusMeters: 120,
    interruptionCount30d: 0
  },
  {
    id: 'demo-ariana-ville',
    name: '[DEMO] Ariana Ville',
    address: 'Avenue Habib Thameur, 2080 Ariana (DEMO DATA)',
    lat: 36.8665,
    lng: 10.1647,
    phone: '+21671000102',
    checkInRadiusMeters: 120,
    interruptionCount30d: 1
  },
  {
    id: 'demo-el-menzah',
    name: '[DEMO] El Menzah',
    address: 'Avenue de la Liberte, 1004 El Menzah (DEMO DATA)',
    lat: 36.8358,
    lng: 10.1684,
    phone: '+21671000103',
    checkInRadiusMeters: 120,
    interruptionCount30d: 0
  },
  {
    id: 'demo-la-marsa',
    name: '[DEMO] La Marsa',
    address: 'Place Safsaf, 2070 La Marsa (DEMO DATA)',
    lat: 36.8782,
    lng: 10.3247,
    phone: '+21671000104',
    checkInRadiusMeters: 120,
    interruptionCount30d: 2
  },
  {
    id: 'demo-ben-arous',
    name: '[DEMO] Ben Arous',
    address: 'Avenue de France, 2013 Ben Arous (DEMO DATA)',
    lat: 36.7531,
    lng: 10.2189,
    phone: '+21671000105',
    checkInRadiusMeters: 120,
    interruptionCount30d: 0
  }
];

const DEMO_SERVICES = [
  {
    id: 'parcels',
    name: 'Parcels & Registered Mail',
    ticketPrefix: 'P',
    activeCounters: 2,
    defaultDurationSeconds: 300,
    status: 'AVAILABLE'
  },
  {
    id: 'mandate',
    name: 'Postal Mandate',
    ticketPrefix: 'M',
    activeCounters: 1,
    defaultDurationSeconds: 240,
    status: 'LIMITED'
  },
  {
    id: 'bills',
    name: 'Bill Payment',
    ticketPrefix: 'B',
    activeCounters: 2,
    defaultDurationSeconds: 180,
    status: 'AVAILABLE'
  },
  {
    id: 'savings',
    name: 'Savings & Accounts',
    ticketPrefix: 'S',
    activeCounters: 1,
    defaultDurationSeconds: 420,
    status: 'AVAILABLE'
  }
];

const DEFAULT_RULES = {
  windowSeconds: 10,
  travelSpeedKmh: 20,
  unknownTravelMinutes: 20,
  noticeAheadCount: 2,
  noticeWaitMinutes: 10,
  arrivalGraceMinutes: 5,
  recallMinutes: 2,
  staleMinutes: 30,
  idleIncidentMinutes: 10,
  maxActiveTicketsPerUser: 2,
  extensionMinMinutes: 5,
  extensionMaxMinutes: 15,
  maxGpsAccuracyMeters: 75,
  maxGpsAgeSeconds: 60,
  joinRateLimitPerMin: 5
};

async function run() {
  const db = getDb();
  const auth = getAuth();
  const nowMs = Date.now();

  console.log('Seeding config/queueRules...');
  await db.collection('config').doc('queueRules').set(DEFAULT_RULES, { merge: true });

  for (const branch of DEMO_BRANCHES) {
    const geohash = geohashForLocation([branch.lat, branch.lng]);
    const branchRef = db.collection('branches').doc(branch.id);
    await branchRef.set(
      {
        name: branch.name,
        address: branch.address,
        lat: branch.lat,
        lng: branch.lng,
        geohash,
        phone: branch.phone,
        openingHours: DEFAULT_OPENING_HOURS,
        checkInRadiusMeters: branch.checkInRadiusMeters,
        active: true,
        isDemoData: true,
        interruptionCount30d: branch.interruptionCount30d,
        updatedAtMs: nowMs
      },
      { merge: true }
    );

    const secretRef = db.collection('branchSecrets').doc(branch.id);
    const existingSecret = await secretRef.get();
    if (!existingSecret.exists) {
      await secretRef.set({
        qrToken: crypto.randomBytes(16).toString('base64url'),
        version: 1,
        rotatedAtMs: nowMs,
        rotatedBy: 'seed-script'
      });
    }

    for (const svc of DEMO_SERVICES) {
      await branchRef
        .collection('services')
        .doc(svc.id)
        .set(
          {
            name: svc.name,
            ticketPrefix: svc.ticketPrefix,
            activeCounters: svc.activeCounters,
            defaultDurationSeconds: svc.defaultDurationSeconds,
            avgDurationSeconds: svc.defaultDurationSeconds,
            status: svc.status,
            lastConfirmedAtMs: nowMs,
            timelineSlots: [svc.status, svc.status, svc.status, svc.status]
          },
          { merge: true }
        );
    }
    console.log(`Seeded branch ${branch.id} (${geohash})`);
  }

  // Optional claim assignment when UIDs are supplied via env vars
  if (process.env.SEED_ADMIN_UID) {
    await auth.setCustomUserClaims(process.env.SEED_ADMIN_UID, { role: 'admin' });
    console.log(`Assigned admin claim to ${process.env.SEED_ADMIN_UID}`);
  }
  if (process.env.SEED_AGENT_UID) {
    await auth.setCustomUserClaims(process.env.SEED_AGENT_UID, {
      role: 'agent',
      branchId: 'demo-tunis-centre'
    });
    console.log(`Assigned agent claim (demo-tunis-centre) to ${process.env.SEED_AGENT_UID}`);
  }

  console.log('Seed complete.');
}

run().catch((err) => {
  console.error('Seed failed:', err);
  process.exit(1);
});
