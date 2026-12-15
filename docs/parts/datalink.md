# 三星手表天气：数据链路与注入点分析（1.1.30.60）

> 只读分析结论。仓库根：`/home/user/samsung-weather`。反编译产物：jadx 源码 `reverse/jadx/sources/`，smali `reverse/apk/smali{,_classes2,_classes3}/`，清单文本 `reverse/manifest.txt`。
> 证据标注规则：jadx 给 `包/文件.java:行号`；smali 给 `smali 目录/文件.smali + 方法名`。未在代码中闭环的结论标「未确认」。
> 目标：把「手机经 Wear Data Layer 推 JSON」改为「手表自己联网取数」，UI 尽量不动；本文定位插入代码的精确位置。

## 1. 概述

- 包名：`com.samsung.android.watch.weather`；天气数据层代码在 `com.samsung.android.weather.*`。
- 手表侧存在 **两条 Wear 接收通道**：
  1. **DataItem（主数据通道）**：手机推全量天气列表 + 设置 + 档案 + 单位，序列化为 GZIP+Moshi JSON 的 `WearDto`，路径 `/samsung_weather/data/weather_data`。这是 UI 天气数据的主要来源。
  2. **Message（控制/状态通道）**：`WearMessageDto`（请求/应答/状态）、`WearNotiDto`（通知）、`MobileConditionDto`（手机省电/条件状态），走 `/samsung_weather/message/*` 路径。
- 另存在本地 Retrofit 网络层 `WeatherRemoteDataSourceImpl`（`networkapi/WeatherNetworkApi`），当前 DI 已绑定到 `WeatherRepo`（见 §6.4）；本地 Room 库名 `WeatherClock`。
- 调度：AlarmManager 定时广播 + WorkManager Worker 双轨；无手机数据时只保留本地缓存，不主动联网兜底。

## 2. 通道路径常量

来源：`aapt2 dump resources work/Weather-1.1.30.60-original.apk`；R 类引用 `jadx/sources/F2/e.java:789-793`、`jadx/sources/.../R.java:5448-5452`。

| 资源名 | 值 | 用途 |
| --- | --- | --- |
| `weather_path_data` | `/samsung_weather/data/weather_data` | DataItem 主数据（WearDto） |
| `weather_path_message` | `/samsung_weather/message/weather_message` | Message：WearMessageDto |
| `weather_path_noti_message` | `/samsung_weather/message/weather_noti_message` | Message：WearNotiDto |
| `weather_path_mobile_condition_message` | `/samsung_weather/message/weather_condition_message` | Message：MobileConditionDto |
| `weather_path_prefix` | `samsung_weather` | manifest meta-data `wear-oem-home-app-path-prefixes` |

manifest 绑定（`reverse/manifest.txt:257-286`）：
- `DATA_CHANGED` → pathPrefix `weather_path_data`；
- `MESSAGE_RECEIVED` → pathPrefix `weather_path_message`、`weather_path_noti_message`；
- `CAPABILITY_CHANGED` 已注册；`NODE_MIGRATED / CHANNEL_EVENT` 未在 intent-filter 注册（onBind 仍兼容，见 §3.1）。

## 3. 接收链路总览

### 3.1 入口服务：`WeatherWearableListenerService`

- 类：`com.samsung.android.watch.weather.service.WeatherWearableListenerService`
- jadx：`jadx/sources/com/samsung/android/watch/weather/service/WeatherWearableListenerService.java`
- smali：`reverse/apk/smali/com/samsung/android/watch/weather/service/WeatherWearableListenerService.smali`
- 清单：`manifest.txt:257-286`（exported=true）

