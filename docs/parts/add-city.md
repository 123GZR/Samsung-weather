# 添加城市链路分析与 mod.3 落点（1.1.30.60 / Wear OS 6）

> 只读分析结论。反编译产物：jadx 源码 `reverse/jadx/sources/`，smali `reverse/apk-mod/smali{,_classes2,_classes3}/`。
> 证据标注：jadx 给 `包/文件.java:行号`；smali 给 `smali 目录/文件.smali`。未在代码中闭环的结论标「未确认」。
> 背景：真机上 mod.2 包已替换成功并在跑；打开天气主页面 → 点界面内「添加」按钮 → 弹「请使用蓝牙连接，然后重试」。本文定位该门禁的完整链路、standalone 替代分支，以及 mod.3 的方案选择。

## 1. 现象与弹窗资源

- 提示文案：`res/values/strings.xml:140` `connect_using_bluetooth_then_try_again`（资源 ID `0x7f110095`；中文 `res/values-zh-rCN/strings.xml:129` = 「请使用蓝牙连接，然后重试。」）。
- 该文案只被一个对话框使用：jadx `L2/C0174d.java`（DialogFragment，layout `F2.d.bt_connection_dialog`，图标 `connectivity_disconnected`），`tvMessage.setText(...)`。
- 同族 `ConditionUi` 实现（`com/samsung/android/weather/condition/ConditionUi.java`）：

  | 类（jadx 混淆名） | 语义 | 对应文案/动作 |
  | --- | --- | --- |
  | `C0176f`（CheckYourBluetooth） | 手机未连接 | 弹 `C0174d` 蓝牙对话框（本次现象） |
  | `C0172b` | addLocationOnYourPhone | 「在手机上添加地点」 |
  | `C0177g` | checkYourNetwork | 网络不可用 |
  | `C0178h` | checkYourPhone | 检查手机 |
  | `C0186p` | 后台定位权限 | 权限引导 |
  | `C0192w` | 定位权限 | 权限引导 |

  构造注入点见 `K2/g.java:66`、`K2/i.java`。

## 2. 主链路：App 内「添加」入口

### 2.1 UI 入口与 ViewModel

- Fragment：`com/samsung/android/watch/app/addlocation/AddLocationFragment.java`。
- ViewModel：`com/samsung/android/watch/app/addlocation/AddLocationViewModel.java`，关键方法：
  - `startCheckCondition()`（`AddLocationViewModel$startCheckCondition$1`，jadx 行 939 起）
  - `startAddLocation()`（`AddLocationViewModel$startAddLocation$1`，jadx 行 824 起）
  - `launchPhoneLocation()`（`AddLocationViewModel$launchPhoneLocation$1`，jadx 行 178 起）
  - `addLocationFailed(int error)`（jadx 行 1203）
- ViewModel 依赖注入（构造参数，jadx Metadata `d2` 段）：`Application`、`SavedStateHandle`、`WatchDetailTracking`、`WeatherRepo`、`StatusRepo`、`WidgetRepo`、`M2/a`（watchRepo）、`DeviceProfile`、`ObserveParentConsentState`、`StartCurrentLocationAddition`、`CancelCurrentLocationAddition`。

### 2.2 取数 usecase 与两个实现

- 接口：`com/samsung/android/weather/domain/usecase/StartCurrentLocationAddition`（`SingleUsecase<Integer>`，返回错误码）。
- `startAddLocation()` 协程体（jadx 行 824–935）：先 `q1.f.V(...)` 做前置检查，再 `invoke()`；异常或超时（日志 `"add current location timeout"`）→ `CancelCurrentLocationAddition` + `addLocationFailed(code)`。
- 两个实现：

  | 实现 | 路径 | 行为 |
  | --- | --- | --- |
  | Remote（默认，配对手机场景） | （经 DI 绑定，`X2/w.java:38` 分支引用） | 依赖手机侧 Wear 通道返回当前定位；无手机连接即失败 |
  | Standalone | `com/samsung/android/weather/sync/usecase/StartStandaloneCurrentLocationAddition`（构造 `(Application, StatusRepo)`） | 入队 WorkManager `AddCurrentLocationWorker`（TAG `WorkerUtilsKt.TAG_CURRENT`），本地 GPS 取当前定位，不依赖手机 |

