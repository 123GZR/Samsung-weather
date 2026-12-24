# 改造设计：脱离手机、自行联网取数（QWeather）

> 基准 APK：`Weather-1.1.30.60`（versionCode 113060000），来源与哈希见 `docs/artifact.md` §10。
> 本文是**实施依据**，每条结论都给出可复核的代码/资源位置；标注「未验证」= 本轮无虚拟机/真机，无法运行时确认。
> 上游输入：`docs/parts/model.md`（DTO 与字段映射）、`docs/parts/ui.md`（读取与刷新路径）、`docs/parts/datalink.md`（数据链路，若未回收则以本文 §3 证据为准）。

## 1. 结论：改造落点

**在 `com.samsung.android.watch.weather.mod` 包内新增一个自包含的「QWeather 取数 → 官方 DTO → 官方落库」模块，作为独立 dex 注入 APK，并在唯一一处 smali 打桩把官方 DI 实例交给它。**

选择理由（三条候选路线对比）：

| 路线 | 做法 | 判定 |
| --- | --- | --- |
| A. 替换 `WeatherRemoteDataSourceImpl` 的 HTTP 实现 | 让官方远端数据源改报 QWeather | **放弃**：该实现绑定 `WeatherNetworkInsideApi` + `SecureLinkProvider`（三星账号/安全链接鉴权）与整套 `converter/{brief,common,forecast,observation,search,theme,unit,weather}`，报文模型是三星私有格式，改造面与回归风险远大于收益 |
| B. 直接写 Room / ContentProvider | 用 `ContentValues` 落到 `weather_info` 等表 | **放弃**：列名分散在数十个 `@Entity/@ColumnInfo`，主 Provider 另有调用方签名白名单（`SignatureCheckContentProvider`/`CheckCallerUid`）；且需自行构造 `Weather` 实体，图标/单位换算要全量复刻 |
| **C. 复用官方「手机下行报文」落库链** | 生成与手机同构的 `WearDto` JSON → 官方 Moshi 解析 → 官方 `SaveDeliveredWeatherData` 落库 | **采用**：落库、实体构造、图标/单位换算全部走官方代码，我们只负责「把 QWeather 变成 WearDto JSON」 |

路线 C 的官方链路证据：

| 环节 | 证据 |
| --- | --- |
| 报文总包 | `reverse/jadx/sources/X2/s.java`（`SaveDeliveredWeatherData`）：入参 `List<WearWeatherDto>`，内部 `WearConverterKt.toWeather(dto)` → `ReplaceWeatherDirectly.invoke2(list)` → 再 `a(list)`（widget/预览） |
| DTO 解析 | `smali_classes2/.../wear/service/converter/WearConverterKt.smali:595` `.method public static final toWearDto([B)Lcom/.../WearDto;`（入参为 **GZIP 字节**，内部 Moshi 解析，失败时返回空 `WearDto`） |
| 官方装配点 | `smali/B3/v.smali`：字段 `b:LX2/s;`（SaveDeliveredWeatherData）、`h:Lcom/.../DeviceProfile;`、`i:Lcom/.../DataSyncManager;`；构造见 `s3/h0.java:1014` |
| 官方业务编排 | `reverse/jadx/sources/B3/u.java`：`if (deviceProfile.isStandAlone()) skip save` → 否则保存 settings/weathers/profile/units/默认 tile/预览，最后 `RestoreAutoRefresh` + `DataSyncManager.sync(WEAR_DATA_RECEIVED)` |
| 「非 standalone」的判定 | `reverse/jadx/sources/R2/g.java` + `R2/c.java`：`isStandAlone = (DataStore 键 "mode" == 1) && !kidsMode && !detachMode`。正常与手机配对的手表 `mode != 1`，所以**走官方落库链不会被 standalone 门禁挡住**（未验证：需真机确认 mode 值） |
| 读侧自动刷新 | `docs/parts/ui.md` §6.1：详情页/主列表/Tile 由 Room Flow 自动刷新；**Complication 不自动**，需补一次 `requestUpdateAll` |

## 2. 注入方式：新增 dex + 单点 smali 打桩

不重写官方类，只做两件事：

1. **新增一个 dex**（`classes4.dex`，由 `scripts/mod/build-mod-dex.sh` 生成），包内只有 4 个类：
   - `ModBridge`：静态持有官方对象（`handler` = `B3.v` 实例、`bus` = `A3.j` 实例）。
   - `ModConfig`：读 `assets/mod/config.properties`（host / key / 默认坐标 / 刷新间隔）。
   - `QWeatherClient`：HTTP 取 now/24h/7d，产出 `WearDto` JSON（UTF-8）→ GZIP。
   - `ModUpdateService` / `ModReceiver`：入口（阿尔arm 周期 + BOOT_COMPLETED + 网络变化）与落库动作。
2. **两处 smali 打桩**（每处 1 行 `sput-object`）：
   - `smali/B3/v.smali` 的 `<init>` 在 `return-void` 前插入 `sput-object p0, Lcom/samsung/android/watch/weather/mod/ModBridge;->handler:Ljava/lang/Object;`
   - `smali/A3/j.smali` 的 `<init>` 同法插入 `...->bus:Ljava/lang/Object;`
   - 语义：官方 DI 构造这两个单例时把它们登记给我们的模块，后续所有调用通过对 `Object` 反射完成（jedax 字段名 `b`/`h`/`i` 与 smali 一致，见 §1 表）。

> 之所以不用「构造 `App`→组件→取 Provider」：`s3/h0` 只暴露 `get()/a()/b()`，没有强类型 getter；反射整棵组件树比登记两个实例脆弱得多。

`AndroidManifest.xml` 需追加（`reverse/apk-mod/AndroidManifest.xml`）：

```xml
<receiver android:name="com.samsung.android.watch.weather.mod.ModReceiver" android:exported="false">
  <intent-filter>
    <action android:name="android.intent.action.BOOT_COMPLETED"/>
    <action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>
    <action android:name="android.net.conn.CONNECTIVITY_CHANGE"/>
    <action android:name="com.samsung.android.watch.weather.mod.ACTION_REFRESH"/>
  </intent-filter>
</receiver>
```
并补 `RECEIVE_BOOT_COMPLETED`、`WAKE_LOCK`（`INTERNET`/`ACCESS_NETWORK_STATE` 原包已有），把 `com.google.android.wearable.standalone` 由 `0` 改为 `1`（原包声明见 `docs/parts/ui.md` §5.1）。

## 3. 数据流

```
AlarmManager(每 N 分钟) / BOOT_COMPLETED / 网络恢复
        │
        ▼
ModReceiver.onReceive → goAsync() 子线程（不拉起 Service；targetSdk 36 后台禁启 Service）
  1) ModConfig：host/key/lat/lon/name/tz   ← assets/mod/config.properties
  2) QWeatherClient（连接/读取超时 6s，三接口串行，首个失败即短路放弃本轮）：
       GET https://{host}/v7/weather/now?location={lon},{lat}&lang=zh&unit=m
       GET https://{host}/v7/weather/24h?...
       GET https://{host}/v7/weather/7d?...
       头：X-QW-Api-Key: {key}（同时带 key 查询参数，兼容两种鉴权）
       响应按 Content-Encoding 手动 gzip 解压；失败：本轮放弃（不清库），下轮重试
  3) 组装 WearDto JSON（字段/单位/哨兵值严格按 docs/parts/model.md §7）
  4) GZIP → WearConverterKt.toWearDto(byte[])（反射，空 weathers 视为失败）
  5) 反射取 ModBridge.handler → 字段 b（X2/s）→ invoke(List, Continuation)
       Continuation 用「fire-and-forget」实现：resumeWith 只记日志，
       落库若挂起到 Room 调度器，由官方协程继续完成（不需要我们阻塞）
  6) 落库完成后 ≈1s：反射刷新 5 个 Complication + 对 3 个 Provider URI notifyChange
  7) 本轮结束（无论成败）ModScheduler.ensure() 重排下一轮；finally → PendingResult.finish()
```

