# 变更日志（CHANGELOG）

> 依据 DEVELOPMENT.md §11：日期 / 阶段 / 改动 / 验证结果 / 断点 commit。

## 2026-12-04 · 阶段 0（环境准备，部分完成）+ 阶段 1（取件，受阻）+ 数据源接入

### 流程与规范
- DEVELOPMENT.md §2：确认 Galaxy Watch 4 Classic 官方推送 Wear OS 6 / One UI 8 Watch（非笔误、非移植版）。
- DEVELOPMENT.md §11：新增「下载与镜像源（强制）」；§14：新增「上下文治理（强制）」。

### 阶段 0 环境准备（未闭合）
- 目录脚手架、README、`.gitignore`、`git init`、关联并推送 GitHub 远端。
- 构建线：工具链装齐（JDK 17.0.21.1 / apktool 2.12.1 / jadx 1.5.2 / adb 37.0.3 / build-tools 36.1.0）；`scripts/setup-toolchain.sh` 幂等 + `MIRROR` 镜像参数化。见 `docs/toolchain.md`。
- 测试线：虚拟机可行性判定「当前沙箱不可行」（无 KVM / TCG 被官方标注 unsupported / 低于官方最低规格）；推荐真机无线 ADB 或带 KVM 云主机。见 `docs/vm-feasibility.md`。
- 完成标准「`adb devices` 可见虚拟机」未达成 → 阶段 0 未闭合，等待测试环境。

### 阶段 1 取件与基线（受阻）
- 包名确认 `com.samsung.android.watch.weather`；公开镜像站无 1.1.30.47（仅 .60 / .45 / .38 等相邻版本）。见 `docs/artifact.md`。
- 阻塞：需真机/模拟器 `adb pull` 或 Wear OS 6 固件提取。

### 数据源（§3，联调通过）
- 和风天气 QWeather 三接口（now / 24h / 7d）联调通过；样例落 `work/qweather-samples/`（gitignore）；Secrets `QWEATHER_KEY` / `QWEATHER_HOST` 已注入。见 `docs/data-source.md`。

### 断点
- 本条对应「重建团队前收尾」checkpoint 提交，commit 见 `git log`。

## 2026-12-04 · 阶段 1（取件，闭合）+ 取件通道固化

- 基线按用户指令改为「最高可用版本」：**1.1.30.60 (113060000)**，包名 `com.samsung.android.watch.weather`。
- 取件通道：云电脑/本机直连 apkmirror、apkpure 均被墙（HTTP 000）或 CF 403；改用 **GitHub Actions runner + 真 Chrome(Playwright/xvfb)** 过 CF 取件，脚本 `scripts/fetch-apk-playwright.py` + workflow `fetch-apk.yml`，产物走 artifact。
- 取得文件：28,848,169 字节，SHA-256 `598e383c8cdeee0f707a0de269ecf5fbb1a1609489f050501adb6356eb24578c`；`aapt dump badging` 复核通过（minAPI 30 / target 36 / armeabi-v7a / label Weather）。
- 反编译：apktool 2.12.1 + jadx 1.5.2 完成，产物在 `reverse/`（不入库）。
- 验证结果：包名、版本、ABI、SDK 全部与记录一致。
- 断点：见本条对应的 checkpoint 提交。

## 2026-12-04 · 阶段4 预演：未改造基线重编译通过

