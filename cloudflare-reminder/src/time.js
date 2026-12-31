/**
 * 时间与日期工具：Cloudflare Worker 运行在 UTC，提醒需要按配置时区（默认 Asia/Shanghai）计算。
 */

export const DAY_MS = 86400000;
export const DEFAULT_TIME_ZONE = 'Asia/Shanghai';

const formatterCache = new Map();

function getFormatter(timeZone) {
  let dtf = formatterCache.get(timeZone);
  if (!dtf) {
    dtf = new Intl.DateTimeFormat('en-US', {
      timeZone,
      hourCycle: 'h23',
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit'
    });
    formatterCache.set(timeZone, dtf);
  }
  return dtf;
}

export function resolveTimeZone(value) {
  const tz = typeof value === 'string' && value.trim() ? value.trim() : DEFAULT_TIME_ZONE;
  try {
    getFormatter(tz);
    return tz;
  } catch {
    return DEFAULT_TIME_ZONE;
  }
}

function readParts(formatter, timestamp) {
  const fields = {};
  for (const part of formatter.formatToParts(new Date(timestamp))) {
    if (part.type !== 'literal') fields[part.type] = Number(part.value);
  }
  return fields;
}

export function localParts(timestamp, timeZone) {
  const fields = readParts(getFormatter(timeZone), timestamp);
  return {
    y: fields.year,
    m: fields.month,
    d: fields.day,
    hour: fields.hour % 24,
    minute: fields.minute,
    second: fields.second
  };
}

/** 时间戳对应的时区偏移（毫秒）。 */
export function tzOffsetMs(timestamp, timeZone) {
  const fields = readParts(getFormatter(timeZone), timestamp);
  const asUtc = Date.UTC(fields.year, fields.month - 1, fields.day, fields.hour % 24, fields.minute, fields.second);
  const truncated = Math.floor(timestamp / 1000) * 1000;
  return asUtc - truncated;
}

export function epochDayFromParts(y, m, d) {
  return Math.floor(Date.UTC(y, m - 1, d) / DAY_MS);
}

export function partsFromEpochDay(epochDay) {
  const dt = new Date(epochDay * DAY_MS);
  return { y: dt.getUTCFullYear(), m: dt.getUTCMonth() + 1, d: dt.getUTCDate() };
}

export function localEpochDay(timestamp, timeZone) {
  const p = localParts(timestamp, timeZone);
  return epochDayFromParts(p.y, p.m, p.d);
}

export function localDateString(timestamp, timeZone) {
  const p = localParts(timestamp, timeZone);
  return `${p.y}-${String(p.m).padStart(2, '0')}-${String(p.d).padStart(2, '0')}`;
}

export function epochDayToDateString(epochDay) {
  const p = partsFromEpochDay(epochDay);
  return `${p.y}-${String(p.m).padStart(2, '0')}-${String(p.d).padStart(2, '0')}`;
}

/** 某个本地日历日期的 hour 点（分钟为 0）对应的 UTC 毫秒时间戳。 */
export function localTimeToUtcMs(epochDay, hour, timeZone) {
  const { y, m, d } = partsFromEpochDay(epochDay);
  const guess = Date.UTC(y, m - 1, d, hour, 0, 0);
  const offset = tzOffsetMs(guess, timeZone);
  let ts = guess - offset;
  const offset2 = tzOffsetMs(ts, timeZone);
  if (offset2 !== offset) ts = guess - offset2;
  return ts;
}

/** 解析 YYYY-MM-DD；非法返回 null。 */
export function parseDateToEpochDay(text) {
  if (typeof text !== 'string') return null;
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(text.trim());
  if (!match) return null;
  const y = Number(match[1]);
  const m = Number(match[2]);
  const d = Number(match[3]);
  if (m < 1 || m > 12 || d < 1) return null;
  const dt = new Date(Date.UTC(y, m - 1, d));
  if (dt.getUTCFullYear() !== y || dt.getUTCMonth() + 1 !== m || dt.getUTCDate() !== d) return null;
  return epochDayFromParts(y, m, d);
}

export function daysInMonth(y, m) {
  return new Date(Date.UTC(y, m, 0)).getUTCDate();
}

/** 与 Kotlin LocalDate.plusMonths 一致：目标月份没有该日时取月末（如 1/31 + 1 月 = 2/28）。 */
export function addMonthsClamped(epochDay, months) {
  const { y, m, d } = partsFromEpochDay(epochDay);
  const total = y * 12 + (m - 1) + months;
  const ny = Math.floor(total / 12);
  const nm = ((total % 12) + 12) % 12 + 1;
  const nd = Math.min(d, daysInMonth(ny, nm));
  return epochDayFromParts(ny, nm, nd);
}

/** Kotlin LocalDate.plusDays。 */
export function addDays(epochDay, days) {
  return epochDay + days;
}

export function dateLabelFromEpochDay(epochDay) {
  const { m, d } = partsFromEpochDay(epochDay);
  return `${m}月${d}日`;
}