> **mod.15 增补（2026-12-16/17）**：核心三接口（now/24h/7d）仍为「首败短路、失败不清库」；核心取数成功后，`QWeatherClient.fetchAir`（`/airquality/v1/current/{lat}/{lon}`）与 `fetchAlert`（`/weatheralert/v1/current/{lat}/{lon}`）作为**尽力拉取**并行/串行追加，各自 try/catch，失败仅记 `air fetch failed city=` / `alert fetch failed city=` 并传 null，不影响核心天气与缓存。旧 `/v7/air/now`、`/v7/warning/now` 已 403 deprecated，不再接入。indexList 由 mod.12 的 5 条日月扩展为 14 条（+六生活指数+三空气指数），预警 `weather.alerts` 由空数组改为 v1 映射；字段契约、单位口径与失败省略策略见 §12。

关键约定（来自三条逆向线，改动前必须回归核对）：

- 时间字段一律 **epoch 毫秒**；`updateTime` 用于过期判断（`docs/parts/model.md` §1）。
- 温度 `float` ℃，缺值哨兵 `999.0f`；单位枚举见 `model.md` §5.1（摄氏=1、风速 MS=2、气压 HPA=2、降水 mm=0）。
- `providerName` 缺省 `"TWC"`、`hasIdx` 缺省 `"1"`、预警/洞察放空数组、`forecastChange` 用默认空对象。
- 图标：`condition.externalCode` 保留 QWeather 原始 `icon`（便于追溯），`internalCode` 用 `model.md` §6.3 的兜底分组，`iconNum` 填 `-1` 让官方 `AssignIconNum`/`WeatherIconConverter` 按 code+昼夜换算。
- 代表地点 key：注入行 `location.key = "cityId:represent"`（`LocationKt.KEY_REPRESENT_LOCATION`）；经纬度非空。主页面经 `CheckRepresentLocation → HasLocation("cityId:represent") → WeatherRepo.isExist` 判定有代表城市，无需走「添加」入口（链路见 `docs/parts/add-city.md` §4–§5）。

## 4. 配置与凭据

- 明文配置放 **`assets/mod/config.properties`**（不进 git：`reverse/` 整个目录已 gitignore），由 `scripts/mod/inject-config.sh` 从 `local.properties` 的 `qweather.api.key` / `qweather.api.host` 生成；坐标默认值同样写在 `local.properties`（`mod.default.lat/lon/name/tz`）。
- 仓库只留 `config/mod-config.example.properties`（占位值），说明字段含义。
- **偏离登记**：`DEVELOPMENT.md` §3 要求「禁止硬编码，经 BuildConfig 或配置文件读取」。本项目无 Gradle 构建，`BuildConfig` 不可用，故选「assets 配置文件」。代价：Key 以明文存在于 APK 内，任何拿到 APK 的人可提取；缓解：使用**受限 Key**（QWeather 控制台可绑定域名/限额），并记录轮换方式。
- 文档正文与 git 历史**不写真实 Key**。

## 5. UI / 刷新联动

| 出口 | 是否需要额外动作 | 依据 |
| --- | --- | --- |
| 详情页、主列表 | 否（Room Flow 自动） | `ui.md` §6.1 |
| 3 个 Tile | 否（订阅 Flow 后 `requestUpdate`） | `ui.md` §6.1 |
| 5 个 Complication | **是**：`ComplicationDataSourceUpdateRequester.requestUpdateAll()` | `ui.md` §6.2 |
| Provider 读者（表盘/系统卡片） | **是**：补 `ContentResolver.notifyChange(uri, null)`（原包缺失） | `ui.md` §6.1/§6.3 |

## 6. 风险与未验证项

| # | 风险 | 说明 / 缓解 |
| --- | --- | --- |
| 1 | `isStandAlone()` 真机取值未知 | 若为 true，官方落库链会被门禁跳过。缓解：若真机命中，改为直接调用 `ModBridge.handler.b` 并自行补 `SaveWeatherPreviewData`/`RestoreAutoRefresh`（已留出反射入口） |
| 2 | 官方自动刷新可能用三星远端覆盖我们的数据 | **mod.11 已闭环（代码级）**：① 手机下行 `weather_data` 在 `A6/g` 的 case 4（`:pswitch_9`）直接丢弃，不再进 `B3/u` 落库链；② 每轮写入后回读 `WeatherDao.getByKey` 的 `ForecastEntity.updateTime`，与本轮 QWeather 响应 `updateTime` 比对，漂移即用本轮数据重写一次（`ModUpdater.verifyWrite`）。无三星账号时官方远端刷新在鉴权处失败，链路见 `docs/parts/datasource.md`。真机「有账号」下若官方仍写入，下一轮（≤60 min）或设置页「立即刷新」会以和风数据覆盖回来 |
| 3 | 内部天气 code 0~28 的语义未在本包内闭环 | 图标可能不准（非阻断）。缓解：先按 `model.md` §6.3 兜底，真机截图后校准 |
| 4 | `SPDE.build.signature` 与重签不匹配 | 包内无校验代码（`ui.md` §5.3），但系统侧未知；已在阶段 5/6 验证清单 |
| 5 | Provider 写权限 `signature|privileged` | 我们作为同 UID 内部调用，权限自查通过；真机再确认 |
| 6 | 无虚拟机、无真机 | 本轮只做「可编译 + 可签名 + 静态自检」；运行时行为标注未验证 |

## 7. 阶段落点

- 阶段 4（本轮）：实现 §1–§3，产出可编译、可签名、含 mod dex 的 APK，并给出 `scripts/mod/selfcheck.py` 静态自检（JSON 字段对齐 `model.md`、dex 类存在、manifest 项齐全）。
- 阶段 5（后续）：云电脑内虚拟机（需 `/dev/kvm`，见 `docs/vm-feasibility.md`）安装本 APK，抓 logcat 验证 §3 第 4/5 步。
- 阶段 6（后续）：Galaxy Watch 4 Classic LTE 真机侧载与视角识别验收。

## 8. 本轮实现偏离登记与未完成项（2026-12-05 阶段 4）

### 8.1 实测补充事实（影响 QWeatherClient 实现）

- **响应强制 gzip**：`/v7/weather/{now,24h,7d}` 即使不带 `Accept-Encoding`，服务端也回 `Content-Encoding: gzip`（首字节 0x8b）；`HttpURLConnection` 不自动解压，客户端必须按响应头用 `GZIPInputStream` 包一层再按 UTF-8 解析（`QWeatherClient.fetch`）。
- **location 顺序**：经度在前、纬度在后（`location={lon},{lat}`，佛山 113.12,23.02 实测命中）。
- **时间格式**：`obsTime` / `fxTime` 为带偏移的 ISO8601（如 `2026-12-05T00:25+08:00`），按 `OffsetDateTime` 解析为 epoch 毫秒；`fxDate` 拼当日 `T12:00` 取正午毫秒。

### 8.2 与 §1–§3 草案的偏离（均已落地，列出备查）

