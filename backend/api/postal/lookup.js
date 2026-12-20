'use strict';

const path = require('path');
const fs = require('fs');
const { applyCors, verifyAuthAndAppCheck, requireRole } = require('../../lib/authMiddleware');
const { ApiError, sendJson, sendError, methodNotAllowed } = require('../../lib/errors');

const DATASET_PATH = path.join(__dirname, '..', '..', 'data', 'tunisia-postal-codes.json');
let cachedDataset = null;

function loadLocalDataset() {
  if (!cachedDataset) {
    const raw = fs.readFileSync(DATASET_PATH, 'utf8');
    cachedDataset = JSON.parse(raw);
  }
  return cachedDataset.entries || [];
}

function normalize(value) {
  return String(value || '')
    .trim()
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '');
}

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

    const user = await verifyAuthAndAppCheck(req);
    requireRole(user, ['admin']);

    const query = req.query && typeof req.query.q === 'string' ? req.query.q.trim() : '';
    if (query.length < 2 || query.length > 80) {
      throw new ApiError(400, 'INVALID_QUERY', 'Query parameter q must be between 2 and 80 characters.');
    }

    const qNorm = normalize(query);
    const localMatches = loadLocalDataset()
      .filter((entry) => {
        return (
          normalize(entry.postalCode).includes(qNorm) ||
          normalize(entry.locality).includes(qNorm) ||
          normalize(entry.governorate).includes(qNorm)
        );
      })
      .slice(0, 5)
      .map((entry) => ({
        postalCode: entry.postalCode,
        governorate: entry.governorate,
        locality: entry.locality,
        lat: entry.lat,
        lng: entry.lng,
        source: 'local_dataset'
      }));

    // Phase 3 adds rate-limited OpenStreetMap Nominatim fallback + Firestore postalCache/{hash}.
    return sendJson(res, 200, {
      query,
      results: localMatches,
      approximate: true,
      note: 'Approximate coordinates — verify pin on the map before saving.'
    });
  } catch (err) {
    return sendError(res, err);
  }
};