| 回调（接口） | smali 方法 | 作用 | 证据 |
| --- | --- | --- | --- |
| MessageClient 监听 | `b(Lcom/google/android/gms/wearable/internal/zzgn;)V` | 收 `weather_path_message` / `weather_path_noti_message`，反序列化后投 bus | smali 行 133-325；jadx 98-137 |
| DataItem 监听 | `h(La2/d;)V` | 收 `weather_path_data`，取 DataMap 键 `weather_dto` 的 byte[]，转 `WearDto` 投 bus | smali 行 509-903；jadx 中该方法未反编译（`h(a2.d)`） |
| Channel 监听 | `a/c/d/e(Lcom/google/android/gms/wearable/Channel;)V` | 均为空实现 | smali 行 127-149；jadx 94-149 |
| `onBind(Intent)` | `onBind` | 兼容 `BIND_LISTENER / DATA_CHANGED / NODE_MIGRATED / CHANNEL_EVENT / REQUEST_RECEIVED / MESSAGE_RECEIVED / CAPABILITY_CHANGED` | smali 行 906 起；jadx 213-311 |

注入字段（smali 字段表）：

| smali 字段 | 类型 | 语义 |
| --- | --- | --- |
| `p` | `SettingsRepo` | 设置仓库（onCreate 注入） |
| `q` | `A3/d;` | `wearDataBus`（WearDto 总线） |
| `r` | `A3/j;` | `wearMessageBus`（WearMessageDto / WearNotiDto 总线） |

> 线程：服务在 `onCreate→g()` 启动 HandlerThread `WearableListenerService`，回调在该线程分发（smali `g()` 行 403 起；jadx 167-183）。

### 3.2 两条总线（内存事件通道）

| 总线类 | smali 文件 | 通道字段 | 元素类型 | 投递方法 | 投递协程 lambda |
| --- | --- | --- | --- | --- | --- |
| `A3.j`（wearMessageBus） | `smali/A3/j.smali` | `f83a` | `WearMessageDto` | `a(Ljava/lang/String;LW4/c;LM4/d;)` 收集；`b(LA6/g;LO4/c;)` 投通知 | `A3/e`（MessageDto）、`A3/f`（NotiDto） |
| `A3.d`（wearDataBus） | `smali/A3/d.smali` | `a`（`t6/Z`） | `WearDto` | `a(LW4/b;LO4/c;)` 收集 | `A3/a` |

- `A3/j` 两个通道均为 `t6.a0.a(0,7,null)` 构造的共享流（smali `j.smali` 构造器）。
- `A3/c`（`smali/A3/c.smali`）是通道分发器：case 0 直传 `WearDto`；case 1 把 `WearMessageDto.getDataType()` 传给收集者；case 2 直传 `WearNotiDto`。

## 4. 链路 A：DataItem（WearDto 全量天气，主链路）

### 4.1 逐跳链路

| 跳 | 类 / 方法 | 动作 | 证据 |
| --- | --- | --- | --- |
| A1 | `WeatherWearableListenerService.h(La2/d;)V` | 遍历 DataItem，匹配路径 == `weather_path_data`；从 DataMap 取键 `weather_dto` 的 byte[]（类型不符告警并置 null） | smali 行 519-716、723-769 |
| A2 | `WearConverterKt.toWearDto([B)Lcom/.../WearDto;` | GZIP 解压 → Moshi JSON 解析为 `WearDto`；解析失败则构造空默认 `WearDto`（空 settings/profile/units） | smali 行 773、780-860；`jadx/.../converter/WearConverterKt.java` |
| A3 | `A3/d.a(W4.b, O4.c)` | 把 `WearDto` 投到 `wearDataBus`；协程调度在 `Q1.a.z(AbstractC1694x.d(), G.c)` | smali 行 863-883；`A3/a.smali` |
| A4 | 订阅者 `B3/v`（持 `A3/d`） | 收 `WearDto`，拆出天气/设置/档案/单位四路落库 | 见 §4.2 |

### 4.2 `B3/v` 订阅者依赖与落库去向

smali：`smali/B3/v.smali`（构造器参数名即语义）；对应 jadx 无独立类（持有者仅存依赖）。