| # | 偏离 | 说明 / 依据 |
| --- | --- | --- |
| 1 | WearDto 的 `settings` / `profile` 置 `null` | 本轮定案（task A）；落库链中 settings/units 保存遇 null 跳过，profile 保存入参为 WearDto。 |
| 2 | 保存方法反射名按 smali 实际取 `a`，`invoke` 为合成桥 | `X2.n`/`X2.l`/`X2.p` 真实保存方法名是 `a(WearSettingsDto/WearDto, Continuation)`；反射按 `invoke`→`a` 顺序尝试，避免依赖 jadx 重命名。 |
| 3 | `providerName` 缺省 `"TWC"` | 与样例脚本的 `"QWeather"` 不同，按本轮定案；`hasIdx="1"`。**mod.11 定案保留**：`providerName` 是协议码不是品牌串——`GetStorageUnits`/`GetAQICategory` 等按 `"HUA"/"KOR"/"TWC"` 分支选单位与口径，未知值会落默认分支并可能改变单位换算；详情页「来源」文字也不读它（中国区固定取 `R.string.cma_logo`，见 `DetailUiController.toChinaUI`），所以改它无品牌收益、只有回归风险。品牌串改在资源侧完成：`cma_logo` → 「和风天气 QWeather」（`scripts/mod/patch-brand.py`）。 |
| 4 | 风速公制直填 | `windSpeed` 按 km/h 直填 `Wind.speed`，未按 `SpeedUnits.MS(2)` 转 m/s；目标单位随手表设置，属 model.md §7.1 未确认项。 |
| 5 | Provider `notifyChange` 路径为兜底枚举 | 三个 authority（主 / dangerous / system）轮询 `weatherinfo`、`weatherinfo_hour`、`weatherinfo_daily`、`settings`；URI 路径未在包内源码闭环确认，真机阶段需对照 Provider 匹配规则校准。 |
| 6 | Complication 刷新走反射 `Companion.create(...).requestUpdateAll()` | 5 个服务类全名取自 manifest；整段 try/catch，失败只记日志。 |
| 7 | 配置默认值 | 默认坐标/城市/时区写在 `ModConfig` 与 `inject-config.sh`（佛山 113.12,23.02 / Asia/Shanghai / 60min），`local.properties` 的 `mod.default.*` 可覆盖。 |
| 8 | 不引入 Service，Receiver 内 `goAsync()` 子线程执行 | targetSdk 36 后台广播禁启 Service，且未声明的 Service 会抛 `Unable to start service`；`ModReceiver.onReceive` 用 `PendingResult goAsync()` 拿约 10s 预算，子线程跑 `ModUpdater.run`，`finally` 中 `finish()`。实现为 8 个类：`ModConfig / QWeatherClient / WearDtoBuilder / ModBridge / ModCont / ModUpdater / ModReceiver / ModScheduler`（mod.2 起删除 `ModService`）。 |
| 9 | 闹钟用 `setInexactRepeating` | API 19+ `setRepeating` 本就不精确；显式改用 `RTC_WAKEUP` 不精确重复，便于系统批量唤醒；每轮 `ModUpdater.run` 结束 `finally` 中再 `ensure()` 断点续排。 |
| 10 | 取数超时压到 6s、首败短路 | 配合 `goAsync()` 10s 预算，connect/read 超时 6s；三接口串行，首个失败即抛异常放弃本轮，不再打后两个。 |
| 11 | 注入行用代表地点 key `cityId:represent` | mod.3 起 `location.key` 不再是 `cityId:current`；目标是主页面直接判定有代表城市，绕过 App 内「添加」的蓝牙门禁。`isExist` 为 Room 精确 key 匹配（`WeatherRoomDao_Impl`，`COL_WEATHER_KEY = ?`）。 |
| 12 | 落库后反射反查 `WeatherDao` 写自检日志 | 经 `handler.b`（`X2/s`）→ `f`（`ReplaceWeatherDirectly`）→ `dao`（`WeatherDao`）调 `isExist` / `getCount`；`ModCont` 短轮询取挂起结果。整段 try/catch，失败只记异常类名，不阻断 Complication/Provider 刷新。 |
| 13 | 未启用 B2 / A 方案 | B2（反射补 `SettingsRepo` 代表/收藏字段）与 A（DataStore `mode=1` 走 `StartStandaloneCurrentLocationAddition`）仅在 B1 真机不闭环时启用；A 的副作用（`B3/u` 保存门禁判定、`weather_message_standalone` 订阅者、`B3/q` 清非当前定位）与回滚（mode 置回 0）见 §9.3。 |

### 8.3 未完成 / 未验证项（不阻塞本轮交付）

- 运行时行为未验证：取数、`toWearDto` 解析、落库链触发、代表城市是否在主页面直接渲染、Complication/Provider 刷新、断网降级——本轮无虚拟机、无真机（§6 风险 6）。
- add-city 链路：17/18 失败码对应的具名 Condition 枚举未在包内闭环；`SettingsRepo` 代表/收藏字段写侧签名未反查（B2 启用时再做）。
- 未接入：AQI / PM10 / PM2.5、气象预警、生活指数文案、紫外线级别文案、日月相位文案；对应子实体按 model.md §7.5 填哨兵值 / 空串 / 0。
- 内部图标 code 0~28 与天气现象的一一对应未闭环（model.md §6.2），`internalCode` 用 §6.3 兜底分组，真机截图后校准。
- `ModUpdater.refreshIntent()` 为预留辅助方法，当前未被调用。
- 静态自检覆盖：dex 类存在、manifest 项、mod 代码 Intent 引用组件均在 manifest 声明、包名/版本、JSON 键集合；未做字节码级反射签名校验（方法签名已逐条对照 smali）。

## 9. 添加城市链路与原厂资源复用说明（验收项）

### 9.1 本轮 UI 事实

- mod.1–mod.3 **均未新增任何 Activity / Fragment / Dialog / 自定义控件**，也未新增任何视觉资源（layout / drawable / string / theme / style）。
- mod 只在后台取数、组装 DTO、反射落库、刷新 Complication/Provider；用户可见页面全部复用官方既有实现。
- add-city 门禁链路、失败码与 condition 框架结论见 `docs/parts/add-city.md`。

### 9.2 涉及的官方资源清单（复用，非新建）

| 类别 | 官方资源 / 类 | 用途 | mod 是否改动 |
| --- | --- | --- | --- |
| 布局 | `res/layout/add_location_layout.xml`（`AddLocationLayoutBinding`） | App 内添加地点页 | 否 |
| 布局 | `res/layout/bt_connection_dialog.xml` | 蓝牙未连接对话框（本次现象弹窗） | 否 |
| 布局 | `res/layout/locations_fragment.xml` 及 item/title/button view holder | 地点列表页 | 否 |
| 文案 | `connect_using_bluetooth_then_try_again`（`0x7f110095`）等 strings | 各失败条件提示 | 否 |
| 图标 | `drawable/connectivity_disconnected.xml` | 蓝牙断开图标 | 否 |
| 主题/样式 | `res/values/themes.xml`、`styles.xml` 内 One UI Watch 主题 | 页面与对话框外观 | 否 |
| 代码 | `AddLocationFragment` / `AddLocationViewModel` / `TileErrorActivity` / `ConditionUi` 族 | 条件检查与失败分发 | 否（仅静态阅读，未改 smali） |

### 9.3 方案 A 预留：standalone 分支的副作用与回滚（未启用）

若 B1/B2 真机均不闭环，最后手段是把 DataStore `"mode"` 置 1，让官方走 `StartStandaloneCurrentLocationAddition`（本地 GPS 新增当前定位）。启用前必须评估并登记：

- **保存门禁**：`B3/u` 在 `deviceProfile.isStandAlone()` 为真时跳过手机报文保存；我们的注入走 `X2/s` 直达落库，不经过该门禁，理论上不受影响，但需真机复核。
- **订阅者行为**：`weather_message_standalone` 相关订阅者（`B3/q` 等）在 standalone 下可能 `remove all locations except current location`，存在清掉注入代表行的风险。
- **UI 文案**：部分页面按 remote/standalone 切换文案与入口（`ShowAddLocationFailedOnStandAlone` 分支）。
- **回滚方法**：把 DataStore `mode` 置回 0（或清应用数据），恢复配对手机的 remote 判定；mod 侧不持久化该标志。

### 9.4 未来若必须新增页面的复用规则（硬约束）

仅当后台方案确实无法满足、需要新增界面时，必须遵守：

