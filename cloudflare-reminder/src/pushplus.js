export const PUSHPLUS_SEND_URL = 'https://www.pushplus.plus/send';

/**
 * 通过 PushPlus 发送一条消息。code=200 表示异步受理成功（不代表最终送达，最终可在 PushPlus 控制台查流水号）。
 */
export async function sendPushPlus({ env = {}, fetchImpl = fetch, title = '', content = '', cfg = null } = {}) {
  const token = env.PUSHPLUS_TOKEN;
  if (!token) {
    const err = new Error('缺少 PUSHPLUS_TOKEN');
    err.pushplusCode = 'CONFIG';
    throw err;
  }
  if (!content) {
    const err = new Error('PushPlus content 不能为空');
    err.pushplusCode = 'CONFIG';
    throw err;
  }
  const body = {
    token,
    title: String(title || '').slice(0, 100),
    content: String(content),
    template: (cfg && cfg.pushplusTemplate) || env.PUSHPLUS_TEMPLATE || 'txt',
    channel: (cfg && cfg.pushplusChannel) || env.PUSHPLUS_CHANNEL || 'wechat'
  };

  let res;
  try {
    res = await fetchImpl(PUSHPLUS_SEND_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body)
    });
  } catch (e) {
    const err = new Error(`请求 PushPlus 失败：${e && e.message ? e.message : e}`);
    err.pushplusCode = 'NETWORK';
    throw err;
  }

  let payload = null;
  try {
    payload = await res.json();
  } catch {
    payload = null;
  }
  if (!payload || typeof payload !== 'object') {
    const err = new Error(`PushPlus 返回异常（HTTP ${res.status}）`);
    err.pushplusCode = 'HTTP';
    throw err;
  }
  if (payload.code !== 200) {
    const detail =
      typeof payload.data === 'string' ? payload.data : payload.data ? JSON.stringify(payload.data) : '';
    const err = new Error(
      `PushPlus 返回 code=${payload.code}：${payload.msg || ''}${detail ? `（${detail}）` : ''}`
    );
    err.pushplusCode = payload.code;
    err.pushplusData = payload.data ?? null;
    throw err;
  }
  if (!res.ok) {
    const err = new Error(`PushPlus HTTP ${res.status}`);
    err.pushplusCode = 'HTTP';
    throw err;
  }
  return payload;
}

