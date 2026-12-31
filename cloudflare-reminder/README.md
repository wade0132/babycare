# BabyCare 云提醒（Cloudflare Workers + PushPlus）

App 关闭时也能收到「喂奶提醒」和「疫苗接种提醒」。

- 定时任务：Cloudflare Workers Cron（每 5 分钟，UTC 调度）
- 数据来源：只读读取坚果云 WebDAV 上的 BabyCare 同步文件 `https://dav.jianguoyun.com/dav/babycare/babycare-sync.json`（App 内开启坚果云同步）
- 推送通道：PushPlus（微信能收到，免费实名用户每天 200 条）
- 提醒规则与 App 保持一致（见下文「规则说明」）

```
Cloudflare Cron (每 5 分钟) → Worker → GET 坚果云同步文件 → 计算提醒 → POST PushPlus → 微信收到
```

## 一、前提

1. 手机上 BabyCare App 已开启「坚果云同步」，并且已成功上传过至少一次（不需要开着 App，云提醒只读云端文件）。
2. [PushPlus](https://www.pushplus.plus/) 已注册并完成实名认证，在「一对一推送」页面拿到你的 **token**。
3. 坚果云账号（登录邮箱）和「应用密码」：
   - 网页端坚果云 → 右上角头像 → 账户信息 → 安全选项 → 第三方应用管理 → 添加应用密码。
   - 注意不是坚果云登录密码，而是生成的第三方应用密码。
4. Cloudflare 账号（免费套餐即可，需要能执行 `npx wrangler`；如果从没装过 CLI，第一次会提示 `wrangler login` 走浏览器登录）。
5. **宝宝出生日期（1.0.1 起推荐从 App 同步）**：App 1.0.1 会把设置里的出生日期随同步文件写入云端（`birthDate` 字段），Worker 优先使用云端出生日期推算免疫规划疫苗计划；`wrangler.toml` 的 `BIRTH_DATE` 环境变量仅作为云端没有该字段时的兜底，不再必须填写。

## 二、部署步骤

在本目录 `cloudflare-reminder/` 下依次执行：

### 1. 安装依赖并登录 Cloudflare

```bash
npm install
npx wrangler login
```

### 2. 创建 KV 命名空间（保存提醒调度状态，避免重复提醒/漏提醒）

```bash
npx wrangler kv namespace create STATE
```

命令会输出类似：

```
[[kv_namespaces]]
binding = "STATE"
id = "abc123..."
```

把 `id` 填进 `wrangler.toml` 里的 `REPLACE_WITH_YOUR_KV_NAMESPACE_ID`，并确保 `binding` 是 `STATE`。

### 3. 配置宝宝信息与提醒参数（`wrangler.toml` 的 `[vars]`）

| 变量 | 必填 | 默认 | 说明 |
|---|---|---|---|
| `BIRTH_DATE` | 可选兜底 | 空 | 宝宝出生日期 `YYYY-MM-DD`。1.0.1 起 App 会把出生日期随同步文件写入云端 `birthDate`，Worker 优先使用云端值；仅在云端缺少该字段时才用此环境变量，两者都没有则只能提醒「已预约/自定义」的疫苗 |
| `REMINDER_INTERVAL_MINUTES` | 否 | `180` | 喂奶提醒间隔（分钟，30–720），与 App「提醒间隔」保持一致 |
| `VACCINE_REMINDER_DAYS` | 否 | `3` | 疫苗提前提醒天数（1–14），与 App 设置一致 |
| `TIMEZONE` | 否 | `Asia/Shanghai` | 计算「本地 09:00 疫苗提醒」与日期用的时区 |
| `FEEDING_REMINDER_ENABLED` | 否 | `true` | 设为 `false` 关闭喂奶提醒 |
| `VACCINE_REMINDER_ENABLED` | 否 | `true` | 设为 `false` 关闭疫苗提醒 |
| `ERROR_NOTIFY` | 否 | `true` | 同步失败时每天提醒一次 |
| `BABY_NAME` | 否 | 空 | 预留 |
| `SYNC_URL` | 否 | `https://dav.jianguoyun.com/dav/babycare/babycare-sync.json` | 坚果云同步文件地址 |
| `PUSHPLUS_CHANNEL` / `PUSHPLUS_TEMPLATE` | 否 | `wechat` / `txt` | PushPlus 渠道和模板 |

### 4. 设置密钥（不要把 token / 密码写进 `wrangler.toml`）

```bash
npx wrangler secret put PUSHPLUS_TOKEN
npx wrangler secret put NUTSTORE_USERNAME      # 坚果云登录邮箱
npx wrangler secret put NUTSTORE_PASSWORD      # 坚果云「应用密码」
npx wrangler secret put ADMIN_KEY              # 自定一个管理口令，用于 /status /run /send-test
```

### 5. 部署

```bash
npx wrangler deploy
```

部署成功会输出一个 `https://babycare-reminder.<你的子域>.workers.dev` 地址。Cron 已随 `wrangler.toml` 的 `[triggers] crons = ["*/5 * * * *"]` 生效。

### 6. 验证

把 `<你的域名>` 换成部署输出的地址，`<ADMIN_KEY>` 换成你设置的管理口令：

```bash
# 看配置和上次状态（不会发消息）
curl "https://<你的域名>/status?key=<ADMIN_KEY>"

# 只测试 PushPlus 通道，会给微信发一条测试消息
curl "https://<你的域名>/send-test?key=<ADMIN_KEY>"

# 立即执行一次检查；加 &dry=1 只计算不发送、不写状态
curl "https://<你的域名>/run?dry=1&key=<ADMIN_KEY>"
```

看到 `"ok": true` 且 `/send-test` 返回 `"pushCode": 200`，微信收到测试消息即部署成功。

## 三、规则说明（与 App 一致）

### 喂奶提醒
- 下一次提醒时间 = 最近一次喂养记录（`BREAST` / `BOTTLE_BREAST` / `FORMULA` / `SOLID`，忽略已删除和未来时间）的 `startTime` + 间隔分钟数。
- 没有喂养记录时：以 Worker 首次看到数据的时间为起点排下一次，不立即提醒。
- 新增 / 修改 / 删除喂养记录，或修改间隔后重新计时；若算出的时间已过去，则从现在起算一个完整间隔。
- 到点提醒一次；如果宝宝仍未记录喂养，则从本次提醒时刻起每隔一个完整间隔再提醒一次。

### 疫苗接种提醒
- 免疫程序表与 App 的 2026 版程序一致（乙肝、卡介苗、脊灰 IPV/bOPV、百白破、麻腮风、乙脑、流脑、甲肝等 13 个系列）。
- 每个待接种剂次在「提前 N 天」和「预约/建议接种当天」的本地 **09:00** 提醒（`TIMEZONE`，默认 `Asia/Shanghai`）。
- 同一天到期的多剂合并成一条；已接种（`DONE`）不提醒；可选程序 / 2vHPV 默认不提醒，有记录后自动纳入。
- 不会补发过去日期的提醒；当天只会发送「今天 09:00 及之后」的提醒。

## 四、注意事项与限制

- **App 设置不同步**：坚果云只同步记录、疫苗数据与 1.0.1 新增的宝宝出生日期（`birthDate`）；宝宝昵称、提醒间隔不会同步，需要在 `wrangler.toml` 里手动保持一致。
- **推送延迟**：Worker 每 5 分钟检查一次，到点后最多延迟约 5 分钟收到；疫苗提醒在 09:00–09:05 之间发出。
- **PushPlus 免费限额**：实名用户每天 200 条微信消息、每分钟最多 5 次、相同内容每小时最多 3 次。喂奶提醒频率取决于间隔设置。
- **PushPlus 错误码**：`200` 成功（异步受理，最终送达可在 PushPlus 控制台查流水号）；`900` 达到发送限额（当天停止继续发送）；`903` token 无效；`905` 未实名认证。
- **Worker 状态**：提醒状态存在 KV 里（key `babycare_state`），请勿手动删除该 KV 命名空间；删除后首次运行只会重新排程。
- **坚果云 404**：同步文件不存在时视为云端为空，不会报错。

## 五、本地测试（可选）

```bash
npm test
```

纯 Node 单测，不访问网络。需要本地 wrangler 调试时：

```bash
cp .dev.vars.example .dev.vars   # 填入测试用密钥
npx wrangler dev --test-scheduled
```

## 六、文件结构

```
cloudflare-reminder/
├── wrangler.toml          # Worker 配置、Cron、vars、KV 绑定
├── package.json
├── .dev.vars.example      # 本地调试密钥示例
├── .gitignore
├── src/
│   ├── index.js           # Worker 入口：scheduled cron + fetch 管理接口
│   ├── reminder.js        # runCheck 主流程：同步 → 提醒计算 → 推送 → 状态
│   ├── config.js          # 环境变量解析与默认值
│   ├── time.js            # 时区/日期工具
│   ├── sync.js            # 坚果云 WebDAV 只读读取
│   ├── feeding.js         # 喂奶提醒规则
│   ├── vaccines.js        # 疫苗程序表与提醒规则（移植自 App）
│   └── pushplus.js        # PushPlus 发送
└── test/
    └── reminder.test.js
```
