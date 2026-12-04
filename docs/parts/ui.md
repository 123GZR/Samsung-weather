# UI 与读取路径分析（只读）

> 对象：`com.samsung.android.watch.weather` 1.1.30.60，已反编译。
> 范围：详情页 / Tile / Complication / ContentProvider 的取数与刷新路径；仍依赖手机、三星账号、系统服务的部分。
> 约束：本文为只读分析，未改代码、未编译、未提交。
> 证据基准：`reverse/jadx/sources/`（jadx 源码，下文简称 `src/`）、`reverse/manifest.txt`（下文简称 `manifest:行号`）、`reverse/apk/smali*/`。
> 未逐条核对到 smali 方法体的结论，标注「未确认」。

## 1. 结论速览

| # | 结论 | 证据 |
| --- | --- | --- |
| 1 | 详情页（主列表 + 详情）走 **ViewModel → Repository → Room（Flow）**，**不直接读 ContentProvider**；app 内部也不回查自己暴露的 Provider。 | `src/com/samsung/android/watch/app/main/MainViewModel.java:160,162,164,170`；`src/com/samsung/android/weather/data/repo/WeatherRepoImpl.java:148`；`src/com/samsung/android/weather/persistence/dao/WeatherDao.java:24` |
| 2 | 3 个 Tile 订阅 **WeatherRepo / WidgetRepo / SettingsRepo 的 Flow**；DB 一变，Flow 重发，Tile 自身再调 `TileService.getUpdater().requestUpdate(...)` 刷新。 | `src/Z2/u.java`（订阅 + 收集器）；`src/p3/e.java:24-30` |
| 3 | 5 个 Complication **不订阅 Flow**，只在被请求时用 `SettingsRepo.getFavoriteLocation()` + `WeatherRepo.getLocalWeather(placeId)` 取本地数据；主动刷新靠 `ComplicationDataSourceUpdateRequester.requestUpdateAll()`，由数据同步事件触发。 | `src/v3/b.java`（基类取数）；`src/M3/c.java:42-49`；`src/v3/s.java`（5 类清单） |
| 4 | 3 个 Provider 对外暴露给 **表盘 / 系统卡片 / 其他签名 app** 读取；内部实现仍是 Room DAO，权限分 normal / dangerous / signature|privileged 三档。 | `manifest:367-384`；`src/com/samsung/android/weather/data/cp/AbsWeatherContentProvider.java:145-189`；`src/com/samsung/android/weather/data/source/local/ContentProviderDataSource.java` |
| 5 | 仍存在的外部依赖：手机 Wearable 消息通道、三星账号（家庭/儿童/家长看护）、setupwizard 完成广播、三星私有框架(sepw)、AccuWeather 守护进程权限、SPDE 构建戳。核心天气数据展示本身不强制三星账号。 | 见 §5 表 |
| 6 | **只把天气数据写进 app 内部仓库（Room）**：详情页与 Tile 会自动刷新（Room Flow / Tile 自刷新链路）；**Complication 不会自动刷新**，需要补一次 complication update request（或等待系统周期拉取）。Provider 读者是否收到通知，未在代码中发现 `notifyChange` 调用，属风险点。 | §6 |

## 2. 详情页读取路径

### 2.1 组件入口

| 组件 | 类 / 声明 | 说明 | 证据 |
| --- | --- | --- | --- |
| 主 Activity | `com.samsung.android.watch.weather.WeatherActivity` | AppCompatActivity，内部挂 NavHostFragment，持有 `MainScreenDispatcher`、`MainViewModel` | `src/com/samsung/android/watch/weather/WeatherActivity.java`（类体） |
| 启动别名 | `com.samsung.android.watch.weather.ui.WeatherActivity` | activity-alias，targetActivity 即上面的 `WeatherActivity`，LAUNCHER 入口 | `manifest:196-203` |
| 外链页 | `WeatherWebLinkActivity` | 接收 `weatherlink://*` VIEW，打开天气外链，不参与天气数据读取 | `manifest:207-215`；`src/.../WeatherWebLinkActivity.java` |