- 实现选择入口：jadx `X2/w.java:38`，形如 `deviceProfile.isStandAlone() ? StartStandaloneCurrentLocationAddition.invoke(...) : Remote 另一个.invoke(...)`。
- `isStandAlone()` 判定：DataStore 键 `"mode"` == 1 且非 kids / detach 模式（jadx `R2/g.java`、`R2/c.java`；数据入口 `R2/h.a(context).getData()`）。`isRemote()` = `!isStandAlone()`（`R2/m.java:56,71`）。

### 2.3 失败分发：AddLocationSideEffect

`com/samsung/android/watch/app/addlocation/AddLocationSideEffect.java` 共 5 个变体（jadx 行 12/34/56/78/100）：

| 变体 | 用途 |
| --- | --- |
| `CheckAddCurrentCondition` | 回到条件检查 |
| `FinishActivity` | 结束当前页 |
| `NavigateToDetail` | 跳转详情 |
| `ShowAddLocationFailedOnRemote` | remote 模式下展示失败条件 UI（本次走这条） |
| `ShowAddLocationFailedOnStandAlone` | standalone 模式下展示失败条件 UI |

### 2.4 磁贴侧同弹窗（备查链路）

- `com/samsung/android/watch/tile/service/TileRefreshService.java`；协程体 `j3/d.java`（`invokeSuspend` 行 41 起）。
- 失败码 switch（`j3/d.java:71-76`）：`17` / `18` / `19` 与 `1 / 22 / 24 / 29 / 36 / 4 / 5` 分流；其中 `17/18/19` 启动 `TileErrorActivity` 并带 extra `EXTRA_FAIL_CONDITION_TYPE`（`j3/d.java:104-116`）。
- `com/samsung/android/watch/tile/error/TileErrorActivity.java:117` 读 `EXTRA_FAIL_CONDITION_TYPE`，分支映射（行 119–237）：

  | 失败码 | UI |
  | --- | --- |
  | 1 | `add_location_on_your_phone` |
  | 2 | `message_network_unavailable` |
  | 17 / 18 | `C0174d` 蓝牙对话框（tag `BtConnectionDialog`，行 185–227） |
  | 19 | `check_your_phone`（行 230–234） |
  | 22 / 24 / 36 | 其它协程/权限引导 |
  | 29 | 个人数据授权拦截屏（`ShowPersonalDataAccessBlockScreen`） |

- **17/18 真名**：两者在 `TileErrorActivity` 同分支落到蓝牙对话框；上游由 ConditionChecker 场景结果产出。包内未反编译出 17/18 对应的具名 Condition 枚举（**未确认**，真机 logcat 抓 `failConditionType` 可复核）。

## 3. condition 框架与「手机连接态」判定

- 框架包：`com/samsung/android/weather/condition/`：`ConditionManager`、`ConditionChecker`、`ConditionFactory`、`Condition`、`ConditionUi`、`di/ScenarioModule`、`IScenario`。
- 实现类（`condition/conditions/`）：`ActivityRecognitionCondition`、`AppUpdateCondition`、`BackgroundLocationPermissionCondition`、`BackgroundRestrictCondition`、`CompleteCondition`、`DataMigrationCondition`、`IDLECondition`、`LocationAuthorityCondition`、`LocationPermissionCondition`、`LocationProviderCondition`、`NetworkConnectionCondition`、`NotificationPermissionCondition`、`PermissionNoticeCondition`、`PrivacyPolicyCondition`、`ProfileOnBoardingCondition`、`ReachToObservationRefreshTimeCondition`、`ReachToShortIntervalRefreshTimeCondition`、`RefreshCountCondition`、`RepresentLocationCondition`、`RestoreCondition`、`StandaloneCondition`。
- **没有**单独的 `WearableConnectionCondition`。手机连接态不是独立条件，而是通过 `DeviceProfile.isRemote()/isStandAlone()`、DataSync / MessageClient 状态参与各条件判定。