1. **复用官方资源**：layout 骨架、主题、样式、字符串、drawable 一律取自官方 `res/`；禁止 Material 默认控件与自定义配色。
2. **圆屏适配**：沿用 One UI Watch 圆屏边距、控件尺寸与点击热区；参照既有 `locations_fragment` / 对话框的间距规范。
3. **对照登记**：在本节补「新增页面 → 复用的 layout/theme/string/drawable 清单 → 与官方页面逐项对照」，作为验收项；未登记不得合入。
4. 优先级仍是：后台数据链路 > 既有页面复用 > 最后才考虑新增界面。

---

## 10. 虚拟机验收后的定案修正（2026-12-07，mod.4 / mod.5）

| 项 | 原设计（mod.3） | 实测结论 | 现定案（mod.5） |
| --- | --- | --- | --- |
| 注入 key | `cityId:represent`，认为主页面据 `isExist(represent)` 判定 | 主页面判定实际是 `MainViewModel.isWeatherDataExist()` → `GetUserSavedLocationCount > 0`，而该计数对 represent 行 **return false**（`GetUserSavedLocationCount$invoke$2` → `isRepresentative`），represent 单行必然停在「添加」 | 注入**普通城市 key**（默认 `cityId:101280805`，配置 `location.key`），既非 current 也非 represent，计入数量 |
| 落库 Continuation | `ModCont extends O4.c` + `super(null)`（fire-and-forget） | `O4/c` 构造器对 completion 调 `getContext()` 且 `checkNotNull`；`O4/a.resumeWith` 还要求 completion 非空 → 全链 `InvocationTargetException(NPE)` | `ModCont` 只实现 `M4.d`：`getContext()` 返回 `EmptyCoroutineContext`(`M4.j.a`)，`resumeWith` 只记录结果 |
| 配置编码 | `Properties.load(InputStream)` | ISO-8859-1 解码 → 「佛山」落库变 `ä½å±±` | 改为 UTF-8 `InputStreamReader` |
| Complication 刷新 | 反射 `INSTANCE` | 该类是 interface + `Companion` 字段 → `NoSuchFieldException` | 先取 `Companion`，再兜底 `INSTANCE`/静态方法 |

其余设计（QWeather 三接口、WearDto 字段映射、官方落库链、notifyChange）保持不变。

验收证据与逐项结论见 `docs/verify.md`。

---

## 11. mod.8：手动添加城市 + 删除城市（2026-12-12）

### 11.1 设计目标与边界

- 不再预置城市：`assets/mod/config.properties` 只保留 `qweather.host`、`qweather.key`、`refresh.minutes`；`ModConfig` 删除 `default.lat/default.lon/default.name/default.tz/location.key`。
- 用户首次安装无城市，主页面保持官方空态；用户在城市页添加后才产生 `weather_info` 行与 `CityStore` 记录。
- 新增一个页面完成：城市搜索、GPS 当前位置、已添加城市列表与删除。**不请求热门城市接口**。
- 全链路不调用蓝牙/手机配对；GPS 直接使用 `LocationManager`，不经过官方 condition 链（mod.6 的 force-standalone 仅作为官方旧入口的兜底，不是新页面依赖）。
- 不改变官方详情页/主页面布局；城市页是唯一的用户可见新增界面。

### 11.2 新增页面与官方资源对照（§9.4 强制登记）

页面 `com.samsung.android.watch.weather.mod.ui.AddCityActivity`，布局 `mod_add_city.xml`，根为官方 `SwipeDismissFrameLayout`，内部为 `ConstraintLayout`：标题、搜索行、`WearableRecyclerView`、进度覆盖层。

| 元素 | 复用官方资源 | 说明 |
| --- | --- | --- |
| 根容器 / 滑动返回 | `androidx.wear.widget.SwipeDismissFrameLayout`，`@color/detail_background`，`SwipeDismissFrameLayout$Callback` | 与 `locations_fragment.xml` 同结构；`onDismissed` finish |
| 标题 | `SizeLimitedTextView`、`@style/Sec600`、`@dimen/locations_title_text_size`、`@color/my_location_title`、`@dimen/locations_title_margin_top/bottom`、`@string/locations` | 与官方地点页标题同字体/字号/颜色/上下边距 |
| 搜索行 | 官方色 `#ff303030` 的 `mod_search_background.xml`（新增 shape，24dp 圆角）、`@drawable/abc_ic_search_api_material`、`@string/hint_search_cities`、`@color/my_location_item_title/sub_title` | 圆角搜索条；除 shape 外不引入 Material/自定义控件 |
| 列表 | `androidx.wear.widget.WearableRecyclerView`、`@dimen/locations_item_margin_horizontal`、`@dimen/locations_item_min_height`、`@color/my_location_item_background`、`?android:selectableItemBackground` | 官方列表同款行高/左右边距/按压反馈；依赖其自带 fish-eye LayoutManager 与 `RecyclerView.onGenericMotionEvent` 表圈滚动 |
| 行文本/图标 | `com.samsung.android.watch.common.view.SizeLimitedTextView`、`@style/Sec400`、16sp/12sp、`@color/my_location_item_title/sub_title`、`@drawable/location_icon` | 与 `locations_item_view_holder.xml` 同字号/色值/图标 |
| 圆角/列表装饰 | `com.samsung.android.watch.app.locations.fragment.LocationsRoundedItemDecoration`（反射实例化） | 与官方地点列表同圆角裁切；不使用自定义 drawable |
| 对话框 | `res/layout/network_permission_dialog.xml`、`@color/dialog_bg`、`@color/dialog_fg`、`@style/Sec400`、`@string/menu_delete_title`、`@string/cancel_tts` | 删除确认全屏层；复用官方标题/正文/取消/确认按钮，不新造 Dialog 主题 |
| 进度层 | `@color/dialog_bg`、`@style/Widget.AppCompat.ProgressBar.Small`、`@color/onProcessing_text`、`@dimen/detail_add_location_progress_text_size`、`@dimen/detail_add_location_progress_text_margin_top` | 与官方添加页进度层一致 |
| 入口按钮文案 | `locations_button_view_holder.xml` 的 `@string/manage_on_phone` 改为 `@string/mod_manage_cities`（“城市管理”） | 仅地点页 footer；新增字符串，不改按钮样式/尺寸 |
| 新增文案 | `mod_manage_cities`、`mod_added_cities`、`mod_add_city_section`、`mod_adding_city`、`mod_deleting_city`、`mod_city_deleted`、`mod_delete_failed`、`mod_delete_city_message`、`mod_search_failed`、`mod_current_location_sub` | 默认英文 + `values-zh-rCN` 中文；字体/字号/颜色全部沿用官方 style/color |

圆屏对照：页面横向 padding 取官方 `locations_item_margin_horizontal`（6dp）；标题上边距 25dp、下边距 16dp；行最小高 57dp；底部列表 padding 12dp；删除按钮点击区最小 48dp。与 `locations_fragment.xml` / `locations_item_view_holder.xml` 逐项一致。

### 11.3 数据与刷新链路

- `CityStore`（SharedPreferences JSON）保存用户添加的城市：`key/id/name/lat/lon/tz/adm1/adm2`；默认空。
- `GeoClient` 只调用 `/geo/v2/city/lookup`：正向搜索（最多 10 条）与 GPS 经纬度反查（1 条）；不调用 `/geo/v2/city/top`。
- `GpsHelper`：`ACCESS_FINE_LOCATION` 运行时权限；GPS 优先、网络兜底；10 分钟内 last-known 优先；`getCurrentLocation` 20s 超时；失败由页面显示官方 `error_current_location`。
- 添加：`CityStore` 先写入 → `ModUpdater.refreshCities` 对“全部城市”取 now/24h/7d → `WearDtoBuilder` 组装多城市 `weathers` → 官方 `X2/s` / `X2/l` / `RestoreAutoRefresh` / DataSync 落库 → 校验 `dao.isExist`；失败则回滚新城市。添加成功留在当前页并刷新列表，点城市行进入详情。
- 删除：`WeatherDao.delete(key)` → 校验 `isExist(key)==false` → 从 `CityStore` 移除 → 若删除的是收藏城市，`SettingsRepo.setFavoriteLocation(next or "")`；删除最后一个时清理 `cityId:represent` 并回到空态。删除不联网。
- 旧版预置清理：首次运行 mod.8 若 `CityStore` 为空，删除旧 key `cityId:101280805` 与 `cityId:represent`，写一次性迁移标记；不触碰用户后来添加的城市。
- 多城市刷新：每次按 `CityStore` 全量取数后整表保存，避免单城市 `replaceWeathers` 覆盖其他城市；单城市失败跳过，全部失败不落库。

