import { runCheck } from './reminder.js';
import { loadConfig, configSummary } from './config.js';
import { sendPushPlus } from './pushplus.js';

const STATE_KEY = 'babycare_state';

function jsonBody(data, status = 200) {
  return new Response(JSON.stringify(data, null, 2), {
    status,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-store'
    }
  });
}

function errorMessage(e) {
  return e && e.message ? e.message : String(e);
}

function kvStateStore(env) {
  return {
    async get(key = STATE_KEY) {
      if (!env.STATE) {
        throw new Error('缺少 KV 绑定 STATE（请按 README 创建 KV 并写入 wrangler.toml）');
      }
      const raw = await env.STATE.get(key);
      if (!raw) return {};
      let parsed;
      try {
        parsed = JSON.parse(raw);
      } catch {
        throw new Error('KV 中的状态内容损坏');
      }
      return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : {};
    },
    async put(key = STATE_KEY, value = {}) {
      if (!env.STATE) {
        throw new Error('缺少 KV 绑定 STATE（请按 README 创建 KV 并写入 wrangler.toml）');
      }
      await env.STATE.put(key, JSON.stringify(value));
    }
  };
}

function checkAdmin(request, env, url) {
  const expected = env.ADMIN_KEY;
  if (!expected) {
    return jsonBody(
      { ok: false, error: '未配置 ADMIN_KEY。请执行 npx wrangler secret put ADMIN_KEY 后重新部署。' },
      403
    );
  }
  const provided = request.headers.get('x-admin-key') || url.searchParams.get('key') || '';
  if (provided !== expected) {
    return jsonBody({ ok: false, error: '无权访问：ADMIN_KEY 不匹配' }, 403);
  }
  return null;
}

export default {
  async scheduled(event, env, ctx) {
    try {
      const result = await runCheck({ env, now: Date.now(), stateStore: kvStateStore(env) });
      console.log(
        'babycare-reminder cron',
        JSON.stringify({
          ok: result.ok,
          localDate: result.localDate,
          sync: result.sync,
          sent: result.messages
            .filter((m) => m.sent)
            .map((m) => ({ kind: m.kind, title: m.title, pushCode: m.pushCode })),
          warnings: result.warnings,
          errors: result.errors
        })
      );
    } catch (e) {
      console.error('babycare-reminder cron failed', e && e.stack ? e.stack : e);
    }
  },

  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, '') || '/';
    try {
      if (path === '/') {
        return jsonBody({
          ok: true,
          service: 'babycare-reminder',
          note: '管理接口：/status、/run、/send-test，需要带 key=ADMIN_KEY 或 x-admin-key 请求头'
        });
      }

      const authError = checkAdmin(request, env, url);
      if (authError) return authError;

      if (path === '/status') {
        const cfg = loadConfig(env);
        let state = null;
        let stateError = null;
        try {
          state = await kvStateStore(env).get();
        } catch (e) {
          stateError = errorMessage(e);
        }
        return jsonBody({
          ok: !stateError,
          service: 'babycare-reminder',
          config: configSummary(cfg),
          hasPushPlusToken: Boolean(env.PUSHPLUS_TOKEN),
          hasNutstoreCredentials: Boolean(env.NUTSTORE_USERNAME && env.NUTSTORE_PASSWORD),
          hasStateBinding: Boolean(env.STATE),
          state: state
            ? {
                feed: state.feed ?? null,
                vaccine: state.vaccine ?? null,
                pushDisabledDate: state.pushDisabledDate ?? null,
                errorNotifyDate: state.errorNotifyDate ?? null
              }
            : null,
          stateError
        });
      }

      if (path === '/run') {
        const dryParam = String(url.searchParams.get('dry') || '').toLowerCase();
        const dryRun = ['1', 'true', 'yes'].includes(dryParam);
        const result = await runCheck({
          env,
          now: Date.now(),
          stateStore: kvStateStore(env),
          dryRun
        });
        return jsonBody(result);
      }

      if (path === '/send-test') {
        try {
          const resp = await sendPushPlus({
            env,
            title: 'BabyCare 测试提醒 🔔',
            content: '如果你在微信里收到这条消息，说明 PushPlus 通道配置成功，BabyCare 云提醒已可以发送。'
          });
          return jsonBody({
            ok: true,
            pushCode: resp.code,
            pushData: resp.data ?? null,
            msg: resp.msg ?? ''
          });
        } catch (e) {
          return jsonBody(
            {
              ok: false,
              error: errorMessage(e),
              pushCode: e.pushplusCode ?? null,
              pushData: e.pushplusData ?? null
            },
            500
          );
        }
      }

      return jsonBody({ ok: false, error: `未知路径：${path}` }, 404);
    } catch (e) {
      return jsonBody({ ok: false, error: errorMessage(e) }, 500);
    }
  }
};

