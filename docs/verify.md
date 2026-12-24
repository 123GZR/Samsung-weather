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

---

## 4. mod.6 / mod.7 验收（2026-12-11，虚拟机）

环境同 §0：云电脑 QEMU TCG，Wear OS 3 / Android 11，400×400，`persist.sys.locale=zh-CN`，**未配对手机、蓝牙不可用**。
基线：`wearos3-20261207-0020-mod.5已验.tar.gz`；被测包：`mod.6` → 修复包 `mod.7`。

### 4.1 验收矩阵

| # | 项 | 结论 | 证据 |
| --- | --- | --- | --- |
| 2 | 详情页实时/逐时完整 | **PASS**（佛山 14°、体感 11°、16°/12°；逐时卡片图标/降水/温度齐全） | `mod7-main-verified.png` |
| 3 | 独立联网（无手机/无蓝牙） | **PASS** | `save weathers ok` + `injected key=cityId:101280805 weathers=1` |
| 4 | 数据时效 | **PASS**（两轮刷新 14° / 16° 与体感 11° / 12° 随之变化） | `mod7-main-zhCN.png` vs `mod7-main-verified.png` |
| 7 | 中文界面 | **PASS** | 「佛山 / 体感温度 / 添加」 |
| 8 | **mod.6：添加不再弹蓝牙** | **PASS** | 全量 logcat 中 `BtConnectionDialog|CheckYourBluetooth|connect_using_bluetooth|BT_PROVIDER|BT_CONNECTION` **0 命中** |
| 9 | **mod.6：添加走 standalone 链** | **PASS** | `startCompanionScenario] from 27 code 34` → `startStandaloneScenario] from 2/21/1/23/22/4` |
| 10 | mod.6：添加端到端（真正落一条「当前位置」） | **BLOCKED（模拟器边界）** | `LocationProviderCondition] status GPS_ONLY`（`NLP:false / GPS:true`），中国区要求高精度 |
| 11 | **mod.7：前台通知崩溃修复** | **PASS** | 修复前 `Invalid notification (no valid small icon)` 必现杀进程；修复后连续 ≥10 分钟无崩溃 |

### 4.2 蓝牙门禁去除（用户真机反馈项）

- 空态主页面（`pm clear` 后冷启）显示「天气 / 添加」，点击「添加」后**不再出现**「请使用蓝牙连接，然后重试」。
- 实际弹出顺序（均为原厂中文定位前置 UI）：
  1. 「允许天气访问以下数据：可选 位置」（`mod7-add-location-perm.png`）
  2. 「使用当前位置 / 您是否希望使用设备的精确位置… / 始终同意」（`mod7-add-precise-location.png`）
  3. 系统权限弹窗「天气使用此权限 / Location」（`m7-add-9`，未入档）
  4. 「定位方法将设为 GPS、WLAN 和移动网络」+「确定/稍后」（`mod7-add-location-method.png`）
- 条件链日志（`docs/evidence/mod7-add-chain.log`）：

```
startCompanionScenario] from 27 code 34          # StandaloneCondition 恒 IS_STANDALONE
startStandaloneScenario] from 2  code 0          # NETWORK
startStandaloneScenario] from 21 code 0 / 22     # CHINA_LOCATION_AUTHORITY
startStandaloneScenario] from 1  code 0          # PP_AGREEMENT
startStandaloneScenario] from 23 code 0          # KIDS
startStandaloneScenario] from 22 code 0          # CHINA_PERMISSION_NOTICE
WeatherLocationService] NLP : false / GPS : true
LocationProviderCondition] status GPS_ONLY       # 停在定位方法检查
startStandaloneScenario] from 4  code 12
```

### 4.3 模拟器边界：定位方法=高精度

`AbsWeatherLocationService.getSensorState()` 以 `isProviderEnabled("network")` 与 `("gps")` 组合判定；
通用 Wear 镜像**没有 `network` provider**（`NLP:false`），中国区 `LocationProviderCondition` 要求
`HIGH_ACCURACY`（GPS+WLAN/移动网络），因此添加流程停在「定位方法」引导，进不了
`StartStandaloneCurrentLocationAddition` → `AddCurrentLocationWorker`。
真机（Watch 4C / One UI 8，有三星与 GMS NLP）默认为高精度，应可一次通过；**该项标「待真机」**。

### 4.4 mod.7 修复（前台服务空通知）

- 崩溃：`androidx.work.impl.foreground.SystemForegroundService` 启动即抛
  `IllegalArgumentException: Invalid notification (no valid small icon)`，随后 `Force finishing activity .WeatherActivity`，进程 `has died`。
- 根因：`ForegroundInfoKt.getRefreshForegroundInfo()` 返回 `ForegroundInfo(4, 8, new Notification())`——图标为空。
- 修复：`scripts/mod/patch-fgs-notification.py` 在该通知上 `setSmallIcon(android.R.drawable.stat_notify_sync)`。
- 回归：安装后连续运行 10 分钟以上，主页面/刷新/添加/落库均正常，未再出现该异常。

### 4.5 本轮未复测项

- §9 第 1 项（桌面卡片）与第 6 项「开机自动刷新」：仍为 `待真机`（沿用 mod.5 结论）。
- §9 第 5 项（断网异常态）：本轮未改网络链，沿用 mod.5 结论。
- §9 第 6 项（重启恢复）：本轮未重启复测，沿用 mod.5 结论。

## 5. mod.8 验收（2026-12-12，虚拟机）

环境：云电脑 QEMU TCG，Wear OS 3 / Android 11，400×400，`persist.sys.locale=zh-CN`，未配对手机、蓝牙不可用。
被测包：`build/Weather-1.1.30.60-mod.8.apk`；采用 `pm clear` / 覆盖安装验证无预置城市与数据保留。

### 5.1 验收矩阵