## 4. 代表地点（represent location）判定证据

### 4.1 地点就是 weather 表的一行，key 为唯一标识

- `com/samsung/android/weather/domain/entity/weather/LocationKt.java:10-11`：
  - `KEY_CURRENT_LOCATION = "cityId:current"`
  - `KEY_REPRESENT_LOCATION = "cityId:represent"`
  - `assignToCurrent(location)` / `assignToRepresent(location)` 直接覆写 key；`isCurrentLocation` / `isRepresentative` 按 key 精确相等判断。
- 无独立 location 表：`WeatherRepo` 组合 `WeatherLocalCommandDataSource`（`saveWeather/saveWeathers/replaceWeathers/delete*/update*`）与 `WeatherLocalQueryDataSource`（`getCount(key)/getLocalWeather(key)/getLocalWeathers()/isExist(key)`），入参均为 key。

### 4.2 代表地点判定流程

`com/samsung/android/weather/domain/usecase/CheckRepresentLocation.java` 协程体（jadx 行 59–163）：

1. `settingsRepo.getRepresentFirstStart(cont)`；若已尝试过 → 结束。
2. `policyManager.supportRepresentLocation()`；不支持 → 结束。
3. `hasLocation.invoke("cityId:represent", cont)` → `WeatherRepo.isExist(key, cont)`（`HasLocation.java:194-261`，内部先 `checkPreCondition`：仅 `cityId:current` 需要 PP 同意校验，represent 跳过）。
4. 若代表地点不存在，再 `getSavedLocationCount.invoke(cont)`；计数 > 0 也算有地点。

### 4.3 计数过滤与 Dao SQL

- `GetSavedLocationCount.java:41-70`：遍历本地 weather 行；current 行仅在 `hasLocation(cityId:current)` 为真时计入。
- `GetUserSavedLocationCount.java:48-101`：current 行走同样校验；represent 行被排除在「用户收藏列表」计数之外。
- Room 查询（`reverse/apk-mod/smali_classes2/.../persistence/database/dao/WeatherRoomDao_Impl.smali`）：
  - `isExist`：`SELECT COUNT(COL_WEATHER_KEY) FROM TABLE_WEATHER_INFO WHERE COL_WEATHER_KEY = ?`（**精确 key 匹配**，非前缀）。
  - `getCount(withoutKey)`：`SELECT COUNT(COL_WEATHER_KEY) FROM TABLE_WEATHER_INFO WHERE COL_WEATHER_KEY != ?`；无参计数统计全部本地行。
- `ReplaceWeatherDirectly.weatherToDb`：`location.latitude` 为空会走另一条（不加密 / 不同分支）路径；注入行必须带非空经纬度。

## 5. 方案对比与 mod.3 选择

### 5.1 候选方案

| 方案 | 做法 | 优点 | 风险 / 副作用 | 结论 |
| --- | --- | --- | --- | --- |
| **B1** | 注入 DTO 的 `location.key = cityId:represent`，lat/lon/城市名/国家码填佛山；落库后 `isExist("cityId:represent")` 为真，主页面直接有代表城市，无需点添加 | 零新增页面/控件；不动 condition 门禁；注入走 `X2/s` 直达落库，不经过 `B3/u` 的 standalone 门禁，两边不冲突 | 若官方保存链对 represent key 有额外校验，可能仍需 B2 补 settings 字段 | **采用（mod.3 主方案）** |
| B2 | B1 落库成功但主页面仍引导添加时，反射补 `SettingsRepo` 的代表地点 / 收藏字段（按 smali 真实字段名/方法名） | 仍不加页面 | 反射面更大；字段名需逐条对照 smali | 备用，本轮未启用 |
| A | 把 DataStore `"mode"` 置 1，让官方走 `StartStandaloneCurrentLocationAddition`（本地 GPS 新增当前定位）；或在添加入口条件检查处打桩放行 | 复用官方 standalone 取数链路 | 副作用：改变 `B3/u` 手机报文保存门禁判定；可能改变部分 UI 文案与 `weather_message_standalone` 订阅者行为；`B3/q` 会 `remove all locations except current location`，需评估；回滚需把 mode 置回 0 | 仅当 B1/B2 均失败才启用；启用时必须在 `docs/design.md` 登记副作用与回滚 |

