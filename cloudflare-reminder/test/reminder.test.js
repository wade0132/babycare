import test from 'node:test';
import assert from 'node:assert/strict';
import { localEpochDay, parseDateToEpochDay, epochDayToDateString, addMonthsClamped } from '../src/time.js';
import { planFeeding, formatDurationText } from '../src/feeding.js';
import { planVaccineReminder, VACCINE_SERIES, buildPendingVaccineItems } from '../src/vaccines.js';
import { runCheck } from '../src/reminder.js';
import { loadConfig } from '../src/config.js';

const TZ = 'Asia/Shanghai';

test('localEpochDay / parseDateToEpochDay', () => {
  assert.equal(epochDayToDateString(parseDateToEpochDay('2026-12-30')), '2026-12-30');
  assert.equal(parseDateToEpochDay('2026-02-30'), null);
  assert.equal(parseDateToEpochDay(''), null);
  assert.equal(localEpochDay(Date.parse('2026-12-30T00:00:00+08:00'), TZ), parseDateToEpochDay('2026-12-30'));
  assert.equal(localEpochDay(Date.parse('2026-12-30T23:59:00+08:00'), TZ), parseDateToEpochDay('2026-12-30'));
  assert.equal(localEpochDay(Date.parse('2026-12-30T16:00:00+00:00'), TZ), parseDateToEpochDay('2026-12-31'));
});

test('addMonthsClamped matches LocalDate.plusMonths', () => {
  assert.equal(epochDayToDateString(addMonthsClamped(parseDateToEpochDay('2026-01-31'), 1)), '2026-02-28');
  assert.equal(epochDayToDateString(addMonthsClamped(parseDateToEpochDay('2026-08-15'), 6)), '2027-02-15');
});

test('formatDurationText', () => {
  assert.equal(formatDurationText(0), '0分钟');
  assert.equal(formatDurationText(45), '45分钟');
  assert.equal(formatDurationText(167), '2小时47分');
  assert.equal(formatDurationText(180), '3小时');
  assert.equal(formatDurationText(27 * 60), '1天3小时');
});

test('feeding reminder: first run only schedules, fires after interval, repeats after without new record', () => {
  const intervalMs = 180 * 60000;
  const t0 = Date.parse('2026-12-30T10:00:00+08:00');
  const records = [{ type: 'FORMULA', startTime: t0 - 30 * 60000, deleted: false, uid: 'r1' }];
  const first = planFeeding({ records, now: t0, intervalMs, state: null });
  assert.equal(first.message, null);
  assert.equal(first.nextState.nextDueAt, t0 - 30 * 60000 + intervalMs);
  assert.equal(first.changed, true);

  // 提前 1 分钟：不提醒
  const before = planFeeding({ records, now: t0 + 149 * 60000, intervalMs, state: first.nextState });
  assert.equal(before.message, null);
  assert.equal(before.changed, false);

  // 到点：提醒
  const due = planFeeding({ records, now: t0 + 150 * 60000, intervalMs, state: first.nextState });
  assert.equal(due.message.title, '该喂奶啦 🍼');
  assert.match(due.message.content, /距离上次喂养已经 3小时/);
  assert.equal(due.nextState.nextDueAt, t0 + 150 * 60000 + intervalMs);

  // 仍未记录：一个间隔后再次提醒
  const again = planFeeding({ records, now: t0 + 150 * 60000 + intervalMs, intervalMs, state: due.nextState });
  assert.equal(again.message.title, '该喂奶啦 🍼');
  assert.match(again.message.content, /6小时/);
});