| # | 项 | 结论 | 证据 |
| --- | --- | --- | --- |
| 1 | 清洁安装无城市 | **PASS**：`weather_mod_cities.xml` = `[]`，主页面「天气/添加」 | `mod8-main-empty.png`、`mod8-final-clean-main.png` |
| 2 | 空态「添加」进入新页 | **PASS**：不弹蓝牙，直接「地点」页 | `mod8-add-from-empty.png` |
| 3 | 搜索城市 | **PASS**：`guangzhou`、`shenzhen` 均返回结果；标题/行/图标正常 | `mod8-search.png` |
| 4 | 添加城市 | **PASS**：广州/深圳落库 `weathers=2`、`daoCount=2`；主页面渲染 | `mod8-added.png`、`mod8-main.png` |
| 5 | GPS 当前位置 | **PASS**：`geo fix 113.12 23.02` 反查「禅城 / 广东省 佛山」并添加 | `mod8-gps.png` |
| 6 | 删除城市 | **PASS**：官方全屏确认；删深圳后剩禅城；删最后一个回空态 | `mod8-delete-dialog.png`、`mod8-empty-page.png` |
| 7 | 入口可达（standalone） | **PASS**：详情页底部「管理位置」→ 地点页「城市管理」→ 新页 | `mod8-manage-locations.png`、`mod8-locations-footer.png` |
| 8 | 表圈滚动 | **PASS**：`virtio_input_rotary` 注入可上下滚动；搜索框聚焦仍生效 | `mod8-rotary-down.png`、`mod8-rotary-up.png` |
| 9 | 重复/空态 | **PASS**：搜索无结果空态/错误层存在；重复添加走 `contains` 拦截 | 代码 + 页面截图 |
| 10 | 无热门城市 | **PASS**：`GeoClient` 仅 `/geo/v2/city/lookup`；selfcheck 静态断言 | `selfcheck.py` |
| 11 | 本地无预置城市 | **PASS**：`config.properties` 无 `default.*`/`location.key`；`CityStore` 默认空 | `selfcheck.py` |

最终全量包 `build/Weather-1.1.30.60-mod.8.apk` 已 `uninstall` → 清洁安装；启动前 `/data/data/.../shared_prefs/weather_mod_cities.xml` 不存在，启动后主页面为「天气 / 添加」，见 `mod8-final-clean-main.png`。该轮模拟器曾出现 Wear OS SystemUI ANR/黑屏，属 TCG 高负载，重启 SystemUI 后恢复，不影响包内逻辑。

### 5.2 表圈证据

- 模拟器输入设备：`virtio_input_rotary`，`/dev/input/event13`，仅 `REL_WHEEL`；Android 映射 `SOURCE_ROTARY_ENCODER`，`AXIS_SCROLL` 范围 `-1..1`，每格 `≈0.0138`。
- 注入：`sendevent /dev/input/event13 2 8 -1; sendevent /dev/input/event13 0 0 0`。
- 应用日志：`rotary action=8 scroll=-0.0138 source=4194304`；列表从「禅城」滚到「添加城市/添加当前位置」，反向滚回。
- 结论：表圈通路 PASS；手感（每格步长）需真机确认。

### 5.3 本轮问题与修复

| 现象 | 根因 | 修复 | 回归 |
| --- | --- | --- | --- |
| standalone 下无入口 | 官方 `BottomButtonsViewHolder` / `LocationsFragment` 在 standalone 隐藏“管理位置/在手机上管理” | smali 补丁强制显示/添加 footer | PASS |
| section 标题首字被圆屏裁切 | 9dp 起始边距落在圆外 | `gravity=center` + 36dp 横向边距 | PASS |
| 搜索条方形、圆屏削角 | 直接使用矩形底色 | 新增 24dp 圆角 `mod_search_background` | PASS |
| 表圈无反应 | 搜索框抢焦点；`AXIS_VSCROLL=0`，值在 `AXIS_SCROLL`；每格仅 0.0138 | `dispatchGenericMotionEvent` 前置拦截；补 `AXIS_SCROLL`；归一化值 ×40 | PASS |
| 快速注入 6 格触发一次 ANR 弹窗 | TCG 负载 11+，应用 73% CPU；`Input dispatching timed out (no focused window)` | `Wait` 后恢复；真机不据此判定 | 边界 |

### 5.4 待真机

- 真机外观/表圈手感、GPS 首次授权、飞行模式、重启后的清单一致性。
- 真机系统 UI 对“管理位置/城市管理”文案与位置的最终对照。

## 6. mod.9 验收（2026-12-13，虚拟机 · 对照探针）

环境：云电脑 QEMU TCG，Wear OS 3 / Android 11，400×400，未配对手机、蓝牙 OFF、无 companion 关联。
被测包：`build/Weather-1.1.30.60-mod.9.apk`（SHA-256 `55fff3b8a326f229d2c8faf3eff286eca68eea9ea576061e334eb73fbe38df5f`）；改前基线 mod.8（`b0adddb9…`）。
详细过程与日志：`docs/logs/verify-mod9-20261213.md`；证据目录 `docs/evidence/mod9-*`。

### 6.1 结论：模拟器边界 + 探针闭环

- **改前 mod.8 未复现门禁**：点详情页「设置」实际直达本地 `SettingsFragment`，`weather_message_settings / BtConnectionDialog / CheckYourBluetooth` 均 0。根因：`isStandAlone() = isKidsMode() || isDetachMode() || mode==1`，通用镜像无三星框架 → `isDetachMode()` 恒 true → 运行时走 standalone 分支。dexdump 复核 mod.8 该调用点确为原始 `isStandAlone()`，未被预补丁。
- **对照探针（决定性证据）**：同源码、唯一差异为 `const/4 p1, 0x1` → `0x0` 的非发布包（`/tmp/probe-settings-phone.apk`，SHA `37ce0af1…`）。点「设置」→ `WatchRemoteDataSourceImpl.launchSettings` → `weather_message_settings` → `[WearApi] no isNearby device` → 约 10s 弹出 `bt_connection_dialog`（“请使用蓝牙连接，然后重试。”，`btc_confirm`=确定）。证明 false 分支确实存在且会弹蓝牙框，即 mod.9 所消除的链路。
- **发布包 mod.9 回归**：同一操作直达本地设置页（单位/使用当前位置/自动刷新），4 个蓝牙/手机关键字 0 命中；主页佛山 14°、返回无崩溃、重启数据完整。
- **包内字节码复核**：对发布包 `classes.dex` 做 `dexdump -d`，`DetailFragment$observeSideEffect$1$1.emit` 在 Nav$Setting 分支为 `const/4 v5, #int 1`（偏移 `0198`）+ `if-eqz v5, 01ca`，无 `isStandAlone()` 调用；探针包对应位置为 `const/4 v5, #int 0`。

### 6.2 验收矩阵

