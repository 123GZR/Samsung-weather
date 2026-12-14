# 三星天气官方自动刷新 / 手机下行覆盖链只读分析

- 分析时间：2026-12-14
- 仓库：`/home/user/samsung-weather`
- 分析范围：`reverse/jadx/sources`、`reverse/apk-mod/smali*`
- 只读声明：本次未修改仓库源码、未执行 `adb`、未构建；仅写入本报告。
- 版本口径：当前反编译元数据为 `weather-sync-1.1.30.60_release`（见 `reverse/jadx/sources/com/samsung/android/weather/sync/worker/BackgroundRefreshWorker.java:27` 等）。

> 重要现状：`reverse/apk-mod/smali_classes2/A6/g.smali:325-330` 已存在本项目 `[MOD] mod.11 drop phone weather_data` 注入。下文把官方原始分发逻辑与当前工作树中的 mod 注入分开标注。

---

## 1. 结论摘要

1. **官方定时刷新不是单一 WorkManager 周期任务**：`RefreshSchedulerImpl` 用 `AlarmManager.setInexactRepeating` 注册 `com.samsung.android.weather.intent.action.AUTOREFRESH`；广播经 `K3/e` 进入 `ProcessPeriodicRefresh`（实现类 `O3/j`），再进入后台刷新处理器和 `BackgroundRefreshWorker`。`WorkerUtilsKt.mapPeriod` 负责刷新间隔映射，`StartBackgroundRefreshImpl` 负责一次性/退避式 WorkManager 入队。
2. **远程刷新成功后的主表写入点是 `UpdateWeather` → `WeatherLocalCommandDataSource.saveWeathers/updateWeathers` → Room DAO**。`RefreshWeather` 本身只负责取数；`BackgroundRefresh` 在取数成功后才调用 `UpdateWeather`。
3. **Wear 手机下行链的直接落库点是 `B3/u` → `X2/s` → `ReplaceWeatherDirectly.invoke2` → `WeatherDao.replace`**。`B3/v.b` 的类型是 `LX2/s;`；`B3/v` 是依赖持有/工厂类，不是 `WearDto` 本身。`A6/g` 是事件分发 lambda，不是 `WearableListenerService`；真正的 Wear 接收入口是 `WeatherWearableListenerService`。
4. **远程鉴权失败不会在已检查的刷新链中清空 `WeatherEntity`**：`SecureLinkProviderImpl` 只提供域名/链接，`WeatherNetworkInsideApi` 只转发到 `WeatherNetworkRepository`；实际请求参数/头在 `J6/a`、`GIDAuthInterceptor` 等拦截器中。若服务端返回鉴权错误，异常发生在取数阶段，`UpdateWeather` 不会执行。显式 `deleteAll` 属于删除位置、账号/数据重置等独立路径，不是网络失败后的自动清理。
5. **“已配对手机 + 三星账号”场景下，最直接的覆盖风险是手机下行 `B3/u/X2/s/WeatherDao.replace`；其次是定时/前台远程刷新成功后的 `UpdateWeather`。** “无手机 + 无三星账号”时，Wear 蓝牙下行不可达，但 LTE 定时/WorkManager 刷新仍可能运行；静态代码不能证明无账号必然被服务端拒绝，也不能证明失败后清库。

---

## 2. Room 天气库写入面总览

`WeatherEntity` 是天气聚合实体，包含 `ForecastEntity`、小时/日/生活指数等子实体（`reverse/apk-mod/smali_classes2/com/samsung/android/weather/persistence/database/models/WeatherEntity.smali:11-60`）。

DAO 层的主要写入/删除签名：