### 2.2 主列表（Main）链路

```
WeatherActivity
 └─ MainScreenDispatcher → NavHostFragment
     └─ MainViewModel (androidx.lifecycle.ViewModel)
         ├─ WeatherRepo.observeWeathers()          // Flow<List<Weather>>
         ├─ SettingsRepo.observeTempScale()
         ├─ SettingsRepo.observeSuccessOnLocation()
         └─ StatusRepo.getStatus(Status.REFRESH)   // 刷新状态（进度/原因）
```

| 层 | 类 / 方法 | 取数方式 | 证据 |
| --- | --- | --- | --- |
| ViewModel | `MainViewModel` 构造注入 `WeatherRepo / SettingsRepo / StatusRepo`；`weatherLiveData` 由 `weatherRepo.observeWeathers()` 转换 | Flow 观察，无 ContentResolver | `MainViewModel.java:160`（observeWeathers）、`:162`（温度单位）、`:164`（定位成功）、`:170`（REFRESH 状态） |
| Repository | `WeatherRepoImpl.observeWeathers()` | 委托 `WeatherLocalDataSource`（本地仓库），不走 remote | `WeatherRepoImpl.java:148-149`；`getLocalWeather` `:85-86`、`getLocalWeathers` `:90-91` |
| 本地数据源 | `WeatherPersistenceDataSourceImpl`，持 `WeatherDao` | Room DAO | `WeatherPersistenceDataSourceImpl.java:23`（`private final WeatherDao dao`） |
| DAO | `WeatherDao.all()` 返回 Flow | Room 表失效后自动重发 | `WeatherDao.java:24`（`InterfaceC1832g all();`） |
| 设置 | `SettingsRepoImpl` → `SettingsPersistenceDataSourceImpl`（`SettingsDao` + `ProfileDao` + `SettingsDataStore`） | Room + DataStore | `src/.../data/source/local/setting/SettingsPersistenceDataSourceImpl.java`（d2 元数据：settingsDao/profileDao/settingsDataStore） |
| 状态 | `StatusRepoImpl` → `StatusDao` | Room Flow | `src/.../data/repo/StatusRepoImpl.java:22-33` |

### 2.3 详情页（Detail）链路

```
DetailFragment
 └─ DetailViewModel(selectedLocationKey)
     ├─ ObserveWeatherChange.invoke()  // WeatherRepo.observeWeathers() 过滤当前地点
     ├─ GetWeather(placeId)            // WeatherRepo.getLocalWeather(placeId)
     ├─ ObserveRefreshStatus()       // StatusDao REFRESH
     └─ SettingsRepo / DeviceProfile / SystemService / ForecastProviderManager
```

| 项 | 证据 |
| --- | --- |
| `DetailViewModel` 注入 `GetWeather`、`ObserveWeatherChange`、`ObserveRefreshStatus`、`SettingsRepo` | `src/.../watch/app/detail/viewmodel/DetailViewModel.java:61,64,66`；构造 `:588` |
| `ObserveWeatherChange` 持 `WeatherRepo`，`invoke()` 返回 Flow | `src/.../domain/usecase/ObserveWeatherChange.java:21,44-48,136` |
| `GetWeather` 包装 `WeatherRepo.getLocalWeather(...)` | `src/.../domain/usecase/GetWeather.java`（d2 元数据：weatherRepo） |

**判断**：详情页与主列表均为 **ViewModel → Repo → Room Flow**；未在主链路发现 `ContentResolver.query` / `content://` 回查本 app Provider（全库仅 Provider 自身、家长看护、Galaxy 标识等少量模块使用 ContentResolver，见 §4.4）。

## 3. Tile（磁贴）与 Complication（复杂功能）取数与刷新

### 3.1 三个 Tile