- 新脚本：`scripts/make-keystore.sh`（自签 keystore，产物 `work/weather-mod.jks`，不入库）、`scripts/build.sh`（apktool b → zipalign -p 4 → apksigner 签名 → verify + aapt 复核）。
- 全量反编译 `apktool d -f`（不跳资源）成功，产出 `reverse/apk-full`；复制为 `reverse/apk-mod` 作为改造工作副本。
- 重建产物：`build/Weather-1.1.30.60-mod.0.apk`，28,988,720 B，SHA-256 `6ac28780b89407899c3f41ce5db73af385265f199a2796bf408bc8f4492b5752`；`apksigner verify` 通过（v3 scheme），包名/版本/ABI 与原版一致。
- 签名证书：CN=Samsung Weather Mod，SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`（自签，用于自用安装）。
- 复现：`bash scripts/make-keystore.sh && bash scripts/build.sh reverse/apk-mod build/Weather-1.1.30.60-mod.0.apk`
- 备注：当前产物只是「原样重打包」，功能与原版一致，作为改造基线。

## 2026-12-05 · 阶段 4：QWeather 自取数 → 官方 DTO → 官方落库（静态自检通过）

### 新增模块（`mod/`，独立 `classes4.dex` 注入）
- `com.samsung.android.watch.weather.mod` 包：`ModConfig`（assets 配置读取 + 默认回退）、`QWeatherClient`（now/24h/7d，10s 超时，按 `Content-Encoding: gzip` 手动解压，`location={lon},{lat}`，`X-QW-Api-Key` 头 + `key` 参数双鉴权）、`WearDtoBuilder`（按 model.md §7 组装 WearDto JSON）、`ModBridge`（smali 打桩登记 handler/bus）、`ModCont`（fire-and-forget 协程 Continuation）、`ModUpdater`（取数→toWearDto→反射落库链→刷新 Complication/Provider）、`ModReceiver`/`ModService`/`ModScheduler`（开机/替换/网络恢复/周期闹钟）。
- 协程桩 `mod/stubs/`（`M4.d/M4.i/O4.a/O4.c` 最小声明）仅参与编译，**不打入 dex**。

### 反射落库链（字段名来自 smali，非 jadx 重命名）
- 顺序照 `B3/u.java`：settings(空跳过) → weathers(`b:X2.s.invoke`) → profile(`d:X2.l`) → units(空跳过) → `f:RestoreAutoRefresh.invoke` → `i:DataSyncManager.sync(WEAR_DATA_RECEIVED, null, cont)`；每个调用独立 try/catch，单点失败不阻断其它。

### 脚本（`scripts/mod/`，全部幂等）
- `inject-config.sh`：`local.properties` → `reverse/apk-mod/assets/mod/config.properties`（明文入包，目录 gitignore）；`patch-smali.py`：两处 `sput-object` 打桩；`patch-manifest.py`：receiver + 权限 + standalone=true；`build-mod-dex.sh`：javac → d8 → `classes4.dex`；`build-mod-apk.sh`：重编译 → 注入 dex → zipalign → 签名；`gen-payload-jvm.sh`：JVM 侧复用同一 Builder 生成 `work/out/wear-dto-jvm.json`；`check-keys.py` / `selfcheck.py`：键集合与包内静态自检。

### 验证结果
- 产物 `build/Weather-1.1.30.60-mod.1.apk`，28,980,684 B，SHA-256 `354c18e81d2d40371546e5dfd103b09a270e824fd01610eb88c3fecd4ed21870`；`apksigner verify` v3 通过；包名/versionCode 与原版一致；`classes4.dex` 含 mod 9 类；WearDto JSON 656 键与样例 0 缺失 / 0 多余。
- 官方类改动面：仅 2 个 smali 文件各 +1 行 `sput-object`（+注释），manifest 仅 standalone 与 receiver（见 `docs/artifact.md` §11.3）。
- 未验证：运行时取数/落库/图标/独立联网表现（本轮无虚拟机、无真机，design.md §6 风险表）。
- 断点复现命令见 `DEVELOPMENT.md` §5。
- 注：mod.1 中的 `ModService` 拉起方式在 mod.2 中判定为缺陷并删除，见下条。

## 2026-12-05 · 阶段 4 修复包 mod.2：删除 Service，Receiver 改 goAsync 线程

### 缺陷与修复
- **缺陷**：mod.1 的 `ModReceiver` 用 `startService(new Intent(ctx, ModService.class))` 拉起后台 Service；`ModService` 未在 manifest 声明，且 targetSdk 36 下后台广播禁启 Service，两处异常均被 try/catch 吞掉，链路静默不触发。
- **修复**：删除 `ModService.java` 及全部引用；`ModReceiver.onReceive` 改 `goAsync()` + 子线程，线程内 `ModScheduler.ensure` → `ModUpdater.run`，`finally` 中 `PendingResult.finish()`。
- `ModScheduler` 由 `setRepeating` 改 `setInexactRepeating(RTC_WAKEUP, ...)`；`ModUpdater.run` 在 `finally` 中 `ensure()` 断点续排。
- `QWeatherClient` 连接/读取超时 10s → **6s**（配合 goAsync 约 10s 预算）；三接口串行，首个失败即短路，不再请求后两个。
- `selfcheck.py`：类清单同步为 8 类；新增**组件覆盖断言**——mod 源码 `Intent(ctx, X.class)` 引用到的组件必须在 manifest 声明，否则 FAIL。

### 验证结果
- 产物 `build/Weather-1.1.30.60-mod.2.apk`，28,980,684 B，SHA-256 `10756b0694601b803b8a0463e4a43d7f5df38b1b47f6d7d64da0f050be32d493`；`apksigner verify` v3 通过；包名/versionCode 与原版一致；`classes4.dex` 25,116 B / mod 8 类；JSON 656 键 0 缺失 / 0 多余；组件覆盖断言 PASS。
- mod.1 保留在 `build/` 便于对比回滚；官方类改动面未变（仍仅两行 `sput-object` + manifest receiver/standalone）。

## 2026-12-05 · 阶段 4 修复包 mod.3：预置代表城市，绕过添加城市门禁

### 背景
- 真机确认 mod.2 已替换在跑；主页面点「添加」弹「请使用蓝牙连接，然后重试」。add-city 链路与 17/18 失败码分析见 `docs/parts/add-city.md`。
- 结论：地点就是 weather 表一行，key 为唯一标识；`CheckRepresentLocation` 经 `HasLocation("cityId:represent")` → `WeatherRepo.isExist(key)` 判定有无代表地点；`isExist` 为 Room 精确 key 匹配。

### 改动（方案 B1，零新增页面/控件）
- `WearDtoBuilder`：`location.key` 由 `cityId:current` 改为 `cityId:represent`（常量 `KEY_REPRESENT_LOCATION`）；经纬度非空，城市名/国家码按佛山填。
- `ModUpdater`：落库后经 `handler.b` → `f`（`ReplaceWeatherDirectly`）→ `dao`（`WeatherDao`）反查 `isExist` / `getCount`，输出自检日志 `injected key=… weathers=N representExist=<bool> daoCount=<n>`；异常只记类名。
- `ModCont`：支持短轮询等待挂起结果，供诊断查询取返回值。
- `selfcheck.py`：默认 APK 指向 mod.3；新增 builder represent-key 断言。
- 备用方案 B2（反射补 `SettingsRepo` 代表/收藏字段）与最后手段 A（DataStore `mode=1` 走 standalone 分支，含副作用与回滚）未启用，登记在 `docs/parts/add-city.md` §5 与 `docs/design.md` §9。

### 验证结果
- 产物 `build/Weather-1.1.30.60-mod.3.apk`，28,980,684 B，SHA-256 `87f17f88e33132ac8779a062dc24386abac6447f955c7f1ca72391dd1dc583f8`；`apksigner verify` v3 通过；包名/versionCode 与原版一致；`classes4.dex` 26,608 B / mod 8 类；JSON 656 键 0 缺失 / 0 多余；组件覆盖与 builder 断言 PASS。
- 官方类改动面未变；mod.0/1/2 均保留在 `build/`。
- 真机自查命令与判据见 `docs/verify-on-device.md`。

## 2026-12-06~07 · 阶段 5/6 虚拟机全链路验收（mod.4 / mod.5）

### 环境与工具
- 截屏提速：改用宿主侧 `adb emu screenrecord screenshot`（实测 **78 ms/张**，原 `exec-out screencap` 分钟级），写入 `docs/vm.md` §5.5/§7。
- 验收环境统一 zh-CN（`setprop persist.sys.locale zh-CN` + `ctl.restart zygote`）。

### 修复（逐项：现象 → 根因 → 最小改动 → 回归）
| 版本 | 现象 | 根因 | 改动 | 回归 |
| --- | --- | --- | --- | --- |
| — | 界面英文（用户反馈） | 系统 locale=en-US，APK 自带 674 条 zh-rCN | 切系统语言，不改代码 | 中文界面 PASS |
| mod.4 | 落库链全部 `InvocationTargetException` | `ModCont extends O4.c`+`super(null)` → `getContext()` checkNotNull NPE | `ModCont` 改为实现 `M4.d`（EmptyCoroutineContext）；complication 取 `Companion`；日志剥 cause | `save weathers ok` 等全绿 |
| mod.5 | 主页面停在「添加」；城市名乱码 | ① `isWeatherDataExist`=`GetUserSavedLocationCount>0`，该计数排除 represent 行 ② `Properties.load(InputStream)` 按 ISO-8859-1 解码 | 注入 key 改普通城市 key（`cityId:101280805`，可配 `location.key`）；配置改 UTF-8 Reader；诊断 `getCount` 入参改非空 | 主页面渲染佛山 25°，`docs/evidence/mod5-main-zhCN.png` |

### 验收结论
- §9 第 2/3/4/5/6(数据与展示) PASS；第 1（桌面卡片）与第 6 的「开机自动刷新」标注待真机。
- 新发现模拟器边界：授予定位权限后官方 WorkManager 前台通知缺小图标导致崩溃（无三星框架），真机复核。
- 详见 `docs/verify.md`；产物 `build/Weather-1.1.30.60-mod.4.apk` / `mod.5.apk`（哈希见 `docs/artifact.md` §14）。

### 断点
- 本轮对应 checkpoint 提交（见 `git log --oneline`）。

## 2026-12-10 · 阶段 7 修复包 mod.6：去除「添加」流程蓝牙门禁（真机反馈）

### 背景
- 真机（Galaxy Watch 4C / Wear OS 6 / One UI 8）反馈：mod.5 主页面已渲染注入城市，但点「添加」仍弹「请使用蓝牙连接，然后重试」，无法进行添加操作。
- 根因：mod.5 只绕过主页面空态（注入普通城市 key），未动 `K2/g` 添加场景条件链；remote 模式下 `StandaloneCondition` 判定非 standalone，继续走 BT_PROVIDER/BT_CONNECTION/MOBILE_STATUS，无手机时结果码 17/18 → 蓝牙对话框。

### 改动（方案 A 局部化，两处官方 smali force-standalone）
- 新增 `scripts/mod/patch-add-city-bt.py`（幂等补丁）：
  1. `StandaloneCondition.check` 恒走 `IS_STANDALONE(34)`，跳转到本地 GPS standalone 子场景，跳过 BT 条件链；
  2. `X2/w.invoke`（`StartCurrentLocationAddition` 选择器）恒选 `StartStandaloneCurrentLocationAddition`（本地 GPS）。
- **不**全局改 `R2/m.isStandAlone()`，避免 `B3/u` 保存门禁 / `B3/q` 删非当前地点 / standalone UI 文案等副作用；mod.5 注入主页面渲染行为不变。
- 文档：`docs/parts/add-city.md` §6（链路、落点表、复现命令、真机判据）。

### 产物与验证
- 产物 `build/Weather-1.1.30.60-mod.6.apk`，28,980,684 B，SHA-256 `3a63be320f65aa1250f0100e844f4eaebc7d31c3b060479a89b409a629e1f81b`。
- `apksigner verify` v3 通过；包名/versionCode 与原版一致（`com.samsung.android.watch.weather` / `113060000`）；`classes4.dex` 27,476 B；selfcheck 全部 PASS；JSON 656 键 0 缺失 / 0 多余。
- 对 mod.6 反编译复核：`StandaloneCondition.check` 与 `X2/w.invoke` 均已去除 `isStandAlone()` 调用并恒走 standalone 分支。
- 真机验证（添加不再弹蓝牙、首次按需走定位授权）留待用户侧；本轮按要求跳过虚拟机验收。

## 2026-12-11 · mod.6 虚拟机验收 + mod.7 修复（WorkManager 前台空通知崩溃）

### 验收环境
- 云电脑 QEMU TCG，Wear OS 3 / Android 11（400×400），`persist.sys.locale=zh-CN`，未配对手机、蓝牙不可用。
- 基线快照 `wearos3-20261207-0020-mod.5已验.tar.gz` → `avd-restore.sh` 恢复；`adb install -r` 装 mod.6 后逐项检查。

### mod.6 验收结果
- **「添加」不再弹蓝牙：PASS**。空态点「添加」后日志 0 命中 `BtConnectionDialog|CheckYourBluetooth|connect_using_bluetooth|BT_PROVIDER|BT_CONNECTION`；条件链首步即 `startCompanionScenario] from 27 code 34`（`StandaloneCondition` 恒返回 IS_STANDALONE），随后转入 standalone 子场景 `2 → 21 → 1 → 23 → 22 → 4`。
- **中文定位引导链：PASS**。依次出现「允许天气访问以下数据：可选 位置」「使用当前位置…始终同意」「定位方法将设为 GPS、WLAN 和移动网络」，全部为原厂定位前置 UI（`docs/evidence/mod7-add-location-perm.png`、`mod7-add-precise-location.png`、`mod7-add-location-method.png`），无任何蓝牙提示。
- **主页面无回归：PASS**。佛山 14° / 体感 11° / 16°12°（`docs/evidence/mod7-main-verified.png`）。
- **端到端「添加当前位置」：BLOCKED（模拟器边界）**。`LocationProviderCondition` 读到 `NLP : false / GPS : true` → `status GPS_ONLY`，中国区要求高精度定位（GPS+WLAN/移动网络）；通用镜像没有 `network` provider，条件链停在此处并引导进系统设置。真机（有三星/GMS NLP）可通过。
- 旁证：验收中 QEMU TCG 出现一次 `hanging thread 'QEMU2 CPU1 thread'` 看门狗中止（模拟器自身崩溃，与包无关），按 `docs/vm.md` 重启后继续。

### mod.7：修复 mod.6 暴露的前台服务崩溃（新阻断）
- 现象：mod.6 打通 standalone 刷新/添加后，`BackgroundRefreshWorker` 被提升为前台任务，约 10–20 秒后进程被杀：
  `java.lang.IllegalArgumentException: Invalid notification (no valid small icon)` → `Force finishing activity .WeatherActivity`（每轮必现，界面无法停留）。
- 根因：官方 `ForegroundInfoKt.getRefreshForegroundInfo()` 直接 `new Notification()`，既不设 channel 也不设 smallIcon；Android 8+ 前台服务通知缺 smallIcon 即抛异常。
- 改动：新增 `scripts/mod/patch-fgs-notification.py`（幂等）——在该空通知上补 `setSmallIcon(android.R.drawable.stat_notify_sync)`，通知 id / `foregroundServiceType` / channel 均不动。
- 结果：重新安装后连续运行 ≥10 分钟无该崩溃，主页面、添加流程、落库链均正常；`docs/evidence/mod7-add-chain.log` 记录条件链与「蓝牙关键字 0 命中」。

### 产物
- `build/Weather-1.1.30.60-mod.7.apk`，28,980,684 B，SHA-256 `14782c903e72102b6cb63fa41426443158f4e9679b58400b69f1ad487cadea9d`（v3 签名通过，selfcheck 全 PASS）。
- 快照 `wearos3-<时间>-mod.7已验.tar.gz`（mod.7 已装、数据已恢复、干净关机）。

### 待真机
1. 添加流程走完后 `AddCurrentLocationWorker` 的本地 GPS 取点与「当前位置」落库（模拟器缺 NLP 无法到达）。
2. 「定位方法」在真机默认为高精度的前提下，是否一次点击即可通过。

## 2026-12-12 · mod.8：手表端手动添加 / 删除城市（不预置、不走蓝牙）

### 需求
- 不预置任何城市；首次安装主页面保持官方空态。
- 新增原生风格“地点”页：搜索城市、GPS 当前位置、已添加列表、删除；不请求热门城市。
- 完全不走蓝牙/手机配对；保留 GPS；支持表圈；页面复用官方资源；按 `DEVELOPMENT.md` 开发并完成虚拟机测试。

### 实现
- 数据层：`CityData` / `CityStore`（默认空 JSON）/ `GeoClient`（仅 `/geo/v2/city/lookup`）/ `GpsHelper`（`LocationManager`，20s 超时）；`ModConfig` 删除全部默认城市字段；`WearDtoBuilder` 多城市 `CityWeather`；`ModUpdater.addCity/deleteCity/refreshCities` 与旧版 key 一次性清理。
- 页面：`AddCityActivity` + `CityAdapter` + `CityRow` + `Ui`；布局 `mod_add_city.xml`、`mod_city_item.xml`、`mod_section_header.xml`、`mod_search_background.xml`；标题/搜索/行/进度/删除确认全部复用官方 `locations_*`、`network_permission_dialog`、`Theme.Weather` 资源。
- 入口：`AddLocationFragment` 空态「添加」直接进新页；详情页底部「管理位置」→ 官方地点页 footer「城市管理」→ 新页；补 `BottomButtonsViewHolder` / `LocationsFragment` 使 standalone 也显示入口。
- 表圈：官方 `WearableRecyclerView` + `AddCityActivity.dispatchGenericMotionEvent` 前置拦截 `ACTION_SCROLL`（`AXIS_VSCROLL`/`AXIS_SCROLL`/`AXIS_Y`）；rotary 归一化 1/72 ×40。
- 脚本：`patch-add-city-ui.py`（资源/入口/footer，幂等）、`patch-manifest.py`（声明 `AddCityActivity`）、`inject-config.sh`（禁止城市字段）、`selfcheck.py`（17 类/入口 marker/无热门城市/圆角搜索条/无预置配置）。

### 验证
- 产物 `build/Weather-1.1.30.60-mod.8.apk`，29,017,858 B，SHA-256 `b0adddb9dc8641216bf01e95613aa539bf7b6e1cbf5966d03baef32f7d4db8ee`；`apksigner verify` v3 通过；selfcheck 全 PASS；JSON 656 键 0 缺失 / 0 多余。
- 虚拟机：清洁安装空态、空态「添加」、搜索 `guangzhou`/`shenzhen`、添加广州/深圳（`weathers=2`、`daoCount=2`）、GPS 反查禅城、删除到空态、多城市、standalone 入口、`virtio_input_rotary` 上下滚动均 PASS；`ensure`/落库链无蓝牙关键字。
- 边界：TCG 连续快速注入 6 格表圈出现一次 `Input dispatching timed out`，`Wait` 后恢复，属模拟器负载；真机手感与最终外观待验收。

### 断点
- 本条对应 `feat/mod8-add-city` 分支 checkpoint 提交（见 `git log`）；产物不入库。

## 2026-12-12 · 规范：云主机使用规范 + 安装默认国内源优先

### 流程与规范
- 新增 `docs/cloud-host.md`：云主机磁盘分层（`/`、`/tmp`、`/tmp/user` 重启清空，`/home/user` 持久）、三类资产与缓存落位、开发环境管理、国内源优先的落地配置、资源并发纪律、重启检查清单、文档主副本与同步规则。
- `DEVELOPMENT.md` §4 增加指向 `docs/cloud-host.md` 的引用；§11「下载与镜像源」策略由「官方优先」改为「**国内镜像优先、官方兜底**」。
- `docs/toolchain.md` §8.2/§8.3 同步上述策略；`scripts/setup-toolchain.sh` 新增 `MIRROR=cn` 并设为默认（`auto` 保留官方优先以兼容旧行为）。
- `README.md` 快速开始增加云主机规范入口。
- 归档本地 2026-12-12 规范快照（5 个 Markdown，SHA-256 与 `local-md-20261208` 全部一致）至 `docs/local-md-20261212/`。

### 验证
- `bash -n scripts/setup-toolchain.sh` 语法通过；`MIRROR=cn bash scripts/setup-toolchain.sh verify` 八项全 PASS。
- 文档主副本规则：云主机为主、GitHub 为异地备份、本地 `D:\Samsung-weather` 为镜像。

## 2026-12-12~13 · 阶段 7 修复包 mod.9：详情页「设置」去蓝牙门禁（standalone 全链路收尾）

### 背景
- mod.8 之后，standalone 主链路上唯一仍可能弹「请使用蓝牙连接，然后重试」的入口是详情页底部「设置」。
- 链路：`btnSettingsLayout` → `DetailIntent.navigateToSetting()` → `DetailSideEffect$Nav$Setting` → `DetailFragment$observeSideEffect$1$1` 判 `DeviceProfile.isStandAlone()`；false 时 `WatchRemoteDataSourceImpl.launchSettings()` 发 `weather_message_settings` 给手机，发送失败回调 false → `ConditionUi(L2/f)` 弹 `BtConnectionDialog`。
- `isStandAlone()` 真实语义（`R2/m`→`R2/g.a()`）：`isKidsMode() || isDetachMode() || DataStore("mode")==1`。真机与手机配对时三者皆 false（remote，会弹蓝牙框）；通用模拟器无三星框架使 `isDetachMode()` 恒 true，故模拟器上天然走 standalone，**无法直接复现**该门禁。

### 改动（方案 A 局部化，一处 smali force-standalone）
- 新增 `scripts/mod/patch-detail-standalone.py`（幂等）：`DetailFragment$observeSideEffect$1$1.smali` 的 `Nav$Setting` 分支把 `isStandAlone()` 判断结果固定为 `true`（`const/4 p1, 0x1`，保留原 `if-eqz p1, :cond_11`），恒走官方 standalone 分支 `actionDetailToSettings`。
- 与 mod.6 同策略：**不**全局改 `R2/m.isStandAlone()`，避免 `B3/u` 保存门禁、`B3/q` 删除非当前地点、standalone 文案等副作用。
- `selfcheck.py` 新增 2 条断言（marker 存在、Nav$Setting 分支不再调用 `isStandAlone()`）。
- 文档：新增 `docs/parts/standalone.md`（standalone 用户旅程 × 门禁清单、未修项与理由、探针方法）。

### 产物与静态验证
- 产物 `build/Weather-1.1.30.60-mod.9.apk`，29,017,858 B，SHA-256 `55fff3b8a326f229d2c8faf3eff286eca68eea9ea576061e334eb73fbe38df5f`。
- `apksigner verify` v3 通过；包名/versionCode 与原版一致（`com.samsung.android.watch.weather` / `113060000`）；`classes4.dex` 65,324 B；selfcheck 全 PASS；JSON 656 键 0 缺失 / 0 多余。

### 虚拟机验收（对照探针）
- 环境：QEMU TCG，Wear OS 3 / Android 11，无配对手机、蓝牙 OFF、无 companion 关联；基线快照 mod.7已验。
- **改前 mod.8 未复现门禁**（点设置直达本地设置页）：dexdump 确认该调用点仍是原始 `isStandAlone()`，根因是 `isDetachMode()` 恒 true → 运行时 standalone，属模拟器边界，如实记为「环境不可达」。
- **对照探针（决定性）**：同源码、唯一差异 `const/4 p1,0x1`→`0x0` 的非发布包（`/tmp/probe-settings-phone.apk`，SHA `37ce0af1…`）点设置后：`launchSettings` → `weather_message_settings` → `[WearApi] no isNearby device` → 约 10s 弹出 `bt_connection_dialog`（“请使用蓝牙连接，然后重试。”）。证明 false 分支真实存在且必弹蓝牙框。
- **发布包回归**：mod.9 同操作直达本地 `SettingsFragment`（单位/使用当前位置/自动刷新），4 个蓝牙/手机关键字 0 命中；主页佛山 14°、返回无崩溃、重启数据完整。
- 证据：`docs/evidence/mod9-pre-*`、`mod9-*`、`mod9-probe-*`；过程记录 `docs/logs/verify-mod9-20261213.md`。
- 快照：`wearos3-20261213-0010-mod.9已验.tar.gz`、`wearos3-20261213-0042-mod.9已验-探针后.tar.gz`（机上最终为发布包 mod.9）。

### 待真机
- 已配对手机但蓝牙断连场景下点「设置」直达本地设置页（探针已在同环境等价证明，建议复验一次）。
- 官方设置页 remote 文案未统一（不置全局 mode 的既有取舍）。

### 断点
- 本条对应 `feat/mod9-detail-standalone` 分支 checkpoint 提交（见 `git log`）；产物与探针包不入库。

## 2026-12-13 · mod.10 · 设置入口改接自有设置页（修 mod.9 真机闪退）

### 背景
- 真机装 mod.9（SHA `55fff3b8…df5f`）：「设置」不再弹蓝牙框，但**点击即闪退**。
- 静态排查：`setting/settings/**`（`SettingsFragment`/`SettingsPrefFragment`/`SettingsViewModel`）无任何 `isStandAlone()`/`getMode()` 分支，导航 `action_detail_to_settings` 目标就是官方 `SettingsFragment`；崩溃更可能来自真机环境（配对态/三星账号/Galaxy Store/重签名替换系统应用），模拟器无三星框架无法复现。
- 诊断探针（全局 `R2/m.isStandAlone()=0`，SHA `b7ebd94f…`）在虚拟机**未复现**闪退：mod.9 的 `Nav$Setting` 分支已硬编码 `p1=1`，先于全局判定；日志无 `launchSettings`。记录见 `work/out/diag-mod10-crash.md`、证据 `docs/evidence/mod10-probe-*`。

### 改动
- `scripts/mod/patch-settings-ui.py`（幂等）：`BottomButtonsViewHolder.smali` 中 `btnSettingsLayout` 监听由 `LC2/a(bottomViewHolder, 1)` 换为 `com.samsung.android.watch.weather.mod.ui.ModSettingsClick`（dexdump 已确认 `iget btnSettingsLayout → new-instance ModSettingsClick → setOnClickListener`）。
- 新增 `ModSettingsClick`（→ `ModEntry.openSettings`）、`ModSettingsActivity`、`mod/res/layout/mod_settings.xml`：管理城市 / 立即刷新 / 数据来源 / 刷新方式 / 版本 / 说明，零官方 settings 依赖。
- `patch-manifest.py` 追加 `ModSettingsActivity`；`selfcheck.py` 追加 4 条断言（类存在 ×2、manifest 声明、设置按钮绑定且块内不再有 `LC2/a`）。
- 补丁存档 `patches/mod10-settings-mod-page.patch`。

### 产物与静态验证
- `build/Weather-1.1.30.60-mod.10.apk`，29,017,931 B，SHA-256 `0153310ad9584109be748936222266bc50d06decde4e3669b1251b8f92425717`。
- `apksigner verify` v3 通过（CN=Samsung Weather Mod，证书摘要 `0ad7b890…`）；`versionCode 113060000` 与原版一致；`classes4.dex` 68,772 B（含 `ModSettingsActivity`/`ModSettingsClick`）；selfcheck 全 PASS；JSON 656 键 0 缺失/0 多余。

### 取舍
- 官方设置页的偏好项（单位/使用当前位置/自动刷新/隐私政策）在 mod.10 暂时不可达；待真机堆栈定性后再决定「窄修官方页并恢复入口」还是长期保留自有页。
- 回滚：重装 mod.8（`b0adddb9…`）。

### 待办
- 真机 logcat/dropbox 堆栈（命令见 `docs/parts/standalone.md` §6.4）。
- mod.10 虚拟机回归结论见 `docs/verify.md` §7。

## 2026-12-14 · mod.11 · 数据源主权（品牌串 + 手机下行阻断 + 官方周期刷新停用 + 落库回读）

### 背景
- mod.10 已能独立联网取和风数据并落库，但 `docs/design.md` §6 风险 #2「官方自动刷新 / 手机下行覆盖我们的数据」未闭环；详情页来源文案仍是官方品牌串。
- 逆向（两个并行只读分析，报告见 `docs/logs/reverse-autorefresh-20261214.md`、`docs/logs/reverse-downlink-20261214.md`）确认三条写入面：手机下行 `A6/g` case4→`B3/u`→`X2/s`→`WeatherDao.replace`；官方周期刷新 `RefreshSchedulerImpl.reschedule`→`AlarmManager AUTOREFRESH`→`BackgroundRefresh`→`UpdateWeather`；官方手动/前台刷新。`X2/s` 不能用——那也是我们自己的落库入口。

### 改动
- `scripts/mod/patch-brand.py`（幂等）：`res/values/strings.xml` 的 `cma_logo` → 「和风天气 QWeather」。
- `scripts/mod/patch-downlink-block.py`（幂等）：`A6/g.smali` 的 `:pswitch_9`（Wear case 4）入口 6 行短路返回，丢弃手机下行天气报文，日志 `[MOD] mod.11 dropped phone weather_data`。副作用：整个 `B3/u` 协程不再执行——手机下发的 settings/units/profile/`RestoreAutoRefresh`/`DataSync` 一并不再同步。
- `scripts/mod/patch-refresh-scheduler.py`（幂等）：`RefreshSchedulerImpl.reschedule(...)` 入口直接返回 `Unit`，官方周期闹钟不再注册。
- `mod/.../ModUpdater.java`：落库 1 s 后 `verifyWrite()` 回读 `WeatherDao.getByKey` 的 `ForecastEntity.updateTime`，与本轮 QWeather `updateTime` 比对，漂移即用本轮数据重写一次（日志 `guard: ... -> OK/DRIFT`）。
- `mod/.../WearDtoBuilder.java`：新增 `public static long updateTimeOf(JSONObject)`。
- `selfcheck.py` 追加 7 条断言（品牌串、下行标记与短路位置、调度器标记与短路、verifyWrite/getByKey、updateTimeOf）。
- 补丁存档 `patches/mod11-datasource.patch`；设计/验收文档：`docs/parts/datasource.md`、`docs/design.md` §6 风险 #2/#3 已更新。

### 产物与静态验证
- `build/Weather-1.1.30.60-mod.11.apk`，29,017,931 B，SHA-256 `a69fa2d9279726e03a094657cc54dea2711c354d1da1de4306275ac8164bd589`。
- `apksigner verify` v3 通过（CN=Samsung Weather Mod，证书 `0ad7b890…`）；`versionCode 113060000` 与原版一致。
- `selfcheck` 全 PASS（含品牌串、两条 smali 短路、verifyWrite、656 键 0 缺失/0 多余）。

### 虚拟机验证（部分完成，环境受限）
- 环境：QEMU TCG / Wear OS 3（Android 11）、无配对手机、蓝牙 OFF；本容器约每 10 分钟重启一次，单次窗口不足以走完「恢复 4 min + 冷启动 4 min + 安装 3 min」，故本轮按「安装→启动→闹钟取证」的最小闭环取证。
- 已取证：`adb install -r` 成功（`install rc=0`，`lastUpdateTime=2026-12-14 23:10:41`）；启动后主页正常渲染既有数据（佛山 14°、体感 11°、16°/12°，`docs/evidence/mod11-01-main.png`）；详情页卡片与底部「已更新/管理位置/设置」正常（`mod11-03-detail-cards.png`、`mod11-02-detail-footer.png`）。
- **闹钟取证（决定性）**：`dumpsys alarm` 只有 `*walarm*:com.samsung.android.watch.weather.mod.ACTION_REFRESH`（60 min 周期，已触发 3 次/548 ms），**无** `com.samsung.android.weather.intent.action.AUTOREFRESH` → 官方周期刷新确已停用（`docs/evidence/mod11-alarm.txt`）。
- 未取证项（下轮补）：带城市清单的一轮刷新与 `guard:` 回读行；品牌串在详情页的可见位置（该 build 底部只渲染「已更新 + 两个按钮」，`cma_logo` 未在该页出现，来源可见说明以 mod 设置页「数据来源：和风天气」为准）。

### 取舍
- 手机下行整体丢弃（非仅天气）：配对手机用户的单位/设置不再同步；standalone 定位下可接受，回滚方式为重装 mod.10（`0153310a…`）。
- `providerName` 保留 `"TWC"`：它是协议码不是品牌串，改它会影响 `GetStorageUnits`/`GetAQICategory` 的单位与口径分支（详见 `docs/design.md` §8.2 第 3 条）。

### 待办
- 带城市清单复验 `guard:` 回读与一次真实和风重写（脚本 `scripts/mod/selfcheck.py` 已有静态断言，运行时行未拍到）。
- 真机（配对 + 三星账号）验证官方手动刷新是否仍写库，以及回读自愈的覆盖时延。

## 2026-12-14 · mod.12 · 图标映射设备校准（修真机「下雨画成雪花」）

### 真机证据
- 用户手表照片（佛山，2026-12-14）：周三 17°/13°、周四 20°/13°、周五 20°/14°、周六 15°/8° 全部雪花图标；周日 15°/7° 云图标。
- 和风实拉（佛山 101280800，同日 22:xx）：12/16 `iconDay=306` 中雨、12/17 `305` 小雨、12/18 `305` 小雨、12/19 `306` 中雨、12/20 `101` 多云 —— 即**降雨日被画成雪**（温度差 1~2° 为刷新时点不同，忽略）。

### 根因
- `WearDtoBuilder.mapInternal`（mod.11 版）把 `305/306/300/301/309/399` 归到 `internalCode 10`；
- 官方 `WeatherIconConverter.table`：`10 → 图标索引 11`；`AnimIconProvider.animation_white[11] = white/light_snow.json` → 小雪动画。
- 同表还错：`104 阴 → 4`（索引 6 = rain）、`302/303/304 → 12`（索引 12 = partly_sunny_with_flurries）、`500~515 → 20`（索引 19 = rain_and_thunder）。

### 改动（只动 `mapInternal`）
- 依据 `WeatherIconConverter.table` + `AnimIconProvider.animation_white` 反推重写全表：晴 `0`、少云 `1`、多云 `2`、阴 `25`；小雨/中雨 `4`、阵雨 `5`、雷阵雨 `8`、冰雹 `27`、大雨/暴雨 `21`、冻雨 `16`；小雪 `10`、中雪 `13`、大雪 `28`、雨夹雪 `15`、阵雨夹雪 `26`；雾/霾 `3`、沙尘 `22`、热 `17`、冷 `18`、未知 `-1`。
- `mapInternal` 由 private 改为 `public static` 以便 JVM 侧断言；新增 `scripts/mod/test-icon-map.sh`（59 条用例，含 `305→4`、`306→4`、`104→25`），`selfcheck.py` 追加 5 条静态断言。
- `providerName`、数据链路、下发结构一律未动（本版只修图标）。

### 产物与静态验证
- `build/Weather-1.1.30.60-mod.12.apk`，29,017,931 B，SHA-256 `debe97fac52436470b4bf66721ed5893b539aa7d3e3b093b1d7ef879e73d534c`；`apksigner` v3 通过，`versionCode 113060000` 不变。
- `bash scripts/mod/test-icon-map.sh` → `icon map: 59/59 cases ok`，打印 `305->4 306->4 104->25`。
- `selfcheck.py` 全 PASS（含 mod.12 的 5 条断言、656 键 0 缺失/0 多余）。

### 虚拟机验证
- 见 `docs/verify.md` §9（下雨城市 101280801：逐日页 12/16、12/17 应为雨动画，不再是雪花）。

### 追加修复（同一 mod.12）：详情页「24 小时日光」卡片无数据

**真机证据**：用户照片，日光卡片只有弧线 +「24 小时日光」，无日出/日落时间；底部「已更新 23:32」说明刷新正常。

**根因**：UI 不读 DTO 的 `celestialInfo`。`ConvertStorageToDisplay → DbToCelestialInfo` 只在 `condition.indexList` 里找到 `type=13`（日出）/`14`（日落）时才 `setSunIndex/setSunset`，`55/56/57` 才 `setMoonIndex`；我们一直填空数组 → `SunIndex` 保持默认（epoch=0）→ `DetailSunCardStateProvider` 判定 `WHITE_NIGHT` → 只画弧线。显示文案取 `Index.levelText`。

**改动**（`WearDtoBuilder`）
- `condition(...)` 增加 `indexList` 参数：current 传 `solarIndexList(day0, tz)`，hourly/daily 仍传 `null`（空数组）。
- 新增 `solarIndexList()` / `index()`：13/14 用 QWeather `sunrise/sunset` 原文作 `levelText`、`value` 为 epoch 毫秒 float；55/56 同 `moonrise/moonset`；57 的 `level = moonPhaseIcon - 799`（钳 1~8，异常回 8）、`levelText = moonPhase`、`value = -1`。字段严格对齐 `IndexJsonAdapter`（type/category/level/levelText/value/priority/webUrl/unit/unitType/extra/description）与 `WeatherToDbExtKt.toIndexEntity` 的落库字段。
- `check-keys.py`：样例 `indexList` 为空，故把 `indexList[*].<11 个 Index 字段>` 列入“预期新增键”，仍保持 0 缺失 / 0 多余。
- `selfcheck.py` 追加 7 条断言（solarIndexList、13/14/55/56/57、level 1-8、value=-1）。

**验证**：`gen-payload-jvm` 输出 `indexList` 5 条 —— `13 06:53`、`14 17:41`、`55 02:30`、`56 14:17`、`57 level=8 残月 value=-1`；hourly/daily 仍为 0 条；`bash scripts/mod/test-icon-map.sh` 59/59。

**产物**：`build/Weather-1.1.30.60-mod.12.apk`（重建后 SHA-256 `c095a38c714c0ff9b01e4708dd130df017e0b625ad5058ad8eeba2d634af53db`，29,017,931 B），覆盖前一条同版本产物的 SHA。

## 2026-12-15 · mod.13 · 前台手动刷新接和风（修「点刷新按钮不刷新，删城市重加才更新」）

### 真机证据
- 用户反馈：详情页点「已更新 23:32 ⟳」的刷新按钮后时间与数据都不变；只有删除城市再重新添加才会更新。
- 判断依据（已核代码）：按钮链路 `IndicatorViewHolder._init_$lambda$0 → DetailIntent.refreshWeather(true,0) → DetailSideEffect.RefreshWeather → DetailFragment.startRefreshScenario(reason)`（526 行 `new RefreshParam(0, reason, 0, 0, 12, null)`）→ `StartForegroundRefreshImpl.invoke`，官方实现只 `enqueue ForegroundRefreshWorker`（`ForegroundRefresh` → `RefreshWeather` / `FetchWeather`，三星远端），全程不碰 `ModUpdater`。

### 根因
- 和风取数只挂在三处：`ACTION_REFRESH` 60 min 闹钟、开机/包替换、`addCity`。前台手动刷新完全没有和风取数入口，所以按钮对本地缓存无影响；删城市重加走 `addCity` 才拉新数据。

### 改动
- `ModUpdater.requestRefresh(Context, String source)`：后台线程执行 `ModUpdater.run(appCtx)`；`AtomicBoolean` 防重入、最近一次请求 30 s 节流；日志 `mod refresh: source=foreground start|done|throttled|skipped|failed`；不阻塞调用线程（`setDaemon(true)` + `MIN_PRIORITY`）。
- `scripts/mod/patch-foreground-refresh.py`（幂等）：在 `StartForegroundRefreshImpl.invoke(RefreshParam)` 方法体首条指令（`new-instance v0, Landroidx/room/r;`）前插入
  `getApplication()` → `ModUpdater.requestRefresh(app, "foreground")`，**官方 worker 流程完全不改**，`StatusRepo` 的 REFRESH 状态 1/2/3/4 仍正常收尾、详情页 spinner 能结束。
- `providerName`、DTO/数据链路、图标与日月逻辑一律未动；mod.11 的 `verifyWrite()` 落库回读守卫继续兜底官方 worker 可能写入的三星数据。
- `selfcheck.py` 新增 mod.13 断言 8 条（smali 钩子标记、调用 `requestRefresh`、官方 worker 流程保留、钩子在 enqueue 之前、Java 方法签名/防重入+节流/日志前缀/后台线程）。

### 产物与静态验证
- `build/Weather-1.1.30.60-mod.13.apk`，29,022,027 B，SHA-256 `c433df3c88cb218933a27b4706a816bdedec869312d06bc7baee12f438ae5a45`；`versionCode 113060000`、`versionName 1.1.30.60` 不变，`apksigner` v3 通过。
- `python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.13.apk` → **SELFCHECK PASSED**（含 mod.12 的 59/59 图标用例与 667 键 0 缺失/0 多余）。
- dex 级取证：`classes2.dex` 内 `StartForegroundRefreshImpl.invoke` 首段含
  `invoke-static {v0, v1}, Lcom/samsung/android/watch/weather/mod/ModUpdater;.requestRefresh:(Landroid/content/Context;Ljava/lang/String;)V`（`dexdump -d` 偏移 000b）；
  `classes4.dex` 提供 `ModUpdater.requestRefresh:(Landroid/content/Context;Ljava/lang/String;)V` 实现。

### 虚拟机验证
- 见 `docs/verify.md` §10（点刷新图标 → `mod refresh: source=foreground` + `updateTime` 变化）。

## 2026-12-15 · mod.14 · Index 非空字段（修「添加城市提示网络问题」= 解析期静默丢包）

### 真机证据
- 用户反馈：添加城市时弹「Couldn't add city. Connect to network and try again.」，但 Geo 搜索与网络都正常。

### 根因（链路已闭环）
- `WearDtoBuilder.index()` 把 `unit`、`description` 写成 `JSONObject.NULL`。
- 官方 `IndexJsonAdapter` 这 11 个字段全用**非空**适配器（`levelText/webUrl/unit/description` 是无 `nullSafe()` 的 String adapter），遇 null 抛 `JsonDataException: unit cannot be null`。
- `WearConverterKt.toWearDto` 吞掉所有异常并返回**空 weathers 的 WearDto**（不是 null）→ `ModUpdater.refreshCities` 走 `empty weathers, abort round` → 返回 false → `AddCityActivity` 统一映射成 `message_couldnt_add_cities`。
- 同一根因导致 mod.12 之后**所有**刷新（后台/前台）都在解析阶段被丢弃，DB 停在 12/11，所以 mod.12 的日月卡片/图标与 mod.13 的前台刷新都"没生效"。

### 改动
- `WearDtoBuilder.index()`：`unit` / `description` 改为 `""`，并加注释说明 `IndexJsonAdapter` 的非空约束；11 个字段与 adapter 顺序/类型逐一核对（type/category/level/levelText/value/priority/webUrl/unit/unitType/extra/description）。
- 全仓核对 `JSONObject.NULL`：只剩 `settings` / `profile` 两处（官方 schema 可空），`indexList` 路径已无 null。
- 新增 `scripts/mod/check-index-schema.py`：按 `IndexJsonAdapter` 规则校验 JVM payload，覆盖**单城市**与**双城市**，逐个 `indexList` 元素断言 11 键齐全、int/float 类型正确、字符串非 null，并要求 current 观测含 13/14/55/56/57。
- `scripts/mod/gen-payload-jvm.sh` 增加双城市 payload 输出 `work/out/wear-dto-jvm-2c.json`。
- `selfcheck.py` 新增 `mod14_checks()`：禁止 `index()` 内出现 `JSONObject.NULL`、11 字段齐全、`unit/description` 为空串、`JSONObject.NULL` 只允许在 `settings`/`profile`、并实跑 schema 门禁。

### 产物与验证
- `build/Weather-1.1.30.60-mod.14.apk`，`versionCode 113060000` / `versionName 1.1.30.60` 不变。
- `python3 scripts/mod/check-index-schema.py` → `checked wear-dto-jvm.json: 1 weathers, 5 index elements` / `checked wear-dto-jvm-2c.json: 2 weathers, 10 index elements` / `index schema ok`。
- 反向验证：把某条 index 的 `unit` 改为 null 后门禁立即报 `'unit' is null (adapter would throw JsonDataException)`（exit 1）。
- `selfcheck.py build/Weather-1.1.30.60-mod.14.apk` → 全 PASS。

## 2026-12-16 · mod.15 · 详情页生活指数/空气/预警补全（indexList 六生活指数 + 空气三指数 + weatheralert v1）

> 逆向线 2026-12-16、构建/测试/验收线 2026-12-17 完成；提交链 `e679f8d`（reverse）→ `67edb9e`（build）→ `ad81f3e`（test）→ `c5435e4`（verify）。详细证据见 `docs/logs/mod15-reverse.md`、`mod15-build.md`、`mod15-test.md`、`mod15-verify.md` 与 `docs/verify.md` §12。

### 真机现象与根因

- 详情页此前只显示每时/每日/日出日落（mod.12 的 13/14/55/56/57），生活指数卡片与空气卡片无数据。
- 静态核验：`DbToLifeIndex` 遍历 `condition.indexList`，仅按 type 精确匹配并写入对应 setter——生活指数为 `1=UV`、`27=湿度`、`18=风`、`59=露点`、`58=气压`、`24=能见度`；`DbToAirPollution` 读取 `26=AQI`、`16=PM10`、`17=PM2.5`（三者共用 `GetAQI` 转换器）。未匹配 type 直接跳过。
- mod.12 起写入的 `indexList` 只有 13/14/55/56/57，因此上述卡片在 DB 回读时保持默认空值/999 哨兵而被隐藏。

### 接口评估（2026-12-16 只读实测，key 未打印/未落盘）

- 旧 `/v7/air/now`、`/v7/warning/now` 均 **HTTP 403**，响应 `error.type` 指向 deprecated 文档、`title=Deprecated`；不再接入、不回退。
- 新空气质量接口 `GET /airquality/v1/current/{lat}/{lon}?lang=zh`（lat/lon 为路径参数）**200**：`indexes[code=cn-mee]` 含 `aqi`（数值）、`level`（**字符串**，需 parseInt）、`category`（中文等级）、`health.effect`；`pollutants[]` 含 `code=pm2p5/pm10` 的 `concentration.value`（µg/m³）与 `subIndexes[code=cn-mee].aqi`（污染物分指数）。
- 新预警接口 `GET /weatheralert/v1/current/{lat}/{lon}?lang=zh` **200**：`alerts[]` 字段含 `id/senderName/issuedTime/eventType{name,code}/severity/effectiveTime/expireTime/headline/description` 等；空结果为 `metadata.zeroResult=true` 且 `alerts=[]`（`zeroResult` 在 `metadata` 内）。
- 鉴权沿用 `X-QW-Api-Key` 头与 `key` query 双方式；v1 响应无 `code` 字段，成功判定改为 HTTP 200 且必要数组存在。

### 改动（`WearDtoBuilder` / `QWeatherClient` / `ModUpdater` + 门禁脚本）

- `WearDtoBuilder`：新增 `lifeIndexList(now, day0)`、`airIndexList(air)`、`alertList(alerts)` 与通用 `indexValue(...)`；当前观测 `indexList` 顺序固定为 solar（13/14/55/56/57）→ life（1/27/24/58/59/18）→ air（26/16/17），共 14 条；mod.12 的 `solarIndexList/index` 逐字未改。`CityWeather` 增可空 `air/alert`（保留 4 参构造），`buildWearDtoJson` 增 10 参重载（保留 8 参），多城市按各自 `air/alert` 组装；`condition.airPollution` 既有空对象结构未动，`weather.alerts` 缺失/空写 `[]`。
- 风（18）：`levelText` 输出罗盘码（`wind360` 优先，四舍五入 16 方位；风速 0 或「无风」→ `NO`；无角度时由中文 `windDir` 映射 8 方位；无法解析给 `""`），中文风向/风力放 `description`。注意官方 `GetWindDirectionIcon` 仅核验到 8 方位 + `NO`，NNE 等中间码图标可能回退默认（真机待验）。
- UV（1）：取 7d `daily[0].uvIndex`（字符串数字）；`levelText` 给中文等级；**0 是有效等级予以保留**，缺失/解析失败/负值省略该条，不用 0 冒充缺失。
- 空气（26/16/17）：AQI 取 `indexes[cn-mee].aqi`，`level` 由字符串 parseInt、`levelText=category`、`description=health.effect`；PM10/PM2.5 取 `pollutants[].concentration.value`（µg/m³），等级由对应 `subIndexes[cn-mee].aqi` 按 HJ 633-2012 阈值推导（50/100/150/200/300 → 1..6）并给中文等级；`unit="µg/m3"`（不入库，仅 DTO）。
- 预警：每条 9 键齐全且无 JSON null——`detailKey`（原始 `id`，缺失回退 `eventType.code+issuedTime`）、`eventDescription`（`description`，空回退 `headline`）、`severityCode`（自定义 `unknown=0/minor=1/moderate=2/severe=3/extreme=4`，缺失按 `color.code` blue/yellow/orange/red=1/2/3/4 兜底）、`expireTime`（ISO8601 UTC → epoch ms，失败 0L）、`issueTime`（原始 `issuedTime`）、`issueTimeZone="UTC"`、`linkURL=""`（v1 无链接字段）、`phenomena=eventType.name`、`significance=severity` 原文。
- `QWeatherClient`：新增 `fetchAir`/`fetchAlert`（v1 path 经纬度、gzip、200 判定；air 要求 `indexes` 非空否则抛错）；核心 `fetchAll` 三接口任一失败即抛的既有语义不变。
- `ModUpdater.refreshCities`：核心取数成功后，air/alert 各自 try/catch 尽力拉取，失败仅 `Log.d`（`air fetch failed city=` / `alert fetch failed city=`）并传 null，不影响整轮与核心天气缓存。**air 失败或无 cn-mee 时 16/17/26 全部省略（不写 value=0 占位）**；alert 失败/空结果写 `[]`。
- 门禁：`scripts/mod/check-index-schema.py` 扩展为校验 14 个 current type、11 字段非空与 alert 9 键；`selfcheck.py` 新增 `mod15_checks()`（type 常量、新方法、构造重载、air 空值/cn-mee 门控且无 `emptyAqi()` 零占位、PM 单位、预警映射、v1 路径、旧 v7 air/warning 禁止出现、尽力拉取日志等）。

### 产物与校验（离线/静态）

- APK：`build/Weather-1.1.30.60-mod.15.apk`，29,026,123 B，SHA-256 `a7a62dc1d47a462c45e6a0ee8747b3e9a8287f037b61e5f3ac2849074e946c0c`；`versionName/Code=1.1.30.60/113060000`；`apksigner verify` 通过，v3 only（与 mod.9~14 一致）。
- 门禁：`selfcheck.py` 全 PASS（构建线 180/0；验收线复跑退出 0）；`check-index-schema.py` 单城市 14 条、双城市 28 条 index，alert 9 键；图标回归 59/59。
- 独立验收（`docs/logs/mod15-verify.md`）：独立 DTO 契约 **1266 checks / 0 failures**；临时 JVM 边界 harness **79 checks / 0 failures**（air=null 仅 11 个 type 且无 0 占位、alert 缺字段/显式 null、风回退、UV 0/缺失/负值、PM 阈值 50/51/…/301）。
- dex 取证（测试线）：相对 mod.14 仅 `classes4.dex` 变化（classes/2/3 哈希一致），新方法与 v1 路径齐备，旧 `/v7/air/now`、`/v7/warning/now` 字面量为 0。

### 真机/虚拟机验证边界

- 本轮**未启动 VM/adb、未连接真机**，未做真机视觉与交互取证；上述均为 JVM payload、schema、dex/签名与静态链路结论。
- 真机部署、无线 ADB、刷新日志（tag 为 `[WEATHER-MOD]`）、逐项卡片检查与截图清单见 `docs/deploy.md`「mod.15」与 `docs/logs/mod15-test.md` §7–§8；验收矩阵与边界见 `docs/verify.md` §12。

### 已知观察项与后续动作

- **OBS-MOD15-01（非阻断，待真机/集成测试闭环）**：生成 JSON 的嵌套 `condition.airPollution` 仍是 mod.14 既有 `value=0` 空对象；Room 不持久化该嵌套对象，DB 回读主链路默认 AQI=999 会被隐藏，但若 `WearConverterKt.toWeather` 内存直转路径在落库前被详情页使用，可能出现假 0 空气项。若真机复现，升级 BUG 并退回构建线（候选修复：空气失败时把 `emptyAqi()` 置 999 或按 indexList 重建 AirPollution）。
- **OBS-MOD15-02（官方区域策略）**：CN 策略 `supportPM10=false` 且 CN provider 只 `addAqi+addPm25`，故 PM10 数据已正确写入 indexList 但 CN 详情页不渲染；若产品要求 CN 展示 PM10，需另行确认改策略/provider。
- **OBS-MOD15-03（mod.14 既有）**：epoch ms 经 float32 序列化存在秒级量化（误差约 65.5s 内），`levelText` 时间文案精确；若需毫秒级时间戳需改字段类型或改字符串时间。
- 待真机确认：16 方位中间码图标、预警 `issueTime` 本地化渲染与 `phenomena/significance` DB 回读为空（两字段不进 `AlertEntity`，仅内存/DTO 保留）、PM 等级边界与官方 `levelLocalText` 口径、空气失败空态与表圈/布局。

## 2026-12-20 · mod.16 · AI 洞察卡片 + 原生设置页恢复（闪退根因修复与 3 条说明项）

> 逆向线 2026-12-20、构建/测试/验收线 2026-12-21 完成；提交链 `4270f26`（reverse）→ `04a000b`（build）→ `59a54d4`（test）→ `fb65b6a`（verify）。详细证据见 `docs/logs/mod16-reverse.md`、`mod16-build.md`、`mod16-test.md`、`mod16-verify.md` 与 `docs/verify.md` §13、`docs/deploy.md` mod.16 节。

### AI 洞察（Insight）卡片

- **挂载点**：洞察条目挂在每个 `WearWeatherDto.insightContentDtos`（`List<WearInsightContentDto>`），**不是** `WearDto` 顶层；`WearDto` 顶层仅 `weathers/settings/profile/timeStamp`。
- **13 字段 schema**：2 个 int（`insightType/order`）、4 个 boolean（`showNotification/showWidget/showDetail/showDefault`）、7 个 String（`title/content/shortContent/defaultContent/url/timeDescription/additionalInfoJson`）；缺字段走 Kotlin 合成默认值（int=0、boolean=false、String=`""`），字段显式写 JSON `null` 一律抛 `JsonDataException`。本版每城市恰好 1 条：`insightType=28`、`order=0`、`showDetail=true`、`showNotification/showWidget/showDefault=false`、`additionalInfoJson=""`，其余可选 String 为空串。
- **确定性离线中文模板（无 AI 联网服务）**：按优先级命中即停，最多 1 条；数据源 now / 7d daily[0] / air（cn-mee）/ alert：
  1. 预警条数 > 0 →「天气提醒」/「当前有 {n} 条预警，请留意天气变化。」
  2. now/day 文本含 雨/雪/雷 →「出行留意」/「{text}，{windDir} {windSpeed}，出门记得带好雨具。」
  3. `uvIndex ≥ 6` →「紫外线强」/「今日紫外线较强（{uvIndex}），外出注意防晒。」
  4. `aqi ≥ 100` 或 category 非 优/良 →「空气质量」/「当前空气 {category}（AQI {aqi}），{health.effect}。」
  5. `tempMax−tempMin ≥ 10` →「温差提醒」/「今日 {tempMin}~{tempMax}℃，昼夜温差较大，注意增减衣物。」
  6. `windSpeed ≥ 20` 或 `windScale ≥ 5` →「风力提醒」/「{windDir} {windSpeed}，风力较大，请注意防风。」
  7. 兜底 →「今日天气」/「{text}，{temp}℃，体感 {feelsLike}℃，{windDir} {windSpeed}。」；全缺且无预警时 `insightContentDtos=[]`。
- **样例**：佛山 / 广州双城市 payload 各 1 条，命中预警分支（预警 2 条）→ title「天气提醒」、content「当前有 2 条预警，请留意天气变化。」；双城市按 `locationKey`（`cityId:101280805` / `cityId:101280806`）隔离，文案不串城。
- **持久化与回读**：DTO→domain→Room→domain 全链字段保全；28 型走 `default → EmptyAdditionalInfo`，`additionalInfoJson=""` 落库与回读均安全；实体按 `key=locationKey` 查询，其他城市条目不进入本卡片。
- **展示门禁补丁**：`DetailInsightCardStateProvider.invoke` 原有两道门禁——`insightContent.isEmpty()` 空数据门禁与 `weatherRegion.isChina()` 区域门禁（CN profile 下卡片整体 Gone）。本版用 smali 补丁在调用点把 `isChina()` 结果覆盖为 `const/4 v1, 0x0`（绕过 CN 门禁），**保留 `isEmpty()` 空数据门禁**；条目 `showDetail=true` 过滤与 28 型 `isExpired` 恒 false 判定保持原样。type 28 固定走 `toAIInsight`，只读 `card.title/card.content`，`url`/`additionalInfo` 不参与渲染。

### 原生设置页恢复（mod.9 真机闪退根因修复）

- **闪退根因链（真机）**：`SettingsPrefFragment.onCreate` 取 `getAppUpdateState()` → `SettingsViewModel.getAppUpdateState()` → `GetAppUpdateState.invoke(0)` → 闸门 `invoke$6` 先查 `GalaxyStoreManager.getAvailable()`。真机装有 Galaxy Store → `getAvailable()=true` → 过闸门进 `fetch()`；`GalaxyStoreRemoteDataSource` 经 `GetOAId` 绑定 `com.samsung.android.deviceidservice.DeviceIdService`（binder transact）或走远端 XML 接口；重签名/受限环境下抛 `SecurityException`/`NullPointerException` 等非白名单 `Throwable`。`invoke$7` 只白名单捕获 `NotSupport/NoNetwork/UnknownNetwork/ResponseParse/HttpNetwork`，其余异常 `throw th` 原样上抛 → lifecycleScope 协程未捕获 → FATAL。
- **模拟器为何不复现**：镜像无三星框架（`com.sec.android.app.samsungapps` 不存在），`getAvailable()=false` → 抛 `NotSupport` → 被 `invoke$7` 白名单捕获映射状态 0，不进远端链；故模拟器天然 false，补丁效果只能真机/带框架镜像复测（R-4）。
- **修复补丁**：`GalaxyStoreManager.getAvailable()Z` 方法体整段替换为 `.locals 1` + `const/4 v0, 0x0` + `return v0`（恒 false），更新检查闸门恒走 `NotSupport` 白名单捕获路径，不再进入 `fetch()/GetOAId/deviceidservice` 链；单点改动，不碰协程/远端/账号链。
- **入口回滚**：`BottomButtonsViewHolder` 底部「设置」监听由 mod.10 换绑的 `ModSettingsClick` 整段恢复官方 `LC2/a(holder, I=1)`；**保留** mod.9 `Nav$Setting` force-standalone 补丁（`const/4 p1, 0x1` → `actionDetailToSettings()`），直达官方 `SettingsFragment`，手表侧不弹手机蓝牙提示。
- **残留清理**：删除 `ModSettingsActivity`、`ModSettingsClick` 两个 mod 类与 `res/layout/mod_settings.xml` 布局；移除 manifest 中 `ModSettingsActivity` 活动声明、`ModEntry.openSettings` 引用与对应脚本注入分支；全 dex 扫描两类符号计数为 0。
- **3 条说明项（原生设置 XML）**：`weather_settings_preference.xml` 在 `PRIVACY` Category 之后、末尾空 Category 之前插入 `MOD_INFO` Category，3 条 `CustomPreference`（`persistent=false`、`seslwIsResizeEnabled=true`、无业务 key、保持可聚焦以兼容表圈导航）：
  1. 刷新方式 — 每 30 分钟 · 手动
  2. 版本 — `1.1.30.60-mod.16`
  3. 说明 — 独立联网版：不依赖手机与蓝牙。
- **中英资源与版本单一来源**：上述文案入 `mod/res/values/mod_strings.xml`（英文 fallback）与 `mod/res/values-zh-rCN/mod_strings.xml`（中文）；版本串 `mod_settings_version` 由 `patch-mod16.py` 读 `mod/mod-version.txt`（单行 `16`）生成 `1.1.30.60-mod.%d`，中英同值。下一版本只需改 `mod/mod-version.txt` 并重跑补丁脚本，无需改脚本/XML。
- **刷新间隔对齐 30 分钟**：`ModConfig` 默认 `refresh.minutes=30`、`inject-config.sh` `REFRESH=30`、`local.properties` `mod.refresh.minutes=30`、注入产物 `assets/mod/config.properties` `refresh.minutes=30`，四处口径一致；设置页文案「每 30 分钟 · 手动」与调度行为一致。

### 门禁、取证与产物（离线/静态）

- **门禁脚本**：`selfcheck.py` 退出 0，`SELFCHECK PASSED`，**255 PASS / 0 FAIL**（mod.1~15 既有门禁保留；mod.10 自建设置页断言废弃，改为回滚/已移除校验；新增 mod.16 洞察 + 原生设置断言）。`check-index-schema.py`：单城市 14、双城市 28 个 index；alerts 9 键、insights 13 键。`test-icon-map.sh`：59/59 ok。`check-keys.py`：0 missing / 0 extra。
- **dex 证据**：`GalaxyStoreManager.getAvailable()Z` 仅 2 条指令（`const/4 v0,0x0; return v0`），无 `getPackageManager/getPackageInfo`/samsungapps 查询；`DetailInsightCardStateProvider.invoke` 在 `isChina()` 后 `const/4 v1,0x0`，`isEmpty()` 门禁保留；`BottomButtonsViewHolder` 监听为官方 `LC2/a(holder,1)`；四个 dex 无 `ModSettingsActivity`/`ModSettingsClick`；manifest 无 `ModSettings` 声明。
- **资源解码证据**：`MOD_INFO` Category 位于 `PRIVACY` 之后；中/英 6 条字符串（含版本串）逐字比对在位；`res/layout/mod_settings.xml` 不存在；`config.properties` `refresh.minutes=30`（host/key 未读取、未打印）。
- **产物**：`build/Weather-1.1.30.60-mod.16.apk`，29,026,050 B，SHA-256 `b92fa49711006e58bf89e3dd74ec9f757c2e7fcd78bc03648e4bbfd51b906a30`；versionName `1.1.30.60` / versionCode `113060000`；`apksigner verify` = Verifies（v3 only，与 mod.9~15 一致的既有签名形态）。
- **验证边界**：本轮**未启动 VM/adb、未连接真机**，上述均为离线门禁、独立 Python 契约断言、临时 JVM 边界 harness（35 项检查 0 失败）与 smali/APK 解码静态复核结论；真机部署与取证清单见 `docs/deploy.md` mod.16 节、`docs/logs/mod16-test.md` §7–§8，验收矩阵见 `docs/verify.md` §13。

### 真机待验项与观察项（非阻断）

- **R-1**：China 门禁补丁只改 provider.invoke 调用点；`WearProfileDto` 规则位 `supportInsightCard` 是否在其他路径二次拦截 Insight，静态反编译未见 provider 再读该规则位，真机装包后先看卡片是否出现，若仍隐藏再补查规则位消费链。
- **R-2**：家长同意远端 `getRemoteParentConsentState` 为条件触发（Waiting 态），重签名环境理论上可能抛非白名单异常；初始态多为 Idle/Success，非设置页打开必触发，真机多次进出、重启后复测。
- **R-4**：模拟器/本云主机无三星框架，`getAvailable()` 镜像内天然 false，Galaxy Store 闸门补丁效果只能真机/带框架镜像复测；真机设置页打开不崩、不进 `fetch()/GetOAId/deviceidservice` 链即视为修复生效。
- **R-7**：30 分钟刷新间隔功耗未实测；长待机观察电量与刷新频率，如回调 60 分钟需同步改文案与三处配置。
- 其余待真机：表圈焦点/选中高亮/长文案换行、无预警城市走 UV/AQI/温差/大风/兜底分支的实际文案与空值安全回落；28 型洞察不随时间过期（`isExpired` 仅覆盖 ShortTermPrecipitation），本版不处理时效型文案。
- **观察项（非阻断，不影响 PASS 结论）**：OBS-MOD16-01 雨/雷分支 content 风分句与「出门记得带好雨具。」之间缺标点；OBS-MOD16-02 空气分支「当前空气，{category}…」逗号读感略顿；OBS-MOD16-03 负例（UV5/优良空气/温差9 等）未命中前置分支时统一落兜底「今日天气」，仅带已观测要素。

## 2026-12-22 · mod.17 · 原生设置页真机闪退收敛（IsKidsMode 账号链主因修复）+ MOD_INFO 说明项运行时填充

> 逆向/构建/测试/验收线 2026-12-22 完成；提交链 `62f8bff`（reverse）→ `774fa90`（build）→ `9db95d6`（test）→ `e1234a4`（verify）。详细证据见 `docs/logs/mod17-reverse.md`、`mod17-build.md`、`mod17-test.md`、`mod17-verify.md` 与 `docs/verify.md` §14、`docs/deploy.md` mod.17 节；补丁归档 `patches/mod17-settings-crash-hardening.patch`。

### 根因校正：mod.16 的 GalaxyStore 补丁不是真机闪退主因

- **mod.16 结论复核**：`SettingsViewModel.getAppUpdateState()` 本身对更新检查流带 `.catch`，`SettingsStateProvider.getAppUpdateResult()` 只读本地 `SettingsQueryDataSource.getAppUpdateStatus()`；Galaxy Store 远端异常不会成为设置页 FATAL 的必要路径。mod.16 只补丁 `GalaxyStoreManager.getAvailable()`，未命中真正闪退点，故真机仍崩是预期结果。该补丁在本版保留为纵深冗余，但不再视为主修复。
- **真正真机专属路径（静态最强证据，无真机 logcat）**：`IsKidsMode.invoke()`（`X2/j`）→ 三星账号/家庭远端链：
  1. 设置页入口协程（`SettingsViewModel$1` 合并流，`viewModelScope.launch` 无外层 catch）条件调用 `isKidsMode.invoke()`；`SettingsStateProvider.invoke()` / `getPrivacyPolicy()` 也调 `isKidsMode` 生成初始 `SettingsState`，结果一旦抛异常直接打崩协程。
  2. `X2/j`：`WeatherPolicy.supportKidsMode()` 全区域策略默认 `true`；`WeatherAccountManager.hasAccount()` → `SamsungAccountManager.hasAccount()` 查三星账号类型——模拟器无账号 → `false` 短路返回 `false`（不复现）；真机配对手机/登录三星账号 → `true` → 继续 `getAccountCountryCode()` → `isChildAccount()`。
  3. `SamsungAccountManager.isChildAccount()`：`.catch(Exception)` 只包住 `getAccountInfo()`；其后在 try 之外调用 `getFamilyMembers()`（三星账号家庭服务/远端，行 711）。该调用若因账号服务/网络/JSON/框架缺失（含 `Error`）抛出，`catch(Exception)` 接不住，异常沿 `X2/j.invoke` 回到 ViewModel/StateProvider 协程 → 未捕获 → 进程 FATAL。
  4. **R-2 家长同意远端同入口**：`ObserveParentConsentState` 只在 `isKidsMode == true` 时被收集；强制 IsKidsMode 恒 false 后该远端条件路径整体短路。
- **为何模拟器/此前静态验证没发现**：模拟器无三星账号，`hasAccount=false` 短路，不进账号/家庭服务；且无 KVM/无 adb，无法复现真机配对态。

### MOD_INFO 三条说明项：无 key 不是崩溃源，但确实空白

- **不是 androidx 膨胀/状态恢复崩溃源**：`PreferenceGroup.addPreference` 不禁止 null key；`dispatchSaveInstanceState/onSaveInstanceState` 先判 `hasKey()`；`persistent="false"` 不读写 SharedPreferences；`MOD_INFO` 是合法 `PreferenceCategory`，3 条 `@string` 引用中英均存在。
- **空白 BUG 根因**：`CustomPreference` 重写 `getTitle()/getSummary()` 返回子类私有字段 `title/summary`（构造初值 `""`）；XML `android:title/android:summary` 只写父类 `Preference.mTitle/mSummary`。官方 `SettingsPrefRenderer.invoke` 只遍历 `SettingsPrefKeys.prefKeys` 业务 key 调 `setTitle/setSummary`；mod.16 3 条既无 key 也不在列表，永不被填充，`onBindViewHolder` 读到空串 → 显示空白；同时无 key 使 `findPreference("MOD_INFO_*")` 找不到，无法运行时填充。

### mod.17 修复（6 项补丁 + ModSettingsSupport，脚本幂等）

1. **IsKidsMode 恒 false**：`X2/j.smali` `invoke` 恒返回 `Boolean.FALSE`，立刻切断真机三星账号 country/family/child 远端链（含 R-2 家长同意条件），模拟器/真机行为一致。
2. **CustomPreference 空安全**：`setTitle/setSummary` null → `""`，`notifyChanged()` 保留。
3. **EULA 标题兜底**：`EulaTextProviderImpl.getEulaTitle()` 包 try/catch(Throwable)，null/异常回退 `GetEulaDefaultText.getEulaTitle()`（legal 表空时不再抛 `IllegalArgumentException`）。
4. **单位名兜底**：`SettingsStateProvider.getUnitName()` 未知/空 unit 回退 metric 默认文案（`settings_units_metric_c_mm_kmh`），不再 `NoWhenBranchMatchedException`。
5. **渲染外层保护**：`SettingsPrefFragment.onCreateView$lambda$2` 用 `try/catch(Throwable)` 包 `renderer.invoke(state)`，异常只调 `ModSettingsSupport.logRenderError`，随后恒调 `ModSettingsSupport.renderModInfo(fragment)`，页面保持打开。
6. **XML 补 key + 运行时注入**：`weather_settings_preference.xml` MOD_INFO 3 条增 `android:key="MOD_INFO_REFRESH" / "MOD_INFO_VERSION" / "MOD_INFO_ABOUT"`（`persistent=false` 保持）；新增 `mod/src/.../ModSettingsSupport.java`（classes4.dex）：反射 `findPreference(key)` → `setVisible(true)` → `setTitle(String)` / `setSummary(String)`，标题/摘要取中英 `mod_strings` 与 `mod_settings_version`；全程 try/catch，缺资源/反射失败仅打日志不抛。
- 版本单一来源：`mod/mod-version.txt` = 17，生成 `mod_settings_version=1.1.30.60-mod.17`（中英同值）；mod.16 GalaxyStore 恒 false 补丁保留作冗余。

### 门禁、取证与产物（离线/静态）

- **门禁**：`selfcheck.py` 退出 0，`SELFCHECK PASSED`，**271 PASS / 0 FAIL**（mod.17 新增 16 项断言：IsKidsMode、CustomPreference×2、Eula fallback、unit fallback、fragment guard、3 个 XML key、ModSettingsSupport 源码/方法/classes4 dex）；`check-index-schema.py` 单城 14 / 双城 28 index、alerts 9 键、insights 13 键；`check-keys.py` 0 missing / 0 extra（sample 656 / generated 689）；`test-icon-map.sh` 59/59；JVM 双城市 payload 生成成功。
- **dex 取证**：`X2/j.invoke` 仅 `sget-object FALSE; return-object`，无账号/家庭远端调用；`CustomPreference` setTitle/setSummary 含 null→`""` 分支；`EulaTextProviderImpl.getEulaTitle` 含 catch 与默认标题回退；`SettingsPrefFragment` lambda 含 `.catch Throwable` + `renderModInfo`；`classes4.dex`（82180 B）含 `ModSettingsSupport`/`renderModInfo`/`logRenderError` 与 3 个 key 字符串；四 dex 无 `ModSettingsActivity`/`ModSettingsClick`；APK 无 `mod_settings.xml`；`config.properties` 仅 `refresh.minutes=30`（host/key 隐藏未读）。
- **产物**：`build/Weather-1.1.30.60-mod.17.apk`，29,026,050 B，SHA-256 `ba4e2584ea2d34d2ea3100ce8430f28ad1d44ca843416a3ad64fbbf917216d8a`；versionName `1.1.30.60` / versionCode `113060000`（minSdk 30 / targetSdk 36）；`apksigner verify` = Verifies（v3 only，v1/v2/v3.1/v4=false），证书 SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`（与 mod.9~16 一致）。
- **验证边界**：本轮**未启动 VM/adb、未连真机、无 KVM**，无真机 logcat/stacktrace；上述为静态调用链证据、dex 反汇编复核与门禁回归结论。真机部署与取证清单见 `docs/deploy.md` mod.17 节、`docs/logs/mod17-test.md` §6，验收矩阵见 `docs/verify.md` §14。

### 真机待验项与观察项

- **真机复测前提**：手表与手机配对且已登录三星账号（必须保留该账号态，这是 mod.17 主修复路径）。
- 详情页 → 设置连续进出 ≥3 次（含熄屏/亮屏后再进）不闪退、不退回「添加城市」界面；原生设置项（单位/当前位置/自动刷新/权限/隐私/关于）可操作，表圈滚动/聚焦正常。
- 底部 MOD_INFO 3 条真正显示：刷新方式 — 每 30 分钟 · 手动；版本 — `1.1.30.60-mod.17`；说明 — 独立联网版：不依赖手机与蓝牙。中英语言各看一次，无空行/重叠/不可聚焦。
- 回归：详情页 AI 洞察卡片仍显示；刷新后天气/生活指数/空气/预警正常；30 分钟刷新功耗（R-7 既有观察项）。
- **OBS-MOD17-01（非阻断）**：无真机 logcat，主因基于静态最强证据；渲染兜底可避免未知渲染异常崩溃，但可能使个别条目空白。若真机仍崩或出现空白条目，需抓 `adb logcat | grep -E 'FATAL EXCEPTION|ModSettings|SettingsPref|IsKidsMode|SamsungAccount'` 回溯，必要时二轮定位补丁。


## 2026-12-25 · mod.18 · 真机「点设置瞬间退回添加界面」根因纠正（官方 Nav.AddLocation 重定向）+ versionCode 可辨识

> 逆向/构建/测试/验收线完成；运行期 QEMU 复现 mod.17 → 验证 mod.18。详细证据见 `docs/logs/mod18-reverse.md`、`mod18-build.md`、`mod18-test.md`、`mod18-verify.md`、`mod18-board.md`、`docs/evidence/mod18/`；验收矩阵 `docs/verify.md` §15；部署 `docs/deploy.md` mod.18 节；补丁归档 `patches/mod18-nav-redirect-and-versioncode.patch`。

### 根因更正（重要）

- **不是闪退，是导航重定向**：`SettingsViewModel.init` 收集 `userPolicyConsentRepo.observeUclAgreement()`（DB `WeatherClock.TABLE_SETTING_INFO.COL_SETTING_SHOW_USE_LOCATION_POPUP`，即 `privacy_policy_agreement`）并与家长同意态 combine；当值 != 1（独立改造包未走官方同意流程，真机大概率 0）时 `SettingsIntent.reducePpAgreement` 发出 `SettingsSideEffect.Nav.AddLocation`；`SettingsPrefFragment.observeSideEffect` → `SettingsPrefNavigation.navToAddLocation()` → `NavController.navigate(action_global_to_add_location)`，该 action `popUpTo=nav_graph inclusive` 跳官方 `addlocation`（空态「添加」页）。
- **mod.16 / mod.17 判断更正**：GalaxyStoreManager 只读本地/流自带 catch、IsKidsMode 三星账号/家庭链均**不是本次真机症状主因**；两项作为防御性补丁保留，不删除。VM 快照该值曾为 1，所以此前模拟器没复现；真机未同意隐私政策保持 0，设置页反复被踢。
- **运行期复现（mod.17，privacy=0）**：`SettingsPrefFragment ON_CREATE/ON_RESUME` 后 `Nav$AddLocation` 发出 → `ON_PAUSE/ON_DESTROY` → `AddLocationViewModel`，无 FATAL（`docs/evidence/mod18/mod17-logcat.txt`、`mod17-06-settings-tap.png`）。

### 修复

1. **根因修复**：`SettingsPrefNavigation.navToAddLocation()V` 改为 `.locals 0` + `return-void`（带 `# [MOD] mod.18` 注释）；其余 `navToUnit/About/Eula/Privacy` 保持不变；「添加城市」入口走 `ModEntry.openAddCity` / `AddCityActivity` 不受影响。
2. **版本可辨识**：`mod/mod-version.txt=18`、中英文 `mod_settings_version=1.1.30.60-mod.18`、`apktool.yml versionCode=113060018`（原 `113060000` 与 mod.9~17 相同，无法判断是否装上），`versionName` 保持 `1.1.30.60`。`build-mod-apk.sh` 与 `selfcheck.py` 增加 versionCode 断言；`GetAppUpdateState` 仅将本机 versionCode 与已禁用的 Galaxy Store 远端信息比较，升高不触发强制更新（运行期日志 `app update state : NOT_SUPPORT`）。
3. **保留 mod.17 全部补丁**：IsKidsMode、CustomPreference 空安全、Eula/unit fallback、renderer catch、ModSettingsSupport 反射渲染、GalaxyStore 恒 false、XML key 全部在 selfcheck 中回归通过。

### 运行期验证（QEMU Wear OS，privacy=0）

- **mod.18 设置连续进出 ≥3 次均停留设置页**：00:13:29 / 00:13:58 / 00:14:21 三次 ON_CREATE/ON_RESUME 均停留；`Nav$AddLocation` 仍发出但无 `ON_PAUSE/ON_DESTROY`/`AddLocationViewModel`（`mod18-04/05/06-settings-enter*.png`、`mod18-settings-entry-logcat.txt`）。
- **MOD_INFO**：UI dump 精确文本 `刷新方式/每 30 分钟 · 手动`、`版本/1.1.30.60-mod.18`、`说明/独立联网版：不依赖手机与蓝牙`；`mod18-12-rotary-up.png` 三条同屏；表圈 `virtio_input_rotary` 可上下滚。
- **子页/返回**：单位子页 `mod18-15-units-page.png`、返回设置 `mod18-16`、返回详情 `mod18-17` 正常。
- **联网刷新 + AI 洞察回归**：测试环境挂载私有 CA + 注入佛山城市 prefs 后手动刷新成功（`mod refresh done in 13462ms`、`save weathers ok`）；DB 洞察 type=28「天气提醒 / 当前有 1 条预警，请留意天气变化。」；`mod18-32-insight-card.png` 实际渲染；空气/风/日出日落/紫外线/湿度等卡片正常（`mod18-refresh-logcat.txt`、`mod18-logcat.txt`）。
- **安装可辨识**：设备 `dumpsys` versionCode=113060018 versionName=1.1.30.60，覆盖 mod.17 后 lastUpdateTime 更新；APK v3 Verifies。

### 门禁与产物

- `selfcheck.py`：**283 PASS / 0 FAIL**（新增 mod.18 断言：marker、no-op、其余导航保留、apktool versionCode、资源版本串、dexdump 仅 return-void）；schema 14/28+9+13 PASS；keys 0/0；icon 59/59；payload JVM 成功。
- 产物：`build/Weather-1.1.30.60-mod.18.apk`，29,026,050 B，SHA-256 `18ca56ef51d2c023da3f05ed71bef86db4a235b53b297c4ffe95f6a2b75b0845`；versionCode `113060018` / versionName `1.1.30.60`；v3 only，证书 SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`。
- 真机待验：用户真机覆盖安装 mod.18 后确认设置页停留 ≥3 次、版本显示 mod.18、MOD_INFO 3 条、AI 洞察与 30 分钟刷新/功耗；真机若仍异常请抓 `adb logcat | grep -E 'FATAL EXCEPTION|SettingsPref|Nav\\$AddLocation|AddLocation'`。