### 11.4 smali / manifest 改动面

| 文件 | 改动 | 目的 |
| --- | --- | --- |
| `AddLocationFragment.smali` | `onCreateView$lambda$2$lambda$1$lambda$0` 改为 `ModEntry.openAddCity(view.getContext())` | 空态「添加」进入新页面 |
| `LocationsButtonViewHolder.smali` | `lambda$2$lambda$0` 改为 `ModEntry.openAddCity(view.getContext())` | 地点页 footer 进入新页面 |
| `LocationsFragment.smali` | `render` 中 footer 改为无条件 `addButtonAdapter()` | standalone 下也显示“城市管理”入口 |
| `BottomButtonsViewHolder.smali` | standalone 分支改为仍显示 `btnStatusManageLocations` | 详情页底部保留“管理位置”入口 |
| `locations_button_view_holder.xml` | 文案改 `@string/mod_manage_cities` | 入口语义变为“城市管理” |
| `AndroidManifest.xml` | 追加 `AddCityActivity`（`exported=false`、`Theme.Weather`、`adjustResize`） | 声明新页面 |
| `mod/stubs/src/androidx/**` | 编译期桩：`h0/Y0/RecyclerView`、`WearableRecyclerView`、`SeslwWearableRecyclerViewItemInterface`、`SwipeDismissFrameLayout` | 不把 AndroidX 实现打进 dex，运行时解析官方同名类 |

所有 smali 改动带 `# [MOD]` 注释；所有资源/脚本改动通过 `scripts/mod/patch-add-city-ui.py` 幂等注入，`patches/` 存 diff。

### 11.5 验收项（新增）

1. 清洁安装/清数据启动：`weather_info` 0 行；`assets/mod/config.properties` 无 `default.*` / `location.key`；主页面官方空态。
2. 空态「添加」与地点页 footer 均进入新页面，全程不出现蓝牙弹窗/蓝牙关键字。
3. 新页面标题、搜索行、列表行、进度层、删除确认层与官方地点页/添加页同字体、同色值、同尺寸；截图对照通过。
4. 表圈旋转可滚动列表（模拟器 Rotary input 或等价事件），至少 3 个滚动位置截图。
5. 搜索 `广州`/`guangzhou` 出现结果并添加；详情页显示广州天气；重复添加提示“城市已添加”。
6. GPS 当前位置（`adb emu geo fix`）反查城市并添加；拒绝权限/超时显示官方错误文案，不崩溃。
7. 删除：确认/取消；删除非当前城市；删除当前收藏城市后自动切到下一个；删除最后一个回到空态；删除后重启数据一致。
8. 多城市 2–3 个：地点页全部显示、主页面可切换、周期刷新全部更新；断网时缓存仍在、不崩溃。
9. 重启/冷启动后城市与天气仍存在；旧 mod.5/7 预置城市被一次性清理。
10. 最终截图：空态、页面首屏、搜索结果、GPS 添加中、表圈滚动、删除确认、添加后详情、地点页多城市。

---

## 12. mod.15：详情页生活指数 / 空气 / 预警补全（2026-12-16 逆向，12-17 构建/验收）

详细逆向证据（smali/jadx 行号、接口实测、风险 R1–R11）见 `docs/logs/mod15-reverse.md`；构建、测试、独立验收见 `docs/logs/mod15-{build,test,verify}.md` 与 `docs/verify.md` §12。本节只定案设计口径。

### 12.1 问题与读取链路

详情页生活指数/空气卡片由官方转换器遍历 `currentObservation.condition.indexList` 按 `type` 精确匹配填充：

- 生活指数（`DbToLifeIndex`）：`1=UV`、`27=湿度`、`18=风`、`59=露点`、`58=气压`、`24=能见度`。
- 空气（`DbToAirPollution`，三者共用 `GetAQI`）：`26=AQI`、`16=PM10`、`17=PM2.5`。
- 未匹配 type 直接跳过；卡片实体仅在数值为哨兵 `999.0f`（风为 `speed==999`）时判空隐藏。mod.12 起 indexList 只有 13/14/55/56/57，故这些卡片无数据。

### 12.2 indexList 14 个 type 总表（固定 providerName=TWC / 全球 metric）

通用：`category=2`、`priority=0`、`webUrl=""`、`unit=""`、`extra=0`、`description=""`；字符串缺值一律 `""`，**禁止 JSON null**（`IndexJsonAdapter` 对 null 抛 `JsonDataException`，见 `parts/model.md` §4.3.1）。

| 分组 | type | 含义 | value 来源 / 单位 | level / levelText 口径 |
| --- | --- | --- | --- | --- |
| 日月（mod.12，勿改） | 13/14 | 日出/日落 | 当日 epoch ms（float） | `level=0`；`levelText=HH:mm` |
| 日月（mod.12） | 55/56 | 月出/月落 | epoch ms | `levelText=HH:mm` |
| 日月（mod.12） | 57 | 月相 | `-1.0f`（未知月光率） | `level=moonPhaseIcon-799`（钳 1..8）；`levelText=月相文案` |
| 生活 | 1 | UV | 7d `daily[0].uvIndex`（字符串数字），无量纲 | 转换器按 value 自算等级；`levelText` 给中文等级（0 为有效值；缺失/负值/解析失败**省略**） |
| 生活 | 27 | 湿度 | `now.humidity`，% | 不读 level/levelText；缺省 `""`，缺失省略 |
| 生活 | 18 | 风 | `now.windSpeed`，km/h | `levelText` 必须是罗盘码 `E/N/S/W/NE/NW/SE/SW/NO`（`wind360` 优先、四舍五入 16 方位；0/无风→`NO`；无角度时中文 `windDir` 映射 8 方位；无法映射 `""`）；中文风向/风力放 `description` |
| 生活 | 59 | 露点 | `now.dew`，°C | 不读 level/levelText；缺失省略 |
| 生活 | 58 | 气压 | `now.pressure`，hPa（与存储 mbar 数值相等） | 不读 level/levelText；缺失省略 |
| 生活 | 24 | 能见度 | `now.vis`，km；≥16.1km 官方显示「无限制」 | 不读 level/levelText；缺失省略 |
| 空气 | 26 | AQI | `airquality` `indexes[code=cn-mee].aqi` | `level` 由字符串 `"2"` parseInt（1..6）；`levelText=category`；`description=health.effect` |
| 空气 | 16 | PM10 | `pollutants[code=pm10].concentration.value`，µg/m³ | 等级取 `subIndexes[code=cn-mee].aqi` 按 HJ 633-2012 阈值推导（50/100/150/200/300 → 1..6），`levelText` 中文等级；`unit="µg/m3"`（仅 DTO，不入库） |
| 空气 | 17 | PM2.5 | `pollutants[code=pm2p5].concentration.value`，µg/m³ | 同 PM10 |

单位口径：QWeather `now` 原生即 TWC 全球 metric（°C、km/h、km、hPa/mbar、%、µg/m³），写入不做换算；用户切英制时由读侧 `DbToIndex` 自动换算（24/58/59/18 等），写入侧不得按显示单位转换。`Index.unit`（字符串）与 `unitType` 不写入 `IndexEntity`（`unit` 列固定 null、无 unitType 列），`unitType` 由 `DbToIndex` 按当前单位重算；1/26/59 等不被改写（59 仅做温度换算）。详见 `parts/model.md` §4.3.2。

### 12.3 空气失败省略策略与空态