| 字段 | 依赖（use case / repo） | 落库去向 |
| --- | --- | --- |
| `b` | `X2/s` = SaveDeliveredWeatherData | 天气列表 → `ReplaceWeatherDirectly` → `WeatherRepo.replaceWeathers/saveWeathers`（见 §6.1） |
| `c` | `X2/n` = SaveDeliveredSettingData | 设置 → `SettingsRepo`（`SettingsQueryDataSource` 键：favoriteLocation / lastEdgeLocation / autoRefresh / autoRefreshInterval / units 等） |
| `d` | `X2/l` = SaveDeliveredProfileData | 档案 → `ProfileRepo` |
| `e` | `X2/p` = SaveDeliveredUnitData | 单位 → `ProfileRepo` + `SettingsRepo` |
| `f` | `RestoreAutoRefresh` | 恢复自动刷新调度 |
| `g` | `X2/u` = setDefaultTile | 写默认 Tile |
| `i` | `DataSyncManager` | 触发后续 DataSync（`DataSyncReason.WEAR_DATA_RECEIVED`） |
| `j` | `SaveWeatherPreviewData` | 预览数据落库 |

第二个 `A3/d` 订阅者：`B3/k`（`Application` + `StatusRepo`），仅更新状态仓，不落天气数据（smali `B3/k.smali`；订阅注册 `smali/s3/q.smali`）。

### 4.3 订阅注册位置（bootstrap 容器 `s3/E`）

| 注册 lambda | 总线 | 持有者 | 证据 |
| --- | --- | --- | --- |
| `smali/s3/p.smali` | `A3/d` | `B3/v` | 行 97-111 |
| `smali/s3/q.smali` | `A3/d` | `B3/k` | 行 97-111 |

## 5. 链路 B：Message 控制/状态通道

### 5.1 `WeatherWearableListenerService.b(zzgn)` 内部分支

smali 行 133-325；jadx 98-137。

| 消息路径 | DTO | 反序列化 | 总线投递 |
| --- | --- | --- | --- |
| `weather_path_message` | `WearMessageDto(msgType, dataType, value)` | `e4.D.a(WearMessageDto.class).fromJson(new String(bytes, UTF_8))` | `A3/e` → `A3.j.f83a` |
| `weather_path_noti_message` | `WearNotiDto` | 同上，`WearNotiDto.class` | `A3/f` → `A3.j.f84b` |

- DTO 结构：`jadx/.../wear/service/model/WearMessageDto.java:15-101`（三字段 `msgType / dataType / value`，`value` 为内嵌 JSON 字符串）。
- 反序列化空值直接 return；总线字段为空时抛 `wearMessageBus` 空指针（jadx 116-118、132-134）。

### 5.2 `A3.j` 消息订阅者（均注册于 `s3/E`）

| 注册 lambda | bus key（`dataType`） | 持有者 | 下游动作 | 证据 |
| --- | --- | --- | --- | --- |
| `smali/s3/j.smali` | `weather_message_standalone` | `B3/q`（GetWeather / RemoveLocations / DataSyncManager） | 独立模式下移除非当前位置；再 `DataSyncManager.sync(WEAR_DATA_RECEIVED)` | `B3/p.smali` 全量 |
| `smali/s3/k.smali` | `weather_message_remote` | `B3/m`（`R2.g` + DataSyncManager） | 伴生模式校验后触发同步 | `B3/l.smali` |
| `smali/s3/l.smali` | `weather_message_error` | `B3/h`（StatusRepo） | 写错误状态 | `B3/g.smali` |
| `smali/s3/m.smali` | `weather_message_request_watch_device_profile` | `B3/o`（watchRepo + SystemService + DeviceProfile） | 回传手表档案 | `B3/n.smali` |
| `smali/s3/n.smali` | `weather_message_request_csc` | `B3/c`（watchRepo `M2.a` + SystemService） | 回传 CSC | `B3/b.smali` |
| `smali/s3/o.smali` | `weather_message_standby` | `B3/t`（StatusRepo） | 写待机状态 | `B3/s.smali` |

### 5.3 独立的 MobileCondition 监听（第三条 Message 入口）