test('feeding reminder: new feeding record resets timer; deleted record ignored; future record ignored', () => {
  const intervalMs = 180 * 60000;
  const t0 = Date.parse('2026-12-30T10:00:00+08:00');
  const records = [{ type: 'BREAST', startTime: t0, deleted: false, uid: 'r1' }];
  const s1 = planFeeding({ records, now: t0, intervalMs, state: null }).nextState;

  const after = t0 + 60 * 60000;
  const records2 = [
    ...records,
    { type: 'BOTTLE_BREAST', startTime: after, deleted: false, uid: 'r2' },
    { type: 'FORMULA', startTime: after + 30000, deleted: true, uid: 'r3' },
    { type: 'FORMULA', startTime: after + 3 * 60000, deleted: false, uid: 'r4' }
  ];
  const p = planFeeding({ records: records2, now: after + 120000, intervalMs, state: s1 });
  assert.equal(p.message, null);
  assert.equal(p.nextState.nextDueAt, after + intervalMs);

  // 到 old due 时间也不再提醒（因为有了新记录）
  const atOldDue = planFeeding({ records: records2, now: t0 + intervalMs, intervalMs, state: p.nextState });
  assert.equal(atOldDue.message, null);
});

test('vaccine reminder: fires at 09:00 local, merges same-day doses, no resend, skips DONE', () => {
  const birth = parseDateToEpochDay('2026-10-30');
  // 2 月龄：12-30（乙肝第2剂? 出生10-30 +1月 = 11-30; +2月=12-30 乙肝第3剂? no）下面用 8 月龄等直接构造
  // 2026-02-28 出生：12-28? 用 2 月龄在 4-28 的多剂更直观：直接用 2026-04-28 作为 due
  const dueDay = parseDateToEpochDay('2026-04-28');
  const vaccineState = null;
  const earlier = Date.parse('2026-04-28T08:59:00+08:00');
  const p0 = planVaccineReminder({
    vaccines: [],
    now: earlier,
    timeZone: TZ,
    aheadDays: 3,
    birthDateEpochDay: dueDay - 2 * 30, // 近似
    state: null
  });
  assert.equal(p0.message, null);

  const vaccines = [
    { doseKey: 'DTaP#1', name: '百白破疫苗', doseLabel: '第1剂', dateEpochDay: dueDay, status: 'PLANNED', updatedAt: 1, deleted: false, custom: false },
    { doseKey: 'IPV#1', name: '脊灰灭活疫苗（IPV）', doseLabel: '第1剂', dateEpochDay: dueDay, status: 'PLANNED', updatedAt: 1, deleted: false, custom: false }
  ];
  const at9 = Date.parse('2026-04-28T09:00:00+08:00');
  const p1 = planVaccineReminder({
    vaccines,
    now: at9,
    timeZone: TZ,
    aheadDays: 3,
    birthDateEpochDay: null,
    state: null
  });
  // 没有出生日期，但两条自定义/规划剂次有预约记录（PLANNED），应进入主日程并提醒
  assert.ok(p1.message);
  assert.equal(p1.message.title, '💉 今天记得接种疫苗');
  assert.match(p1.message.content, /百白破疫苗第1剂/);
  assert.match(p1.message.content, /脊灰灭活疫苗（IPV）第1剂/);

  const p2 = planVaccineReminder({
    vaccines,
    now: Date.parse('2026-04-28T09:05:00+08:00'),
    timeZone: TZ,
    aheadDays: 3,
    birthDateEpochDay: null,
    state: p1.nextState
  });
  assert.equal(p2.message, null);

  // 当天改为 DONE 后不再提醒
  const done = vaccines.map((v) => ({ ...v, status: 'DONE' }));
  const p3 = planVaccineReminder({
    vaccines: done,
    now: Date.parse('2026-04-28T09:10:00+08:00'),
    timeZone: TZ,
    aheadDays: 3,
    birthDateEpochDay: null,
    state: { sentDate: '2026-04-28', sentKeys: [] }
  });
  assert.equal(p3.message, null);
});

