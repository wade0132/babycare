import { addMonthsClamped, dateLabelFromEpochDay, localDateString, localEpochDay, localTimeToUtcMs } from './time.js';

/**
 * 疫苗接种提醒（把 App 的 VaccineProgram / VaccineLogic / VaccineReminderLogic 移植为 JS 纯函数）：
 *   - 免疫程序表：2026 年版国家免疫规划疫苗儿童免疫程序（与 App VaccineModels.kt 一致）。
 *   - 每个待接种剂次在「提前 N 天」与「预约/建议接种当天」的本地 09:00 提醒。
 *   - 同一天到期的多剂合并成一条；已接种（DONE）不提醒；可选程序 / 2vHPV 默认不提醒，有记录后自动纳入。
 *   - 只发送「今天 09:00 及之后」的提醒，不补发过去日期的提醒。
 */

const REMINDER_HOUR = 9;

function doseSeed(label, ageMonths, ageLabel, extraDays = 0) {
  return { label, ageMonths, ageLabel, extraDays };
}

function makeSeries(id, name, options, seeds) {
  const { groupId = id, isDefault = true, optionalByDefault = false } = options || {};
  return {
    id,
    name,
    groupId,
    isDefault,
    optionalByDefault,
    doses: seeds.map((seed, index) => ({
      key: `${id}#${index + 1}`,
      label: seed.label,
      ageMonths: seed.ageMonths,
      ageLabel: seed.ageLabel,
      extraDays: seed.extraDays || 0
    }))
  };
}

/** 与 App VaccineProgram.series 完全对应（顺序也一致，保证同一天的排序与文案一致）。 */
export const VACCINE_SERIES = [
  makeSeries('HepB', '乙肝疫苗', {}, [
    doseSeed('第1剂', 0, '出生时（24小时内）'),
    doseSeed('第2剂', 1, '1月龄'),
    doseSeed('第3剂', 6, '6月龄')
  ]),
  makeSeries('BCG', '卡介苗', {}, [
    doseSeed('第1剂', 0, '出生时')
  ]),
  makeSeries('IPV', '脊灰灭活疫苗（IPV）', {}, [
    doseSeed('第1剂', 2, '2月龄'),
    doseSeed('第2剂', 3, '3月龄')
  ]),
  makeSeries('bOPV', '脊灰减毒活疫苗（bOPV）', {}, [
    doseSeed('第3剂', 4, '4月龄'),
    doseSeed('第4剂', 48, '4周岁')
  ]),
  makeSeries('DTaP', '百白破疫苗', {}, [
    doseSeed('第1剂', 2, '2月龄'),
    doseSeed('第2剂', 4, '4月龄'),
    doseSeed('第3剂', 6, '6月龄'),
    doseSeed('第4剂', 18, '18月龄'),
    doseSeed('第5剂', 72, '6周岁')
  ]),
  makeSeries('MMR', '麻腮风疫苗', {}, [
    doseSeed('第1剂', 8, '8月龄'),
    doseSeed('第2剂', 18, '18月龄')
  ]),
  makeSeries('JE-L', '乙脑减毒活疫苗', { groupId: 'JE', isDefault: true }, [
    doseSeed('第1剂', 8, '8月龄'),
    doseSeed('第2剂', 24, '2周岁')
  ]),
  makeSeries('JE-I', '乙脑灭活疫苗', { groupId: 'JE', isDefault: false }, [
    doseSeed('第1剂', 8, '8月龄'),
    doseSeed('第2剂', 8, '8月龄（第1剂后7–10天）', 10),
    doseSeed('第3剂', 24, '2周岁'),
    doseSeed('第4剂', 72, '6周岁')
  ]),
  makeSeries('MPSV-A', 'A群流脑多糖疫苗', {}, [
    doseSeed('第1剂', 6, '6月龄'),
    doseSeed('第2剂', 9, '9月龄')
  ]),
  makeSeries('MPSV-AC', 'A群C群流脑多糖疫苗', {}, [
    doseSeed('第1剂', 36, '3周岁'),
    doseSeed('第2剂', 72, '6周岁')
  ]),
  makeSeries('HepA-L', '甲肝减毒活疫苗', { groupId: 'HepA', isDefault: true }, [
    doseSeed('第1剂', 18, '18月龄')
  ]),
  makeSeries('HepA-I', '甲肝灭活疫苗', { groupId: 'HepA', isDefault: false }, [
    doseSeed('第1剂', 18, '18月龄'),
    doseSeed('第2剂', 24, '2周岁')
  ]),
  makeSeries('2vHPV', '双价HPV疫苗（13岁女孩）', { optionalByDefault: true }, [
    doseSeed('第1剂', 156, '13周岁'),
    doseSeed('第2剂', 162, '13周岁6个月（间隔6个月）')
  ])
];