- `/airquality` 失败、无 `cn-mee` 索引或缺少 PM 浓度时，**省略 16/17/26 三个 type**（不追加，而不是写 `value=0/level=0`）：0 是合法 AQI/浓度，零占位会被渲染成「优/0」。
- 持久化与 DB 回读主链路：`IndexEntity` 仅存 indexList 行，嵌套 `condition.airPollution` 不入库；DB 回读时 `airPollution` 传 null，`AirPollution` 默认构造的 AQI 值为 `999.0f`，`DbToAirPollution` 仅在找到 26/16/17 时覆盖，故省略时卡片被 `isNotEmpty()` 隐藏。
- 残留观察 **OBS-MOD15-01**：`WearConverterKt.toWeather` 内存直转路径仍保留 mod.14 嵌套 `airPollution` 的 `value=0`；若真机/集成测试证明落库前 UI 直接消费该对象，需升级 BUG 并在转换层按 indexList 重建或把 `emptyAqi()` 置 999。
- 区域策略 **OBS-MOD15-02**：CN 官方 `DetailAirIndexCardStateProvider` 只 `addAqi + addPm25`，且 `ChinaPolicy.supportPM10()=false`；PM10 数据正确落库但 CN 详情页不渲染。若产品要求展示 PM10，需另行确认改策略/provider，本版不改官方策略。
- 预警空态：`alerts=[]`（或接口失败）时不生成预警卡片（`DetailAlertCardStateProvider` 要求 `supportAlert && !alerts.isEmpty()`），不构造占位 Alert。

### 12.4 预警（weatheralert v1）映射

域 `Alert` 9 字段、`AlertEntity` 仅 8 列；`phenomena`/`significance` **不入库**（DB 回读恒为 `""`，仅 DTO/内存保留）。映射：

| Alert 字段 | 来源 / 规则 |
| --- | --- |
| `detailKey` | `id`；缺失回退 `eventType.code + issuedTime` |
| `eventDescription` | `description`，空回退 `headline`；不可为 null |
| `severityCode`（int） | 自定义字符串映射 `unknown=0/minor=1/moderate=2/severe=3/extreme=4`；severity 缺失时按 `color.code` blue/yellow/orange/red=1/2/3/4 兜底。app 内无官方字符串→int 映射（逆向 R5），真机需核对颜色/排序 |
| `expireTime`（long ms） | `expireTime` ISO8601 UTC 解析；失败 0L |
| `issueTime` / `issueTimeZone` | 原始 `issuedTime` 串 / 固定 `"UTC"`（官方 TWC 路径实际置空，本版保留原值） |
| `linkURL` | v1 无链接字段，固定 `""`（不可 null） |
| `phenomena` | `eventType.name`（如「大风」），回退 `headline`；不入库 |
| `significance` | `severity` 原文（如 `minor`）；不入库 |

`metadata.zeroResult=true` 或 `alerts=[]` 即空结果；`urgency/certainty` 实测可能为 null，不假设非空。

### 12.5 接口替代与鉴权

- 废弃：`/v7/air/now`、`/v7/warning/now` 实测 403（deprecated），代码与自检均禁止再出现。
- 新增：`/airquality/v1/current/{lat}/{lon}?lang=zh`、`/weatheralert/v1/current/{lat}/{lon}?lang=zh`（lat/lon 路径参数，非 `location=lon,lat`）；成功判定为 HTTP 200 且 `indexes`/`alerts` 结构存在（v1 无 `code` 字段）。
- 鉴权与 gzip 复用 `QWeatherClient` 既有骨架（`X-QW-Api-Key` 头 + `key` query、手动解压）。
- 降级：air/alert 为尽力拉取，失败仅日志并省略对应数据；核心 now/24h/7d 失败仍走「本轮放弃、保留缓存」的既有语义。

### 12.6 验证边界

离线/静态 PASS：selfcheck 全 PASS、schema 1 城 14 条/2 城 28 条、图标 59/59、独立契约 1266 checks、JVM 边界 79 checks、dex 相对 mod.14 仅 `classes4.dex` 变化。**未启动 VM/adb、未连真机**；卡片实际渲染、16 方位中间码图标、预警时间本地化、PM 等级边界、空气失败空态与表圈交互待真机按 `docs/deploy.md` mod.15 节与 `docs/logs/mod15-test.md` §7–§8 取证。观察项 OBS-MOD15-01/02/03 见 `docs/verify.md` §12。

## 13. mod.16：AI 洞察卡片与原生设置页恢复（2026-12-20 逆向，12-21 构建/验收）

> 证据基线：`docs/logs/mod16-reverse.md`（契约/根因/补丁锚点）、`mod16-build.md`、`mod16-test.md`、`mod16-verify.md`；验收矩阵 `docs/verify.md` §13，部署清单 `docs/deploy.md` mod.16 节。

### 13.1 洞察数据流

```
WearDtoBuilder.insightContentList(now, day0, air, alert)
  → WearWeatherDto.insightContentDtos（List<WearInsightContentDto>，挂在每个城市对象上，非 WearDto 顶层）
  → WearConverterKt.toInsightContent / toCard（DTO → domain InsightContent/Card）
  → Weather.insightContent
  → WeatherToDbExtKt.toInsightEntity（14 列 InsightContentEntity，key=locationKey）
  → DbToWeatherExtKt.toInsightContent（Room → domain，按 order 升序）
  → DetailInsightCardStateProvider.invoke（过滤 showDetail=true、!isExpired；28 型走 toAIInsight）
  → InsightViewHolder（title/content 直接 setText）
```

- 回读保全：title/content/shortContent/defaultContent/url/timeDescription 与 4 个布尔位、`order/insightType` 全列落库并回读；实体按 `key=locationKey` 查询，多城市互不串条。
- 28 型附加信息：`getParseClass(28)` 命中 `default → EmptyAdditionalInfo.class`；`additionalInfoJson=""` 双向安全，落库不解析附加 JSON。

### 13.2 13 字段 schema 与约束

| # | JSON key | 类型 | 合成默认值 | 约束 |
| --- | --- | --- | --- | --- |
| 1 | `insightType` | int | `0` | 本版固定 `28`；决定 additionalInfo 解析类 |
| 2 | `order` | int | `0` | 本版 `0`；回读按它升序 |
| 3 | `showNotification` | boolean | `false` | 本版 `false` |
| 4 | `showWidget` | boolean | `false` | 本版 `false` |
| 5 | `showDetail` | boolean | `false` | **必须 `true`**，否则详情页过滤掉 |
| 6 | `showDefault` | boolean | `false` | 本版 `false` |
| 7 | `title` | String | `""` | 非空非空白、含中文；≤10 汉字 |
| 8 | `content` | String | `""` | 非空、1–2 句；≤50 字；不复述 title |
| 9 | `shortContent` | String | `""` | 本版 `""` |
| 10 | `defaultContent` | String | `""` | 本版 `""` |
| 11 | `url` | String | `""` | 28 型忽略（`Uri.EMPTY`），本版 `""` |
| 12 | `timeDescription` | String | `""` | 本版 `""` |
| 13 | `additionalInfoJson` | String | `""` | 28 型固定 `""`，不塞附加 JSON |

- 显式 JSON `null` 逐字段抛 `JsonDataException`；缺省字段可省略走默认值。禁止 `\n/\t/\r`、纯空格与未替换占位符 `%1$s`。

### 13.3 7 分支确定性模板（优先级命中即停，最多 1 条）