| Tile 服务 | 布局类型 / 配置 | 取数 | 刷新机制 | 证据 |
| --- | --- | --- | --- | --- |
| `ui.tile.tiles.WeatherTileService`（2x2，主磁贴；另有旧 `ui.tile.WeatherTileService` 以 REPLACED_BY 指向新类） | `BIND_TILE_PROVIDER`；多实例；配置 action `TILE_CONFIG` | 演示器 `Z2.u` 订阅 `WeatherRepo.observeWeathers()`、`WidgetRepo.observeWidgetInfoList()`、`SettingsRepo` 各 Flow | 收集器 `Z2.g` 在天气列表变化时调 `updateTile`（`p3.e`）；`p3.e` 对三个 Tile 逐一 `TileService.getUpdater(ctx).requestUpdate(...)` | 清单 `manifest:386-464`；演示器 `src/Z2/u.java`；收集器 `src/Z2/g.java`（`f4216g.invoke()`）；刷新 `src/p3/e.java:27-29` |
| `ui.tile.tiles.WeatherSimpleTileService`（2x1） | 同上，`MULTI_INSTANCES_SUPPORTED` | 同上（同一演示器/仓库） | 同上 | `manifest:392-425`；`src/p3/AbstractServiceC1606c.java`（基类 onTileRequest → presenter） |
| `ui.tile.tiles.WeatherForecastTileService` | 同上，预报版式 | 同上 | 同上 | `manifest:466-470+`；`src/.../ui/tile/tiles/WeatherForecastTileService.java` |

补充：

- Tile 基类 `p3.AbstractServiceC1606c`：`onTileRequest` 委托 presenter（`f11336h`），presenter 内部完成 Flow 收集与版面渲染；仓库接口 `d3.a`（`src/d3/a.java`、`d3/b.java`）。
- `com.samsung.android.watch.tile.service.TileRefreshService`：在磁贴曝光时跑 `StartForegroundRefresh`（拉取天气），不是周期刷新服务本身；内部仍会回到仓库写库，再由 Flow 触发 Tile 自刷新。证据 `src/com/samsung/android/watch/tile/service/TileRefreshService.java`（注入 `StartForegroundRefresh`）。
- Tile 清单未设置固定刷新周期元数据；刷新由 `requestUpdate` 主动发起 + 系统重新绑定事件驱动。

### 3.2 五个 Complication

| Complication | 支持类型（manifest） | 取数 | 无数据占位 | 证据 |
| --- | --- | --- | --- | --- |
| `complication.WeatherComplicationService` | `LONG_TEXT, SHORT_TEXT` | 基类 `v3.b`：`SettingsRepo.getFavoriteLocation()` → `WeatherRepo.getLocalWeather(placeId)` | 空文本 `PlainComplicationText("")`；描述为空 | `manifest:290` 段；`src/v3/b.java`；`src/v3/c.java`（`a()` 返回空 PlainComplicationText） |
| `complication.PrecipitationComplicationService` | `RANGED_VALUE` | 同上 | 区间 0..100、空描述；数值 999 → `"--"` | `manifest:317` 段；`src/.../PrecipitationComplicationService.java`；`src/v3/c.java:13`（999→`--`） |
| `complication.FeelsLikeTempComplicationService` | `SHORT_TEXT` | 同上 | 空文本 | `manifest:333` 段；`src/.../FeelsLikeTempComplicationService.java` |
| `complication.SunriseSunsetComplicationService` | `SHORT_TEXT, ICON` | 同上 | 空文本 | `manifest:349` 段；`src/.../SunriseSunsetComplicationService.java` |
| `complication.UvIndexComplicationService` | `RANGED_VALUE` | 同上 | 区间 0..100、空描述 | `manifest:365` 段；`src/.../UvIndexComplicationService.java` |

刷新周期与触发：