- 类：`I2.h`（`jadx/sources/I2/h.java:20-55`），实现 `a2.h`，监听 `weather_path_mobile_condition_message`。
- 反序列化 `MobileConditionDto` → 协程投递 → `O2.a.h(MobileConditionDto)`（`N2.a` 委托 → `P2/a`）。
- 语义：手机省电/条件状态，**不是天气数据**；仅影响状态与同步策略。

### 5.4 手表→手机的反向发送（取数请求）

- 实现：`P2.c`（WatchRemoteDataSourceImpl，`jadx/sources/P2/c.java:16-122`），实现 `O2.b`。
- 方法 `h(W4.b, String)` 经 `WearRemoteService.sendMessage(weather_path_message, json, …)` 向手机发 `REQUEST`；`dataType` 包括 `weather_message_refresh / fetch / standby / locations / response_csc / mobile_condition / open_url / response_watch_device_profile / settings / add_current_location`（jadx 37-121）。
- 即：当前手表刷新流程是「手表发 REQUEST → 手机算好 → 走链路 A/B 推回」。手表自身不直接向天气后端取数。

## 6. 落库 / 落盘终点

### 6.1 天气实体落库（Room）

| 层 | 类 / 文件 | 关键方法 | 证据 |
| --- | --- | --- | --- |
| 仓库接口 | `WeatherRepo`（domain/repo/WeatherRepo.java） | 继承 remote + local query/command/observe 四个数据源 | jadx 同文件 |
| 仓库实现 | `WeatherRepoImpl`（`smali_classes2/.../data/repo/WeatherRepoImpl.smali`） | `replaceWeathers(List)` 行 824；`saveWeather` 行 849；`saveWeathers` 行 872 | 转发到 local command 数据源 |
| 本地命令源接口 | `WeatherLocalCommandDataSource` | `saveWeather / saveWeathers / replaceWeathers / updateWeather(s) / delete*` | jadx `domain/source/local/WeatherLocalCommandDataSource.java` |
| 本地命令实现 | `WeatherPersistenceDataSourceImpl` | `replaceWeathers` 行 1231；`saveWeather` 行 1248；`saveWeathers` 行 1270；内部转 `WeatherToDb` 转换器 | jadx `data/source/local/weather/WeatherPersistenceDataSourceImpl.java` |
| Room DAO | 接口 `WeatherDao`；Room 实现 `WeatherRoomDao` / `WeatherRoomDao_Impl`（`WeatherDatabase.weatherDao()`） | `insert / insertAll / replace / updateOrder / insertHourly / insertDaily / insertLifeindex / insertWebMenus / insertAlerts / insertContents / insertForecastChange / insertInsights / insertLifeStyle` | jadx `persistence/dao/WeatherDao.java`、`persistence/database/WeatherDatabase.java:35` |
| Room 库 | `WeatherDatabase`（DB 名 `WeatherClock`，`DbConstants.DB_NAME_WEATHER`） | 多版本迁移 1502→1633 | jadx `persistence/database/`、`DbConstants.java` |

> 表/列常量见 `DbConstants$Column`（Setting / Weather / Hourly / Daily / LifeIndex / WebMenu / Alert / Content / ForecastChange / Insight / Widget …）。

### 6.2 设置 / 档案落库

| 数据 | 仓库 | 实现 | 存储 |
| --- | --- | --- | --- |
| 设置 | `SettingsRepo` | `SettingsPersistenceDataSourceImpl` | Room `SettingsDao` + `ProfileDao`，外加 `SettingsDataStore`（DataStore） |
| 档案 | `ProfileRepo` | ProfilePref / Room Profile 表 | `persistence/dao/profile/` |

- 设置查询键（`SettingsQueryDataSource`）：`favoriteLocation`、`lastEdgeLocation`、`autoRefresh`、`autoRefreshInterval`、`autoRefreshNextTime`、`tempScale`、`units`、`homeCpType`、`widgetCount` 等。
- `SettingsDataStore`：`persistence/datastore/SettingsDataStore.java`；`SettingsPersistenceDataSourceImpl` 构造器三参（`SettingsDao, ProfileDao, SettingsDataStore`）。

