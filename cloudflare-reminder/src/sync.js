import { loadConfig } from './config.js';
import { epochDayToDateString, parseDateToEpochDay } from './time.js';

function toBase64(text) {
  const bytes = new TextEncoder().encode(text);
  let binary = '';
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary);
}

/**
 * 读取坚果云 WebDAV 上的 BabyCare 同步文件（只读，不改写）：
 *   https://dav.jianguoyun.com/dav/babycare/babycare-sync.json
 * 404/409（文件或父目录尚不存在）按「云端为空」处理。
 * 返回 { exists, schemaVersion, records, vaccines, birthDate, birthDateUpdatedAt }。
 * birthDate 是 1.0.1 新增的可选字段：缺失/非法时为 null（不阻断旧文件读取），供提醒按宝宝出生日期推算未登记疫苗计划。
 */
export async function fetchSync(env = {}, cfg = loadConfig(env), fetchImpl = fetch) {
  const username = env.NUTSTORE_USERNAME;
  const password = env.NUTSTORE_PASSWORD;
  if (!username || !password) {
    const err = new Error('缺少坚果云账号或应用密码：请设置 NUTSTORE_USERNAME / NUTSTORE_PASSWORD');
    err.code = 'CONFIG';
    throw err;
  }

  let res;
  try {
    res = await fetchImpl(cfg.syncUrl, {
      method: 'GET',
      headers: {
        Authorization: `Basic ${toBase64(`${username}:${password}`)}`,
        'Cache-Control': 'no-cache'
      }
    });
  } catch (e) {
    const err = new Error(`请求坚果云 WebDAV 失败：${e && e.message ? e.message : e}`);
    err.code = 'SYNC_NETWORK';
    throw err;
  }

  if (res.status === 404 || res.status === 409) {
    return { exists: false, schemaVersion: null, records: [], vaccines: [] };
  }
  if (!res.ok) {
    const err = new Error(`读取坚果云同步文件失败：HTTP ${res.status}`);
    err.code = 'SYNC_HTTP';
    err.status = res.status;
    throw err;
  }

  const text = await res.text();
  let root;
  try {
    root = JSON.parse(text);
  } catch {
    throw new Error('云端同步文件不是有效的 JSON，已跳过本次提醒');
  }
  if (!root || typeof root !== 'object' || Array.isArray(root)) {
    throw new Error('云端同步文件格式不正确');
  }
  const schema = root.schemaVersion;
  if (typeof schema !== 'number' || !Number.isFinite(schema)) {
    throw new Error('云端同步文件缺少版本信息');
  }
  if (schema !== 1 && schema !== 2) {
    throw new Error(`云端同步数据版本为 v${schema}，本 Worker 仅支持 v1–v2`);
  }
  if (!Array.isArray(root.records)) {
    throw new Error('云端同步文件缺少 records 列表');
  }
  let vaccines = [];
  if (schema === 2) {
    if (!Array.isArray(root.vaccines)) {
      throw new Error('云端同步文件缺少 vaccines 列表');
    }
    vaccines = root.vaccines.filter((v) => v && typeof v === 'object');
  }
  const birthDateEpochDay = parseDateToEpochDay(root.birthDate);
  const birthDate = birthDateEpochDay == null ? null : epochDayToDateString(birthDateEpochDay);
  const rawBirthUpdatedAt = root.birthDateUpdatedAt;
  const birthDateUpdatedAt = typeof rawBirthUpdatedAt === 'number' && Number.isFinite(rawBirthUpdatedAt) && rawBirthUpdatedAt > 0
    ? Math.trunc(rawBirthUpdatedAt)
    : 0;
  return {
    exists: true,
    schemaVersion: schema,
    records: root.records.filter((r) => r && typeof r === 'object'),
    vaccines,
    birthDate,
    birthDateUpdatedAt
  };
}