| 项 | 现状 | 证据 |
| --- | --- | --- |
| `UPDATE_PERIOD_SECONDS` | 5 个全部为 **0**（由系统按策略决定最小刷新间隔，app 未声明固定周期） | `manifest:301,317,333,349,365`（`android:value=0x0`） |
| 系统触发 | 绑定/激活、`ACTION_COMPLICATION_UPDATE_REQUEST` 广播、周期到达时回调 `onComplicationRequest` | `manifest:356-360`（action intent-filter）；`src/v3/j.java`（Hilt 注入基类） |
| 主动刷新 | `M3.c`（实现 `DataSync`）在 `FORECAST_UPDATED / FAVORITE_LOCATION_UPDATED / UNIT_TYPE_UPDATED` 三类同步事件上，遍历 `v3.s` 中的 5 个服务类，逐个 `ComplicationDataSourceUpdateRequester.create(ctx, ComponentName).requestUpdateAll()` | `src/M3/c.java:34-49`；事件映射 `src/M3/b.java`（ordinal 1/2/3）；类清单 `src/v3/s.java`（`f13118a`） |
| 订阅方式 | Complication 基类**未订阅**仓库 Flow；每次请求现取现渲染（与 Tile 不同） | `src/v3/b.java`（onComplicationRequest 内 `getFavoriteLocation` → `getLocalWeather`） |

## 4. ContentProvider 对外接口

### 4.1 三个 Provider 总览

| Provider | authority | 读权限 | 写权限 | 权限等级（manifest 定义） | 证据 |
| --- | --- | --- | --- | --- | --- |
| `provider.WeatherContentProvider` | `com.samsung.android.watch.weather.provider` | `...provider.permission.READ_CONTENT` | `...provider.permission.WRITE_CONTENT` | READ_CONTENT = **normal（0x0）**；WRITE_CONTENT = **signature\|privileged（0x3）** | `manifest:367-372`；权限 `manifest:65-66`、`83-84` |
| `provider.DangerousLevelContentProvider` | `com.samsung.android.watch.weather.provider.level.dangerous` | `...READ_DANGEROUS_PROVIDER` | `...WRITE_CONTENT` | READ_DANGEROUS = **dangerous（0x1）**；WRITE 同上 | `manifest:373-378`；权限 `manifest:71-72` |
| `provider.SystemLevelContentProvider` | `com.samsung.android.watch.weather.provider.level.system` | `...READ_SYSTEM_PROVIDER` | `...WRITE_CONTENT` | READ_SYSTEM = **signature\|privileged（0x3）**；WRITE 同上 | `manifest:379-384`；权限 `manifest:77-78` |

> protectionLevel 编码：`0x0` normal，`0x1` dangerous，`0x2` signature，`0x3` signature|privileged（旧称 signatureOrSystem）。另：`com.samsung.android.watch.weather.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` = signature（`0x2`，`manifest:125-126`）；`com.samsung.android.weather.DATA_SERVICE` = `0x3`（`manifest:88-89`）。

### 4.2 URI 与表

三个 Provider 共用 `AbsWeatherContentProvider` 的 `UriMatcher`，URI 路径与内部表名：

| URI 路径（拼 authority） | code | 内部表（`getTable(code)`） | 证据 |
| --- | --- | --- | --- |
| `settings` | 1 | `TABLE_SETTING_INFO` | `AbsWeatherContentProvider.java:145,171-172` |
| `weatherinfo` | 2 | `TABLE_WEATHER_INFO` | `:146,173-174` |
| `weatherinfo_hour` | 3 | `TABLE_HOURLY_INFO` | `:147,175-176` |
| `weatherinfo_daily` | 4 | `TABLE_DAILY_INFO` | `:148,177-178` |
| `weatherinfo_life` | 5 | `TABLE_LIFE_INDEX_INFO` | `:149,179-180` |
| `alert` | 6 | `TABLE_ALERT_INFO` | `:150,181-182` |
| `content` | 7 | `TABLE_CONTENT_INFO` | `:151,183-184` |
| `widget` | 8 | （widget 信息，表名未在 getTable 分支列出，未确认） | `:152` |
| `weatherinfo_insight` | 9 | （未在 getTable 列出，未确认） | `:155` |
| `forecast_change` | 10 | `TABLE_FORECAST_CHANGE_INFO` | `:156,167-168` |
| `checkcptype` | 100 | （内部校验，非数据表） | `:153` |
| `settings/TEMP_SCALE` | 101 | 设置分项 | `:154` |
| `corp_app_list` | 11 | （企业应用列表，未确认表名） | `:157` |
| `weatherinfo_lifestyle` | 12 | 生活方式 | `:158` |
| `lifestyle_settings` | 13 | 生活方式设置 | `:159` |
| `profile_onboarding / profile_features / profile_legal / profile_local` | 14-17 | 画像（onboarding/features/legal/local） | `:160-163` |