test('vaccine reminder: advance reminder 3 days before at 09:00', () => {
  const dueDay = parseDateToEpochDay('2026-05-10');
  const advanceDay = parseDateToEpochDay('2026-05-07');
  const vaccines = [
    { doseKey: 'custom:abc', name: '13价肺炎球菌疫苗', doseLabel: '第1剂', dateEpochDay: dueDay, status: 'PLANNED', updatedAt: 1, deleted: false, custom: true }
  ];
  const p = planVaccineReminder({
    vaccines,
    now: Date.parse('2026-05-07T09:00:00+08:00'),
    timeZone: TZ,
    aheadDays: 3,
    birthDateEpochDay: null,
    state: null
  });
  assert.ok(p.message);
  assert.equal(p.message.title, '💉 疫苗提醒：还有 3 天');
  assert.match(p.message.content, /13价肺炎球菌疫苗第1剂/);
  assert.equal(localEpochDay(Date.parse('2026-05-07T09:00:00+08:00'), TZ), advanceDay);
});

test('vaccine program table matches App: 13 series, DTaP 5 doses, HPV optional', () => {
  assert.equal(VACCINE_SERIES.length, 13);
  const dtap = VACCINE_SERIES.find((s) => s.id === 'DTaP');
  assert.equal(dtap.doses.length, 5);
  const hpv = VACCINE_SERIES.find((s) => s.id === '2vHPV');
  assert.equal(hpv.optionalByDefault, true);
  const birth = parseDateToEpochDay('2026-01-15');
  const items = buildPendingVaccineItems({ vaccines: [], birthDateEpochDay: birth });
  // 默认程序不包含 2vHPV 与乙脑灭活（JE-I）/甲肝灭活（HepA-I）
  assert.equal(items.some((i) => i.doseKey.startsWith('2vHPV')), false);
  assert.equal(items.some((i) => i.doseKey.startsWith('JE-I')), false);
  assert.equal(items.some((i) => i.doseKey.startsWith('HepA-I')), false);
  const dtap1 = items.find((i) => i.doseKey === 'DTaP#1');
  assert.equal(epochDayToDateString(dtap1.dueDate), '2026-03-15');
});

test('runCheck dry run: reads sync via fetch, returns feeding message without writing state', async () => {
  const now = Date.parse('2026-12-30T12:00:00+08:00');
  const syncPayload = {
    schemaVersion: 2,
    updatedAt: now,
    records: [
      { uid: 'u1', type: 'FORMULA', startTime: now - 4 * 3600000, deleted: false, updatedAt: now }
    ],
    vaccines: []
  };
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push({ url, init });
    return new Response(JSON.stringify(syncPayload), { status: 200 });
  };
  const kv = new Map();
  const stateStore = {
    async get(key) {
      return kv.has(key) ? JSON.parse(kv.get(key)) : {};
    },
    async put(key, value) {
      kv.set(key, JSON.stringify(value));
    }
  };
  // dry run 不写状态
  const dry = await runCheck({
    env: { NUTSTORE_USERNAME: 'a@b.c', NUTSTORE_PASSWORD: 'p', PUSHPLUS_TOKEN: 't', REMINDER_INTERVAL_MINUTES: '180' },
    now,
    stateStore,
    fetchImpl,
    dryRun: true
  });
  assert.equal(dry.ok, true);
  assert.equal(dry.messages.length, 0); // 首次运行只排下一次，不立即提醒
  assert.equal(kv.size, 0);
  assert.equal(calls.length, 1);
  assert.equal(calls[0].init.headers.Authorization.startsWith('Basic '), true);
});