### 6.3 ContentProvider（对外提供，非写入入口）

- `WeatherContentProvider`、`SystemLevelContentProvider`、`DangerousLevelContentProvider`（`jadx/.../provider/`），配合 `CheckCallerUid` 校验调用方；属于读取出口，不是手表取数入口。

### 6.4 已有本地网络层（可复用/替换）

- DI 绑定：`DataSourceModule.provideWeatherRemoteDataSource` → `WeatherRemoteDataSourceImpl`（`smali_classes2/.../data/di/DataSourceModule.smali:22-26`、144）。
- API 接口：`networkapi/WeatherNetworkApi.java`（`fetchWeather(Geocode, UnitGroup)` / `fetchForecast` / `locationId` / `getSearch` / `getAutoComplete`）；配置 `WeatherNetworkConfigurator.init(...)`。
- 现状未确认：该网络层在手表伴生/独立模式下分别被哪些刷新用例实际调用，未逐一闭环（标「未确认」）。

## 7. DWF 服务（Google Weather Provider 接口）

| 项 | 结论 | 证据 |
| --- | --- | --- |
| 服务 | `DwfWeatherService`（Bound Service，manifest `manifest.txt:150`） | `jadx/.../interworking/dwf/service/DwfWeatherService.java:12-36` |
| 暴露接口 | `IWeatherProviderService` AIDL binder（`onBind` 直接返回 binder） | 同上 26-31 |
| 实现类 | `E3.c extends IWeatherProviderService.Stub` | `jadx/sources/E3/c.java:27-110` |
| 方法 | `getApiVersion / getWeatherData / registerForUpdates / requestUpdate / unregisterFromUpdates` | `E3/c.java:49-110` |
| 数据来源 | 读 `h`（天气观察流）、`A0.a`（设置仓）、`d`（状态仓）；`CheckCallerUid` 校验签名包 | `E3/c.java:30-47` |
| 定性 | **读取侧 provider**，供表盘/复杂功能订阅天气；不发起取数，不是注入取数的入口 | — |

## 8. Receiver 汇总

| Receiver | 清单 action | 触发动作 | 是否取数 | 证据 |
| --- | --- | --- | --- | --- |
| `WatchSystemReceiver` | `android.intent.action.LOCALE_CHANGED`、`com.samsung.android.weather.intent.action.AUTOREFRESH` | `ProcessSystemChangedRefresh` / `ProcessPeriodicRefresh` | 间接：触发刷新链路（§9） | `jadx/.../receiver/WatchSystemReceiver.java`；`manifest.txt:519-527` |
| `ConsumerSetupWizardReceiver` | `com.samsung.android.wearable.setupwizard.action.SETUPWIZARD_COMPLETE` | `checkDetachMode`（`C1662c`）+ `checkDataSavingMode`（`c`） | 否 | `jadx/.../receiver/ConsumerSetupWizardReceiver.java`；`manifest.txt:528-533` |
| `RetailModeReceiver` | `...retailmode.DEMO_RESET_STARTED / DEMO_RESET_COMPLETED` | 零售演示复位（`lduManager`） | 否 | `jadx/.../receiver/RetailModeReceiver.java`；`manifest.txt:510-518` |
| （系统 WorkManager） | `BOOT_COMPLETED / TIME_SET / TIMEZONE_CHANGED` 等 | 重排 Worker | 否 | `manifest.txt:619-645` |

## 9. 刷新调度链路

### 9.1 谁决定什么时候刷新