### 4.3 实现与调用方

| 项 | 说明 | 证据 |
| --- | --- | --- |
| 内部实现 | Provider 注入 `ContentProviderDataSource`，其内部走 Room `CursorDbDao`；与 app 内部读取是同一批 Room 表 | `src/com/samsung/android/weather/data/source/local/ContentProviderDataSource.java`；`src/com/samsung/android/weather/data/cp/AbsWeatherContentProvider.java:191-207`（inject / dataSource） |
| 主 Provider 签名校验 | `SignatureCheckContentProvider` 包装基类；查询前用 `CheckCallerUid` 核对调用方签名是否命中 `UidPkgs.AllowedSignatures`（三星证书名单）；非签名命中则拒绝 | `src/.../data/cp/SignatureCheckContentProvider.java`；`src/.../data/cp/security/CheckCallerUid.java`；`src/.../data/cp/security/UidPkgs.java`（`getAllowedSignatures`） |
| Dangerous / System Provider | 直接继承 `AbsWeatherContentProvider`，未在 jadx 层看到额外签名包装（其分级靠 manifest 权限） | `src/.../provider/DangerousLevelContentProvider.java`、`SystemLevelContentProvider.java` |
| 读者 | **表盘（watchface）、系统天气卡片、Bixby/卡片类 app、其他系统签名 app** 通过 ContentResolver 读取；app 自身 UI 不回查本 Provider。具体外部包名未在本 APK 内出现（未确认名单）。 | Provider exported=true（`manifest:371,377,383`）；全库 ContentResolver 使用点见 §4.4 |
| 变更通知 | 未在 jadx 源码中检索到 `ContentResolver.notifyChange(...)` 调用；Provider 数据更新后是否主动通知订阅者，**未确认（风险点，见 §6.3）** | `grep notifyChange` 无业务调用命中 |

### 4.4 库内 ContentResolver 使用点（排除 Provider 自身）

| 模块 | 用途 | 证据 |
| --- | --- | --- |
| `account/parentalcare/source/remote/ParentalCareContentResolver.java` | 读家长看护 Provider | `src/com/samsung/android/weather/account/parentalcare/...` |
| `account/samsungaccount/SamsungAccountConstantManager.java`、`SamsungAccountRemoteRepo.java` | 三星账号常量/远程信息 | 同目录 |
| `interworking/store/galaxy/usecase/GetAndroidId.java`、`GetOAId.java` | 读 Galaxy 标识 | 同目录 |

## 5. 仍依赖手机 / 三星账号 / 系统服务的部分

### 5.1 外部依赖清单