test('runCheck sends feeding via PushPlus when due, and persists state', async () => {
  const now = Date.parse('2026-12-30T12:00:00+08:00');
  const dueAt = now - 1000;
  const syncPayload = {
    schemaVersion: 2,
    records: [{ uid: 'u1', type: 'FORMULA', startTime: now - 3 * 3600000 - 1000, deleted: false }],
    vaccines: []
  };
  const kv = new Map();
  kv.set(
    'babycare_state',
    JSON.stringify({
      feed: { lastFeedKey: 'u1:' + (now - 3 * 3600000 - 1000), anchorAt: 0, nextDueAt: dueAt, intervalMs: 180 * 60000 }
    })
  );
  const stateStore = {
    async get(key) {
      return JSON.parse(kv.get(key));
    },
    async put(key, value) {
      kv.set(key, JSON.stringify(value));
    }
  };
  const fetchImpl = async (url, init) => {
    if (String(url).includes('jianguoyun')) {
      return new Response(JSON.stringify(syncPayload), { status: 200 });
    }
    if (String(url).includes('pushplus.plus')) {
      assert.equal(init.method, 'POST');
      const body = JSON.parse(init.body);
      assert.equal(body.token, 'tkn');
      assert.ok(body.title.includes('该喂奶啦'));
      return new Response(JSON.stringify({ code: 200, msg: '请求成功', data: 'flow123' }), { status: 200 });
    }
    throw new Error('unexpected url ' + url);
  };
  const result = await runCheck({
    env: { NUTSTORE_USERNAME: 'a@b.c', NUTSTORE_PASSWORD: 'p', PUSHPLUS_TOKEN: 'tkn', REMINDER_INTERVAL_MINUTES: '180' },
    now,
    stateStore,
    fetchImpl
  });
  assert.equal(result.ok, true);
  assert.equal(result.messages.length, 1);
  assert.equal(result.messages[0].sent, true);
  assert.equal(result.messages[0].pushCode, 200);
  const saved = JSON.parse(kv.get('babycare_state'));
  assert.equal(saved.feed.nextDueAt, now + 180 * 60000);
});

test('config clamps invalid values', () => {
  const cfg = loadConfig({ REMINDER_INTERVAL_MINUTES: '5', VACCINE_REMINDER_DAYS: '99', BIRTH_DATE: 'bad', TIMEZONE: 'Nowhere/Zone' });
  assert.equal(cfg.intervalMinutes, 30);
  assert.equal(cfg.vaccineReminderDays, 14);
  assert.equal(cfg.birthDateEpochDay, null);
  assert.equal(cfg.timeZone, 'Asia/Shanghai');
});


function makeStateStore() {
  const kv = new Map();
  return {
    kv,
    store: {
      async get(key) {
        return kv.has(key) ? JSON.parse(kv.get(key)) : {};
      },
      async put(key, value) {
        kv.set(key, JSON.stringify(value));
      }
    }
  };
}

function pushplusOk(title, content, body) {
  body.title = title;
  body.content = content;
  return new Response(JSON.stringify({ code: 200, msg: '请求成功', data: 'flow' }), { status: 200 });
}

test('sync: fetchSync parses optional birthDate from cloud file and ignores invalid values', async () => {
  const { fetchSync } = await import('../src/sync.js');
  const cfg = loadConfig({});
  const env = { NUTSTORE_USERNAME: 'a@b.c', NUTSTORE_PASSWORD: 'p' };
  const withBirth = async () =>
    new Response(
      JSON.stringify({ schemaVersion: 2, records: [], vaccines: [], birthDate: '2026-03-01', birthDateUpdatedAt: 12345 }),
      { status: 200 }
    );
  const s1 = await fetchSync(env, cfg, withBirth);
  assert.equal(s1.birthDate, '2026-03-01');
  assert.equal(s1.birthDateUpdatedAt, 12345);

  const noBirth = async () => new Response(JSON.stringify({ schemaVersion: 2, records: [], vaccines: [] }), { status: 200 });
  const s2 = await fetchSync(env, cfg, noBirth);
  assert.equal(s2.birthDate, null);
  assert.equal(s2.birthDateUpdatedAt, 0);

  const badBirth = async () =>
    new Response(
      JSON.stringify({ schemaVersion: 2, records: [], vaccines: [], birthDate: '2026-02-30', birthDateUpdatedAt: 'x' }),
      { status: 200 }
    );
  const s3 = await fetchSync(env, cfg, badBirth);
  assert.equal(s3.birthDate, null);
  assert.equal(s3.birthDateUpdatedAt, 0);
});