| 操作 | 证据 |
|---|---|
| 单条插入 `insert(WeatherEntity, Continuation)` | `reverse/jadx/sources/com/samsung/android/weather/persistence/dao/WeatherDao.java:42` |
| 批量插入 `insertAll(List<WeatherEntity>, Continuation)` | `reverse/jadx/sources/com/samsung/android/weather/persistence/dao/WeatherDao.java:48` |
| 替换列表 `replace(List<WeatherEntity>, Continuation)` | `reverse/jadx/sources/com/samsung/android/weather/persistence/dao/WeatherDao.java:68` |
| 清空 `deleteAll(Continuation)` | `reverse/jadx/sources/com/samsung/android/weather/persistence/dao/WeatherDao.java:32` |
| Room 生成实现 `WeatherRoomDao_Impl.insertAll(...)` | `reverse/apk-mod/smali_classes2/com/samsung/android/weather/persistence/database/dao/WeatherRoomDao_Impl.smali:4821` |

静态检索到的官方业务写入入口如下：

| 业务路径 | 最终命令/DAO 调用 | 证据 |
|---|---|---|
| 后台/前台远程刷新 | `WeatherLocalCommandDataSource.saveWeathers(List, Continuation)`；单条更新为 `updateWeather(Weather, Continuation)` | `reverse/apk-mod/smali_classes2/com/samsung/android/weather/domain/usecase/UpdateWeather.smali:595`、`:337`；Java 侧 `UpdateWeather.java:198-208` |
| 手机 Wear 天气下行 | `X2/s.invoke(List, Continuation)` → `ReplaceWeatherDirectly.invoke2(...)` → `WeatherDao.replace(List, Continuation)`，并更新内存 DAO | `reverse/apk-mod/smali/X2/s.smali:318`、`:669`、`:779`；`reverse/jadx/sources/com/samsung/android/weather/persistence/usecase/ReplaceWeatherDirectly.java:204-226` |
| 保存天气/添加位置 | `WeatherLocalCommandDataSource.saveWeathers(...)` | `reverse/apk-mod/smali_classes2/com/samsung/android/weather/domain/usecase/SaveWeather.smali:614`、`:838`；`SaveWeather.java:310` |
| 替换位置列表 | `WeatherLocalCommandDataSource.replaceWeathers(...)` | `reverse/apk-mod/smali_classes2/com/samsung/android/weather/domain/usecase/ReplaceLocations.smali:483`；`ReplaceLocations.java:267` |
| 天气与 Widget 替换 | `WeatherLocalCommandDataSource.updateWeathers(List, Continuation)` | `reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/usecase/ReplaceWeatherAndWidget$invoke$2$2.smali:227`；`ReplaceWeatherAndWidget.java:152-156` |
| 显式清空 | `WeatherRepo.deleteAll(...)` | `reverse/jadx/sources/L3/g.java:37-39`；`reverse/jadx/sources/com/samsung/android/weather/domain/usecase/RemoveAllLocations.java:146` |

`SaveWeatherPreviewData` 不是 `WeatherEntity` 主表覆盖点。其实现 `O3/s` 主要读取设置并构造预览/手表展示数据；本次在该方法体中未检索到 `WeatherDao` 或 `WeatherLocalCommandDataSource` 调用：

- `reverse/apk-mod/smali/O3/s.smali:215`：`SettingsQueryDataSource.getTempUnit(...)`
- `reverse/apk-mod/smali/O3/s.smali:259`：`SettingsQueryDataSource.getSuccessOnLocation(...)`
- `reverse/apk-mod/smali/O3/s.smali:302`：构造 `WatchWeather` 相关对象
- 依赖字段：`reverse/apk-mod/smali/B3/v.smali:25`，`public final j:Lcom/samsung/android/weather/domain/usecase/SaveWeatherPreviewData;`

---

## 3. 官方定时/后台刷新链

### 3.1 调度组件职责

