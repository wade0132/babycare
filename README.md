# 吃了没（BabyCare）

参考「亲宝宝 / 小棠育儿手记」界面风格制作的 Android 宝宝喂养与睡眠记录 App：暖奶油底色 + 玫瑰粉主色 + 柔和马卡龙色卡片。记录**本地优先**保存，无需注册账号；可选开启**坚果云 WebDAV 多端同步**，同一坚果云账户下的多台手机自动合并最新记录。

## 功能

- **坚果云 WebDAV 多端同步（可选）**
  - 设置页填写坚果云账号（邮箱）与**应用密码**，打开「多端同步」即可；应用密码使用 Android Keystore（AES/GCM）加密后保存在本机，不落明文。
  - 云端只读写你自己坚果云账户中的 `https://dav.jianguoyun.com/dav/babycare-sync.json`，不经过任何第三方服务器。
  - 自动同步时机：打开 / 回到前台立即同步；前台每 30 秒检查一次云端；新增、编辑、删除、清空记录后约 0.8 秒自动上传；设置页可随时点「立即同步」。
  - **按最新修改时间合并**：每条记录有跨设备稳定 `uid` 与 `updatedAt`，同一 `uid` 取 `updatedAt` 更新的一方；时间戳相同则 tombstone（删除标记）优先，再按内容指纹字典序裁决，保证多端结果确定、收敛。
  - **合并绝不删除本机数据**：先做「本机 ∪ 云端」并集再写回本机，只插入/更新、从不执行 SQL `DELETE`；远端缺失的本机记录原样保留并会重新上传。拉取成功但上传失败时，已合并的新记录也已保存在本机，下次继续上传。
  - **删除用软删除（tombstone）**：删除 / 清空只打 `deleted = 1` 标记并刷新 `updatedAt`，随同步传播到其他设备；本机数据库行始终保留，且更新的编辑可以再次覆盖更旧的删除标记。清空全部记录属于用户明确操作，开启同步时会同步到同一账户的其他设备（对话框有提示）。
  - **冲突处理**：每次都「拉取 → 合并 → 写本机 → 上传」；上传带 `If-Match: <ETag>`（更新）或 `If-None-Match: *`（首次创建）；若其他设备抢先写入返回 412 冲突，会重新拉取、重新合并后再上传（最多重试 3 次）。服务器不支持条件请求（400/501）或只返回弱 ETag 时自动退回普通 PUT。
  - **异常保护**：云端文件损坏、缺少版本、版本高于当前应用或含未知记录类型时直接中止同步并提示，绝不用不完整的数据覆盖云端或清空本机。
  - **断网 / 异常处理**：断网、超时、DNS 失败、401/403、429、5xx 等都会显示明确的失败原因与最近尝试时间，不会误报「同步成功」；离线时照常记录，同步保持开启时回到前台或下一次轮询会自动重试，也可手动点「立即同步」。网络异常时本机记录不会丢失或被回滚。
  - 仅同步喂养 / 睡眠 / 尿布 / 洗澡 / 测量 / 随记等**记录**；宝宝昵称、提醒间隔等本机设置不同步。
- **喂奶提醒**
  - 可开关的喂奶提醒，间隔可选 2 小时 / 2.5 小时 / 3 小时 / 4 小时，也能按 30 分钟步进自定义（30 分钟 ~ 12 小时）。
  - 逻辑：下一次提醒 = 最近一次喂养时间 + 间隔（没有记录时为现在 + 间隔）；记录、修改、删除喂养记录后自动重新计时并清除已弹出的通知；从其他设备同步到新的喂养记录后也会重新计时；到点未记录则每隔一个间隔再提醒一次。
  - 通知操作：**记录喂养**（直接打开添加面板）、**稍后 15 分钟**；支持「发送测试提醒」。
  - 重启手机 / 覆盖安装后自动恢复提醒（`BOOT_COMPLETED` / `MY_PACKAGE_REPLACED`）。
  - Android 13+ 首次启动会请求通知权限，设置页会显示权限状态。