| # | 项 | 结论 | 证据 |
| --- | --- | --- | --- |
| 1 | 改前 mod.8 复现门禁 | 原包不可达（`isDetachMode()` 恒 true）；false 分支由探针证实 | `mod9-pre-settings-log.txt`、探针见第 10 项 |
| 2 | mod.9 设置直达本地 | **PASS**：`navigateToSetting → [SideEffect] Setting → SettingsFragment ON_CREATE/ON_RESUME` | `mod9-03-settings.png`、`mod9-04-after-tap.png`、`mod9-settings-key-lines.txt` |
| 3 | 蓝牙关键字 0 命中 | **PASS**（0；该环境本就不发消息，拦截差异靠探针证明） | `mod9-settings-logcat.txt` |
| 4 | 主页面无回归 | **PASS**：佛山 14°/体感 11°/16°12°，两版一致 | `mod9-pre-02.png`、`mod9-02-main.png` |
| 5 | 详情/滚动/入口无回归 | **PASS**：逐时、多日、管理位置、设置均正常 | `mod9-pre-05-bottom.png`、`mod9-03-settings.png` |
| 6 | 返回不崩溃 | **PASS** | `mod9-05-back-detail.png` |
| 7 | 重启数据恢复 | **PASS**：`adb reboot` 后手动拉起，数据完整（应用非自启，属预期） | `mod9-06-reboot.png` |
| 8 | 空态添加 | N/A：恢复快照已含佛山；mod.8 链路见 §5 | — |
| 9 | 优雅关机 + 快照 | **PASS**：`wearos3-20261213-0010-mod.9已验.tar.gz` | `docs/vm.md` §8 |
| 10 | 探针强制 false 弹蓝牙框 | **PASS**：`weather_message_settings=1` + `no isNearby device` + 弹窗三帧 | `mod9-probe-06-dialog.png`、`mod9-probe-key-lines.txt` |
| 11 | 探针后重装发布包回归 | **PASS**：直达本地设置、4 关键字 0、主页正常 | `mod9-probe-08-release-settings.png`、`mod9-probe-release-logcat.txt` |
| 12 | 探针后快照 | **PASS**：`wearos3-20261213-0042-mod.9已验-探针后.tar.gz` | `docs/vm.md` §8 |

### 6.3 待真机

- 已配对手机但蓝牙断连/手机不可达的真机场景下，点「设置」应直达本地设置页（本环境由探针等价证明，真机仍建议复验一次）。
- 官方设置页在 remote 模式下个别「在手机上管理」文案未统一（不置全局 mode 的既有取舍，见 `docs/parts/standalone.md` §4）。

## 7. mod.10 验收（2026-12-13，虚拟机 · 设置入口改自有页）

### 7.1 结论
mod.9 在真机上「点设置即闪退」，而官方 `setting/settings/**` 在静态上没有任何 `isStandAlone()`/`getMode()` 分支，属真机环境差异；虚拟机（无三星框架）无法复现。mod.10 的处理是**从结构上移除官方设置组件**：详情底部「设置」的监听直接换绑到 `ModSettingsClick → ModSettingsActivity`。虚拟机回归 **11/11 PASS**，官方 `SettingsFragment/SettingsPrefFragment` 启动次数 0，crash 缓冲 0 行。

### 7.2 用例矩阵

| # | 用例 | 预期 | 结论 | 证据（`docs/evidence/`） |
| --- | --- | --- | --- | --- |
| 1 | 覆盖安装 mod.10 | 同签名同 versionCode 覆盖，设备端 SHA 与构建一致 | PASS | `mod10-00-install.txt`、`mod10-00-device-hash.txt` |
| 2 | 冷启动主页 | 佛山 14° / 体感 11° / 16°~12° | PASS | `mod10-01-main.png` |
| 3 | 详情页滚到底 | 底部「设置」按钮可见 | PASS | `mod10-03-detail-bottom.png` |
| 4 | 点「设置」 | 启动 `.mod.ui.ModSettingsActivity`，标题「设置」 | PASS | `mod10-04-settings.png`、`mod10-13-settings-log.txt` |
| 5 | 设置页内容 | 6 行齐全（管理城市/立即刷新/数据来源/刷新方式/版本/说明） | PASS | `mod10-04-settings.png`、`mod10-05-settings-scroll.png` |
| 6 | 官方设置组件 | `SettingsPrefFragment/SettingsFragment` 启动 0 次 | PASS | `mod10-13-settings-log.txt` |
| 7 | 点「立即刷新」 | toast「已触发刷新」且不崩 | PASS | `mod10-06-refresh-toast1.png`、`mod10-07-refresh-toast2.png` |
| 8 | 点「管理城市」 | 进入自建 `AddCityActivity`（搜索/GPS） | PASS | `mod10-08-manage-city.png` |
| 9 | 二次进入设置 | 稳定复现，无崩溃 | PASS | `mod10-12-settings-reentry.png` |
| 10 | 蓝牙/手机关键字 | `bt_connection_dialog/蓝牙/Bluetooth/launchSettings` 全 0 | PASS | `mod10-13-settings-log.txt` |
| 11 | 崩溃 | 干净窗口与 `-b crash` 无天气进程 FATAL（仅 GMS `NfcAdapter is null` 噪声） | PASS | `mod10-14-crash-after-settings.txt` |

### 7.3 非阻断瑕疵（4 项）
1. 【已修】第 2 行标题取官方 `menu_settings_update`，实际显示「自动刷新」而行为是立即刷新；改为字面量「立即刷新」。
2. 【已修】管理城市摘要读 mod 自有 `CityStore`，与官方城市数据不互通，已有佛山仍显示「还没有城市」；改为中性「搜索或 GPS 添加」。
3. 【保留】行文字用 `my_location_item_title` 蓝色，黑底对比度偏低；「说明」行换行。纯视觉，留待用户真机主观判断。
4. 【保留】点「管理城市」时代码先 `finish()` 设置页，BACK 直接回详情而非设置页。属导航取舍，等真机反馈再定。

> 瑕疵 1、2 为纯字符串修正后重建（SHA `7f0b9706…`），三段极简复验记录见 `work/out/verify-mod10.md` §8。

### 7.4 待真机
- 真机 remote（已配对手机）状态下点「设置」不再进官方页，理论上不应再闪退；仍需用户按 `docs/parts/standalone.md` §6.4 抓 `logcat -b crash` / `dropbox data_app_crash` 确认**没有**其它路径的崩溃。
- 官方偏好项（单位/使用当前位置/自动刷新/隐私政策）在 mod.10 暂时不可达，是否恢复取决于真机堆栈能否窄修。

