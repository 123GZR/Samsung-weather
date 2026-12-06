# 视觉识别验收记录（虚拟机 + 真机）

> 依据 `DEVELOPMENT.md` §9 检查项 1–6。模拟器只能覆盖「能跑通 + 视觉字段」层，
> 桌面卡片/系统签名/流畅度类结论一律标「待真机」。
> 运行环境：云电脑 QEMU TCG（Wear OS 3 / Android 11，400×400），操作规范见 `docs/vm.md`。
> 基线 APK：`Weather-1.1.30.60`（versionCode 113060000）。

---

## 0. 验收矩阵（mod.5，2026-12-07 00:20 收口）

| # | §9 检查项 | 结论 | 证据 |
| --- | --- | --- | --- |
| 1 | 桌面卡片：温度/图标/城市名与原版一致 | **待真机**（模拟器无三星框架与 One UI 表盘卡片） | — |
| 2 | 详情页：实时/逐时/多日完整，无空白项 | **PASS（实时/逐时）**；多日仅数据层 PASS（Room 7 行），该机型 UI 未提供逐日页 | `mod5-main-zhCN.png`、`mod5-hourly.png`、DB `TABLE_DAILY_INFO=7` |
| 3 | 独立联网：无手机、无蓝牙仍能刷新 | **PASS** | 模拟器从未配对手机；`save weathers ok` + QWeather 专属 host 直连 |
| 4 | 数据时效：更新时间随刷新变化 | **PASS** | `mod5-updated-time.png` 显示「已更新 下午11:43 / 11:46」，DB `COL_WEATHER_UPDATE_TIME` 随之推进 |
| 5 | 异常态：断网显示缓存并提示过期，不崩溃 | **PASS（缓存+不崩溃）**；「过期」文案原包无该资源，属原厂 UI 缺失 | `mod5-offline-cached.png` + `UnknownHostException` 日志 |
| 6 | 重启恢复：重启后组件自动恢复显示 | **PASS（数据与展示恢复）**；开机自动刷新 **待真机**（见 §3.4） | `mod5-after-reboot.png` |
| 7 | 中文界面（用户反馈项） | **PASS** | 见 §1 |

---

## 1. 问题 V1：界面是英文（用户反馈）

**现象**：用户截图显示 `Weather / Add`，怀疑拿到的是英文版安装包。

**证据**：
- APK 资源含完整中文：`reverse/apk-mod/res/values-zh-rCN/strings.xml` 674 条（`weather=天气`、`add=添加`）。
- `aapt dump badging` 默认语言下 `application-label:'Weather'`，系统语言 zh-CN 时桌面名显示「天气」（logcat `ActivityLauncherApp{label=天气}`）。
- 模拟器原 `persist.sys.locale=en-US`，切换 `zh-CN` 后同一页面（未改一行代码）显示「天气 / 添加」（`docs/evidence/wave1-empty-zhCN.png`）。

**根因**：不是构建问题，界面语言跟随系统 locale；之前的英文截图来自 en-US 的模拟器。

**处置**：验收环境统一改为 zh-CN（`adb root; setprop persist.sys.locale zh-CN; setprop ctl.restart zygote`，框架重启约 1 分钟）。

---

## 2. 问题 V2：落库链全部 `InvocationTargetException`（mod.3）

**现象**（logcat `[WEATHER-MOD]`，证据 `docs/evidence/wave1-mod.log`）：

```
save weathers failed: java.lang.reflect.InvocationTargetException
restore auto refresh failed: java.lang.reflect.InvocationTargetException
data sync failed: java.lang.reflect.InvocationTargetException
diagnostics failed: java.lang.reflect.InvocationTargetException: null
injected key=cityId:represent weathers=1 representExist=unknown daoCount=unknown
complication requester unavailable: java.lang.NoSuchFieldException: INSTANCE
```

取数与 DTO 组装是成功的（`weathers=1`），失败点在「官方落库」的反射调用。主页面因此仍停在空态「添加」。

**根因定位**（smali 证据）：
1. `X2/s.invoke(List, M4/d)` 是 Kotlin 协程状态机，入口处 `new-instance LX2/q` 用传入的 continuation 作为 completion。
2. `LX2/q.<init>` → `LO4/c.<init>(M4/d)` → 对 completion 调 `getContext()`；`O4/c.getContext()` 内有 `checkNotNull(_context)`（`smali_classes2/O4/c.smali:56`）。
3. mod.3 的 `ModCont extends O4.c` 且 `super(null)` → `_context == null` → 构造 continuation 时立刻 NPE，被反射包成 `InvocationTargetException`。
4. 同类问题：`O4/a.resumeWith` 结尾还会对 `completion` 做非空校验，`super(null)` 也让 fire-and-forget 回调必然 NPE。