| 依赖项 | 作用 / 现状 | 是否影响天气数据展示 | 证据 |
| --- | --- | --- | --- |
| 手机 Wearable 数据层 | `WeatherWearableListenerService` 监听手机下行消息（`weather_path_message`、`weather_path_noti_message`），解析 DTO 后写入仓库/通知；原本手表可从手机同步天气与通知 | 原链路下是数据来源之一；独立改造后可由自采数据替代，但该服务与同步协议代码仍在 | `manifest:258` 段；`src/.../service/WeatherWearableListenerService.java:99,109,121,126` |
| `com.google.android.wearable.standalone=0` | manifest 标记为**非独立手表 app**（原始设计依赖配对手机） | 影响出厂/配对引导预期，不直接阻断 UI | `manifest:157-159` |
| Samsung Account | `SamsungAccountManager`（AccountManager + `SamsungAccountService` + 远程仓库）提供账号信息、家庭成员、是否儿童账号；`ACCOUNT_MANAGER`、`FAMILY_PROVIDER` 权限 | 仅用于家庭/儿童/家长看护、国家码、会员体系；**核心天气展示不强制登录**（未确认首启是否有账号门禁弹窗） | `manifest:95-97`；`src/.../account/samsungaccount/data/SamsungAccountManager.java`（AccountManager/SamsungAccountService/remoteRepo 字段）；接口 `src/.../domain/account/WeatherAccountManager.java` |
| 家长看护（Parental Care） | `ParentalCareResultReceiver`、`PostConsentHistory` 等，受 `READ_CARE / RECEIVE_BROADCAST / CONTROL_CARE` 权限保护 | 附属功能，非天气主链路 | `manifest:59,99,101,535-541`；`src/.../account/parentalcare/...` |
| setupwizard 完成广播 | `ConsumerSetupWizardReceiver` 监听 `com.samsung.android.wearable.setupwizard.action.SETUPWIZARD_COMPLETE`，收到后初始化页面/设备画像 | 首启引导完成前的行为未确认；独立环境可能收不到该广播 | `manifest:529-533`；`src/.../receiver/ConsumerSetupWizardReceiver.java` |
| 三星私有框架 sepw / 系统服务 | `system/service/sepw/impl/`（SepwCscFeature / SepwDeviceService / SepwFloatingFeature / SepwSystemService）封装三星私有 API；`system/service/android/impl/` 为 Android 系统服务包装 | CSC 特性、浮动特性、设备属性等读取；部分能力在非三星系统/刷机环境可能降级 | `src/.../system/service/sepw/impl/SepwSystemService.java`（注入各 sepw 实现） |
| AccuWeather 守护进程 | 申请 `ACCUWEATHER_DAEMON_ACCESS_PROVIDER`、`daemonapp.permission.WRITE_PROVIDER` | 原与系统天气守护进程交互；换源后属可移除的旧耦合 | `manifest:103-105` |
| 其他三星系统权限 | `scloud.backup.read/write`、`samsungapps UPDATE_EXISTS`、`wssnps`、`spage NEWS_PROVIDER`、Context 调研写入等 | 备份/商店/WSSNPS/资讯/调研类附属能力 | `manifest:36,38,40,42,44,107` |
| Google Wearable Weather（DWF） | `DwfWeatherService` 绑定 Google Wearable 天气 Provider AIDL，权限 `com.google.wear.permission.RECEIVE_WEATHER`；实现 `E3.c` 内做调用方签名校验后回传本地数据 | 对外提供天气给系统/表盘；是「读出」接口，不依赖手机 | `manifest:149-153`；`src/.../interworking/dwf/service/DwfWeatherService.java`；`src/E3/c.java:93-105` |
| 系统广播接收器 | `WatchSystemReceiver`：`LOCALE_CHANGED`、`AUTOREFRESH`；`RetailModeReceiver`：零售模式复位 | 本地化与周期刷新触发 | `manifest:510-527`；`src/.../receiver/WatchSystemReceiver.java` |
| 后台 Worker | `sync/worker/` 下 Foreground/Background/Persistence/Geofence/HomeChange 等 WorkManager；`SystemJobService`/`SystemAlarmService` 绑定 | 原自动刷新/定位/持久化调度；换源后刷新调度需另行设计 | `manifest:565-574`；`src/.../sync/worker/` |

### 5.2 设置默认值来源