## 8. mod.11 验收（2026-12-14，虚拟机 · 数据源主权）

### 8.1 门禁表

| # | 门禁 | 结果 | 证据 |
| --- | --- | --- | --- |
| 1 | 覆盖安装成功、版本不变 | **PASS** | `install rc=0`、`lastUpdateTime=2026-12-14 23:10:41`、`versionName 1.1.30.60` |
| 2 | 启动后主页/详情页正常（无崩溃） | **PASS** | `docs/evidence/mod11-01-main.png`（佛山 14°、体感 11°、16°/12°）、`mod11-03-detail-cards.png`、`mod11-02-detail-footer.png` |
| 3 | 官方周期刷新已停用 | **PASS** | `docs/evidence/mod11-alarm.txt`：仅 `mod.ACTION_REFRESH`（3 次/548 ms），无 `AUTOREFRESH` |
| 4 | mod 自有周期闹钟在跑 | **PASS** | 同上，`RTC_WAKEUP ... mod.ACTION_REFRESH`，下次 `1797261300147` |
| 5 | 落库回读 `guard:` 行 | **未取证** | 本轮快照无城市清单（`weather_mod_cities.xml` 缺失），刷新走 `no user city, skip network round`；下轮注入城市后补拍 |
| 6 | 品牌串可见位置 | **静态 PASS / 页面未出现** | `aapt dump` 含「和风天气 QWeather」；该 build 详情页底部只渲染「已更新 + 管理位置 + 设置」，来源文字以 mod 设置页「数据来源」呈现 |

### 8.2 环境限制（本轮新增记录）

- 容器约每 **10 分钟**重启一次（QEMU 1.5 GB + 构建并发时更早），单窗口无法容纳「恢复 4 min + 冷启动 4 min + 安装 3 min + 交互」。
- 因此本轮采用**最小闭环**：安装 → 启动 → 截屏 → 闹钟取证；重活（恢复/构建）单窗口只做一件。
- 结论：门禁 1–4 可判定；5–6 需下一窗口（已装好 mod.11 的 AVD 无法持久，需重装）。

### 8.3 待真机
- 配对手机 + 三星账号下：官方手动刷新是否仍写库、回读自愈的覆盖时延、手机改单位后手表是否仍保留本地单位。

## 9. mod.12 验收（2026-12-15，虚拟机 · 图标校准 + 日月卡片）

### 9.1 已完成的自动验收（可复现）

| 门禁 | 命令 | 结果 |
| --- | --- | --- |
| 图标全表 | `bash scripts/mod/test-icon-map.sh` | `icon map: 59/59 cases ok`，含 `305->4`、`306->4`、`104->25` |
| DTO 键集 | `bash scripts/mod/gen-payload-jvm.sh` + `python3 scripts/mod/check-keys.py` | 667 键，0 缺失 / 0 多余（新增 `indexList[*]` 11 字段） |
| 构建自检 | `python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.12.apk` | 图标 5 条 + 日月 7 条断言全 PASS |

### 9.2 安装面验收（虚拟机，已达成）

- `adb install -r -t -g --skip-verification` 两次成功：v6 `rc=0`（166s）、v8 `rc=0`（132s），即 mod.12 可覆盖安装到 Wear OS 6 AVD 并完成 dexopt。
- `sys.boot_completed=1` 后成功把 `weather_mod_cities.xml`（`cityId:101280801` 佛山）推入 `shared_prefs` 并 `chown u0_a67:u0_a67`。
- 早期版本（run2）已取得安装后主页截图 `m1-main.png`（佛山 14°，界面正常渲染），说明 dex/资源注入无回归。

### 9.3 未取证的视觉门禁（阻塞，非代码问题）

「逐日页雨动画」与「详情页日光卡片时间」两张截图未取得，原因是容器执行窗口被硬性截断：

- 容器约每 **9–10 分钟**（自模拟器进程启动计）被杀一次，`/tmp` 全清、QEMU 进程消失（`qemu-system` 计数归 0，`adb devices` 掉线）。
- 单轮固定开销：AVD 恢复 4 min + `pm` 就绪 1.5 min + 安装 2.2 min + 城市注入/启动 1 min ≈ **8.7 min**，仅剩 <1 min；而首次冷启动 + 首屏刷新需 ≥1.5 min，实测截图在应用首启完成前触发，得到 3666 B 黑图（屏幕未亮/应用未绘制）。
- 已尝试 6 轮（v1–v8 脚本，`/home/user/vmdisk/mod12-verify*.sh`），最接近成功的一次（v8）install `rc=0`、boot ok、城市注入完成，40 秒后容器被杀。
- 压缩安装时间的探索均无效：`--no-streaming` 与 `--skip-verification` 差异不大（132–166 s 主要是 dexopt/TCG 开销）；过早安装（`pm` 已起但 `StorageManager` 未就绪）会 `NullPointerException` 失败。

**结论**：mod.12 的视觉门禁转真机复核（见 9.4）。这是环境限制，已在 `docs/vm.md` §9 记录工作法，不阻塞代码交付。

### 9.4 真机复核步骤（Galaxy Watch4C LTE，Wear OS 6 / One UI 8）

1. `adb install -r -t Weather-1.1.30.60-mod.12.apk`（或手表端覆盖安装）。
2. 设置 → 位置：选一个降雨城市（如佛山 `101280801`），或等自然降雨天。
3. 逐日（Daily）页：小雨/中雨日期应显示**雨滴动画**（`white/rain.json`），不再出现雪花（`light_snow`）。
4. 详情页上滑到「24 小时日光」：应出现 `06:5x` / `17:4x` 日出日落时间与弧线高亮；月亮卡片应出现月升/月落时间与月相名（残月）。
5. 若仍无数据：`adb shell sqlite3 /data/data/com.samsung.android.watch.weather/databases/WeatherClock "select COL_INDEX_TYPE,COL_INDEX_LEVEL_TEXT,COL_INDEX_LEVEL,COL_INDEX_VALUE from TABLE_INDEX_INFO;"`，确认存在 13/14/55/56/57 五行。

## 10. mod.13 验收（2026-12-15，虚拟机 · 前台手动刷新接和风）

### 10.1 刷新路径验收项