**修复（mod.4，最小改动）**：`ModCont` 不再继承 `O4.c`，改为直接实现 `M4.d`：
- `getContext()` 返回 `EmptyCoroutineContext`（`M4.j.a`，反射取）；
- `resumeWith()` 只记录结果并唤醒等待者，不参与状态机；
- 顺带把 `complication` 的 `INSTANCE` 改为 `Companion`（该类是 interface + Companion），并把反射异常日志改为剥开 cause 链输出。

产物：`build/Weather-1.1.30.60-mod.4.apk`（SHA-256 见 `docs/artifact.md`）。

---

## 3. 回归结果（mod.5，2026-12-07）

环境：云电脑 QEMU TCG，Wear OS 3 / Android 11，`persist.sys.locale=zh-CN`，未配对手机、蓝牙不可用。

### 3.1 落库链（mod.4 修复回归）

```
[WEATHER-MOD] save weathers ok
[WEATHER-MOD] save profile ok
[WEATHER-MOD] restore auto refresh ok
[WEATHER-MOD] data sync ok
[WEATHER-MOD] injected key=cityId:101280805 weathers=1 representExist=1 daoCount=1
```

DB 实测（`adb pull .../databases/WeatherClock`）：`TABLE_WEATHER_INFO=1`（`cityId:101280805`，佛山，25.0℃，阴）、`TABLE_HOURLY_INFO=24`、`TABLE_DAILY_INFO=7`。

### 3.2 主页面（问题 V3 回归）

mod.3 用 `cityId:represent` 时主页面停在「添加」；改为普通城市 key 后主页面直接渲染代表城市：
`docs/evidence/mod5-main-zhCN.png`（佛山 / 25° / 体感 27° / 29° 24°）。
逐时页 `docs/evidence/mod5-hourly.png`（1:00–5:00，图标/降水/温度齐全，无空白）。

### 3.3 异常态（断网）

`svc wifi disable; svc data disable` → 手动触发一轮：

```
[WEATHER-MOD] mod updater failed: java.net.UnknownHostException: Unable to resolve host "k76aq2e5g7.re.qweatherapi.com"
```

进程存活（未崩溃），界面继续显示缓存且「已更新 下午11:46」（`docs/evidence/mod5-offline-cached.png`）。
注：原包字符串资源中无「过期」类文案（`values-zh-rCN/strings.xml` 无匹配），过期提示不是原厂 UI 能力，不改 UI 的前提下只能以「已更新时间」体现时效。

### 3.4 重启恢复（新发现问题 V4）

- **数据与展示恢复：PASS**。`adb reboot` → `sys.boot_completed=1` → 打开天气：`docs/evidence/mod5-after-reboot.png`（佛山 25°，无需手动刷新）。
- **开机自动刷新：待真机**。`BOOT_COMPLETED` 已入队并把我方 `ModReceiver` 选中（`dumpsys activity broadcasts` 可见 `curReceiver=...ModReceiver`、进程已起），但 TCG 下进程冷启动约 40s，超过广播预算，日志与落库都未发生；真机冷启动亚秒级，模拟器对该项无判定力。
- **新发现问题 V4（模拟器边界）**：授予定位权限后，官方 WorkManager 前台任务抛
  `IllegalArgumentException: Invalid notification (no valid small icon)` → 进程崩溃。
  该通知由原包 `androidx.work.impl.foreground.SystemForegroundService` 构造，图标为三星框架资源；通用镜像无三星框架，属模拟器边界，真机需复核。

### 3.5 触发方式（本轮实测）

`ModReceiver` 为 `exported=false`，`adb shell am broadcast` 会被系统拒绝（`Permission Denial: ... is not exported from uid ...`）。可用触发：

- `adb root` 后再 `am broadcast -a com.samsung.android.watch.weather.mod.ACTION_REFRESH -p com.samsung.android.watch.weather`（root 可送达）；
- 覆盖安装（`adb install -r`）触发 `MY_PACKAGE_REPLACED`（真机同路径）。