test('runCheck: cloud birthDate from App drives unregistered vaccine plan (env BIRTH_DATE not required)', async () => {
  // 2026-10-30 出生；2026-12-31 09:00 应触发 2 月龄 DTaP 第1剂（2026-12-30 的未登记剂次当天补发）与乙肝第2剂等；此处只验证推算出的剂次会进入消息
  const now = Date.parse('2026-12-31T09:05:00+08:00');
  const syncPayload = {
    schemaVersion: 2,
    records: [],
    vaccines: [],
    birthDate: '2026-10-31',
    birthDateUpdatedAt: 1000
  };
  const sent = [];
  const fetchImpl = async (url, init) => {
    if (String(url).includes('jianguoyun')) {
      return new Response(JSON.stringify(syncPayload), { status: 200 });
    }
    if (String(url).includes('pushplus.plus')) {
      const body = JSON.parse(init.body);
      sent.push({ title: body.title, content: body.content });
      return pushplusOk(body.title, body.content, body);
    }
    throw new Error('unexpected url ' + url);
  };
  const { store } = makeStateStore();
  const result = await runCheck({
    env: { NUTSTORE_USERNAME: 'a@b.c', NUTSTORE_PASSWORD: 'p', PUSHPLUS_TOKEN: 'tkn', FEEDING_REMINDER_ENABLED: 'false' },
    now,
    stateStore: store,
    fetchImpl,
    dryRun: true
  });
  assert.equal(result.ok, true);
  assert.equal(result.sync.birthDate, '2026-10-31');
  assert.equal(result.sync.birthDateSource, 'cloud');
  assert.equal(result.errors.length, 0);
  assert.ok(result.warnings.every((w) => !w.includes('未获得宝宝出生日期')), 'warnings=' + result.warnings);
  assert.ok(result.messages.length >= 1);
  const msg = result.messages[0];
  assert.equal(msg.kind, 'vaccine');
  assert.ok(msg.content.includes('百白破疫苗') || msg.content.includes('脊灰灭活疫苗'), 'content=' + msg.content);
  assert.ok(msg.content.includes('12月31日'), 'content=' + msg.content);
});

test('runCheck: env BIRTH_DATE is fallback when cloud birthDate is missing', async () => {
  const now = Date.parse('2026-12-31T09:05:00+08:00');
  const syncPayload = { schemaVersion: 2, records: [], vaccines: [] };
  const fetchImpl = async (url) => {
    if (String(url).includes('jianguoyun')) return new Response(JSON.stringify(syncPayload), { status: 200 });
    throw new Error('unexpected url ' + url);
  };
  const { store } = makeStateStore();
  const result = await runCheck({
    env: {
      NUTSTORE_USERNAME: 'a@b.c',
      NUTSTORE_PASSWORD: 'p',
      PUSHPLUS_TOKEN: 'tkn',
      FEEDING_REMINDER_ENABLED: 'false',
      BIRTH_DATE: '2026-10-31'
    },
    now,
    stateStore: store,
    fetchImpl,
    dryRun: true
  });
  assert.equal(result.ok, true);
  assert.equal(result.sync.birthDate, null);
  assert.equal(result.sync.birthDateSource, 'env');
  assert.ok(result.messages.some((m) => m.kind === 'vaccine' && (m.content.includes('百白破疫苗') || m.content.includes('脊灰灭活疫苗'))));
});

test('runCheck: no cloud birthDate and no env warning mentions missing birth date', async () => {
  const now = Date.parse('2026-12-31T09:05:00+08:00');
  const syncPayload = { schemaVersion: 2, records: [], vaccines: [] };
  const fetchImpl = async (url) => {
    if (String(url).includes('jianguoyun')) return new Response(JSON.stringify(syncPayload), { status: 200 });
    throw new Error('unexpected url ' + url);
  };
  const { store } = makeStateStore();
  const result = await runCheck({
    env: { NUTSTORE_USERNAME: 'a@b.c', NUTSTORE_PASSWORD: 'p', PUSHPLUS_TOKEN: 'tkn', FEEDING_REMINDER_ENABLED: 'false' },
    now,
    stateStore: store,
    fetchImpl,
    dryRun: true
  });
  assert.equal(result.ok, true);
  assert.ok(result.warnings.some((w) => w.includes('未获得宝宝出生日期')));
  assert.equal(result.messages.length, 0);
});