| 类 | 职责与关键行为 | 证据 |
|---|---|---|
| `RefreshSchedulerImpl` | 注册/取消应用自己的闹钟广播；Action 为 `com.samsung.android.weather.intent.action.AUTOREFRESH`，使用 `PendingIntent.getBroadcast`；周期调度最终调用 `AlarmManager.setInexactRepeating`。 | `reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/util/RefreshSchedulerImpl.smali:99`、`:117`、`:165`、`:564`、`:712` |
| `WorkerUtilsKt` | 提供 WorkManager 输入数据构造和刷新间隔映射；`mapPeriod(int)` 把间隔档位映射为周期值。 | `reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/worker/WorkerUtilsKt.smali:148-193` |
| `NeedPeriodicAutoRefresh` | 判断是否需要周期刷新：读取自动刷新间隔 `getAutoRefreshInterval`，并读取已保存位置数量；间隔非 0 且存在位置时才满足条件。 | `reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/usecase/NeedPeriodicAutoRefresh$invoke$1.smali:170`、`:188`；Java 元数据见 `NeedPeriodicAutoRefresh.java:52-120` |
| `DataSyncManagerImpl` | 同步事件总线/分发器：遍历已注册的 `DataSync`，按 `DataSyncReason` 调用各同步器；它本身不是 Room 写入 DAO。 | `reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/data/impl/DataSyncManagerImpl.smali:2862`；接口 `DataSync.sync(DataSyncReason, Object, Continuation)` |
| `StopAutoRefreshImpl` | 停止 WorkManager 唯一任务：`WorkManager.cancelUniqueWork("autoRefresh")`。注意：它没有直接调用 `RefreshScheduler.cancelAlarm`；闹钟取消由 `RestoreAutoRefresh` 在条件不满足时执行。 | `reverse/jadx/sources/com/samsung/android/weather/sync/usecase/StopAutoRefreshImpl.java:21-29` |
| `RestoreAutoRefresh` | 恢复调度：先执行 `NeedPeriodicAutoRefresh.invoke`；为真时调用 `RefreshScheduler.reschedule`，为假时调用 `RefreshScheduler.cancelAlarm`。因此恢复的是 `RefreshSchedulerImpl` 的 AlarmManager 周期闹钟，而不是直接恢复 WorkManager 周期任务。 | `reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/usecase/RestoreAutoRefresh.smali:172`、`:204`、`:229` |

### 3.2 闹钟广播到 Worker

`WatchSystemReceiver` 的协程状态机在收到 `AutoRefresh.ACTION_SEC_AUTO_REFRESH` 时调用 `ProcessPeriodicRefresh`：

- `reverse/jadx/sources/K3/e.java:64-72`

`ProcessPeriodicRefresh` 的实现是 `O3/j`：

- 先检查儿童模式和个人数据访问状态：`reverse/jadx/sources/O3/j.java:91-105`
- 记录 `ProcessAlarmRefresh` 日志：`reverse/jadx/sources/O3/j.java:160-163`
- 获取 WorkManager 并处理 `background_refresh`：`reverse/jadx/sources/O3/j.java:176-180`
- 进入 `K2.d` 后台刷新处理器：`reverse/jadx/sources/O3/j.java:183-191`

`StartBackgroundRefreshImpl` 负责把 `BackgroundRefreshWorker` 作为一次性 WorkManager 请求入队，输入包含 `from/reason/flag/event`，并设置退避时间：

- `reverse/jadx/sources/com/samsung/android/weather/sync/usecase/StartBackgroundRefreshImpl.java:38-64`
- 关键入队：`sVarD.a(WorkerUtilsKt.TAG_BACKGROUND_REFRESH, yVarA).m0();`，见 `:64`

### 3.3 Worker → BackgroundRefresh → UpdateWeather

后台 Worker 的实际协程入口：

- `reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/worker/BackgroundRefreshWorker.smali:379`：`.method private final doRefresh(LM4/d;)Ljava/lang/Object;`
- `:398`：`BackgroundRefresh.invoke(I, LM4/d)`

`BackgroundRefresh` 内部：

- `refreshSavedLocationWeather(RefreshParam, Continuation)` 定义于 `reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/usecase/BackgroundRefresh.smali:1108`
- 取数：`RefreshWeather.invoke(List)`，见 `:1675`
- 取数成功后落库：`UpdateWeather.invoke(List, Continuation)`，见 `:1560`

前台刷新同构：