### 5.2 mod.3 已落地的改动（对应 B1）

- `WearDtoBuilder`：新增常量 `KEY_REPRESENT_LOCATION = "cityId:represent"`；`location.key` 由 `cityId:current` 改为 `cityId:represent`；经纬度非空（默认 23.02 / 113.12，佛山，Asia/Shanghai）。
- `ModUpdater`：落库后经 `handler.b`（`X2/s`）→ `f`（`ReplaceWeatherDirectly`）→ `dao`（`WeatherDao`）反查 `isExist` / `getCount`，写自检日志（见 `docs/verify-on-device.md`）；异常只记类名，不阻断刷新。
- `ModCont`：支持短轮询等待挂起结果，供诊断查询取返回值。

### 5.3 未验证项

- B1 落库后主页面是否直接渲染代表城市（本轮无虚拟机/真机，需阶段 6 真机验收）。
- 17/18 失败码对应的具名 Condition 枚举未在包内闭环。
- `SettingsRepo` 代表地点 / 收藏字段的写侧签名未在本轮反查（B2 启用时再做）。
- Provider URI 路径、风速单位换算、内部图标 code 映射仍见 `docs/design.md` §8.3。

## 6. mod.6：真正去掉「添加」的蓝牙门禁（远程→本地 GPS standalone）

### 6.1 为什么 mod.5 仍会弹蓝牙

- mod.5（`location.key=cityId:101280805` 普通城市）解决的是**主页面空态**：注入一行普通城市，`GetUserSavedLocationCount>0` 为真，主页面直接渲染佛山。
- 但 App 内点「添加」按钮走的是 `K2/g`（CurrentLocationScenarioHandler）条件链，与注入行无关。该链为：

  ```
  IDLE(0) → STANDALONE(27) → [remote] BT_PROVIDER(15) → BT_CONNECTION(9)
           → MOBILE_STATUS(16) → PP_AGREEMENT(1) → KIDS(23) → IDLE(0)
  ```

- `StandaloneCondition.check` 读 `DeviceProfile.isStandAlone()`（DataStore `"mode"==1`）。mod.5 未置 mode，故 `isStandAlone()=false` → onResult(27, 33=IS_REMOTE) → 继续走 BT_PROVIDER/BT_CONNECTION；无手机时结果码 17（BT_PROVIDER_DISABLE）/18（BT_CONNECTION_FAILED）→ `K2/e` 弹 `C0176f CheckYourBluetooth`（`C0174d` 蓝牙对话框）。这就是真机现象。

### 6.2 落点与最小改动（方案 A 的局部化，不全局置 mode=1）

| # | 文件（smali） | 方法 | 改动 | 效果 |
| --- | --- | --- | --- | --- |
| 1 | `smali_classes2/.../condition/conditions/StandaloneCondition.smali` | `check` | 去掉 `isStandAlone()` 调用，恒走 `IS_STANDALONE(34)` | `K2/e` 收到 34 → 启动 standalone 子场景（`C6.k(5)`，本地 GPS 条件链），跳过 BT_PROVIDER/BT_CONNECTION/MOBILE_STATUS |
| 2 | `smali/X2/w.smali` | `invoke` | 选择器恒选 `StartStandaloneCurrentLocationAddition` | `startAddLocation()` 走本地 GPS `AddCurrentLocationWorker`，不再等待手机 |

- standalone 子场景条件链：`IDLE(0)→NETWORK(2)→KIDS_PERSONAL_DATA_ACCESS(24)→LOCATION_AUTHORITY(21)→PP_AGREEMENT(1)→KIDS(23)→PERMISSION_NOTICE(22)→LOCATION_PROVIDER(4)→LOCATION_PERMISSION(5)→BACKGROUND_LOCATION_PERMISSION(26)→COMPLETE(17)→IDLE(0)`，全程无 BT。
- 关键：**不全局改 `R2/m.isStandAlone()`**，因此不触发「A 方案」已知副作用（`B3/u` 手机报文保存门禁、`B3/q` 删除非当前地点、standalone UI 文案、`isCurrentOnly()` 语义变化）；mod.5 的注入主页面渲染行为保持不变。