| # | 验收项 | 期望 | 取证方式 |
| --- | --- | --- | --- |
| 1 | 详情页点「已更新 HH:mm ⟳」触发和风取数 | `logcat` 出现 `mod refresh: source=foreground start` / `done in Nms` | `adb logcat -d \| grep "mod refresh"` |
| 2 | 落库时间推进 | `TABLE_WEATHER_INFO.COL_WEATHER_TIME` 与详情页「已更新」时间变化 | `sqlite3 WeatherClock "select COL_WEATHER_KEY,COL_WEATHER_TIME from TABLE_WEATHER_INFO;"` |
| 3 | 官方 spinner 收尾 | 详情页刷新图标转圈后在数秒内停止 | 连拍两张截图 |
| 4 | 连点节流 | 30 s 内二次点击出现 `throttled`，不产生并发取数 | 连点两次 + logcat |
| 5 | 官方 worker 未被破坏 | `dumpsys jobscheduler` 仍能看到 `ForegroundRefreshWorker` 入队 | `adb shell dumpsys jobscheduler \| grep -i foreground` |

### 10.2 静态/离线验证（已完成）

| 门禁 | 命令 | 结果 |
| --- | --- | --- |
| 钩子在位 | `python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.13.apk` | 8 条 mod.13 断言全 PASS，总体 `SELFCHECK PASSED` |
| dex 调用 | `dexdump -d classes2.dex \| grep requestRefresh` | `invoke-static {v0, v1}, .../ModUpdater;.requestRefresh:(Landroid/content/Context;Ljava/lang/String;)V` |
| dex 实现 | `dexdump -d classes4.dex \| grep requestRefresh` | `ModUpdater.requestRefresh:(Landroid/content/Context;Ljava/lang/String;)V` |
| 回归 | `bash scripts/mod/test-icon-map.sh` / `check-keys.py` | 59/59、667 键 0 缺失 0 多余 |

### 10.3 虚拟机运行期取证（本轮尝试与结论）

| 尝试 | 内容 | 结果 |
| --- | --- | --- |
| run13 / run13b | 恢复 → 安装 → 城市注入 → 启动 → 横滑找详情 → 点 (208,104) | `install rc=0`（186s）、应用正常渲染主页与底部「已更新 12/11 上午12:28 ⟳」；**点击未产生 `mod refresh:` 日志**（触点可能未命中图标，随后容器被杀） |
| run14 | 恢复 → 安装 → `pm grant` 定位 → 城市注入 → **深链触发**：`am start -a android.intent.action.VIEW -d "wear://vmtest/samsung_weather/data/weather_data" -n com.samsung.android.watch.weather/.WeatherActivity` | 安装 `rc=0`；`am start` 在 TCG 上未在窗口内完成，容器于 13 min 处被杀，未见日志 |

- 容器窗口：本轮实测 emulator 存活 **13 min**（22:52→23:17）与 **13 min**（23:18→23:31），固定开销「恢复 4 min + 冷启动 3.5 min + 安装 3 min ≈ 10.5 min」，剩余不足 3 min，且 TCG 下单条 `am start`/`screencap` 就吃 10–20 s。
- **可复用的确定性触发点（下轮或真机直接用）**：`DeepLinkFragment.onViewCreated → startScenario() → StartForegroundRefresh.invoke(RefreshParam(0,0,0,0,12))` 与刷新按钮 **同一个 RefreshParam 路径**，因此
  `adb shell am start -a android.intent.action.VIEW -d "wear://<host>/samsung_weather/data/weather_data" -n com.samsung.android.watch.weather/.WeatherActivity`
  就会走到 mod.13 注入点并打 `mod refresh: source=foreground start`，无需点中那个 6 px 的 ⟳ 图标。

### 10.4 待真机
- 手表上点一次「已更新 HH:mm ⟳」，`adb logcat -s "[WEATHER-MOD]"`（`ModConfig.TAG`）应出现 `mod refresh: source=foreground start` → `done in …ms`；30 s 内再点出现 `throttled`。
- 同一次操作后 `sqlite3 …/WeatherClock "select COL_WEATHER_KEY,COL_WEATHER_TIME from TABLE_WEATHER_INFO;"` 时间应推进，详情页「已更新」时间随之变化。
- 顺带复核 mod.12：VM 侧 23:15 的逐日页截图里「周三」仍是雪花，但当时 DB 时间是 **12/11**（旧 build 写入的历史行），刷新一次后再看才有判别意义。

## 11. mod.14 验收（2026-12-15，虚拟机/离线 · Index 非空字段「添加城市提示网络问题」）

### 11.1 回归项（这个 bug 的判定标准）

| # | 验收项 | 期望 | 取证 |
| --- | --- | --- | --- |
| 1 | `indexList` 元素 11 字段非空 | `check-index-schema.py` 通过（单城市 + 双城市） | `python3 scripts/mod/check-index-schema.py` |
| 2 | 源码/字节码无 null | `index()` 内无 `JSONObject.NULL`；classes4.dex 只剩 4 处（settings/profile×2） | `selfcheck.py`；`dexdump \| grep 'JSONObject;.NULL'` 计数=4 |
| 3 | 解析链路不再丢包 | logcat 出现 `save weathers ok`，**不出现** `empty weathers, abort round` | `adb logcat \| grep -E "save weathers\|empty weathers"` |
| 4 | 落库时间推进 | `TABLE_WEATHER_INFO.COL_WEATHER_TIME` 由 12/11 变为当天 | `sqlite3 WeatherClock` |
| 5 | 添加城市不再报网络错误 | 城市页搜索 → 添加成功进入主页（无 `message_couldnt_add_cities`） | 截图 |

### 11.2 离线门禁结果（PASS）

- `check-index-schema.py`：`wear-dto-jvm.json` 1 weathers / 5 index elements、`wear-dto-jvm-2c.json` 2 weathers / 10 index elements，全部 11 字段非空、类型正确、current 含 13/14/55/56/57。
- 反向验证：把 `unit` 手工改成 null 后门禁 exit 1 并报 `'unit' is null (adapter would throw JsonDataException)`。
- `selfcheck.py build/Weather-1.1.30.60-mod.14.apk`：全 PASS（新增 `mod14_checks()` 17 条）。
- `dexdump classes4.dex | grep 'JSONObject;.NULL'` → 4 处，均在 `WearDtoBuilder.buildWearDtoJson(...)` 的 `settings`/`profile` 写入点，`index()` 已无引用。

### 11.3 运行期取证

**运行期尝试记录（2026-12-15 23:50–00:12，VM，mod.14 已装）**