| 优先级 | 条件 | title | content 模板 |
| --- | --- | --- | --- |
| 1 | 预警条数 > 0 | 天气提醒 | 当前有 {n} 条预警，请留意天气变化。 |
| 2 | now/day 文本含 雨/雪/雷 | 出行留意 | {text}，{windDir} {windSpeed}，出门记得带好雨具。 |
| 3 | `uvIndex ≥ 6` | 紫外线强 | 今日紫外线较强（{uvIndex}），外出注意防晒。 |
| 4 | `aqi ≥ 100` 或 category 非 优/良 | 空气质量 | 当前空气 {category}（AQI {aqi}），{health.effect}。 |
| 5 | `tempMax−tempMin ≥ 10` | 温差提醒 | 今日 {tempMin}~{tempMax}℃，昼夜温差较大，注意增减衣物。 |
| 6 | `windSpeed ≥ 20` 或 `windScale ≥ 5` | 风力提醒 | {windDir} {windSpeed}，风力较大，请注意防风。 |
| 7 | 兜底 | 今日天气 | {text}，{temp}℃，体感 {feelsLike}℃，{windDir} {windSpeed}。 |

- 数据源：now（temp/feelsLike/text/windDir/windSpeed/humidity/vis）、7d `daily[0]`（tempMax/tempMin/textDay/uvIndex/precip）、air cn-mee（aqi/category/health.effect）、alert 条数。仅当 now 与 day0 全缺且 alerts 为空时不生成（`insightContentDtos=[]`）；空对象非 null 走兜底平稳文案。模板为离线确定性中文规则，不调用 AI 联网服务。

### 13.4 展示门禁补丁

- 原 provider.invoke 两道门禁：`insightContent.isEmpty()` → Gone；`weatherRegion.isChina()` → Gone（CN profile 整体隐藏）。
- mod.16 补丁（`DetailInsightCardStateProvider.smali`）：`isChina()` 调用后把结果覆盖为 `const/4 v1, 0x0`，绕过区域门禁；**保留 `isEmpty()` 空数据门禁**（无洞察数据仍隐藏空卡片）。条目 `showDetail=true` 过滤、`isExpired` 判定保留原样（28 型恒 false，不随时间过期）。
- 备选未采用：全局 `WeatherRegionProvider.isChina()` 恒 false（会污染 AQI 分类、文案、standalone 判定等副作用面）。

### 13.5 原生设置链路、闪退根因与补丁

**根因链（真机）**：

```
SettingsPrefFragment.onCreate → getAppUpdateState()
  → SettingsViewModel.getAppUpdateState()
  → GetAppUpdateState.invoke(0) → invoke$6 闸门: GalaxyStoreManager.getAvailable()
      真机 Galaxy Store 存在 → true → fetch()
        → GalaxyStoreRemoteDataSource → GetOAId 绑定 deviceidservice / 远端 XML
          重签名/受限环境抛 SecurityException/NullPointerException 等非白名单 Throwable
  → invoke$7 仅白名单 NotSupport/NoNetwork/UnknownNetwork/ResponseParse/HttpNetwork，其余 throw th 上抛
  → lifecycleScope 协程未捕获 → FATAL
```

- 模拟器不复现：无三星框架，`getAvailable()=false` → `NotSupport` 被白名单捕获 → 状态 0，不进远端链。
- **补丁**：`GalaxyStoreManager.getAvailable()Z` 恒 false（方法体仅 `const/4 v0,0x0; return v0`），闸门恒走 `NotSupport` 捕获路径；单点改动，不碰协程/远端/账号链。`goToStore` 复用同一方法但本 mod 无跳商店入口，无附带副作用。

### 13.6 入口回滚与残留清理

- `BottomButtonsViewHolder`：mod.10 的 `ModSettingsClick` 监听整段恢复官方 `LC2/a(holder, I=1)`（整段对拷原始 smali，不手敲混淆类名）。
- 保留 mod.9 `Nav$Setting` force-standalone 补丁（`const/4 p1,0x1` → `actionDetailToSettings()`），直达官方 `SettingsFragment`，不弹手机蓝牙提示。
- 清理：`ModSettingsActivity`/`ModSettingsClick` 源码类、`mod_settings.xml` 布局、manifest 活动声明、`ModEntry.openSettings` 引用与对应脚本注入分支；全 dex 与 manifest 扫描 `ModSettings` 计数为 0。

### 13.7 设置页 3 条说明项、版本单一来源与刷新口径

- XML：`weather_settings_preference.xml` 在 `PRIVACY` 之后、末尾空 Category 之前插入 `MOD_INFO` Category，3 条 `CustomPreference`（`persistent=false`、`seslwIsResizeEnabled=true`、无业务 key、保持可聚焦以兼容表圈导航）：

| 标题 | 摘要（中文 / 英文 fallback） |
| --- | --- |
| 刷新方式 | 每 30 分钟 · 手动 / Every 30 minutes · Manual |
| 版本 | `1.1.30.60-mod.16`（中英同值） |
| 说明 | 独立联网版：不依赖手机与蓝牙。 / Standalone online mode: no phone or Bluetooth required. |

- 版本单一来源：`mod/mod-version.txt`（单行整数 `16`）→ `patch-mod16.py` 格式化为 `1.1.30.60-mod.%d`，对两个 locale 资源做正则 upsert；下一版本只改该文件并重跑补丁脚本。
- 刷新间隔：`ModConfig` 默认、`inject-config.sh REFRESH`、`local.properties`、注入产物 `config.properties` 四处统一为 30 分钟，与设置页文案一致。

### 13.8 验证边界

离线/静态 PASS：selfcheck 255 PASS/0 FAIL、schema 14/28 index + 9 alert + 13 insight、图标 59/59、keys 0 missing/extra、JVM 边界 harness 35 项 0 失败。**未启动 VM/adb、未连真机**；R-1（`supportInsightCard` 规则位二次拦截）、R-2（家长同意远端条件触发）、R-4（三星框架路径仅真机可复现）、R-7（30 分钟功耗）及表圈焦点/布局、无预警城市分支文案回退待真机按 `docs/logs/mod16-test.md` §7–§8 取证；观察项 OBS-MOD16-01/02/03 见 `docs/verify.md` §13。

## 14. mod.17：原生设置页真机闪退收敛与 MOD_INFO 运行时填充（2026-12-22）

> 证据基线：`docs/logs/mod17-reverse.md`（静态根因与复核边界）、`mod17-build.md`（补丁锚点/门禁）、`mod17-test.md`（dex/资源取证）、`mod17-verify.md`（验收矩阵）；`docs/verify.md` §14、`docs/deploy.md` mod.17 节。补丁归档 `patches/mod17-settings-crash-hardening.patch`。

### 14.1 根因校正：GalaxyStore 路径不是 FATAL 源

- `SettingsViewModel.getAppUpdateState()` 更新检查流自带 `.catch`；`SettingsStateProvider.getAppUpdateResult()` 只读本地 `SettingsQueryDataSource.getAppUpdateStatus()`。Galaxy Store 远端异常被流捕获，不构成设置页 FATAL 的必要路径。
- mod.16 的 `GalaxyStoreManager.getAvailable()=false` 保留为纵深冗余，本版不再视为主修复；主因另在 IsKidsMode 账号链（§14.2）。

### 14.2 IsKidsMode 真机账号链与强制 false

**调用链（静态证据，无真机 logcat）**：

```
SettingsViewModel$1（viewModelScope.launch，无外层 catch）
  合并流 observeUclAgreement() + 条件 isKidsMode.invoke() + observeParentConsentState()
SettingsStateProvider.invoke() / getPrivacyPolicy()
  └─ isKidsMode.invoke() 生成初始 SettingsState
X2/j（IsKidsMode 实现）
  ├─ WeatherPolicy.supportKidsMode()          全区域默认 true
  ├─ WeatherAccountManager.hasAccount()
  │    └─ SamsungAccountManager.hasAccount()   AccountManager.getAccountsByType(三星账号类型)
  │         模拟器无账号 → false 短路（不复现）；真机配对/登录 → true 继续
  ├─ getAccountCountryCode()
  └─ isChildAccount()
       SamsungAccountManager.isChildAccount()
         .catch(Exception) 仅包住 getAccountInfo()
         try 之外 → getFamilyMembers()（三星账号家庭服务/远端，行 711）
         异常（含 Error）未被 catch(Exception) 接住 → 回 X2/j.invoke → 协程未捕获 → FATAL
```