| 轨 | 组件 | 机制 | 证据 |
| --- | --- | --- | --- |
| AlarmManager | `RefreshSchedulerImpl` | `PendingIntent`（`AlarmID.REFRESH_ALARM_ID=1004`）广播 `AutoRefresh.ACTION_SEC_AUTO_REFRESH = "com.samsung.android.weather.intent.action.AUTOREFRESH"` | `jadx/.../sync/util/RefreshSchedulerImpl.java:86-104`；`domain/type/AutoRefresh.java:11`；`sync/AlarmID.java` |
| WorkManager | `BackgroundRefreshWorker / ForegroundRefreshWorker / AddCurrentLocationWorker / GeofenceCalibrationWorker / HomeChangeWorker / PersistenceWorker` | 系统 Alarm/Job 双后端（`SystemAlarmService`、`SystemJobService`，`manifest.txt:565-575`） | `jadx/.../sync/worker/` |
| 入口用例 | `ProcessPeriodicRefresh` / `ProcessSystemChangedRefresh`（接口） | 实现 `O3/j`（StartBackgroundRefresh）→ WorkManager 入队名 `background_refresh` | smali `smali/O3/j.smali`；`smali_classes2/.../usecase/ProcessPeriodicRefresh.smali` |

- 调度间隔/开关来自设置仓：`getAutoRefresh / getAutoRefreshInterval / getAutoRefreshNextTime`。
- `RestoreAutoRefresh` 在收到手机数据后恢复调度（§4.2）。

### 9.1.1 前台手动刷新入口（[MOD] mod.13）

详情页「已更新 23:32 ⟳」的刷新按钮原来只走三星远端，和风数据不会更新（必须删城市重加才变），
mod.13 在该入口补一次和风取数：

```
IndicatorViewHolder._init_$lambda$0
  → DetailIntent.refreshWeather(true, 0)                      // domain/usecase/DetailIntent.kt
  → DetailSideEffect.RefreshWeather
  → DetailFragment.startRefreshScenario(reason)               // 526 行 new RefreshParam(0, reason, 0, 0, 12, null)
  → StartForegroundRefresh.invoke(param)
  → StartForegroundRefreshImpl.invoke(RefreshParam):
        [MOD] ModUpdater.requestRefresh(application, "foreground")   ← 新增（后台线程，30s 节流 + 防重入）
        enqueue ForegroundRefreshWorker → ForegroundRefresh → RefreshWeather / FetchWeather（三星远端，原样保留）
```

要点：

- 官方 worker 流程**不删不改**，`StatusRepo` 的 `REFRESH` 状态 1/2/3/4 仍正常流转，详情页 spinner 能正常收尾。
- 和风取数与官方 worker 并行；落库后 mod.11 的 `verifyWrite()` 回读守卫继续兜底官方 worker 可能写入的三星数据（`docs/parts/datasource.md` §3）。
- `ModUpdater.requestRefresh(Context, String)`：`AtomicBoolean` 防重入、最近一次请求 30s 节流、日志前缀 `mod refresh: source=foreground start|done|throttled|skipped`。
- 其它和风取数入口不变：`ACTION_REFRESH` 60min 闹钟、开机/包替换、`addCity`。
- 注入点：`scripts/mod/patch-foreground-refresh.py`（幂等），落在 `StartForegroundRefreshImpl.invoke` 方法体首条指令前。

### 9.2 拿不到手机数据时的行为

1. 刷新用例经 `P2.c` 向手机发 `REQUEST`；若伴生断连/独立模式，消息无人应答。
2. 消息总线（§5.2）多数收集者先过 `R2.g.a()` 校验：非 kids/detach 且 **伴生模式（mode==1）** 才继续；独立模式直接跳过同步（`jadx/sources/R2/g.java:26-40`；`B3/l.smali`、`B3/p.smali` 首段）。
3. 无新 `WearDto` 写入时，Room 本地缓存保留，UI/表盘/复杂功能读旧缓存；无额外兜底联网、无主动重试（重试频率沿用 Alarm/Worker 周期）。
4. 未确认：缓存过期标记、空数据占位展示的具体 UI 分支（标「未确认」）。

## 10. 定位与城市来源

### 10.1 权限与手表侧定位能力