const PROGRAM_DOSE_KEYS = new Set(VACCINE_SERIES.flatMap((s) => s.doses.map((d) => d.key)));

function isValidVaccineRecord(r) {
  return (
    r &&
    typeof r === 'object' &&
    r.deleted !== true &&
    typeof r.doseKey === 'string' &&
    r.doseKey.length > 0 &&
    typeof r.name === 'string' &&
    typeof r.doseLabel === 'string' &&
    Number.isFinite(Number(r.dateEpochDay))
  );
}

/** 与 Kotlin preferredRecord 一致：同名剂次优先取最新 updatedAt 的 DONE 记录，其次最新 PLANNED。 */
function preferredRecord(active, doseKey) {
  let done = null;
  let planned = null;
  for (const rec of active) {
    if (rec.doseKey !== doseKey) continue;
    const updatedAt = Number.isFinite(Number(rec.updatedAt)) ? Number(rec.updatedAt) : 0;
    if (rec.status === 'DONE') {
      if (done == null || updatedAt > done.updatedAt) done = { rec, updatedAt };
    } else if (rec.status === 'PLANNED') {
      if (planned == null || updatedAt > planned.updatedAt) planned = { rec, updatedAt };
    }
  }
  return done ? done.rec : planned ? planned.rec : null;
}

function hasSeriesRecords(active, seriesId) {
  const prefix = `${seriesId}#`;
  return active.some((r) => typeof r.doseKey === 'string' && r.doseKey.startsWith(prefix));
}

/**
 * 计算当前所有「待接种（pending）」疫苗条目（与 App VaccineLogic.buildSchedule 的 main/items 一致）。
 * 返回 [{ doseKey, vaccineName, doseLabel, dueDate }]，dueDate 为本地日历 epochDay。
 */
export function buildPendingVaccineItems({ vaccines, birthDateEpochDay }) {
  const active = Array.isArray(vaccines) ? vaccines.filter(isValidVaccineRecord) : [];
  const items = [];

  const groupOrder = [];
  const groups = new Map();
  for (const series of VACCINE_SERIES) {
    if (!groups.has(series.groupId)) {
      groups.set(series.groupId, []);
      groupOrder.push(series.groupId);
    }
    groups.get(series.groupId).push(series);
  }

  for (const groupId of groupOrder) {
    const group = groups.get(groupId);
    const withRecords = group.filter((s) => hasSeriesRecords(active, s.id));
    const visible = withRecords.length > 0 ? withRecords : group.filter((s) => s.isDefault);
    for (const series of group) {
      const shown = visible.includes(series);
      const tracked = !series.optionalByDefault || hasSeriesRecords(active, series.id);
      for (const dose of series.doses) {
        const preferred = preferredRecord(active, dose.key);
        const computedDue =
          birthDateEpochDay == null
            ? null
            : addMonthsClamped(birthDateEpochDay, dose.ageMonths) + dose.extraDays;
        // 不在主日程 / 未追踪（可选程序、2vHPV 无记录）→ 不提醒
        if (!shown || !tracked) continue;
        if (computedDue == null && preferred == null) continue;
        const dueDate = preferred ? Number(preferred.dateEpochDay) : computedDue;
        const isDone = preferred != null && preferred.status === 'DONE';
        if (isDone) continue;
        items.push({
          doseKey: dose.key,
          vaccineName: series.name,
          doseLabel: dose.label,
          dueDate
        });
      }
    }
  }

  // 自定义疫苗 / 非规划剂次：每条有效记录独立成为一剂日程（已接种不提醒）
  for (const rec of active) {
    if (!(rec.custom === true || !PROGRAM_DOSE_KEYS.has(rec.doseKey))) continue;
    if (rec.status === 'DONE') continue;
    items.push({
      doseKey: rec.doseKey,
      vaccineName: rec.name,
      doseLabel: rec.doseLabel,
      dueDate: Number(rec.dateEpochDay)
    });
  }

  return items;
}

function compareEntries(a, b) {
  if (a.dueDate !== b.dueDate) return a.dueDate - b.dueDate;
  if (a.doseKey < b.doseKey) return -1;
  if (a.doseKey > b.doseKey) return 1;
  return 0;
}

function collectEntriesByTriggerDay(items, aheadDays) {
  const byDay = new Map();
  const add = (triggerDay, entry) => {
    let list = byDay.get(triggerDay);
    if (!list) {
      list = [];
      byDay.set(triggerDay, list);
    }
    list.push(entry);
  };
  for (const item of items) {
    const due = item.dueDate;
    const advance = due - aheadDays;
    if (advance < due) {
      add(advance, {
        doseKey: item.doseKey,
        vaccineName: item.vaccineName,
        doseLabel: item.doseLabel,
        dueDate: due,
        kind: 'ADVANCE'
      });
    }
    add(due, {
      doseKey: item.doseKey,
      vaccineName: item.vaccineName,
      doseLabel: item.doseLabel,
      dueDate: due,
      kind: 'DUE_DAY'
    });
  }
  for (const list of byDay.values()) list.sort(compareEntries);
  return byDay;
}