- 强制方案：`X2/j.smali` `invoke` 恒返回 `Boolean.FALSE`（字节码仅 `sget-object FALSE; return-object`），立刻切断 country/family/child 远端链。
- 连带短路：`ObserveParentConsentState` 只在 `isKidsMode==true` 时收集，强制 false 后 R-2 家长同意远端条件路径整体关闭；独立魔改手表不启用儿童模式，正常设置/隐私分支走非 kids 路径。

### 14.3 渲染兜底链路

设置页渲染路径上的其它真机专属异常点，按「单点空安全 + 外层 catch 保页面存活」分层兜底：

| 点 | 异常风险 | mod.17 兜底 |
| --- | --- | --- |
| `EulaTextProviderImpl.getEulaTitle()` | `runBlocking` 取 legalTitle；legal 表空返回 null，`setTitle` 经 `Intrinsics.checkNotNullParameter` 抛 `IllegalArgumentException` | try/catch(Throwable)，null/异常回退 `GetEulaDefaultText.getEulaTitle()` |
| `SettingsStateProvider.getUnitName()` | unit null/未知走 `when` 缺分支 → `NoWhenBranchMatchedException` | `:cond_5` 回退 metric 默认文案 `settings_units_metric_c_mm_kmh` |
| `CustomPreference.setTitle/setSummary` | 子类私有字段 null 传入抛参数校验 | null → `""` 空安全，`notifyChanged()` 保留 |
| `SettingsPrefFragment.onCreateView$lambda$2` | 主线程 Observer 回调内任一渲染项抛异常 → FATAL，无 catch | `try { renderer.invoke(state); } catch (Throwable) { ModSettingsSupport.logRenderError(t); }`，随后恒调 `ModSettingsSupport.renderModInfo(fragment)` |

- 兜底副作用：外层 catch 捕获未知异常时页面保持打开，但个别条目可能空白；不闪退。空白条目需抓 logcat 回溯定位（OBS-MOD17-01）。

### 14.4 MOD_INFO 运行时注入数据流与反射字段

- **空白根因**：`CustomPreference.getTitle()/getSummary()` 读子类私有 `title/summary`（初值 `""`）；XML `android:title/android:summary` 只写父类 `mTitle/mSummary`。官方 `SettingsPrefRenderer` 只对 `SettingsPrefKeys` 业务 key 调 `setTitle/setSummary`；无 key 条目永不被填充，且 `findPreference` 找不到。
- **mod.17 数据流**：

```
XML weather_settings_preference.xml
  MOD_INFO Category → 3 条 CustomPreference
    key=MOD_INFO_REFRESH / MOD_INFO_VERSION / MOD_INFO_ABOUT（persistent=false）
渲染回调（renderer.invoke 之后）
  └─ ModSettingsSupport.renderModInfo(fragment)
       反射 findPreference(key) → setVisible(true) → setTitle(标题串) / setSummary(摘要串)
         标题/摘要取 mod/res/values*/mod_strings.xml 与 mod_settings_version
       全程 try/catch：缺资源/反射失败仅打 ModSettings 日志，不抛
```

- 反射字段：`android:key` 用于 `findPreference` 定位；标题/摘要不经 XML 父类字段传递，而由运行时 `setTitle/setSummary` 写入子类私有字段；版本串 `mod_settings_version` 由 `mod/mod-version.txt`（=17）单一来源生成，中英同值 `1.1.30.60-mod.17`。
- 无 key 本身不是 androidx 崩溃源：`PreferenceGroup.addPreference` 不禁止 null key；save state 先判 `hasKey()`；`persistent=false` 不读写 SharedPreferences。补 key 的目的是可被运行时查找与填充。

### 14.5 验证边界

离线/静态 PASS：selfcheck 271 PASS / 0 FAIL（mod.17 新增 16 项）、schema 14/28 index + 9 alert + 13 insight、keys 0/0、icon 59/59、JVM 双城市 payload 生成成功；dexdump 复核 IsKidsMode 恒 FALSE、空安全、Eula/unit 回退、渲染 catch + `renderModInfo`、classes4 新增 `ModSettingsSupport`。**未启动 VM/adb、无 KVM、未连真机**，无真机 logcat；主因定位为静态最强证据（同时满足「模拟器无账号短路、真机配对账号必走、存在未受 catch 保护的 `getFamilyMembers`、mod.9/mod.16 共同未修」四条件）。真机判据：配对+登录三星账号态进出设置页 ≥3 次不崩、MOD_INFO 3 条文案显示、AI 洞察回归；清单见 `docs/logs/mod17-test.md` §6 与 `docs/deploy.md` mod.17 节。


## 15. mod.18 设置页导航重定向收敛（真机「点设置退回添加」根因）

### 15.1 根因链路

```
SettingsViewModel.init
  └─ userPolicyConsentRepo.observeUclAgreement()
       └─ settingsDao.observePrivacyPolicyAgreement()
            └─ Room WeatherClock / TABLE_SETTING_INFO / privacy_policy_agreement（= COL_SETTING_SHOW_USE_LOCATION_POPUP）
  └─ combine(parentConsent) → SettingsIntent.reducePpAgreement(isAgree, isWaiting)
       └─ isAgree == false → SettingsSideEffect.Nav.AddLocation
            └─ SettingsPrefFragment.observeSideEffect
                 └─ SettingsPrefNavigation.navToAddLocation()
                      └─ NavController.navigate(action_global_to_add_location)
                           └─ popUpTo(nav_graph, inclusive=true) → addlocation（官方空态「添加」页）
```

- 独立改造包用户从未走官方隐私同意流程 → 列值大概率 0；settings 表变化重发 Flow → 反复重定向。VM 旧快照值为 1，导致此前未复现。
- 更正 mod.16/17 结论：GalaxyStoreManager 与 IsKidsMode 三星账号/家庭链不是本次真机症状主因；两者作为防御性补丁保留（不改回）。

### 15.2 修复与版本可辨识

- 唯一导航执行点 `SettingsPrefNavigation.navToAddLocation()V` 改为纯 `return-void`（`.locals 0`，`# [MOD] mod.18`）。调用面仅 `SettingsPrefFragment$observeSideEffect$2`；其余导航方法不动；添加城市仍走 `ModEntry.openAddCity` / 独立 `AddCityActivity`。
- `mod/mod-version.txt=18` → `mod_settings_version=1.1.30.60-mod.18`；`apktool.yml versionCode=113060018`（`113060000 + mod` 公式，`versionName` 恒 `1.1.30.60`），`build-mod-apk.sh` 按公式断言 badging；避免旧版同 versionCode 无法辨识是否安装。`GetAppUpdateState` 只做本地版本 vs 已禁用远端信息比较，升高无副作用。
- mod.17 6 项补丁与 ModSettingsSupport 全保留，由 selfcheck 回归断言覆盖。

### 15.3 运行期验证（QEMU Wear OS）

- 复现（mod.17 + privacy=0）：设置页 `ON_RESUME` 约 2s 后 `Nav$AddLocation` → `ON_PAUSE/ON_DESTROY` → `AddLocationViewModel`，无 FATAL。
- 修复（mod.18 + privacy=0）：同日志仍出现 `Nav$AddLocation`（证明门禁仍在），但 `SettingsPrefFragment` 保持 RESUMED；连续进出 3 次 + 联网刷新后再次进入均停留设置页。
- MOD_INFO 3 条 UI 文本精确核对；`virtio_input_rotary` 表圈注入可滚动；单位子页/返回正常；测试环境使能网络后手动刷新成功，AI 洞察（type 28「天气提醒」）与其他卡片渲染正常。

### 15.4 边界

- 模拟器无三星框架/真表圈；测试网络需额外挂载私有 CA + 注入城市 prefs（夹具，不入包）。真机需复测页面停留、版本显示、表圈手感、30 分钟刷新功耗。