- `reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/usecase/ForegroundRefresh.smali:686`：`RefreshWeather.invoke(List)`
- `:954`：`UpdateWeather.invoke(List, Continuation)`

`UpdateWeather` 的列表分支最终调用本地命令数据源：

- `reverse/apk-mod/smali_classes2/com/samsung/android/weather/domain/usecase/UpdateWeather.smali:595`
  - `WeatherLocalCommandDataSource->saveWeathers(Ljava/util/List;LM4/d;)`
- 单条更新分支：`:337`
  - `WeatherLocalCommandDataSource->updateWeather(Lcom/samsung/android/weather/domain/entity/weather/Weather;LM4/d;)`

因此，**远程刷新链不必然经过 `ReplaceWeatherDirectly`**。普通后台/前台远程刷新的主路径是：

```text
Alarm/WorkManager
  → BackgroundRefreshWorker / ForegroundRefreshWorker
  → BackgroundRefresh / ForegroundRefresh
  → RefreshWeather.fetch
  → UpdateWeather
  → WeatherLocalCommandDataSource.saveWeathers/updateWeathers
  → WeatherRoomDao / WeatherDao
```

`ReplaceWeatherDirectly` 是另一条“直接替换给定天气列表”的持久化用例；当前静态调用面中，它由 Wear 下行协程 `X2/s` 调用。

---

## 4. 远程鉴权、失败处理与是否清库

### 4.1 `SecureLinkProvider` 与 `WeatherNetworkInsideApi` 不是鉴权实现

`SecureLinkProviderImpl` 的方法全部是域名、反馈链接、隐私链接等 URL 提供器，例如：

- `getWeatherServerApiPrdDomain`：`reverse/apk-mod/smali_classes2/com/samsung/android/weather/data/source/backend/SecureLinkProviderImpl.smali:380`
- `getWeatherServerApiStgDomain`：`:402`
- `getWeatherServerPrdDomain`：`:424`
- `getWeatherServerStgDomain`：`:446`

该类中未发现 `Authorization`、token 或账号校验逻辑。

`WeatherNetworkInsideApi` 是静态门面，每个 `fetchWeather` 重载都转发给 `WeatherNetworkRepository`：

- `fetchWeather(Geocode, UnitGroup)`：`reverse/apk-mod/smali_classes2/com/samsung/android/weather/networkapi/WeatherNetworkInsideApi.smali:371-394`
- `fetchWeather(String, UnitGroup)`：`:401-424`
- `fetchWeather(List, UnitGroup)`：`:431-456`

因此，“在 `SecureLinkProvider` 或 `WeatherNetworkInsideApi` 内鉴权失败”的说法不成立：这两个类没有账号鉴权分支。

### 4.2 实际请求参数/头

当前反编译产物中，请求拦截器包含 API Key、设备/国家信息和 GID 头：

- `J6/a.smali:636-638`：添加 query 参数 `auth_key`
- `J6/a.smali:102`、`:180`、`:223`：`apiKey` 相关 query 参数
- `GIDAuthInterceptor.smali:160`、`:186` 等：`country=` 等请求头
- `GIDAuthInterceptor.smali:240-242`：添加 `gaid` 头

`StartBackgroundRefreshImpl` 中出现的三星账号常量只是 WorkManager 退避下限：

- `reverse/jadx/sources/com/samsung/android/weather/sync/usecase/StartBackgroundRefreshImpl.java:54-57`
  - `SamsungAccountConstantsKt.REQUEST_SAMSUNG_ACCOUNT_WAIT_TIME`

这不是“无账号则不刷新”的业务判断。

### 4.3 失败后是否清空本地数据

在 `BackgroundRefresh.smali` 中，`UpdateWeather` 调用位于取数之后的成功状态机位置（`:1560`）；对该文件检索 `WeatherDao`、`WeatherPersistenceDataSource`、`deleteAll`、`deleteWeather` 均无命中。也就是说，**已检查的远程刷新协程没有“网络/鉴权失败后调用 `deleteAll`”的路径**。