function dateLabel(epochDay) {
  return dateLabelFromEpochDay(epochDay);
}

/** 与 App VaccineScheduler.showNotification 的文案一致。entries 已按 dueDate、doseKey 排序。 */
export function formatVaccineReminder(entries, todayEpochDay) {
  const names =
    entries.length <= 3
      ? entries.map((e) => `${e.vaccineName}${e.doseLabel}`).join('、')
      : entries.slice(0, 3).map((e) => `${e.vaccineName}${e.doseLabel}`).join('、') +
        ` 等 ${entries.length} 项`;
  const allAdvance = entries.every((e) => e.kind === 'ADVANCE');
  const allDue = entries.every((e) => e.kind === 'DUE_DAY');
  const distinctDates = [...new Set(entries.map((e) => e.dueDate))];

  let title;
  let content;
  if (allAdvance) {
    const due = entries[0].dueDate;
    const daysLeft = due - todayEpochDay;
    if (daysLeft > 0) {
      title = `💉 疫苗提醒：还有 ${daysLeft} 天`;
      content = `还有 ${daysLeft} 天（${dateLabel(due)}）需要接种：${names}。记得提前预约并带好预防接种证。`;
    } else {
      title = '💉 今天记得接种疫苗';
      content = `今天（${dateLabel(due)}）需要接种：${names}。接种后记得在 App 里记录。`;
    }
  } else if (allDue) {
    const due = distinctDates[0];
    const daysLeft = due - todayEpochDay;
    if (daysLeft < 0) {
      title = '💉 疫苗接种提醒';
      content = `原定 ${dateLabel(due)} 接种：${names}。如已接种请及时在 App 里记录。`;
    } else {
      title = '💉 今天记得接种疫苗';
      content = `今天（${dateLabel(due)}）应接种：${names}。接种后记得在 App 里记录。`;
    }
  } else {
    title = '💉 疫苗接种提醒';
    content = entries
      .map((e) => {
        const due = e.dueDate;
        const daysLeft = due - todayEpochDay;
        const whenText =
          e.kind === 'DUE_DAY'
            ? '今天'
            : daysLeft > 0
              ? `还有 ${daysLeft} 天`
              : daysLeft === 0
                ? '今天'
                : '已到接种日期';
        return `${e.vaccineName}${e.doseLabel}：${whenText}（${dateLabel(due)}）`;
      })
      .join('\n');
  }
  return { title, content };
}

function eventKey(entry) {
  return `${entry.doseKey}|${entry.kind}|${entry.dueDate}`;
}

/**
 * 计算「今天」需要发送的疫苗提醒（同一天到期的多剂合并为一条）。
 * @returns {{message: {kind: 'vaccine', title: string, content: string} | null, nextState: object, changed: boolean}}
 */
export function planVaccineReminder({
  vaccines,
  now,
  timeZone,
  aheadDays,
  birthDateEpochDay,
  state
}) {
  const todayEpochDay = localEpochDay(now, timeZone);
  const todayStr = localDateString(now, timeZone);
  const prev = state && typeof state === 'object' ? state : null;
  const sentKeys = prev && prev.sentDate === todayStr && Array.isArray(prev.sentKeys) ? prev.sentKeys : [];
  const baseState = { sentDate: todayStr, sentKeys: [...sentKeys] };

  if (now < localTimeToUtcMs(todayEpochDay, REMINDER_HOUR, timeZone)) {
    return {
      message: null,
      nextState: baseState,
      changed: !prev || prev.sentDate !== baseState.sentDate || JSON.stringify(prev.sentKeys || []) !== JSON.stringify(baseState.sentKeys)
    };
  }

  const items = buildPendingVaccineItems({ vaccines, birthDateEpochDay });
  const byDay = collectEntriesByTriggerDay(items, aheadDays);
  const todayEntries = byDay.get(todayEpochDay) || [];
  const sentSet = new Set(sentKeys);
  const unsent = todayEntries.filter((entry) => !sentSet.has(eventKey(entry)));
  if (unsent.length === 0) {
    return {
      message: null,
      nextState: baseState,
      changed: !prev || prev.sentDate !== baseState.sentDate || JSON.stringify(prev.sentKeys || []) !== JSON.stringify(baseState.sentKeys)
    };
  }

  const { title, content } = formatVaccineReminder(unsent, todayEpochDay);
  const nextState = {
    sentDate: todayStr,
    sentKeys: [...sentKeys, ...unsent.map(eventKey)]
  };
  return {
    message: { kind: 'vaccine', title, content },
    nextState,
    changed: true
  };
}