| 步骤 | 结果 |
| --- | --- |
| `adb install -r -t -g --skip-verification` | `rc=0`（157s），版本不变 |
| `pm grant` 定位权限 + 推送 `weather_mod_cities.xml` | 成功 |
| 深链 `am start -a VIEW -d wear://vmtest/samsung_weather/data/weather_data` | 应用内 `ConditionManager] finish DeepLink, IDLE` 出现，但未走到 mod 日志 |
| 冷启动后主页 | 显示「添加城市」空态（原 AVD 里没有城市行），界面正常 |
| 进入「地点」页 → 搜索 `guangzhou` | **失败**：`[WEATHER-MOD]: city search failed: javax.net.ssl.SSLHandshakeException: ... Trust anchor for certification path not found` |

**结论（环境限制，非代码问题）**：QWeather 自定义域名 `k76aq2e5g7.re.qweatherapi.com` 的证书链是 **volcengine `alb-outbound-gateway CA` 私有 CA**（`openssl s_client` 实测 2 级、根自签），Wear OS AVD 系统信任库不含该根，故 VM 内一切 QWeather HTTPS 请求（Geo 搜索、天气取数）都会 `Trust anchor not found`；换上 `devapi/api.qweather.com` 又会被 key 的 host 绑定拒掉（403 `Invalid Host`）。**因此 VM 无法验证任何联网/解析链路**，`save weathers ok` 与 DB 时间推进只能真机取证。

另注：`ModReceiver` 未导出，`adb shell am broadcast` 会被 `Permission Denial ... not exported` 拦掉（自有 `PendingIntent` 闹钟不受影响），VM 侧不能靠广播触发刷新。

### 11.4 真机复核（必做）

1. 装 `Weather-1.1.30.60-mod.14.apk`（覆盖安装，数据保留）。
2. 进「地点」→ 搜索并添加一个城市：应直接进入主页，不再弹「Couldn't add city…」。
3. `adb logcat | grep "WEATHER-MOD"`：应出现 `save weathers ok`（不再有 `empty weathers, abort round`）。
4. 查 `sqlite3 …/WeatherClock "select COL_WEATHER_KEY,COL_WEATHER_TIME,COL_WEATHER_CURRENT_TEMP from TABLE_WEATHER_INFO;"`：时间应从 12/11 变为当天。
5. 同一次刷新后回看：逐日页降雨日应为雨滴动画（mod.12）、详情页「24 小时日光」应出现日出/日落时间（mod.12）、点「已更新 ⟳」应打 `mod refresh: source=foreground`（mod.13）——**这三项此前都因 mod.14 这个 null 卡在解析阶段而没生效，装 mod.14 后应同时恢复**。

## 12. mod.15 验收（离线/静态 · 详情页生活指数/空气/预警补全）

- 分支/HEAD：`feat/mod9-detail-standalone` / `ad81f3eebe544981904a66ef70cf49caf40931a1`
- 产物：`build/Weather-1.1.30.60-mod.15.apk`（SHA-256 `a7a62dc1d47a462c45e6a0ee8747b3e9a8287f037b61e5f3ac2849074e946c0c`）
- 详细命令、输出、源码行号与风险：`docs/logs/mod15-verify.md`
- 边界：未启动 VM/adb、未连接真机；以下为离线门禁、独立 JSON 断言、临时 JVM 边界测试和 jadx/smali 静态链路结论。

| 验收项 | 结果 | 证据 |
| --- | --- | --- |
| APK 自检 | PASS | `python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.15.apk` 退出 0，`SELFCHECK PASSED` |
| index schema | PASS | `check-index-schema.py`：单城市 14 个 index、双城市 28 个 index；11 字段非空、alert 9 键 |
| 图标回归 | PASS | `test-icon-map.sh`：`59/59 cases ok` |
| 独立 DTO 契约 | PASS | 独立 Python 脚本 1266 checks / 0 failures；14 type 顺序、数值、文案、单位、alert 字段均断言 |
| mod.14 日光/月相语义 | PASS | `git show 8bf7d8f` 与当前 `solarIndexList/index` 方法逐字一致；13/14/55/56/57 文案正确 |
| 生活指数数值 | PASS | UV=4/中等；湿度 55、能见度 25、气压 1015、露点 15；风 11/SE/东南风 |
| 空气数值 | PASS（数据层） | AQI=11/1/优/health.effect；PM10=6/优；PM2.5=3/优 |
| 预警映射 | PASS | 每城 2 条，9 键齐全；severity、epoch ms、UTC、空 linkURL、phenomena/significance 正确 |
| 双城市完整性 | PASS | 每城 14 index + 2 alerts，合计 28 index + 4 alerts |
| air=null | PASS（indexList 层） | 仅 11 个生活/日光 type，无 16/17/26，无 value=null/0 占位；`airIndexList(null)=[]` |
| alert=null/缺字段 | PASS | `alerts=[]`；缺省或显式 null 字段不产生 JSON null，severity/expire 默认 0 |
| 风边界 | PASS | 缺风速不生成 18；无风/风速 0→NO；中文风向回退 SE；wind360=135→SE |
| UV 边界 | PASS | UV=0 保留；缺失或负数省略 type1 |
| PM 等级阈值 | PASS | 50/51/100/101/150/151/200/201/300/301 → 1/2/2/3/3/4/4/5/5/6 |
| 详情页生活指数可见性 | 静态 PASS，真机待验 | 中国区 UV/湿度/风为 true；露点/气压/能见度有 OneUI 版本门槛；实体仅 `value/speed==999` 为空，样例无 999 |
| 详情页空气可见性 | 静态 PASS（DB 主链路），内存路径待验 | CN 分支 `addAqi+addPm25`；AQI/PM2.5 非 999；Room 不持久化嵌套 airPollution，DB 回读默认 AQI=999，缺 index 时隐藏 |
| CN PM10 展示 | 官方策略不展示 | `supportPM10=false` 且 CN provider 不调用 `addPm10`；PM10 数据仍正确写入 indexList，是否需要展示待产品确认 |
| 预警卡片可见性 | 静态 PASS，真机待验 | `supportAlert=true` 且 `alerts` 非空；空数组隐藏 |
| 真机视觉/交互 | 未验证 | 无 adb/VM/设备；卡片布局、表圈、点击、预警展开、空气失败空态、颜色与图标需真机截图复核 |

**验收结论：PASS（离线/静态），但带 3 个观察项。**