但应用存在独立的显式删除路径，不能归因于网络失败：

- 位置全部删除：`reverse/jadx/sources/com/samsung/android/weather/domain/usecase/RemoveAllLocations.java:146`
- 账号/数据重置协程：`reverse/jadx/sources/L3/g.java:37-39`
  - `WeatherRepo.deleteAll(this)`
- DAO 层：`reverse/jadx/sources/com/samsung/android/weather/persistence/dao/WeatherDao.java:32`

静态代码能确认的是：**鉴权/HTTP 失败会使取数协程进入失败/重试状态，不会沿正常成功分支执行 `UpdateWeather`；但不能仅凭客户端代码证明服务端具体返回 401/403，也不能排除其他账号退出、位置删除或数据重置流程主动清库。**

---

## 5. Wear 手机 → 手表下行链

### 5.1 真正的 Listener 入口和 path

接收入口不是 `A6/g`，而是：

- `com.samsung.android.watch.weather.service.WeatherWearableListenerService`
- `reverse/jadx/sources/com/samsung/android/watch/weather/service/WeatherWearableListenerService.java:97-134`

`onMessageReceived` 对应混淆方法 `b(zzgn)`：

- 普通天气消息 path：`WeatherWearableListenerService.java:100-113`
  - 读取 `R.string.weather_path_message`
  - 反序列化为 `WearMessageDto`
  - 提交 `A3.e` 协程到 `wearMessageBus`
- 通知消息 path：`:122-130`
  - 读取 `R.string.weather_path_noti_message`
  - 反序列化为 `WearNotiDto`

path 字符串资源：

- `reverse/apk-mod/res/values/strings.xml:708`
  - `/samsung_weather/message/weather_message`
- `reverse/apk-mod/res/values/strings.xml:710`
  - `/samsung_weather/message/weather_noti_message`

### 5.2 `A6/g` 的 packed-switch 分发

`A6/g` 是事件分发 lambda，`invoke(Object)` 开头读取事件整数并执行 `packed-switch`：

- `reverse/apk-mod/smali_classes2/A6/g.smali:30-35`

packed-switch 表：

- `reverse/apk-mod/smali_classes2/A6/g.smali:646-662`
- 索引 `3` → `:pswitch_a`（刷新请求）
- 索引 `4` → `:pswitch_9`（天气数据）

天气数据分支 `:pswitch_9`：

- `:324` 开始
- 当前工作树 mod 注入：`:325-330`，记录 `[MOD] mod.11 dropped phone weather_data` 并直接返回 `Unit`
- 官方原始逻辑在注入返回之后仍可见：
  - `:331`：`check-cast p1, Lcom/samsung/android/weather/wear/service/model/WearDto;`
  - `:335`：`check-cast p0, LB3/v;`
  - `:385-389`：创建 `B3/u`
    - 构造签名：`B3/u.<init>(LB3/v; Lcom/samsung/android/weather/wear/service/model/WearDto; LM4/d;)`
  - `:393`：提交协程

刷新请求分支 `:pswitch_a`：

- `:399` 开始
- `:400`：`check-cast p1, WearDto`
- `:404`：`check-cast p0, LB3/k;`
- `:418`：日志 `HandelRefreshForecast`
- `:436-440`：创建 `B3/j`
  - 构造签名：`B3/j.<init>(LB3/k; LM4/d;)`
- `:444`：提交协程

### 5.3 `B3/v`、`B3/u`、`B3/k`、`B3/j` 的真实关系

`B3/v` 是天气下行协程的依赖持有类，字段如下：

| 字段 | 类型 | 含义 |
|---|---|---|
| `a` | `LA3/d;` | Wear 数据总线 |
| `b` | `LX2/s;` | 手机天气数据保存/替换用例 |
| `c` | `LX2/n;` | 手机设置保存用例 |
| `d` | `LX2/l;` | 其他下行处理 |
| `e` | `LX2/p;` | 其他下行处理 |
| `f` | `RestoreAutoRefresh` | 下行后恢复调度 |
| `g` | `LX2/u;` | 其他下行处理 |
| `h` | `DeviceProfile` | 设备形态/独立模式判断 |
| `i` | `DataSyncManager` | 下行后数据同步分发 |
| `j` | `SaveWeatherPreviewData` | 预览数据用例 |