- **喂养记录**
  - 母乳亲喂：亲喂时长（5 分钟步进 + 快捷选项）、侧别（左侧 / 右侧 / 双侧）。
  - 母乳瓶喂 / 配方奶：奶量（ml，快捷选项 + 步进器 + 输入框）。
  - 辅食：**辅食类型**（米粉、蔬菜、水果、肉泥、蛋黄、粥、面条、其他）+ 食物名称。
  - 每条记录可填时间、负责人（妈妈 / 爸爸 / 奶奶 / 爷爷 / 外婆 / 外公）与备注。
- **睡眠记录**
  - 入睡时间、醒来时间，自动计算时长；支持跨午夜（醒来时间早于入睡时间按次日处理）；快捷时长 30 分钟 / 1 小时 / 1.5 小时 / 2 小时。
- **其他记录**（对应参考界面六宫格）：尿布（小便 / 大便 / 混合）、洗澡、测量（体重 kg / 身高 cm）、随记。
- **今天页**
  - 宝宝昵称 + 月龄横幅、查看日程、上次喂养卡片（时间、类型、奶量/时长、负责人、距今多久）。
  - 日期切换（可回看历史，不能选未来）、六宫格快捷记录。
  - 今日待办：喂奶提醒开关与下次提醒倒计时、补充维生素 AD 打卡。
  - 当日概览：已知奶量、平均间隔、睡眠时长、喂养次数（均含较前日对比）。
  - 当日记录时间线，点击任意记录可编辑或删除。
- **趋势页**
  - 近 7 天 / 近 14 天切换；日均奶量、日均睡眠、喂养次数、辅食次数汇总。
  - 每日奶量柱状图、每日睡眠柱状图（跨午夜的睡眠按小时切分到两天）、辅食类型分布。
- **日程页**
  - 下次喂奶提醒卡片、快捷间隔切换、按时间排序的当日日程（含提醒节点）。
- **设置页**
  - 宝宝昵称、出生日期（自动计算年龄）、主要照护人；提醒开关、间隔、测试通知、通知权限状态。
  - 坚果云多端同步：账号、应用密码、启用开关、立即同步、同步状态 / 失败原因 / 最近同步时间。
  - 清空全部记录（二次确认）；关于与隐私说明。

## 坚果云同步使用说明

