import { loadConfig, configSummary } from './config.js';
import { fetchSync } from './sync.js';
import { planFeeding } from './feeding.js';
import { planVaccineReminder } from './vaccines.js';
import { sendPushPlus } from './pushplus.js';
import { localDateString, parseDateToEpochDay } from './time.js';

const STATE_KEY = 'babycare_state';
const NON_RETRYABLE_PUSH_CODES = new Set([900, 903, 905]);

function errorMessage(e) {
  return e && e.message ? e.message : String(e);
}

function cloneState(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return {};
  try {
    return JSON.parse(JSON.stringify(value));
  } catch {
    return {};
  }
}

function summarizeState(state) {
  return {
    feed: state.feed ?? null,
    vaccine: state.vaccine ?? null,
    pushDisabledDate: state.pushDisabledDate ?? null,
    errorNotifyDate: state.errorNotifyDate ?? null
  };
}

/**
 * 执行一次检查：读取坚果云同步文件 → 计算喂奶 / 疫苗提醒 → 通过 PushPlus 发送 → 保存状态。
 * @param {object} opts { env, now, stateStore: { get(key), put(key, value) }, fetchImpl, dryRun }
 */
export async function runCheck({ env = {}, now = Date.now(), stateStore, fetchImpl = fetch, dryRun = false } = {}) {
  const cfg = loadConfig(env);
  const todayStr = localDateString(now, cfg.timeZone);
  const result = {
    ok: true,
    dryRun: Boolean(dryRun),
    now,
    localDate: todayStr,
    config: configSummary(cfg),
    sync: null,
    messages: [],
    warnings: [],
    errors: []
  };

  if (!stateStore) {
    result.ok = false;
    result.errors.push('缺少状态存储（Worker 需要绑定 KV 命名空间 STATE）');
    return result;
  }


  let state;
  try {
    state = cloneState(await stateStore.get(STATE_KEY));
  } catch (e) {
    result.ok = false;
    result.errors.push(`读取状态失败：${errorMessage(e)}`);
    return result;
  }
  const before = JSON.stringify(state);

  async function persistState() {
    if (dryRun) return;
    if (JSON.stringify(state) === before) return;
    try {
      await stateStore.put(STATE_KEY, state);
    } catch (e) {
      result.ok = false;
      result.errors.push(`保存状态失败：${errorMessage(e)}`);
    }
  }

  let syncData;
  try {
    syncData = await fetchSync(env, cfg, fetchImpl);
  } catch (e) {
    const message = errorMessage(e);
    result.ok = false;
    result.errors.push(message);
    result.sync = { status: 'error', error: message };
    if (cfg.errorNotify && !dryRun && state.errorNotifyDate !== todayStr) {
      const title = '⚠️ BabyCare 提醒服务异常';
      const content = `今天（${todayStr}）无法读取坚果云同步文件，云提醒可能漏发。\n原因：${message}\n请检查：坚果云账号/应用密码（NUTSTORE_USERNAME / NUTSTORE_PASSWORD）、同步文件 babycare/babycare-sync.json 是否存在，以及 Worker 日志。`;
      try {
        const resp = await sendPushPlus({ env, fetchImpl, title, content, cfg });
        state.errorNotifyDate = todayStr;
        result.messages.push({
          kind: 'error',
          title,
          content,
          sent: true,
          pushCode: resp.code,
          ...(resp.data != null ? { pushData: resp.data } : {})
        });
      } catch (pushErr) {
        result.errors.push(`发送异常通知失败：${errorMessage(pushErr)}`);
      }
    }
    await persistState();
    return result;
  }

  // 宝宝出生日期优先取 App 同步到云端的 birthDate（1.0.1 新增），环境变量 BIRTH_DATE 兜底。
  const cloudBirthEpochDay = syncData.exists ? parseDateToEpochDay(syncData.birthDate) : null;
  const birthDateEpochDay = cloudBirthEpochDay != null ? cloudBirthEpochDay : cfg.birthDateEpochDay;

  result.sync = syncData.exists
    ? {
        status: 'ok',
        schemaVersion: syncData.schemaVersion,
        records: syncData.records.length,
        vaccines: syncData.vaccines.length,
        birthDate: cloudBirthEpochDay != null ? syncData.birthDate : null,
        birthDateSource: cloudBirthEpochDay != null ? 'cloud' : (cfg.birthDateEpochDay != null ? 'env' : null)
      }
    : { status: 'empty', schemaVersion: null, records: 0, vaccines: 0, birthDate: null, birthDateSource: null };
  if (cfg.vaccineEnabled && birthDateEpochDay == null) {
    result.warnings.push(
      '未获得宝宝出生日期（云端同步文件与 BIRTH_DATE 均未设置）：只能提醒已预约/有记录的自定义疫苗，无法按出生日期计算免疫规划疫苗日程。'
    );
  }

  const pushDisabledToday = state.pushDisabledDate === todayStr;
  if (pushDisabledToday) {
    result.warnings.push('PushPlus 今天已触发限流（code 900），今天剩余时间不再发送提醒。');
  }

  let feedingPlan = null;
  let vaccinePlan = null;
  if (!pushDisabledToday) {
    if (cfg.feedingEnabled) {
      feedingPlan = planFeeding({
        records: syncData.records,
        now,
        intervalMs: cfg.intervalMs,
        state: state.feed
      });
    } else {
      result.warnings.push('喂奶提醒已通过 FEEDING_REMINDER_ENABLED 关闭。');
    }
    if (cfg.vaccineEnabled) {
      vaccinePlan = planVaccineReminder({
        vaccines: syncData.vaccines,
        now,
        timeZone: cfg.timeZone,
        aheadDays: cfg.vaccineReminderDays,
        birthDateEpochDay,
        state: state.vaccine
      });
    } else {
      result.warnings.push('疫苗提醒已通过 VACCINE_REMINDER_ENABLED 关闭。');
    }
  }

  // 先处理不需要发送就有状态变化的计划；需要发送的在推送成功后提交状态（失败则下个周期重试）。
  const pending = [];
  if (feedingPlan) {
    if (feedingPlan.message) {
      pending.push({
        ...feedingPlan.message,
        apply: () => {
          state.feed = feedingPlan.nextState;
        }
      });
    } else {
      state.feed = feedingPlan.nextState;
    }
  }
  if (vaccinePlan) {
    if (vaccinePlan.message) {
      pending.push({
        ...vaccinePlan.message,
        apply: () => {
          state.vaccine = vaccinePlan.nextState;
        }
      });
    } else {
      state.vaccine = vaccinePlan.nextState;
    }
  }

  // 疫苗提醒优先发送，避免 PushPlus 限额时先耗尽在喂奶提醒上
  const ordered = [
    ...pending.filter((p) => p.kind === 'vaccine'),
    ...pending.filter((p) => p.kind !== 'vaccine')
  ];

  for (const item of ordered) {
    const entry = { kind: item.kind, title: item.title, content: item.content, sent: false };
    if (dryRun) {
      entry.wouldSend = true;
      item.apply(); // 仅更新内存中的预览状态，不落盘
      result.messages.push(entry);
      continue;
    }
    try {
      const resp = await sendPushPlus({
        env,
        fetchImpl,
        title: item.title,
        content: item.content,
        cfg
      });
      entry.sent = true;
      entry.pushCode = resp.code;
      if (resp.data !== undefined && resp.data !== null) entry.pushData = resp.data;
      if (resp.msg) entry.pushMsg = resp.msg;
      item.apply();
      result.messages.push(entry);
    } catch (e) {
      entry.error = errorMessage(e);
      if (e.pushplusCode !== undefined) entry.pushCode = e.pushplusCode;
      result.messages.push(entry);
      result.ok = false;
      result.errors.push(`PushPlus 发送失败：${entry.error}`);
      if (NON_RETRYABLE_PUSH_CODES.has(e.pushplusCode)) {
        if (e.pushplusCode === 900) state.pushDisabledDate = todayStr;
        break;
      }
    }
  }

  await persistState();
  result.state = summarizeState(state);
  return result;
}