1. `OBS-MOD15-01`：生成 JSON 的嵌套 `condition.airPollution` 仍为 value=0；Room 持久化与 DB 回读主链路会用默认 999 覆盖/隐藏，但 `WearConverterKt.toWeather` 内存直转路径仍保留 0。若真机/集成测试证明落库前 UI 直接使用该对象并显示假 0 空气项，应升级 BUG 并退回构建线。
2. `OBS-MOD15-02`：CN 官方策略不展示 PM10；若需求要求 CN 显示 PM10，需产品/构建线确认改策略或 provider。
3. `OBS-MOD15-03`：epoch ms 经 float32 序列化存在秒级量化，属 mod.14 既有行为；显示文案精确，毫秒级时间戳需求需另改字段类型。

## 13. mod.16 验收（离线/静态 · AI 洞察卡片 + 原生设置页恢复）

- 分支/HEAD：`feat/mod9-detail-standalone` / `59a54d40e5b16b3ac6f7ae08d796593e07ad347c`
- 产物：`build/Weather-1.1.30.60-mod.16.apk`（29026050 B，SHA-256 `b92fa49711006e58bf89e3dd74ec9f757c2e7fcd78bc03648e4bbfd51b906a30`）
- 详细命令、输出、边界矩阵与风险：`docs/logs/mod16-verify.md`
- 边界：未启动 VM/adb、未连接真机；以下为离线门禁、独立 Python 契约断言、临时 JVM 边界测试与 smali/APK 解码静态复核结论。

| 验收项 | 结果 | 证据 | 真机待验项 |
| --- | --- | --- | --- |
| APK 自检 | PASS | `selfcheck.py` 退出 0，`SELFCHECK PASSED`，`PASS:` 255 行 / `FAIL:` 0 行 | — |
| index schema | PASS | `check-index-schema.py` 退出 0；单城市 14、双城市 28 个 index；alerts 9 键、insights 13 键 | — |
| 图标回归 | PASS | `test-icon-map.sh`：`59/59 cases ok` | — |
| 键集合回归 | PASS | `check-keys.py`：sample 656 / generated 689，`0 missing, 0 extra` | — |
| 洞察条目数量与挂载 | PASS | 每城市 `insightContentDtos` 恰好 1 条；挂在 `WearWeatherDto` 上，非顶层；双城市 key 隔离（`cityId:101280805` / `cityId:101280806`），文案不串城 | 多城市各自只显示本城洞察 |
| 洞察 13 键契约 | PASS | 2 int / 4 bool / 7 String 集合精确相等，类型正确，无 null；`insightType=28`、`order=0`、`showDetail=true`、`showNotification/showWidget/showDefault=false`、`additionalInfoJson=""`，其余可选 String 为空 | — |
| 洞察文案约束 | PASS | title/content 非空含中文，无换行/制表/占位符，title ≤10 汉字、content ≤50 字；样例预警 2 条 →「天气提醒」/「当前有 2 条预警，请留意天气变化。」 | 无预警城市走 UV/AQI/温差/大风/兜底分支的实际文案 |
| 7 分支 + 回落 JVM 边界 | PASS | harness 35 项检查 0 失败：预警/雨雪雷/UV6/AQI100 或 category 差/温差10/大风/兜底命中；UV5、优良空气、温差9 不命中；仅预警仍生成；全缺无预警 → `[]`；空对象 → 兜底平稳文案 | 各分支在真实天气数据下的文案观感 |
| 既有字段不被破坏 | PASS | 公共构建路径 `indexList=14`、`alerts=2`、`insights=1`；42 个 index 元素 11 键非空、6 条 alert 9 键非空 | — |
| 设置监听回滚官方 | PASS | `BottomButtonsViewHolder` 恢复 `LC2/a(p0,1)`，与原始 smali 一致；无 `ModSettingsClick`/mod.10 marker | 底部「设置」点击直达官方 `SettingsFragment` |
| mod.9 standalone 直达保留 | PASS | `DetailFragment$observeSideEffect$1$1` 保留 mod.9 `const/4 p1,0x1` 与 `actionDetailToSettings()` | 手表侧不弹手机蓝牙提示 |
| 闪退闸门修复（Galaxy Store） | PASS | `GalaxyStoreManager.getAvailable()Z` 方法体仅 `const/4 v0,0x0; return v0`（smali + APK classes2 dexdump 双证），无包查询；更新检查恒走 `NotSupport` 白名单路径 | 真机打开设置页不崩，不进 `fetch()/GetOAId/deviceidservice` 链 |
| 洞察 China 门禁绕过 | PASS | provider.invoke 保留 `isEmpty()` 空数据门禁；`isChina()` 结果被 `const/4 v1,0x0` 覆盖，CN profile 不再整体 Gone | CN 表详情页洞察卡片出现（R-1 规则位二次拦截待核） |
| Manifest / dex / 残留布局清理 | PASS | Manifest 无 `ModSettingsActivity`；四个 dex 无 `ModSettingsActivity`/`ModSettingsClick`；APK 内无 `mod_settings.xml`；`ModEntry` 无自建页引用 | — |
| 设置页 3 条说明项 | PASS | `MOD_INFO` Category 位于 PRIVACY 之后、空 Category 之前；3 条 `CustomPreference`，`persistent=false`、resize true、无业务 key；`@string` 引用齐全 | 表圈逐项聚焦/滚动、无误触高亮、无布局溢出 |
| 中/英资源逐字比对 | PASS | 中文：刷新方式 / 每 30 分钟 · 手动 / 版本 / 说明 / 独立联网版：不依赖手机与蓝牙。；英文 fallback 在位；版本 `1.1.30.60-mod.16` 中英同值 | 真机中文环境文案渲染 |
| 版本号单一来源 | PASS | `patch-mod16.py` 读 `mod/mod-version.txt` 生成 `mod_settings_version`；/tmp 副本测试 `17→mod.17`、`18` upsert 替换、非整数拒绝 | — |
| 刷新间隔口径一致 | PASS | `ModConfig` 默认 30、`inject-config.sh REFRESH=30`、`local.properties=30`、APK `assets/mod/config.properties refresh.minutes=30`，与文案「每 30 分钟」一致 | 30 分钟周期功耗（R-7） |