证据：`reverse/apk-mod/smali/B3/v.smali:7-25`。

`B3/u` 的关键执行顺序：

1. `DeviceProfile.isStandAlone()` 判断：`reverse/apk-mod/smali/B3/u.smali:136-142`
   - 为真时跳到 `:cond_6`，跳过手机设置和天气保存。
2. 非 standalone 时保存手机设置：`:144-154`
   - `WearDto.getSettings()` → `X2/n.a(WearSettingsDto, Continuation)`
3. 保存手机天气：`:164-174`
   - `B3/v.b` 即 `X2/s`
   - `WearDto.getWeathers()`
   - `X2/s.invoke(List, Continuation)`
4. 无论是否跳过设置/天气，后续都会：
   - `RestoreAutoRefresh.invoke`：`:272-278`
   - `DataSyncManager.sync(WEAR_DATA_RECEIVED, null, ...)`：`:288-298`

`X2/s.invoke` 内部：

- 方法入口：`reverse/apk-mod/smali/X2/s.smali:318`
- 转换后调用 `ReplaceWeatherDirectly`：`reverse/apk-mod/smali/X2/s.smali:466-468`（Java 侧 `ReplaceWeatherDirectly.java:204-226`）
- `ReplaceWeatherDirectly` 写 Room：`reverse/apk-mod/smali/X2/s.smali:669`
  - `WeatherDao.replace(List, Continuation)`
- 同步更新内存 DAO：`:779`
  - `WeatherInMemoryDao.updateWeathers(List)`

刷新请求侧：

- `B3/k` 是 `B3/j` 的依赖持有类，字段包括 `StatusRepo` 和 Wear 数据总线（`reverse/apk-mod/smali/B3/k.smali`）。
- `B3/j.invokeSuspend` 把刷新状态置为 `REFRESH`：
  - `reverse/apk-mod/smali/B3/j.smali:73`
  - `:156`：`StatusRepo.setStatus(String, int, int, Continuation)`
- 该分支本身没有 `WeatherDao.replace` 调用；它是刷新请求/状态协调，不是直接天气落库点。

### 5.4 `isStandAlone` 不能等同于“无手机”

当前反编译产物中，`DeviceProfile.isStandAlone()` 的默认实现直接返回 `false`，且未检索到覆盖方法：

- `reverse/apk-mod/smali_classes2/com/samsung/android/weather/domain/entity/device/DeviceProfile.smali:93-99`

因此，不能把“手表未连接手机”直接推断为 `B3/u` 的 standalone 分支会跳过天气保存。无手机时更直接的事实是：没有 Wearable 消息通道，`WeatherWearableListenerService` 不会收到 `/samsung_weather/message/weather_message`。

---

## 6. 两种场景下的最高风险路径与单点补丁评估

### 6.1 已配对手机 + 有三星账号

最可能覆盖和风数据的路径排序：