1. 在[坚果云](https://www.jianguoyun.com/)网页端登录，进入 **账户信息 → 安全选项 → 添加应用密码**，生成一个应用密码（不是坚果云登录密码）。
2. 打开 App「设置 → 坚果云多端同步」，填写坚果云账号（常用邮箱）与应用密码，打开「多端同步」开关或直接点「☁️ 立即同步」。状态栏显示「上次同步成功」即已生效。
3. 在另一台手机安装同一 App，填写**相同的坚果云账号与应用密码**并开启同步。打开应用或回到前台时会自动拉取并合并；两端都保持前台时最多约 30 秒即可看到对方新增的记录。

云端文件固定为 `https://dav.jianguoyun.com/dav/babycare-sync.json`（在坚果云根目录下可见名为 `babycare-sync.json` 的文件），请勿手动编辑；如果手动改坏或放入了不兼容的新版本格式，App 会报错并停止同步而不会覆盖它，删除/还原该文件后即可恢复。

## 同步策略与边界

- **数据安全**：合并只做并集与逐条「较新者胜出」，不会因为远端为空、远端缺少某条记录或网络失败而删除本机任何记录；本机唯一会改变可见性的删除来自用户自己点击删除/清空，以及其他设备更新的 tombstone。
- **冲突窗口**：应用层「先合并再上传」加上 ETag 条件请求可避免绝大多数并发覆盖；若服务器忽略条件请求，两台设备在极端同时上传时仍可能有毫秒级窗口，但下一次同步会通过并集合并恢复所有记录。
- **时钟**：`updatedAt` 取自设备系统时间，请保持手机时间自动同步；若某台设备时钟严重偏快，它的旧编辑可能被误判为更新。这是「按最新时间合并」策略的固有限制。
- **后台同步**：应用没有常驻后台服务或定时任务；App 进程存活（含切到后台未被系统回收）时每 30 秒轮询一次，否则在下次打开 / 回到前台时立即同步。需要系统级后台定时同步时，可再引入 WorkManager。
- **频率**：每 30 秒一次 GET 轮询约合 60 次/30 分钟，加上每次变更的一次 GET + PUT，远低于坚果云 WebDAV 的常见频率限制；多台设备共用同一账号时请求数会累加。
- **凭据**：账号明文保存在应用私有 `SharedPreferences`，应用密码用 Android Keystore 密钥加密后存入独立 `babycare_secrets`；密码不会进入日志或同步文件。通过系统备份恢复到新手机时密文无法解密，需要重新输入应用密码。
- **版本兼容**：同步文件 `schemaVersion = 1`；遇到更高版本或未知 `RecordType` 会停止同步并提示升级 App，避免旧版本覆盖新数据。

## 技术栈

- Kotlin 2.4.21 + Jetpack Compose（Material 3，Compose BOM 2026.11.01）
- 单 Activity + 简单状态导航（无额外 Navigation 依赖）
- 本地存储：`SQLiteOpenHelper`（`babycare.db`，表 `records`，数据库版本 2）+ `SharedPreferences`（`babycare_prefs` 设置与同步状态、`babycare_secrets` 加密后的应用密码）
  - v1 → v2 自动迁移：新增 `uid`（稳定 UUID，旧记录迁移时随机生成并保留原有 `id`）、`updated_at`、`deleted` 列与唯一索引，已有记录不丢失。
- 同步：`HttpURLConnection` 直连坚果云 WebDAV（GET / PUT + ETag 条件请求）+ 内置 `org.json` 解析；不引入第三方网络库
- 安全：Android Keystore `AES/GCM/NoPadding` 加密应用密码
- 提醒：`AlarmManager.setAndAllowWhileIdle` + `BroadcastReceiver` + `NotificationCompat`（无需精确闹钟权限）
- minSdk 26 / targetSdk 37 / compileSdk 37.2，JDK 17 字节码
- 权限：通知、开机广播、`INTERNET`（仅用于坚果云同步）

## 目录结构

```
app/src/main/java/com/babycare/app/
├── BabyCareApp.kt              # 创建通知渠道
├── MainActivity.kt             # 入口 Activity，处理通知点击「记录喂养」
├── data/
│   ├── Models.kt               # Record / RecordType / 选项常量（含 uid / updatedAt / deleted）
│   ├── Repository.kt           # SQLiteOpenHelper + 增删改查 + v1→v2 迁移 + 同步写回（不物理删除）
│   ├── Prefs.kt                # AppSettings / SyncMeta 与 SharedPreferences
│   ├── SecretStore.kt          # Android Keystore AES/GCM 加密保存应用密码
│   ├── SyncModels.kt           # 同步记录模型、合并规则、JSON 编解码、RemoteStore 接口
│   ├── Stats.kt                # 统计逻辑 + ReminderLogic（纯函数，有单测）
│   └── TimeText.kt             # 时长文案
├── sync/
│   ├── WebDavClient.kt         # 坚果云 WebDAV 客户端（GET/PUT、Basic 认证、条件请求、错误映射）
│   ├── SyncEngine.kt           # 拉取 → 合并 → 写本机 → 上传 / 冲突重试（纯 JVM 可测）
│   └── SyncManager.kt          # Android 侧协调：读取配置与密码、IO 线程执行、记录同步结果
├── reminder/
│   ├── ReminderScheduler.kt    # 提醒调度、通知、稍后提醒、测试通知
│   ├── ReminderReceiver.kt     # 到点广播 / 稍后提醒广播
│   └── BootReceiver.kt         # 开机后恢复提醒
└── ui/
    ├── Theme.kt / Format.kt / Components.kt
    ├── MainViewModel.kt        # 状态管理、同步去抖/轮询/手动触发、同步后刷新记录与提醒
    ├── AppRoot.kt              # 顶栏 + 底部导航 + 添加/编辑弹层 + 前台轮询
    ├── AddRecordSheet.kt       # 添加 / 编辑记录面板（全部类型）
    ├── TodayScreen.kt / TrendsScreen.kt / ScheduleScreen.kt / SettingsScreen.kt
app/src/test/java/com/babycare/app/
├── LogicTest.kt                # 12 个原有逻辑测试
└── SyncTest.kt                 # 33 个同步测试（合并、编解码、引擎冲突/离线、WebDAV 客户端）
```

## 构建

环境要求：JDK 21（本机 `C:\Users\Wade\tools\jdk-21.0.2`）、Android SDK（本机 `C:\Users\Wade\tools\sdk`，含 `platforms/android-37.2` 与 build-tools 37.0.0）、Gradle 9.9.1。

`local.properties` 已写入本机 SDK 路径。

```powershell
$env:JAVA_HOME = 'C:\Users\Wade\tools\jdk-21.0.2'
$env:Path = "$env:JAVA_HOME\bin;C:\Users\Wade\tools\gradle-9.9.1\bin;$env:Path"

# 项目位于中文路径时，AGP 的单元测试 worker 可能找不到测试类；通过 ASCII 目录联接构建最稳：
# cmd /c mklink /J C:\Users\Wade\babycare_build "C:\Users\Wade\Documents\默认项目\babycare"
cd C:\Users\Wade\babycare_build
gradle.bat --no-daemon assembleDebug        # 生成 app/build/outputs/apk/debug/app-debug.apk
gradle.bat --no-daemon testDebugUnitTest    # 45 个单元测试（12 逻辑 + 33 同步）
```

> `gradle.properties` 已加 `android.overridePathCheck=true`，因此在中文路径下 `assembleDebug` 也能直接成功；但单元测试建议在 ASCII 路径（目录联接即可）下运行。项目自带的 `gradlew.bat` 在包含中文的路径下会因批处理脚本编码问题找不到 wrapper jar，请改用上面的目录联接或本机 `gradle`。

## 安装到手机

- 方式一：把 `dist/babycare-v1.0.0.apk` 发到手机（或 `adb install -r dist/babycare-v1.0.0.apk`）后点击安装，需要允许「安装未知来源应用」。
- 方式二：手机开启 USB 调试并连接电脑后执行 `adb install -r dist/babycare-v1.0.0.apk`。
- 从旧版本覆盖安装时 `versionCode` 不变但签名相同，可直接 `adb install -r` 或点击安装覆盖；SQLite 会自动从 v1 迁移到 v2，已有记录保留。

APK 使用 Android 默认 debug 签名，仅用于自用/测试；上架应用商店需替换为自己的发布签名。

## 提醒说明与限制

- 提醒使用 `setAndAllowWhileIdle`（非精确闹钟），在 Doze 模式下系统可能延迟几分钟送达。
- 部分国产 ROM（MIUI / ColorOS / HarmonyOS 等）会限制后台自启或杀进程；如收不到提醒，请在系统设置中允许本应用自启动、关闭电池优化并开启通知。
- 通知权限被关闭时提醒不会显示，但时间仍会照常计算；重新授权后下一次提醒正常出现。
- 数据保存在应用私有目录（`babycare.db`、`babycare_prefs` 与 `babycare_secrets`），无内置导出/备份文件功能；开启坚果云同步后，记录会在你自己的坚果云账户中保留一份同步文件。卸载应用或清空记录后本机数据无法恢复。

## 相比参考界面新增 / 简化之处

- 参考图是微信小程序「小棠育儿手记」，本应用为独立原生 Android 实现，沿用其暖色系与卡片布局，但未使用其名称、图标或素材；应用名为「吃了没」。
- 参考图底部的「家庭 / 成长圈」属于社交功能，本应用未实现，改为本地「设置」页（其中提供可选的坚果云多端同步）。
- 在参考图的喂养、睡眠、尿布、洗澡、测量、随记基础上，增加了趋势页的睡眠图表与辅食类型分布、坚果云多端同步，以及可自定义的提醒间隔。
