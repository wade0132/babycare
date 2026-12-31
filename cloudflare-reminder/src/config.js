import { epochDayToDateString, parseDateToEpochDay, resolveTimeZone } from './time.js';

export const DEFAULT_SYNC_URL = 'https://dav.jianguoyun.com/dav/babycare/babycare-sync.json';

function clampInt(raw, fallback, min, max) {
  if (raw === undefined || raw === null || String(raw).trim() === '') return fallback;
  const value = Number(raw);
  if (!Number.isFinite(value)) return fallback;
  return Math.min(max, Math.max(min, Math.trunc(value)));
}

function isFalse(raw) {
  return raw === 'false' || raw === '0' || raw === false;
}

export function loadConfig(env = {}) {
  const timeZone = resolveTimeZone(env.TIMEZONE);
  const intervalMinutes = clampInt(env.REMINDER_INTERVAL_MINUTES, 180, 30, 720);
  const vaccineReminderDays = clampInt(env.VACCINE_REMINDER_DAYS, 3, 1, 14);
  const birthDateEpochDay = parseDateToEpochDay(env.BIRTH_DATE);
  return {
    timeZone,
    intervalMinutes,
    intervalMs: intervalMinutes * 60000,
    vaccineReminderDays,
    birthDateEpochDay,
    birthDate: birthDateEpochDay == null ? null : epochDayToDateString(birthDateEpochDay),
    babyName: typeof env.BABY_NAME === 'string' ? env.BABY_NAME.trim() : '',
    feedingEnabled: !isFalse(env.FEEDING_REMINDER_ENABLED),
    vaccineEnabled: !isFalse(env.VACCINE_REMINDER_ENABLED),
    errorNotify: !isFalse(env.ERROR_NOTIFY),
    pushplusTemplate: env.PUSHPLUS_TEMPLATE || 'txt',
    pushplusChannel: env.PUSHPLUS_CHANNEL || 'wechat',
    syncUrl: env.SYNC_URL || DEFAULT_SYNC_URL
  };
}

export function configSummary(cfg) {
  return {
    timeZone: cfg.timeZone,
    intervalMinutes: cfg.intervalMinutes,
    vaccineReminderDays: cfg.vaccineReminderDays,
    birthDate: cfg.birthDate,
    babyName: cfg.babyName || null,
    feedingEnabled: cfg.feedingEnabled,
    vaccineEnabled: cfg.vaccineEnabled,
    errorNotify: cfg.errorNotify,
    syncUrl: cfg.syncUrl
  };
}