| 设置项 | 存储 / 默认值 | 证据 |
| --- | --- | --- |
| 温度单位、自动刷新间隔/下次时间、收藏地点、定位成功标记、Widget 数、单元类型等 | Room `SettingsDao` + `ProfileDao`，部分计数/首访标记在 `SettingsDataStore`（DataStore，文件名 `weather-data-1.1.30.60_release`）；未发现从手机同步或三星账号下发默认值的代码（未确认是否有首次写库时的设备画像默认值） | `SettingsPersistenceDataSourceImpl.java`（d2 元数据字段清单）；`SettingsDataStore.java`（`getRepresentFirstStart/setRepresentFirstStart` 等） |
| 设备画像 / 特性 | `DeviceProfile` 由 `SystemService`（android/sepw 包装层）提供 | `DetailViewModel.java:66` 附近 `DeviceProfile`；`system/service/` |

### 5.3 SPDE build 戳（manifest meta-data）

| meta-data | 值（manifest 原文） | 含义与影响 |
| --- | --- | --- |
| `SPDE.build.signature` | `3419a802…3d37e2/178771946/release/WeatherWatch-W160000-1.1.30` | 构建溯源戳：提交哈希 / 构建号 / 发布渠道 / 机型与版本。**jadx 与 smali 中未检索到读取该 meta-data 的代码**（未确认）；推测为三星构建/OTA/合规校验在包外使用。重打包后该串与新签名不再匹配，若系统侧有校验会被识别为篡改包。 |
| `SPDE.env.version` | `8.7.3/W36.1.8/1.2.10` | 构建环境版本三元组（SPDE 工具链 / 平台 / 组件版本，具体命名规范未确认）；同上，包内代码不读。 |

证据：`manifest:683-688`；代码侧检索：`reverse/apk/smali*/` 与 `reverse/jadx/sources/` 均无 `SPDE` 字符串引用。

## 6. 结论：只换天气数据来源时，UI 是否自然刷新

### 6.1 各出口刷新行为矩阵（数据已写入 Room 的前提下）

| 出口 | 是否自动刷新 | 机制 | 需要额外触发什么 | 证据 |
| --- | --- | --- | --- | --- |
| 详情页 / 主列表 | **是** | Room 表失效 → `WeatherDao.all()` Flow 重发 → MainViewModel/DetailViewModel 观察到新值 | 无（只要写入走原 DAO/仓库接口） | `WeatherDao.java:24`；`MainViewModel.java:160`；`ObserveWeatherChange.java:136` |
| Tile（3 个） | **基本是** | 演示器订阅仓库 Flow；新列表到达后收集器调 `p3.e.invoke()` → 三个 Tile `requestUpdate` | 若绕过原仓库直接写库，需手动调用刷新入口 `p3.e`（`TileService.getUpdater(ctx).requestUpdate(...)`） | `Z2/u.java`；`Z2/g.java`；`p3/e.java:24-30` |
| Complication（5 个） | **否（不自动）** | 不订阅 Flow；仅在系统请求或主动 `requestUpdateAll()` 时现取 | 数据更新后必须走一次 `DataSync.sync(FORECAST_UPDATED/FAVORITE_LOCATION_UPDATED/UNIT_TYPE_UPDATED)`，或直接 `ComplicationDataSourceUpdateRequester.create(ctx, ComponentName(cls)).requestUpdateAll()` | `M3/c.java:34-49`；`v3/s.java`；`v3/b.java` |
| Provider 读者（表盘/外部 app） | **未确认** | 内部仍是 Room；未发现 `notifyChange` 调用 | 若外部读者依赖 ContentObserver 通知，可能需要补 `ContentResolver.notifyChange(uri, null)`；否则只能等下次主动查询 | `AbsWeatherContentProvider.java`（无 notifyChange）；§4.3 |
| DWF 天气服务（`E3.c`） | 被动响应 | 外部客户端 `requestUpdate`/注册后回调；数据来自本地仓库 | 外部客户端自行触发；app 内未见主动推送 | `E3/c.java:93-105` |