### 6.3 复现命令

```bash
cd /home/user/samsung-weather
python3 scripts/mod/patch-add-city-bt.py          # 新增：两处 force-standalone 补丁（幂等）
python3 scripts/mod/patch-fgs-notification.py      # mod.7：前台服务通知补 smallIcon（幂等）
bash scripts/mod/inject-config.sh
python3 scripts/mod/patch-smali.py
python3 scripts/mod/patch-manifest.py
bash scripts/mod/build-mod-apk.sh reverse/apk-mod build/Weather-1.1.30.60-mod.6.apk
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.6.apk reverse/apk-mod/AndroidManifest.xml
```

### 6.4 真机验证判据（用户侧）

1. 主页面仍渲染注入城市（佛山 25°），无回归。
2. 点「添加」**不再弹**「请使用蓝牙连接，然后重试」。
3. 首次点击会按需走定位授权/定位开关等 standalone 前置条件（网络/定位权限/后台定位），随后经本地 GPS 添加「当前位置」。
4. 日志：`adb logcat -s WeatherMod` 仍能看到 `save weathers ok`（mod 注入链未受影响）；官方 standalone 添加由 WorkManager 执行（TAG `TAG_CURRENT`）。

## 7. mod.6 验收中暴露的问题：standalone 前台刷新任务空通知崩溃（mod.7 已修）

### 7.1 现象（虚拟机，mod.6）

打通 standalone 链后，冷启动约 10–20 秒进程必被杀，每轮复现：

```
Attempted to start a foreground service (.../SystemForegroundService) with a broken notification (no icon)
E AndroidRuntime: java.lang.RuntimeException: Unable to start service androidx.work.impl.foreground.SystemForegroundService ...:
  java.lang.IllegalArgumentException: Invalid notification (no valid small icon): Notification(channel=null ...)
W ActivityTaskManager: Force finishing activity com.samsung.android.watch.weather/.WeatherActivity
I ActivityManager: Process com.samsung.android.watch.weather has died
```

### 7.2 根因

- `com.samsung.android.weather.sync.worker.utils.ForegroundInfoKt.getRefreshForegroundInfo()`：
  `return new ForegroundInfo(4, 8, new Notification());` —— 通知既无 channel 也无 smallIcon。
- mod.5 之前条件链在 BT_PROVIDER 就断了，`BackgroundRefreshWorker` 不会被提升为前台，因此问题被掩盖；
  mod.6 让刷新/添加真正走 standalone，WorkManager 把该任务转前台（`Moving WorkSpec to the foreground`），
  Android 8+ 对前台服务通知强制校验 smallIcon，缺图标直接抛 `IllegalArgumentException`。
- 判断：**不是模拟器特有**。真实 Wear OS 6（Android 14）同样校验，任何“standalone 后台刷新转前台”的路径都会踩到，属原包缺陷。

### 7.3 修复（mod.7）

- `scripts/mod/patch-fgs-notification.py`（幂等）在 `Notification.<init>` 之后插入：

```smali
# [MOD] FGS 通知必须有 smallIcon，否则 startForeground 抛 Invalid notification 崩溃
sget v1, Landroid/R$drawable;->stat_notify_sync:I
invoke-virtual {v0, v1}, Landroid/app/Notification;->setSmallIcon(I)V
```

- 通知 id(4)、`foregroundServiceType`(8)、channel 全部不动；`ForegroundRefreshWorker` / `PersistenceWorker` 复用同一 helper，一处生效。

### 7.4 验收

- mod.7 安装后连续运行 ≥10 分钟，无上述异常；主页面渲染、添加流程、`save weathers ok` 落库链均正常。

### 7.5 仍未闭环

- 添加流程最后一步（`AddCurrentLocationWorker` 本地 GPS 取点并落「当前位置」）在模拟器上无法到达：
  通用镜像无 `network` provider，`LocationProviderCondition` 判定 `GPS_ONLY` 而中国区要求高精度。**待真机**。