1. **手机天气下行（写入条件最直接）**
   - 路径：
     ```text
     手机 Wear 消息
       → WeatherWearableListenerService
       → A6/g packed-switch case 4
       → B3/u
       → X2/s.invoke
       → ReplaceWeatherDirectly.invoke2
       → WeatherDao.replace
     ```
   - 证据：`WeatherWearableListenerService.java:100-113`；`A6/g.smali:324-393`；`B3/u.smali:164-174`；`X2/s.smali:318`、`:669`。
   - 为什么风险高：它不依赖手表远程请求成功，只要手机下发 `WearDto.getWeathers()`，就会用手机侧列表执行 `WeatherDao.replace`。
   - 单点阻断：
     - 推荐在 `X2/s.invoke(List, Continuation)` 入口插入 2 行直接返回 `Unit`：
       ```smali
       sget-object p0, LI4/y;->a:LI4/y;
       return-object p0
       ```
       证据入口：`X2/s.smali:318`。
     - 副作用：只阻断手机天气列表替换；`B3/u` 仍会处理手机设置、`RestoreAutoRefresh` 和 `WEAR_DATA_RECEIVED` 同步。若希望连手机设置和后续恢复/同步一起跳过，可在 `A6/g` 的 `:pswitch_9` 官方分支前返回，但这会同时跳过 `B3/u` 内设置保存、调度恢复和 DataSync，副作用更大。
   - 当前工作树状态：`A6/g.smali:325-330` 已用 mod.11 提前返回；这是本项目已有补丁，不是官方原始代码。

2. **定时/后台远程刷新成功**
   - 路径：
     ```text
     AlarmManager/WorkManager
       → K3/e / O3/j / StartBackgroundRefreshImpl
       → BackgroundRefreshWorker
       → BackgroundRefresh
       → RefreshWeather
       → UpdateWeather
       → WeatherLocalCommandDataSource.saveWeathers
     ```
   - 证据：`RefreshSchedulerImpl.smali:712`；`K3/e.java:64-72`；`StartBackgroundRefreshImpl.java:38-64`；`BackgroundRefreshWorker.smali:398`；`BackgroundRefresh.smali:1560`、`:1675`；`UpdateWeather.smali:595`。
   - 单点阻断：
     - 可在 `UpdateWeather.invoke(List, Continuation)` 入口返回 `Unit`，约 2 行；Java 方法位置见 `UpdateWeather.java:198`，实际写库调用见 `UpdateWeather.smali:595`。
     - 副作用：所有走该列表更新用例的后台/前台刷新、Widget 替换结果都可能不落库；`UpdateWeather` 后续预览等步骤也不会按原协程继续。该补丁比只拦 `X2/s` 更宽，会同时影响手动刷新和 Widget 数据更新。
   - 若只阻断周期闹钟：可在 `RefreshSchedulerImpl.reschedule` 入口返回，或把 `:712` 的 `setInexactRepeating` 调用替换为 `nop`。前者约 2 行，后者理论上 1 行但需重新验证 smali 寄存器/校验。副作用：不再注册周期闹钟；事件触发的一次性 WorkManager、手动刷新和前台刷新不受该闹钟补丁直接影响。

3. **前台刷新/Widget 替换**
   - 证据：`ForegroundRefresh.smali:686`、`:954`；`ReplaceWeatherAndWidget$invoke$2$2.smali:227`。
   - 若目标是“所有官方远程结果都不覆盖”，`UpdateWeather` 或 `WeatherLocalCommandDataSource` 层补丁比逐个 Worker 更集中；但会影响位置保存、Widget 等共用路径，需要按业务接受度取舍。

### 6.2 无手机 + 无三星账号

- **Wear 下行链不可达**：没有配对手机时，不会有 `/samsung_weather/message/weather_message` 消息；`WeatherWearableListenerService` 不会进入 `B3/u`。
- **LTE 远程刷新仍可能运行**：`RefreshSchedulerImpl` 的闹钟和 `StartBackgroundRefreshImpl` 的 WorkManager 不依赖手机蓝牙；`NeedPeriodicAutoRefresh` 只检查刷新间隔和已保存位置数（`NeedPeriodicAutoRefresh$invoke$1.smali:170`、`:188`）。
- **账号不是静态可见的唯一闸门**：已检查的 `SecureLinkProviderImpl`、`WeatherNetworkInsideApi` 没有账号鉴权；请求使用 `auth_key/apiKey`、`gaid`、设备/国家头。若服务端因无三星账号拒绝请求，异常发生在网络取数阶段，`UpdateWeather` 不会执行。
- **失败不清库**：`BackgroundRefresh` 成功分支才调用 `UpdateWeather`（`BackgroundRefresh.smali:1560`），未发现失败分支调用 `WeatherDao.deleteAll`。显式清库只在位置删除、账号/数据重置等独立流程中出现（`RemoveAllLocations.java:146`、`L3/g.java:39`）。
- 单点阻断建议：
  - 若要彻底阻止无手机场景下的官方远程覆盖，优先拦 `UpdateWeather.invoke(List, Continuation)` 或 `WeatherLocalCommandDataSource.saveWeathers/updateWeathers`；代价是手动刷新、Widget 和位置更新也可能不落库。
  - 若只阻止周期自动刷新，拦 `RefreshSchedulerImpl.reschedule` 或 `NeedPeriodicAutoRefresh` 的周期判定；代价是自动刷新关闭，但一次性事件刷新仍可能入队。
  - 不建议通过 patch `WeatherDao.deleteAll` 来防网络失败：该 DAO 方法是位置删除/数据重置的正常功能，且本次没有证据表明网络失败会调用它。