### 6.2 可直接复用的刷新触发入口（类名 / 方法）

| 目的 | 触发方式 | 位置 |
| --- | --- | --- |
| 刷新全部 Tile | `p3.e.invoke()` → `TileService.getUpdater(context).requestUpdate(WeatherTileService / WeatherSimpleTileService / WeatherForecastTileService)` | `src/p3/e.java:24-30` |
| 刷新全部 Complication | `ComplicationDataSourceUpdateRequester.create(context, new ComponentName(context, cls)).requestUpdateAll()`，cls 遍历 `v3.s.f13118a` 中 5 个服务类 | `src/M3/c.java:42-47`；清单 `src/v3/s.java` |
| 走原同步通道刷新 complication | `DataSync.sync(DataSyncReason.FORECAST_UPDATED /* 或 FAVORITE_LOCATION_UPDATED / UNIT_TYPE_UPDATED */, ...)` | `src/M3/c.java:34-49`；枚举 `src/com/samsung/android/weather/domain/sync/DataSyncReason.java:14-16` |
| 刷新状态（页面进度/原因） | `StatusRepo.setStatus(...)` 写 `StatusDao`；页面观察 `StatusRepo.getStatus(REFRESH)` | `StatusRepoImpl.java:29-38`；`MainViewModel.java:170` |
| Provider 变更通知（**原代码缺失，需新增**） | `ContentResolver.notifyChange(uri, null)`（候选，未在原包出现） | 无现成实现，见 §6.3 |

### 6.3 改造路线提示（设计输入，非实施结论）

1. **写入面优先复用**：新源数据经原 `WeatherRepo.saveWeathers / replaceWeathers / saveWeather` 落库，详情页与 Tile 的 Flow 链路无需改动即可刷新。
2. **Complication 必须补触发**：写完库后调用一次 §6.2 的 complication update request；否则表盘上的复杂功能要等系统周期（`UPDATE_PERIOD_SECONDS=0`，间隔由系统决定）才会更新。
3. **Provider 通知是缺口**：外部表盘/卡片若用 ContentObserver 监听 URI，原包未 `notifyChange`；独立改造时需确认读者是轮询还是监听，再决定是否补通知。
4. **附属依赖可后剥离**：手机 Wearable 消息、三星账号/家庭看护、AccuWeather 守护进程、sepw 特性读取属外围耦合；核心天气卡片链路不依赖账号登录（未确认首启门禁）。
5. **SPDE 与签名**：重打包后 `SPDE.build.signature` 与包签名不一致；若目标系统存在包级签名/SPDE 校验，需在设计阶段单独验证（本包内代码未执行该校验）。

## 7. 未确认事项清单

| # | 事项 | 说明 |
| --- | --- | --- |
| 1 | Provider 是否调用 `notifyChange` | jadx 源码未命中；smali 未逐包复核，需在 `reverse/apk/smali*/com/samsung/android/weather/data/cp/` 下二次确认 |
| 2 | 外部读者名单 | 表盘/系统卡片/Bixby 等具体包名不在本 APK 内；需在真机或系统镜像侧抓 ContentResolver 调用方 |
| 3 | 首启是否有三星账号 / setupwizard 门禁 | 仅见 setupwizard 完成广播接收器与账号模块，未逐行核对首启路由是否强制登录 |
| 4 | 部分 Provider URI 的表名 | `widget / weatherinfo_insight / corp_app_list` 等未在 `getTable` 分支列出表名 |
| 5 | SPDE 校验执行方 | 包内不读；是否由 OTA/安装器/系统服务校验，需设备侧验证 |
| 6 | 旧 `ui.tile.WeatherTileService` 与新类的委托关系 | manifest 以 `REPLACED_BY` 指向 `tiles.WeatherTileService`；旧类实现细节未展开 |
| 7 | Room 各表与 Provider 列的完整映射 | 本次只核对到表名层级；字段列名需结合 `CursorDbDao` / Room entity 进一步整理 |
