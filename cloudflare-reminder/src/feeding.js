/**
 * 喂奶提醒（与 App ReminderLogic / ReminderScheduler 的规则一致）：
 *   - 下一次提醒 = 最近一次喂养开始时间 + 间隔；没有记录时 = 首次观测时间 + 间隔。
 *   - 新增 / 修改 / 删除喂养记录、或修改间隔后重新计时；如果算出的时间已经过去，从当前时间起算一个完整间隔。
 *   - 到点提醒一次；宝宝仍未记录喂养时，每隔一个完整间隔（从本次提醒时刻起算）再提醒一次。
 */

export const FEEDING_TYPES = new Set(['BREAST', 'BOTTLE_BREAST', 'FORMULA', 'SOLID']);

/** 与 App TimeText.durationFromMinutes 一致的时中文时长文案。 */
export function formatDurationText(totalMinutes) {
  const m = Math.max(0, Math.trunc(Number(totalMinutes) || 0));
  const days = Math.floor(m / (24 * 60));
  const hours = Math.floor((m % (24 * 60)) / 60);
  const minutes = m % 60;
  if (days > 0) return hours > 0 ? `${days}天${hours}小时` : `${days}天`;
  if (hours > 0) return minutes > 0 ? `${hours}小时${minutes}分` : `${hours}小时`;
  return `${minutes}分钟`;
}

/** 最近一次已发生的喂养记录（忽略软删除与未来时间的记录）。 */
export function latestFeeding(records, now) {
  let latest = null;
  if (!Array.isArray(records)) return null;
  for (const r of records) {
    if (!r || r.deleted === true) continue;
    if (!FEEDING_TYPES.has(r.type)) continue;
    const t = Number(r.startTime);
    if (!Number.isFinite(t) || t > now) continue;
    if (!latest || t > latest.startTime) {
      latest = { uid: typeof r.uid === 'string' ? r.uid : '', startTime: t };
    }
  }
  return latest;
}

function normalizeState(state, intervalMs) {
  return {
    lastFeedKey: state && state.lastFeedKey != null ? state.lastFeedKey : null,
    anchorAt: Number.isFinite(state && state.anchorAt) ? state.anchorAt : 0,
    nextDueAt: state.nextDueAt,
    intervalMs
  };
}

function rescheduleState(last, intervalMs, now) {
  if (last) {
    const candidate = last.startTime + intervalMs;
    return {
      lastFeedKey: `${last.uid}:${last.startTime}`,
      anchorAt: 0,
      nextDueAt: candidate > now ? candidate : now + intervalMs,
      intervalMs
    };
  }
  return { lastFeedKey: null, anchorAt: now, nextDueAt: now + intervalMs, intervalMs };
}

/**
 * @returns {{message: {kind: 'feeding', title: string, content: string} | null, nextState: object, changed: boolean}}
 */
export function planFeeding({ records, now, intervalMs, state }) {
  const safeInterval = Number.isFinite(intervalMs) && intervalMs > 0 ? intervalMs : 180 * 60000;
  const last = latestFeeding(records, now);
  const key = last ? `${last.uid}:${last.startTime}` : null;
  const prev = state && typeof state === 'object' && Number.isFinite(state.nextDueAt) ? state : null;

  let message = null;
  let nextState;

  if (!prev || prev.intervalMs !== safeInterval) {
    // 首次运行（或间隔被调整）：只排下一次提醒，不立即提醒
    nextState = rescheduleState(last, safeInterval, now);
  } else if (prev.lastFeedKey !== key) {
    // 新增 / 修改 / 删除喂养记录：重新计时，不立即提醒
    nextState = rescheduleState(last, safeInterval, now);
  } else if (now >= prev.nextDueAt) {
    const content = last
      ? `距离上次喂养已经 ${formatDurationText(Math.floor((now - last.startTime) / 60000))}，记得记录宝宝这次喂养哦。`
      : '到点啦，记得按时喂养宝宝并记录哦。';
    message = { kind: 'feeding', title: '该喂奶啦 🍼', content };
    nextState = {
      lastFeedKey: key,
      anchorAt: Number.isFinite(prev.anchorAt) ? prev.anchorAt : 0,
      nextDueAt: now + safeInterval,
      intervalMs: safeInterval
    };
  } else {
    nextState = normalizeState(prev, safeInterval);
  }

  const before = prev ? normalizeState(prev, prev.intervalMs) : null;
  const changed = !before || JSON.stringify(before) !== JSON.stringify(nextState);
  return { message, nextState, changed };
}