| 项 | 结论 | 证据 |
| --- | --- | --- |
| 权限 | `ACCESS_FINE_LOCATION`、`ACCESS_BACKGROUND_LOCATION`、`INTERNET`、`SET_ALARM`、`RECEIVE_BOOT_COMPLETED` | `manifest.txt:14-30、123` |
| GPS 源 | `LocationSource`（`LocationManager.requestLocationUpdates`）、`AbsWeatherLocationService` | `jadx/.../system/location/LocationSource.java:95-130` |
| 地理围栏/UCL | `AddGeofence / CheckGeofenceDwell / PositioningBackgroundLocation / FetchWeatherByGeoCode / AddCurrentLocation / StartStandaloneCurrentLocationAddition` | `jadx/.../domain/usecase/`、`sync/usecase/` |
| 位置实体 | `Location`：`key / latitude / longitude / cityName / stateName / countryName / postalCode / label / labelType` 等 | `jadx/.../domain/entity/weather/Location.java:21-37` |

### 10.2 城市与天气数据到底从哪来

- **城市列表 + 天气观测**：常态下由手机打包进 `WearDto`（链路 A）推给手表；手表本地不保存手机侧城市列表的独立来源。
- **当前位置城市**：可由手表侧定位流程新增（`AddCurrentLocation` / `StartStandaloneCurrentLocationAddition`），定位政策（是否使用当前位置）经 `UseCurrentLocationPolicySync`、`CurrentLocationSync` 与手机同步；事件原因 `CURRENT_LOCATION_ADDED / CURRENT_LOCATION_REMOVED`。
- **城市键**：天气实体以 `Location.key` 为主键；`FetchWeatherByGeoCode` 对无 geocode 的位置按经纬度取数（`jadx/.../sync/usecase/FetchWeatherByGeoCode.java:29-32`）。
- 未确认：手表独立模式下 GPS 定位结果在无手机时能否完整走完「定位→地理编码→落库」全流程（部分用例依赖手机端 CSC/Provider 参数）。

## 11. 注入点候选

> 目标：手表自行 HTTP 取数（和风天气），UI 与读取链路尽量不动。下列每个候选给出类+方法、smali 路径、改动量/风险、受影响原行为。

### 11.1 候选①：服务回调拦截 + 复用原总线落库链（推荐）

| 维度 | 内容 |
| --- | --- |
| 注入位置 A（主数据） | `WeatherWearableListenerService.h(La2/d;)V`，smali `smali/com/samsung/android/watch/weather/service/WeatherWearableListenerService.smali` |
| 注入位置 B（控制消息） | 同服务 `b(zzgn)` 方法 |
| 做法 | 丢弃/忽略手机来包；在协程内（沿用现有调度 `Q1.a.z(dispatcher, G.c)`）HTTP 取和风天气，构造 `WearDto`（或直接调 `B3/v` 同款用例），经 `A3/d` 总线投递；`WearMessageDto` 分支同理走 `A3/j` |
| 复用链路 | `A3/d` → `B3/v` → `X2/s/n/l/p` → `WeatherRepo.replaceWeathers/saveWeathers` → Room；设置/档案/单位同步与原一致 |
| 改动量 | 大：需新增 HTTP 客户端、QWeather→`Weather`/`WearWeatherDto` 映射、`WearDto` 组装（`WearSettingsDto / WearProfileDto / WearUnitsDto` 兜底值可参照 smali 行 780-860 的默认构造） |
| 风险 | 中高：smali 内手写协程 + DTO 组装复杂；`WearDto` 序列化格式为 GZIP+Moshi JSON（若直接投总线则无需序列化）；线程须留在回调线程或切到后台调度 |
| 受影响原行为 | 原手机消息/数据被拦截不再入库；离线时显示本地缓存；伴生模式下原推送链路可保留为兜底 |
| 关键证据 | 服务 smali 行 509-903（DataItem）、133-325（Message）；总线 `A3/d.smali`、`A3/j.smali`；订阅者 `B3/v.smali` |

### 11.2 候选②：新建 Worker/Service 直接落库（绕过 Wear 链路）

