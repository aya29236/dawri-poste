'use strict';

const TUNIS_TZ = 'Africa/Tunis';
const WINDOW_MS = 10_000;

function getTunisParts(epochMs = Date.now()) {
  const dtf = new Intl.DateTimeFormat('en-CA', {
    timeZone: TUNIS_TZ,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false
  });
  const parts = {};
  for (const part of dtf.formatToParts(new Date(epochMs))) {
    if (part.type !== 'literal') {
      parts[part.type] = part.value;
    }
  }
  return parts;
}

function getTunisDateKey(epochMs = Date.now()) {
  const p = getTunisParts(epochMs);
  return `${p.year}-${p.month}-${p.day}`;
}

function getTunisMinutesOfDay(epochMs = Date.now()) {
  const p = getTunisParts(epochMs);
  const hour = Number(p.hour) === 24 ? 0 : Number(p.hour);
  return hour * 60 + Number(p.minute);
}

function getWindowStartEpoch10s(epochMs = Date.now()) {
  return Math.floor(epochMs / WINDOW_MS);
}

function isBranchOpenNow(openingHours, epochMs = Date.now()) {
  if (!openingHours || typeof openingHours !== 'object') {
    return true;
  }
  const dayNames = ['sun', 'mon', 'tue', 'wed', 'thu', 'fri', 'sat'];
  const tunisDate = new Date(
    new Date(epochMs).toLocaleString('en-US', { timeZone: TUNIS_TZ })
  );
  const dayKey = dayNames[tunisDate.getDay()];
  const schedule = openingHours[dayKey] || openingHours.default;
  if (!schedule || schedule.closed === true) {
    return false;
  }
  const openMinutes = parseHHmm(schedule.open || '08:00');
  const closeMinutes = parseHHmm(schedule.close || '17:00');
  const nowMinutes = getTunisMinutesOfDay(epochMs);
  return nowMinutes >= openMinutes && nowMinutes < closeMinutes;
}

function parseHHmm(value) {
  if (typeof value !== 'string' || !/^\d{2}:\d{2}$/.test(value)) {
    return 0;
  }
  const [h, m] = value.split(':').map(Number);
  return h * 60 + m;
}

function computeEffectiveStatus(rawStatus, lastConfirmedAtMs, staleMinutes = 30, nowMs = Date.now()) {
  if (!rawStatus || rawStatus === 'UNCONFIRMED') {
    return 'UNCONFIRMED';
  }
  if (!lastConfirmedAtMs || nowMs - Number(lastConfirmedAtMs) > staleMinutes * 60_000) {
    return 'UNCONFIRMED';
  }
  return rawStatus;
}

module.exports = {
  TUNIS_TZ,
  WINDOW_MS,
  getTunisParts,
  getTunisDateKey,
  getTunisMinutesOfDay,
  getWindowStartEpoch10s,
  isBranchOpenNow,
  computeEffectiveStatus
};