### 6.3 补丁点对比

| 补丁点 | 行数估计 | 阻断范围 | 主要副作用 | 证据 |
|---|---:|---|---|---|
| `X2/s.invoke(List, Continuation)` 入口返回 `Unit` | 2 | 仅 Wear 手机天气列表替换 | 手机设置、恢复调度、WEAR_DATA_RECEIVED 同步仍执行 | `X2/s.smali:318`、`:669` |
| `A6/g` 的 `:pswitch_9` 入口返回 `Unit` | 2（当前 mod 含日志为 6 行） | 整个天气下行协程 `B3/u` | 手机设置保存、Restore、DataSync 一并跳过 | `A6/g.smali:324-393` |
| `B3/u` 在 `X2/s` 调用前 `goto :goto_1` | 1 | 仅跳过天气保存 | 需保证跳转标签和寄存器状态通过 dex 校验；不如入口返回稳妥 | `B3/u.smali:162-183` |
| `UpdateWeather.invoke(List, Continuation)` 入口返回 `Unit` | 2 | 后台/前台/Widget 等共用列表更新 | 手动刷新、Widget 刷新、预览后续流程可能受影响 | `UpdateWeather.java:198`；`UpdateWeather.smali:595` |
| `RefreshSchedulerImpl.reschedule` 入口返回 | 2 | 周期闹钟恢复/注册 | 周期自动刷新停止；一次性 WorkManager 和手动刷新仍可能运行 | `RefreshSchedulerImpl.smali:564`、`:712`；`RestoreAutoRefresh.smali:204` |
| `B3/j` 状态协程 | 不适用 | 不直接写 `WeatherEntity` | 只影响 `REFRESH` 状态/刷新协调，不能作为防覆盖补丁 | `B3/j.smali:73`、`:156` |
| `SaveWeatherPreviewData` | 不适用 | 非 `WeatherEntity` 主表写入 | 拦它不能阻止天气主表覆盖 | `O3/s.smali:215-302`；`B3/v.smali:25` |

---

## 7. 未决/需运行时验证项

1. 服务端在“无三星账号 + 无手机”时是否实际返回 401/403，静态代码无法证明；需要抓包或运行时日志确认。
2. `DeviceProfile.isStandAlone()` 在当前反编译产物中只有返回 `false` 的默认实现；若实际运行时由其他 dex/插件或厂商覆盖，需要在真机上再次确认。
3. `DataSyncManager.sync(WEAR_DATA_RECEIVED, ...)` 会分发给哪些 `DataSync` 实现，本次只确认了管理器循环和 `CorpAppDataSync` 的 reason 位掩码；未发现该管理器直接写 `WeatherEntity`，但不排除某个注册同步器内部间接触发刷新。
4. 若目标是“只允许和风 mod 写库”，仅拦 `X2/s` 和 `UpdateWeather` 仍需覆盖 `SaveWeather`、`ReplaceLocations`、`ReplaceWeatherAndWidget` 等位置/Widget 共用入口；这些路径的触发频率和业务必要性需要结合真机操作日志确认。