| 维度 | 内容 |
| --- | --- |
| 注入位置 | 新增 Worker（仿 `BackgroundRefreshWorker`，`jadx/.../sync/worker/BackgroundRefreshWorker.java`）或常驻 Service；取数后直接调仓库落库 |
| 落库方法 | `WeatherRepo.replaceWeathers(List<Weather>)` / `saveWeathers(...)`；实现 `WeatherPersistenceDataSourceImpl.saveWeathers/replaceWeathers` → `WeatherDao.insert/replace` |
| 仓库接口证据 | `WeatherRepo`；`WeatherLocalCommandDataSource`；实现 `WeatherRepoImpl.smali` 行 824/872 |
| 调度挂载 | 复用现有 AlarmManager（`RefreshSchedulerImpl`）或 WorkManager 周期 Worker；无需新注册 manifest 接收器（Worker 自管理） |
| 改动量 | 中：新增取数模块 + 映射层；落库 DAO/仓库现成；需自行解决城市来源（当前位置 lat/lng 或城市 id）、单位换算、缓存降级 |
| 风险 | 中：不触碰原 Wear 接收/总线链路，回归面小；风险点在定位城市解析与数据完整性（预报/小时/指数/洞察等缺项） |
| 受影响原行为 | 原手机推送与伴生同步保留；无手机时由新 Worker 独立刷新；UI 读取层不变 |

### 11.3 候选③：UI/读取层兜底（被动展示）

| 维度 | 内容 |
| --- | --- |
| 注入位置 | 读取侧：`E3.c` provider、`WeatherLocalQueryDataSource` 实现、UI ViewModel 观察 `WeatherRepo` 流处 |
| 做法 | 检测缓存过期/空数据时触发本地取数（联动候选②），或仅展示兜底文案/图标，不写库 |
| 改动量 | 小～中；风险低 |
| 局限 | 只能兜底展示，不能主动刷新；单独使用无法完成联网改造 |

### 11.4 候选对比

| 候选 | 落库链复用 | 改动量 | 风险 | UI 改动 | 离线独立刷新 |
| --- | --- | --- | --- | --- | --- |
| ① 服务拦截 + 总线 | 完全复用 | 大 | 中高 | 无 | 是 |
| ② 新 Worker 直接落库 | 复用仓库/DAO | 中 | 中 | 无 | 是 |
| ③ 读取层兜底 | 不复用 | 小 | 低 | 可能 | 否（需联动②） |

## 12. 推荐结论

**推荐候选①：在 `WeatherWearableListenerService` 回调层拦截手机来包，自行 HTTP 取数后经原 `A3/d`（WearDto）/ `A3/j`（MessageDto）总线投递，复用现有落库与同步链。**

- 理由：持久化、设置/单位同步、Tile/Widget/Provider 读取全部挂在总线之后；总线复用后这些环节零改动，UI 不动。
- 落地顺序建议：先在 smali 验证「构造最小 `WearDto` 投 `A3/d` 能入库并刷新 UI」，再补 QWeather 映射与 HTTP；若 `WearDto` 组装成本在 smali 内不可控，退化为候选②（新 Worker 直接调 `WeatherRepo.replaceWeathers/saveWeathers`）。

## 13. 未确认 / 待核实清单

1. `WeatherRemoteDataSourceImpl`（现有 Retrofit 层）在手表各模式下的实际调用路径与后端域名（未闭环）。
2. 缓存过期标记、空数据/缺项在 UI 与表盘 Provider 上的展示分支。
3. 手表独立模式下 GPS 定位→地理编码→落库全流程是否可脱离手机完成。
4. `WearDto` 内 `WearInsightContentDto / ContentRuleDto / WearProfileDto` 等次级字段在最小可用天气包中的必填程度（候选①组装时需逐项核对 `WearConverterKt.toWeather/toCard` 反向映射）。
5. `I2.h` MobileCondition 之外，是否存在其他未在 `WeatherWearableListenerService` 内注册的 MessageClient/DataClient 监听（未发现第二处 DataItem 监听，未确认无遗漏）。
