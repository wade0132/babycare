# 吃了没（BabyCare）

参考「亲宝宝 / 小棠育儿手记」界面风格制作的 Android 宝宝喂养与睡眠记录 App：暖奶油底色 + 玫瑰粉主色 + 柔和马卡龙色卡片，纯离线、无需联网。

## 功能

- **喂奶提醒**
  - 可开关的喂奶提醒，间隔可选 2 小时 / 2.5 小时 / 3 小时 / 4 小时，也能按 30 分钟步进自定义（30 分钟 ~ 12 小时）。
  - 逻辑：下一次提醒 = 最近一次喂养时间 + 间隔（没有记录时为现在 + 间隔）；记录、修改、删除喂养记录后自动重新计时并清除已弹出的通知；到点未记录则每隔一个间隔再提醒一次。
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
  - 宝宝昵称、出生日期（自动计算年龄）、主要照护人；提醒开关、间隔、测试通知、通知权限状态；清空全部记录（二次确认）；关于与隐私说明。

## 技术栈

- Kotlin 2.4.21 + Jetpack Compose（Material 3，Compose BOM 2026.11.01）
- 单 Activity + 简单状态导航（无额外 Navigation 依赖）
- 本地存储：`SQLiteOpenHelper`（`babycare.db`，表 `records`）+ `SharedPreferences`（设置与提醒时间）
- 提醒：`AlarmManager.setAndAllowWhileIdle` + `BroadcastReceiver` + `NotificationCompat`（无需精确闹钟权限）
- minSdk 26 / targetSdk 37 / compileSdk 37.2，JDK 17 字节码
- 依赖只有 AndroidX / Compose / JUnit，无网络权限

## 目录结构

```
app/src/main/java/com/babycare/app/
├── BabyCareApp.kt              # 创建通知渠道
├── MainActivity.kt             # 入口 Activity，处理通知点击「记录喂养」
├── data/
│   ├── Models.kt               # Record / RecordType / 选项常量
│   ├── Repository.kt           # SQLiteOpenHelper + 增删改查
│   ├── Prefs.kt                # AppSettings 与 SharedPreferences
│   ├── Stats.kt                # 统计逻辑 + ReminderLogic（纯函数，有单测）
│   └── TimeText.kt             # 时长文案
├── reminder/
│   ├── ReminderScheduler.kt    # 提醒调度、通知、稍后提醒、测试通知
│   ├── ReminderReceiver.kt     # 到点广播 / 稍后提醒广播
│   └── BootReceiver.kt         # 开机后恢复提醒
└── ui/
    ├── Theme.kt / Format.kt / Components.kt
    ├── MainViewModel.kt
    ├── AppRoot.kt              # 顶栏 + 底部导航 + 添加/编辑弹层
    ├── AddRecordSheet.kt       # 添加 / 编辑记录面板（全部类型）
    ├── TodayScreen.kt / TrendsScreen.kt / ScheduleScreen.kt / SettingsScreen.kt
app/src/test/java/com/babycare/app/LogicTest.kt   # 12 个单元测试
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
gradle.bat --no-daemon testDebugUnitTest    # 12 个单元测试
```

> `gradle.properties` 已加 `android.overridePathCheck=true`，因此在中文路径下 `assembleDebug` 也能直接成功；但单元测试建议在 ASCII 路径（目录联接即可）下运行。项目自带的 `gradlew.bat` 在包含中文的路径下会因批处理脚本编码问题找不到 wrapper jar，请改用上面的目录联接或本机 `gradle`。

## 安装到手机

- 方式一：把 `dist/babycare-v1.0.0.apk` 发到手机（或 `adb install -r dist/babycare-v1.0.0.apk`）后点击安装，需要允许「安装未知来源应用」。
- 方式二：手机开启 USB 调试并连接电脑后执行 `adb install -r dist/babycare-v1.0.0.apk`。

APK 使用 Android 默认 debug 签名，仅用于自用/测试；上架应用商店需替换为自己的发布签名。

## 提醒说明与限制

- 提醒使用 `setAndAllowWhileIdle`（非精确闹钟），在 Doze 模式下系统可能延迟几分钟送达。
- 部分国产 ROM（MIUI / ColorOS / HarmonyOS 等）会限制后台自启或杀进程；如收不到提醒，请在系统设置中允许本应用自启动、关闭电池优化并开启通知。
- 通知权限被关闭时提醒不会显示，但时间仍会照常计算；重新授权后下一次提醒正常出现。
- 数据只保存在应用私有目录（`babycare.db` 与 `babycare_prefs`），卸载或清空后不可恢复，暂未提供云同步/导出。

## 相比参考界面新增 / 简化之处

- 参考图是微信小程序「小棠育儿手记」，本应用为独立原生 Android 实现，沿用其暖色系与卡片布局，但未使用其名称、图标或素材；应用名为「吃了没」。
- 参考图底部的「家庭 / 成长圈」属于社交功能，本应用未实现，改为本地「设置」页。
- 在参考图的喂养、睡眠、尿布、洗澡、测量、随记基础上，增加了趋势页的睡眠图表与辅食类型分布，以及可自定义的提醒间隔。