**验收结论：PASS（离线/静态），无阻断 BUG；带 3 个非阻断观察项（OBS-MOD16-01 雨/雷分句缺标点、OBS-MOD16-02 空气等级逗号读感、OBS-MOD16-03 负例统一落兜底）。** R-1（profile 规则位二次拦截）、R-2（家长同意远端条件触发）、R-4（三星框架路径仅真机可复现）及表圈焦点、30 分钟功耗、空态文案为真机待验项，承接 `docs/logs/mod16-test.md` §7–§8 清单。

## 14. mod.17 验收（离线/静态 · 真机设置页闪退收敛 + MOD_INFO 修复）

- 分支/HEAD：`feat/mod9-detail-standalone` / `9db95d6`（test 提交；build `774fa90`）
- 产物：`build/Weather-1.1.30.60-mod.17.apk`（29026050 B，SHA-256 `ba4e2584ea2d34d2ea3100ce8430f28ad1d44ca843416a3ad64fbbf917216d8a`）
- 详细命令、输出、边界与真机清单：`docs/logs/mod17-verify.md`、`docs/logs/mod17-test.md`、`docs/logs/mod17-reverse.md`
- 边界：无真机/adb、无 KVM，未启动 VM；核心闪退修复待真机带三星账号态复测确认。

| 验收项 | 结果 | 证据 |
| --- | --- | --- |
| 构建 / 签名 / 版本 | PASS | 大小 29026050、SHA-256 `ba4e2584…d8a` 与构建报告一致；apksigner `Verifies`（v3 only）；包名/版本/versionCode/minSdk 与原版一致 |
| 自检门禁 | PASS | `selfcheck.py` 退出 0，271 PASS / 0 FAIL（mod.17 新增 16 项） |
| 回归门禁 | PASS | schema 14/28 index + alerts 9 键 + insights 13 键；keys 0/0；icon 59/59；payload JVM 生成成功 |
| 真机设置闪退主因（静态） | PASS（真机待验） | `IsKidsMode.invoke` 字节码恒 `Boolean.FALSE`（smali + classes.dex dexdump），切断 SamsungAccountManager country/isChildAccount/getFamilyMembers 真机账号链及 R-2 家长同意条件路径 |
| MOD_INFO 说明项 | PASS（真机待验） | XML 补 key `MOD_INFO_REFRESH/VERSION/ABOUT`（APK xmltree 可见）；`ModSettingsSupport.renderModInfo` 反射 setTitle/setSummary；classes4.dex 含新类及 key 字符串；版本串 `1.1.30.60-mod.17` |
| 渲染兜底 | PASS | 渲染回调 try/catch(Throwable)；CustomPreference setTitle/setSummary null→`""`；EulaTextProviderImpl.getEulaTitle 回退默认；getUnitName 未知单位回退 metric |
| 既有能力保持 | PASS | GalaxyStore 恒 false 保留；洞察 13 键/每城 1 条门禁通过；mod.10 自建页残留 = 0；30 分钟配置一致 |
| 安全 / 凭据 | PASS | 日志不含 host/key；config 仅 `refresh.minutes=30` |

**验收结论：PASS（离线/静态），无阻断 BUG；`OBS-MOD17-01` 真机 logcat 缺失，主因基于静态最强证据；真机需按 `docs/deploy.md` mod.17 节清单复测（配对+三星账号态进出设置页 ≥3 次、MOD_INFO 3 条文案、AI 洞察回归）。**


## 15. mod.18 验收：设置页导航重定向（真机症状根因修正）

- 日期：2026-12-25；环境：QEMU Wear OS 3 模拟器（TCG），privacy_policy_agreement 置 0。
- 产物：`build/Weather-1.1.30.60-mod.18.apk`，29,026,050 B，SHA-256 `18ca56ef51d2c023da3f05ed71bef86db4a235b53b297c4ffe95f6a2b75b0845`，versionCode `113060018` / versionName `1.1.30.60`，v3 Verifies。
- 根因：`privacyPolicyAgreement != 1` → `SettingsIntent.reducePpAgreement` 发 `Nav.AddLocation` → `SettingsPrefNavigation.navToAddLocation()` 跳 `addlocation`（`popUpTo=nav_graph inclusive`）；不是闪退。mod.16 GalaxyStore / mod.17 IsKidsMode 非本次主因，补丁保留作防御。
- 修复：`navToAddLocation()` 纯 `return-void`；versionCode 113060000→113060018 可辨识；保留 mod.17 全部补丁。
- 详细命令、日志与真机清单：`docs/logs/mod18-reverse.md`、`mod18-build.md`、`mod18-test.md`、`mod18-verify.md`；证据 `docs/evidence/mod18/`。

| 验收项 | 结果 | 证据 |
| --- | --- | --- |
| mod.17 复现重定向（privacy=0） | PASS | `mod17-logcat.txt`：`Nav$AddLocation` → `SettingsPrefFragment ON_PAUSE/ON_DESTROY` → `AddLocationViewModel`，无 FATAL；`mod17-06-settings-tap.png` |
| `navToAddLocation` no-op | PASS | `docs/logs/mod18-dexdump-nav.txt`：`0000: return-void`；selfcheck mod.18 断言 |
| 设置连续进出 ≥3 次 | PASS | `mod18-04/05/06-settings-enter*.png`；`Nav$AddLocation` 仍发出但页面保持 RESUMED |
| MOD_INFO 3 条文案 | PASS | `mod18-11-ui.xml` 精确文本；`mod18-12-rotary-up.png` 三条同屏 |
| 表圈滚动/聚焦 | PASS（模拟注入） | `virtio_input_rotary /dev/input/event13`，`mod18-12/13-rotary-*.png` |
| 「单位」子页与返回 | PASS | `mod18-15-units-page.png`、`mod18-16-settings-after-units-back.png`、`mod18-17-detail-after-settings-back.png` |
| 版本可辨识 | PASS | 设备 `dumpsys` versionCode=113060018；APK badging 一致；覆盖安装 lastUpdateTime 更新 |
| AI 洞察与详情卡片回归 | PASS（测试环境联网刷新后） | DB 洞察 type=28/天气提醒；`mod18-32-insight-card.png`；空气/风/日出日落/紫外线/湿度截图；`mod18-refresh-logcat.txt` |
| 门禁 | PASS | selfcheck **283 PASS / 0 FAIL**；schema 14/28+9+13；keys 0/0；icon 59/59 |
| 签名 | PASS | v3 only `Verifies`；证书 SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79` |

**验收结论：PASS（模拟器运行期闭环）；真机待用户覆盖安装 mod.18 后复测页面停留、版本显示、表圈手感与 30 分钟刷新功耗。**
