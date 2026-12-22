# 天气组件模型与字段映射分析（1.1.30.60）

> 只读分析：未改代码、未编译、未提交 git。源码：`reverse/jadx/sources/`（jadx Java）、`reverse/apk/smali*/`（smali）。
> 凭据仅存于 `local.properties`（键 `qweather.api.key` / `qweather.api.host`），本文不记录其值。
> 路径简写：`JADX = reverse/jadx/sources/com/samsung/android/weather/`；行号为 jadx 文件内行号。「未确认」= 本 APK 内无定论，需联调/设备核对。

## 1. 结论速览

- 最外层报文是 **`WearMessageDto`**（三字符串字段 `msgType`/`dataType`/`value`）；天气本体是 **`WearDto`**，其 `weathers: [WearWeatherDto]` 为核心数据。证据：`WearMessageDto.java:17-19`、`WearDto.java:17-20`。
- `WearDto` 传输前 **GZIP 压缩**，接收侧 `decompress` 后再用 Moshi 解析。证据：`WearConverterKt.java:55-89,141-144,203-213`。
- 时间字段全部为 **epoch 毫秒**（非秒/非字符串）：转换代码用 `updateTime + 3600000`（1 小时毫秒）做过期偏移；本地库默认值 `System.currentTimeMillis()`。证据：`WearConverterKt.java:179-180`、`data/source/local/converter/DbToWeatherExtKt.java:224`。
- 温度在实体内为 `float`（℃ 基准）；风/湿度/气压/能见度/降水封装在 `LifeIndex` 子实体；单位由 `WearUnitsDto` 整型枚举表示。
- 图标走「**内部 code → 图标索引**」两级映射：`Condition` 有 `externalCode/internalCode/expansionCode/iconNum`；最终图标由 `WeatherIconConverter` 按 code+昼夜换算，内部 code 取值域约 **-1~28**（§6）。
- QWeather `icon`（100~999）与 App 内部 code **不是同一套编码**，必须新增映射层；本 APK 未内置 QWeather 映射表，§6.3 给临时兜底分组。

## 2. 报文封装与链路

### 2.1 监听入口

`JADX/../watch/weather/service/WeatherWearableListenerService.java:98-136`：路径 `R.string.weather_path_message` → 按 `WearMessageDto` 解析整包（L106-108）；路径 `R.string.weather_path_noti_message` → 按 `WearNotiDto` 解析（L122-125）。路径字面量编译进 `resources.arsc`，反编译资源未直接取到，**路径字面量未确认**（`R.string` 常量见 `smali/F2/e.smali:1575-1583`）。

### 2.2 消息类型常量（`JADX/wear/service/WeatherWearConstant.java`）

| 常量组 | 取值 | 证据 |
| --- | --- | --- |
| `MessageType` | `REQUEST`、`SET` | L97-98 |
| `DataType` | `weather_message_fetch/refresh/detail/locations/settings/standalone/remote/mobile_condition/ping/error/...`（21 个，L19-39） | L19-39 |
| `MapKey` | `weather_dto`、`weather_noti_dto` | L77-78 |
| `NotificationTypeValue` | `NONE=0, ADD=1, REMOVE=2, ADD_FORECAST_CHANGE=3, REMOVE_FORECAST_CHANGE=4` | L114-130 |

> `msgType` 对应 `MessageType`，`dataType` 对应 `DataType`；哪条 `dataType` 携带 `WearDto` 由手机端发送逻辑决定（本手表 APK 仅见接收/总线分发），**发送侧赋值未确认**。

### 2.3 压缩与反序列化

- `compress(String)`：UTF-8 → `GZIPOutputStream` 字节（`WearConverterKt.java:55-75`）；`decompress(byte[])`：`GZIPInputStream` → UTF-8 串（L77-89）。
- `toWearDto(byte[])`：`decompress` 后 `moshi.fromJson(WearDto.class)`；异常时返回全默认空 `WearDto`（L141-159）。
- 实体互转：`toWearWeatherDto(Weather)` 拷贝各观测列表；`toWeather(WearWeatherDto)` 回填 `expireTime`（L170-201）。

## 3. DTO 层字段清单（`JADX/wear/service/model/`）

> 可空性依据 Moshi 适配器：抛 `f.m(...)`=非空；`nullableXxxAdapter`=可空。

### 3.1 `WearMessageDto`（外层信封）

证据：`WearMessageDto.java:17-28`；适配器 `WearMessageDtoJsonAdapter.java:25,101-106`。

| JSON 字段 | 类型 | 可空 | 说明 |
| --- | --- | --- | --- |
| `msgType` | String | 非空 | 消息类型（`REQUEST`/`SET`） |
| `dataType` | String | 非空 | 数据类型（`DataType` 之一） |
| `value` | String | 非空 | 载荷；天气场景为 GZIP 后的 `WearDto` JSON（§2.3） |

### 3.2 `WearDto`（天气总包）

证据：`WearDto.java:17-20,107-113`；适配器 `WearDtoJsonAdapter.java:31,103-110`。

| JSON 字段 | 类型 | 可空 | 说明 |
| --- | --- | --- | --- |
| `weathers` | `List<WearWeatherDto>` | 非空 | 各地点天气列表（单地点长度 1） |
| `settings` | `WearSettingsDto` | 可空 | 设备/单位/协议设置 |
| `profile` | `WearProfileDto` | 可空 | 设备能力与机型信息 |
| `timeStamp` | long | 非空 | 报文时间戳，epoch 毫秒 |

### 3.3 `WearWeatherDto`（单地点天气）

证据：`WearWeatherDto.java:25-33,35-54`；适配器 `WearWeatherDtoJsonAdapter.java:40,181-198`。

| JSON 字段 | 类型 | 可空 | 说明 |
| --- | --- | --- | --- |
| `location` | `Location` | 非空 | 地点（§4.1） |
| `currentObservation` | `CurrentObservation` | 非空 | 当前观测（§4.2） |
| `hasIdx` | String | 非空 | 是否含生活指数；缺省 `"1"`（L230） |
| `providerName` | String | 非空 | 数据提供方；缺省 `"TWC"`（同上） |
| `hourlyObservations` | `List<HourlyObservation>` | 非空 | 逐小时预报 |
| `dailyObservations` | `List<DailyObservation>` | 非空 | 逐日预报 |
| `insightContentDtos` | `List<WearInsightContentDto>` | 非空 | 洞察卡片（可空数组） |
| `alerts` | `List<Alert>` | 非空 | 气象预警（无则空数组） |
| `forecastChange` | `ForecastChange` | 非空 | 天气转折（无则默认空对象） |

### 3.4 `WearSettingsDto`（设置）

证据：`WearSettingsDto.java:19-33`；适配器 `WearSettingsDtoJsonAdapter.java:30`。

| JSON 字段 | 类型 | 可空 | 说明 / 缺省 |
| --- | --- | --- | --- |
| `cpType` | String | 非空 | 提供方类型；缺省 `"TWC"`（L223） |
| `tempScale` | int | 非空 | 温度单位枚举（§5.1）；缺省摄氏 |
| `autoRefresh` | int | 非空 | 刷新档位；缺省 `2` |
| `ppAgreement` / `locatingSucceed` / `networkChargingAgreement` / `mobileNetworkAgreement` / `wlanNetworkAgreement` | int | 非空 | 协议/定位/网络状态位；缺省 `0` |
| `favoriteLocation` | String | 可空 | 收藏地点；缺省 `""` |
| `isRemote` | boolean | 非空 | 远程模式；缺省 `true` |
| `nextAutoRefresh` | long | 非空 | 下次刷新时间，epoch 毫秒；缺省 `0` |
| `supportAutoRefresh` | int | 非空 | 支持自动刷新；缺省 `0` |
| `units` | `WearUnitsDto` | 可空 | 单位明细（§3.5） |

### 3.5 `WearUnitsDto`（单位明细，全 int 枚举）

证据：`WearUnitsDto.java:26-34,157-167`；适配器 `WearUnitsDtoJsonAdapter.java:25`；缺省组合 L170。

| JSON 字段 | 枚举类 | 取值（§5.1） |
| --- | --- | --- |
| `unitType` | `StandardUnitType` | 英制/公制/公制 SI/混合 |
| `tempScale` | `TempUnits` | 华氏/摄氏 |
| `windSpeedUnit` | `SpeedUnits` | km/h、mph、m/s、风级 |
| `visibilityUnit` | `DistanceUnits` | km / mile |
| `pressureUnit` | `PressureUnits` | mb / inHg / hPa |
| `humidityUnit` | `HumidityUnits` | % / g/m³ |
| `airPollutantUnit` | `AirPollutantUnits` | µg/m³、mg/L、ppm、mg/m³、ppb |
| `probabilityUnit` | `ProbUnits` | % |
| `precipitationAmountUnit` | `AmountUnits` | mm / in / cm |

### 3.6 `WearProfileDto`（机型能力）

证据：`WearProfileDto.java:19-35`；适配器 `WearProfileDtoJsonAdapter.java:27`。

| JSON 字段 | 类型 | 可空 | 说明 |
| --- | --- | --- | --- |
| `oneUiVersion` / `firstApiLevel` / `ppVersion` | int | 非空 | One UI 版本 / 初始 API 级别 / 组件版本号 |
| `countryCode` / `salesCode` | String | 适配器可空* | 国家码 / 销售码；构造有非空断言但适配器未报错，兜底对象传 `null`（`WearConverterKt.java:158`），样例给空串 |
| `contentRuleDto` | `ContentRuleDto` | 可空 | 功能开关规则（`nullableContentRuleDtoAdapter`） |

### 3.7 `WearNotiDto`（通知报文）

证据：`WearNotiDto.java:18-25,147`；适配器 `WearNotiDtoJsonAdapter.java:28`；`type` 键 = `KEY.TYPE="type"`（`JADX/account/parentalcare/KEY.java:26`）。

| JSON 字段 | 类型 | 说明 |
| --- | --- | --- |
| `type` | int | 通知类型（`NotificationTypeValue`，§2.2） |
| `currentTempStr` / `dailyMinTempStr` / `dailyMaxTempStr` | String | 当前/当日最低/最高温文案（已带单位） |
| `cityName` | String | 城市名 |
| `contentTitle` / `contentText` | String | 通知标题 / 正文 |
| `duration` | long | 时长（单位未确认，暂按毫秒） |

### 3.8 `WearInsightContentDto`（洞察卡片）

> 挂载点：`insightContentDtos` **不在** `WearDto` 顶层；它挂在每个 `WearWeatherDto`（§3.3 第 7 个字段）上，类型 `List<WearInsightContentDto>`，可空数组。`WearDto` 顶层仅 `weathers/settings/profile/timeStamp`。

证据：`WearInsightContentDto.java:18-29,219`；适配器 `WearInsightContentDtoJsonAdapter.java:66-153`。

| # | JSON key | 类型 | 合成默认值 | 显式 JSON `null` | 说明 / 域映射 |
| --- | --- | --- | --- | --- | --- |
| 1 | `insightType` | int | `0` | 抛 `JsonDataException` | 决定 `additionalInfoJson` 解析类；mod.16 固定 `28` |
| 2 | `order` | int | `0` | 抛异常 | 回读按它升序；mod.16 `0` |
| 3 | `showNotification` | boolean | `false` | 抛异常 | 通知位；mod.16 `false` |
| 4 | `showWidget` | boolean | `false` | 抛异常 | 桌面卡位；mod.16 `false` |
| 5 | `showDetail` | boolean | `false` | 抛异常 | **详情页过滤项**，必须 `true` |
| 6 | `showDefault` | boolean | `false` | 抛异常 | mod.16 `false` |
| 7 | `title` | String | `""` | 抛异常 | `Card.title`，非空非空白 |
| 8 | `content` | String | `""` | 抛异常 | `Card.content`，非空 |
| 9 | `shortContent` | String | `""` | 抛异常 | `Card.shortContent` |
| 10 | `defaultContent` | String | `""` | 抛异常 | `Card.defaultContent` |
| 11 | `url` | String | `""` | 抛异常 | `Card.url`；28 型忽略（`Uri.EMPTY`） |
| 12 | `timeDescription` | String | `""` | 抛异常 | `Card.timeDescription` |
| 13 | `additionalInfoJson` | String | `""` | 抛异常 | `Card.additionalInfo`；28 型恒 `EmptyAdditionalInfo` |

- 缺字段走 Kotlin 合成默认值（int=0、boolean=false、String=`""`）；**任何字段显式写 JSON `null` 适配器逐字段抛 `JsonDataException`**，拼装时缺省给 `""`，不得写 null。
- **28 型回读链路**：DTO → `WearConverterKt.toInsightContent/toCard` → `Weather.insightContent` → `WeatherToDbExtKt.toInsightEntity`（14 列 `InsightContentEntity`，`key=locationKey`）→ `DbToWeatherExtKt.toInsightContent`（按 `order` 升序回 domain）。`getParseClass(28)` 命中 `default → EmptyAdditionalInfo.class`，`additionalInfoJson=""` 落库/回读均不解析附加 JSON；实体按 `locationKey` 隔离，多城市不串条。
- 展示侧：`DetailInsightCardStateProvider` 过滤 `showDetail=true` 且 `!isExpired`；28 型 `isExpired` 恒 false，固定走 `toAIInsight`，只读 `title/content`，`url`/`additionalInfo` 不参与渲染。mod.16 另用 smali 补丁绕过 provider.invoke 的 `isChina()` 区域门禁（保留 `isEmpty()` 空数据门禁），详见 `docs/design.md` §13.4。
- 备注：原生设置页 3 条说明项（刷新方式/版本/说明）与 `mod_settings_version` 版本串是设置 XML 与字符串资源（`mod/res/values*/mod_strings.xml`），**不是**天气 DTO 字段，不在本模型登记。
- mod.17 仅改设置页运行时（IsKidsMode/渲染兜底/`ModSettingsSupport` 反射填充）与版本串资源，**未改** WearDto/WearWeatherDto schema 与任何 DTO 字段；§3.8 的 13 字段契约与 mod.16 口径一致。

### 3.9 `ContentRuleDto`（功能开关规则）

证据：`ContentRuleDto.java:21-60`；适配器 `ContentRuleDtoJsonAdapter.java:26`；与领域实体互转见 `WearProfileDtoKt.java`。

- 开关（boolean）：`currentWeather, dailyWeather, supportAlert, supportHourly, supportPrecipitation, supportInsightCard, supportLifeStyle, supportAQI, supportPM10, supportPM25, supportHumidity, supportUV, supportPress, supportVisibility, supportDewPoint, supportWind, supportSunCycle, supportMoonCycle, supportRadar, supportTodayStories, supportNews, supportVideo, supportSmartThings, supportInsightTips, cpLogo, supportWebLink, supportMapSearch, supportThemeArea, supportDNS, supportBreakingNews, supportNotificationPrecipitation/UV/AQI/HeavySnow/HeavyRain/HeavyThunderstorm/Hot/Fog/StrongWind`。
- 排序串：`singleLineOrder`、`doubleLineOrder`（String）。

### 3.10 `MobileConditionDto`（手机侧网络/定位条件）

证据：`MobileConditionDto.java:16-22`；适配器 `MobileConditionDtoJsonAdapter.java:26`。

- boolean：`mobileNetworkAvailable, mobileNetworkPermission, mobileLocationAvailable, mobileLocationPermission, mobilePermissionNotice, accessBackgroundLocation`；int：`ppAgreement`。

## 4. domain 天气实体（`JADX/domain/entity/weather/`）

### 4.1 `Location`（地点）

证据：`Location.java:21-37`；适配器 `LocationJsonAdapter.java:29`；`id` 键来自 `Name.MARK="id"`（`org/simpleframework/xml/strategy/Name.java:7`）。

| JSON 字段 | 类型 | 说明 |
| --- | --- | --- |
| `priority` | int | 排序优先级 |
| `key` | String | 地点键；当前 `cityId:current`、代表 `cityId:represent`（`LocationKt.java`） |
| `id` | String | 地点 ID |
| `latitude` / `longitude` | String | 经纬度（字符串，非数值） |
| `cityName` | String | 城市名 |
| `stateName` / `stateCode` | String | 省/州名与码 |
| `countryName` / `countryCode` | String | 国家名与码 |
| `oldKey` / `postalCode` | String | 旧地点键 / 邮编 |
| `isDisputedArea` | boolean | 是否争议地区 |
| `updateTime` | long | 更新时间，epoch 毫秒 |
| `shortAddress` / `label` / `labelType` | String | 短地址 / 展示标签 / 标签类型 |

### 4.2 `CurrentObservation` / `HourlyObservation` / `DailyObservation`

证据：`CurrentObservation.java:16-18`、`HourlyObservation.java:15-17`、`DailyObservation.java:15-18`；适配器均在各 `*JsonAdapter.java:27`。

| 实体 | JSON 字段 | 类型 | 说明 |
| --- | --- | --- | --- |
| Current / Hourly | `condition` | `Condition` | 天气现象与数值（§4.3） |
| Current / Hourly | `time` | `ForecastTime` | 时间/日出日落（§4.4） |
| Current / Hourly | `webUrl` | String | 详情链接 |
| Daily | `dayCondition` / `nightCondition` | `Condition` | 白天 / 夜间天气 |
| Daily | `time` / `webUrl` | `ForecastTime` / String | 当日时间 / 详情链接 |

### 4.3 `Condition`（天气现象 + 数值核心）

证据：`Condition.java:24-39,318-341`；适配器 `ConditionJsonAdapter.java:34`。

| JSON 字段 | 类型 | 单位 / 说明 |
| --- | --- | --- |
| `externalCode` | int | 外部 CP 编码（兜底可放 QWeather icon 数值） |
| `internalCode` | int | 内部天气编码（图标换算主依据，§6） |
| `expansionCode` | int | 扩展编码；`-1`=无效（`ConditionKt.getCode`） |
| `iconNum` | int | 图标序号；缺省 `-1` |
| `temp` / `feelsLikeTemp` | float | 气温 / 体感温度（℃） |
| `maxTemp` / `minTemp` | float | 最高 / 最低温（℃）；缺省 `999.0` |
| `yesterdayMaxTemp` / `yesterdayMinTemp` | float | 昨日最高 / 最低温；缺省 `999.0` |
| `weatherText` / `narrative` | String | 天气现象文案 / 描述长文案 |
| `indexList` | `List<Index>` | 附加指数列表。**mod.12 起 current 含 5 条日月：13 日出 / 14 日落 / 55 月升 / 56 月落 / 57 月相**；**mod.15 起扩展为 14 条**，追加生活指数 1/27/18/59/58/24 与空气 26/16/17（顺序见 §4.3.2、语义见 `docs/design.md` §12.2）；hourly / daily 仍为空数组 |
| `lifeIndex` | `LifeIndex` | 风/湿度/气压/UV/能见度/露点/降水（§4.5） |
| `celestialInfo` | `CelestialInfo` | 日出日落 / 月出月落 / 月相（§4.6） |
| `airPollution` | `AirPollution` | AQI / PM10 / PM2.5（§4.7） |

> 无效温度哨兵 `999.0f`（`Condition.java:352-357`；常量 `ConditionKt.DEFAULT_TEMP=999`）。

#### 4.3.1 `Index` 的 11 个字段**全部非空**（mod.14 真机 bug 的根因）

证据：`domain/entity/weather/IndexJsonAdapter.java`（`fromJson` 分支 + `toJson`）+ `Index` 构造器 11 参全为非空类型。

| 字段 | 适配器类型 | 可空 | JSON null 的后果 |
| --- | --- | --- | --- |
| `type` / `category` / `level` / `priority` / `unitType` / `extra` | int | 否 | `JsonDataException: <name> cannot be null` |
| `levelText` / `webUrl` / `unit` / `description` | String（**无 `nullSafe()`**） | 否 | 同上 |
| `value` | float | 否 | 同上 |

失败链路（真机「添加城市提示网络问题」）：

```
indexList 里出现 unit=null / description=null
  → IndexJsonAdapter.fromJson 抛 JsonDataException('unit cannot be null')
  → WearConverterKt.toWearDto 捕获所有异常，返回「空 weathers」的 WearDto（不返回 null）
  → ModUpdater.refreshCities: 'empty weathers, abort round' → 返回 false
  → AddCityActivity.addCity 把 ADD_FAILED 统一映射成 message_couldnt_add_cities
  → 手表显示「Couldn't add city. Connect to network and try again.」（其实网络正常）
```

连带影响：mod.12 上线 `indexList` 后，**所有**刷新（后台闹钟 / 前台手动）都在解析阶段被丢弃，DB 停在 12/11，于是 mod.12 的日月卡片、图标校准与 mod.13 的前台刷新全都"看起来没生效"。

约束：**任何写给 `indexList` 的字段都不要用 `JSONObject.NULL`**，缺值一律给 `""`（字符串）或 `0`（数值）。整个 `WearDto` 里允许 null 的只有 `settings` / `profile`（两者在官方 schema 中可空）。

门禁：
- `scripts/mod/check-index-schema.py`：对 JVM 生成的单城市/双城市 payload 逐个 `indexList` 元素校验 11 键齐全、类型正确、字符串非 null，并要求 current 观测含 13/14/55/56/57。
- `selfcheck.py` 的 `mod14_checks()`：禁止 `index()` 内出现 `JSONObject.NULL`，且只允许 `settings`/`profile` 两处 `put(..., JSONObject.NULL)`。

#### 4.3.2 mod.15 落库列与读侧换算（`IndexEntity` / `DbToIndex`）

证据：`WeatherToDbExtKt.toIndexEntity`、`IndexEntity`、`DbToIndex`、`GetStorageUnits`（行号见 `docs/logs/mod15-reverse.md` §4–§5）。

- **JSON 11 字段**（`IndexJsonAdapter`）：`type/category/level/levelText/value/priority/webUrl/unit/unitType/extra/description`；字段显式为 JSON null 会抛异常，缺失走 Kotlin 默认值（字符串 `""`、数值 `0/0f`）。mod 写 payload 一律显式给值。
- **落库 `IndexEntity` 11 列**：`key, type, text(=levelText), value(Float), priority, level, url(=webUrl), category, extra, description, unit(Integer)`。`Index.unit`（字符串）与 `unitType`（int）**不入库**：`unit` 列是 Integer 且 `toIndexEntity` 固定传 `null`，表无 unitType 列。
- **读侧 `DbToIndex`**（入参 `List<Index>, displayUnits, storageUnits`）按 type 换算并改写 unitType：
  - 24 能见度：距离换算 + `setUnitType(display.visibility)`；58 气压：压力换算 + 显示单位；59 露点：仅温度换算、**不写 unitType**；18 风：速度换算 + 显示风速单位；16/17 PM：固定 `UGM3=0`、不换算浓度；27 湿度：固定 `PERCENT=0`、不换算数值。
  - 1/26/13/14/55/56/57 等无换算、无 unitType 改写；type=0 与 switch 默认才置 `PERCENT`（以 smali 为准，勿信 jadx 缩进）。
- **存储口径**：固定 `providerName="TWC"`、国内公制存储为 °C / km/h / km / mbar(=hPa) / % / µg/m³；QWeather `now` 原生同口径，写入不换算，metric→metric 读侧恒等；用户切英制时由读侧换算，写入侧不得预转。
- **失败省略**：空气接口失败/无 cn-mee 时不追加 26/16/17（不写 0）；DB 回读缺这些 type 时 `AirPollution` 保持默认 `999.0f` 而被卡片判空隐藏。嵌套 `condition.airPollution` 不持久化；内存直转路径残留 0 的风险见 `docs/verify.md` §12 OBS-MOD15-01。

### 4.4 `ForecastTime`（时间对象，epoch 毫秒）

证据：`ForecastTime.java:24-35`；适配器 `ForecastTimeJsonAdapter.java:28`。

| JSON 字段 | 类型 | 单位 / 说明 |
| --- | --- | --- |
| `epochTime` | long | 观测/预报时刻，epoch 毫秒 |
| `timeZone` / `ianaTimeZone` | String | 偏移串（`+08:00`）/ IANA 时区（`Asia/Shanghai`） |
| `isDST` | boolean | 是否夏令时 |
| `sunRiseTime` / `sunSetTime` | long | 日出 / 日落，epoch 毫秒 |
| `moonRiseTime` / `moonSetTime` | long | 月出 / 月落，epoch 毫秒 |
| `updateTime` / `publishTime` | long | 更新 / 发布时间，epoch 毫秒 |
| `expireTime` | long | 过期时间，epoch 毫秒；`0`=未设置（接收侧回填，`WearConverterKt.java:179-198`） |
| `isDayOrNight` | int | `1`=昼，`2`=夜，`3`=未知（`ForecastTimeKt.checkDayOrNight`） |
| `arcticNightType` | int | 极昼/极夜类型（对应 `ArcticType`，§5.3） |

### 4.5 `LifeIndex`（生活指数聚合）

证据：`LifeIndex.java:15-21`；适配器 `LifeIndexJsonAdapter.java:31`。

| JSON 字段 | 实体 | 关键字段（类型 / 单位） | 证据 |
| --- | --- | --- | --- |
| `wind` | `Wind` | `speed` float（风速，单位随 `windSpeedUnit`）、`direction` String（风向文案）、`directionIcon/icon` int、`phrase/title/description/url` String | `Wind.java:18-25`；适配器 L27 |
| `humidity` / `dewPoint` | `Humidity` / `DewPoint` | `value` float（湿度 % / 露点 ℃）；`icon/title/phrase/description/url` | `Humidity.java:18-23`、`DewPoint.java:17-22` |
| `pressure` / `visibility` | `Pressure` / `Visibility` | `value` float（气压 hPa / 能见度 km，基准） | `Pressure.java:17-22`、`Visibility.java:17-22` |
| `precipitation` | `PrecipitationIndex` | `probability` float（降水概率 %）、`amount` float（降水量 mm）、`type` int、`epochTime` long、`probabilityPhrase/amountPhrase/title/timeZone/url` | `PrecipitationIndex.java:19-27`；适配器 L29 |
| `uv` | `UV` | `value` float、`level/levelRange` int、`valuePhrase/levelPhrase/title/description/url`、`icon` int | `UV.java:20-28` |

### 4.6 `CelestialInfo` / 日月子实体

证据：`CelestialInfo.java:14-15`；适配器 L26。

- `sunIndex: SunIndex`：`sunrise: Sunrise`、`sunset: Sunset`、`civilDawn/Dusk`、`nauticalDawn/Dusk`、`astronomicalDawn/Dusk`（long 毫秒）。`Sunrise/Sunset`：`epochTime` long、`title/phrase/url` String、`arcticType: ArcticType`（`SunIndex.java:17-24`、`Sunrise.java:17-21`）。
- `moonIndex: MoonIndex`：`moonrise: Moonrise`、`moonset: Moonset`、`phase: MoonPhase`。`MoonPhase`：`code` int、`moonProgress` float、`phrase/url` String（`MoonIndex.java:15-17`、`MoonPhase.java:16-19`）。


> **mod.12 注意（真机 bug）**：DTO 里的 `celestialInfo` 在 DB→UI 会被 `DbToCelestialInfo` 覆盖——它遍历 `condition.indexList`，只有找到 `type=13/14` 才 `setSunIndex/setSunset`，`55/56/57` 才 `setMoonIndex`，并用 `ForecastTime` 的 `sunRiseTime/sunSetTime/moonRiseTime/moonSetTime` 作时间。因此 `celestialInfo` 只是「兜底占位」，**真正生效的是 indexList + ForecastTime**；缺 indexList 时 `SunIndex` 保持默认（epoch=0），详情页「24 小时日光」卡片判定 `WHITE_NIGHT` 只画弧线。
>
> 当前实现（`WearDtoBuilder.solarIndexList`）：日/月升落 `levelText` 填 QWeather 原文 `HH:mm`、`value` 填 epoch 毫秒的 float；月相 `57` 的 `level = moonPhaseIcon - 799`（钳到 1~8，异常回 8）、`levelText = moonPhase`、`value = -1`（月光率未知，官方 `getPhaseProgress` 走码值兜底）。
### 4.7 `AirPollution` / `AQI`

证据：`AirPollution.java:14-16`；适配器 L25。`aqi/pm10/pm25` 均为 `AQI`：`value` float、`maxValue/level/levelRange` int、`category/levelText/valueText/phrase/title/url` String、`icon` int（`AQI.java:20-29`；`AQIJsonAdapter.java:27`）。

> **mod.15 口径**：空气卡片数据走 `indexList` 的 26/16/17（`DbToAirPollution` → `GetAQI`），而非嵌套 `airPollution` 字段；`AQI.level` 由数据源给出（CN 为 HJ 633-2012 的 1..6），转换器不自行判级。CN 官方策略 `DetailAirIndexCardStateProvider` 只添加 AQI 与 PM2.5（`supportPM10=false`），PM10 即使写入也不渲染（OBS-MOD15-02）。空气接口失败时省略 26/16/17，不写 `value=0` 占位；Room 不持久化嵌套 `airPollution`，DB 回读默认 `999.0f` 被隐藏（内存直转残留 0 的观察项 OBS-MOD15-01 见 `docs/verify.md` §12）。

### 4.8 `Alert`（气象预警）

证据：`Alert.java:18-26`；适配器 L27。

| JSON 字段 | 类型 | 说明 |
| --- | --- | --- |
| `detailKey` / `eventDescription` / `linkURL` / `phenomena` / `significance` | String | 详情键 / 事件描述 / 链接 / 现象类别 / 预警意义 |
| `severityCode` | int | 严重程度码（取值表未确认） |
| `expireTime` | long | 过期时间，epoch 毫秒 |
| `issueTime` / `issueTimeZone` | String | 发布时间（格式未确认）/ 发布时区 |

> **mod.15 映射（QWeather v1 `weatheralert`，详见 `docs/design.md` §12.4）**：9 键齐全且字符串不可为 null（`Alert` 主构造非空检查；缺字段走合成默认 `""`/`0`/`0L`，显式 JSON null 会抛异常）。
>
> | 字段 | v1 来源 / 规则 |
> | --- | --- |
> | `detailKey` | `id`；缺失回退 `eventType.code + issuedTime` |
> | `eventDescription` | `description`，空回退 `headline` |
> | `severityCode` | mod 自定义字符串映射 `unknown=0/minor=1/moderate=2/severe=3/extreme=4`；severity 缺失按 `color.code` blue/yellow/orange/red=1/2/3/4 兜底（**非官方映射**，app 内未检索到字符串→int 表，真机核对颜色/排序） |
> | `expireTime` | `expireTime` ISO8601 UTC → epoch ms；解析失败 `0L` |
> | `issueTime` / `issueTimeZone` | 原始 `issuedTime` 串 / 固定 `"UTC"` |
> | `linkURL` | v1 无 URL 字段，固定 `""` |
> | `phenomena` | `eventType.name`（回退 `headline`）；**不入库**（`AlertEntity` 仅 8 列，无此列），DB 回读为 `""` |
> | `significance` | `severity` 原文；同样**不入库** |
>
> 空结果（`metadata.zeroResult=true` 或 `alerts=[]`）写空数组，不构造占位 Alert；`urgency/certainty` 可能为 null，不映射。

### 4.9 `ForecastChange`（天气转折）

证据：`ForecastChange.java:18-22`；适配器 L27。`uuid` String、`code` int（直接作为图标码，`WeatherIconProviderKt.toIcon(ForecastChange,...)`）、`title/description` String、`expireTime` long（epoch 毫秒）。

## 5. 枚举与常量取值

### 5.1 单位枚举整型值（`JADX/api/unit/`）

| 枚举 | 取值（`getValue()`） | 证据 |
| --- | --- | --- |
| `TempUnits` | `FAHRENHEIT=0`，`CELSIUS=1` | `TempUnits.java:16,37` |
| `SpeedUnits` | `KMH=0`，`MPH=1`，`MS=2`，`GRADE=3` | `SpeedUnits.java:16,37,58,79` |
| `DistanceUnits` | `KM=0`，`MI=1` | `DistanceUnits.java:16,37` |
| `PressureUnits` | `MB=0`，`IN=1`，`HPA=2` | `PressureUnits.java:16,37,58` |
| `HumidityUnits` | `PERCENT=0`，`GM3=1` | `HumidityUnits.java:16,37` |
| `AirPollutantUnits` | `UGM3=0`，`MGL=1`，`PPM=2`，`MGM3=3`，`PPB=4` | `AirPollutantUnits.java:16,33,58,79` |
| `ProbUnits` | `PERCENT=0` | `ProbUnits.java:16` |
| `AmountUnits` | `MM=0`，`IN=1`，`CM=2` | `AmountUnits.java:16,37,58` |
| `StandardUnitType` | `IMPERIAL=0`，`METRIC=1`，`METRIC_SI=2`，`HYBRID=3` | `StandardUnitType.java:16,37,58,79` |

`WearUnitsDto` 公制缺省：`unitType=METRIC(1)`、`tempScale=CELSIUS(1)`、`windSpeedUnit=MS(2)`、`visibilityUnit=KM(0)`、`pressureUnit=HPA(2)`、`humidityUnit=PERCENT(0)`、`airPollutantUnit=UGM3(0)`、`probabilityUnit=PERCENT(0)`、`precipitationAmountUnit=MM(0)`（`WearUnitsDto.java:170`）。

### 5.2 昼夜与极区类型

- `isDayOrNight`：`1` 昼 / `2` 夜 / `3` 未知；`isDay()` 在日出日落为 0 时按昼处理（`ForecastTimeKt.java`、`WeatherIconProviderKt.java`）。`ArcticType`：`NORMAL(0)`、`WHITE_NIGHT(1)`、`POLAR_NIGHT(2)`，Moshi 按枚举常量名序列化为字符串（`ArcticType.java`；`SunriseJsonAdapter.java:32`）。

## 6. 天气图标编码：现状与 QWeather 映射思路

### 6.1 内部编码的产生与消费

- 取码规则：`ConditionKt.getCode` —— `expansionCode != -1` 时用 `expansionCode`，否则用 `internalCode`。
- 图标换算：`WeatherIconConverter.INSTANCE.getIcon(code, isDay)` 先查静态表 `table`（code→图标索引），夜间再对特定索引做昼夜替换。证据：`WeatherIconConverter.java:12,18-45`。
- 静态表键域（code）：`-1,0,1,...,28`；表值为图标索引（0~29）。`iconNum` 由 `AssignIconNum` 用例组装阶段赋值（`domain/usecase/AssignIconNum.java`）。

### 6.2 未确认项

- 本 APK 是手表端服务/展示层，原始 CP 报文 → `internalCode/externalCode` 的解析在手机端适配层，**不在本仓库**；code `0~28` 各自对应的天气现象在本 APK 内**未确认**，需反查手机端天气库或设备对照图标资源。
- 图标资源名→索引的最终绑定在 `WeatherIconProvider` 实现类（接口 `ui/common/resource/WeatherIconProvider.java:8`）；jadx 只见接口与动画实现 `impl/AnimIconProvider.java`，完整 drawable 绑定表**未确认**。

### 6.3 QWeather icon → 内部 code（mod.12 已设备校准）

> 真机回归（2026-12-14）发现的 bug：`305/306`（小雨/中雨）被映射到 `internalCode 10`，而官方 `WeatherIconConverter.table` 把 `10` 映射到图标索引 `11`、`AnimIconProvider.animation_white[11] = white/light_snow.json`，于是**降雨显示成雪花**（用户照片：周三 17°/13°、周四 20°/13°、周五 20°/14°、周六 15°/8° 全是雪花）。
>
> 校准方法（反推，不是猜）：
> 1. `WeatherIconConverter.table`：`internalCode → 图标索引`（`reverse/jadx/.../domain/resource/WeatherIconConverter.java:23`）；
> 2. `AnimIconProvider.animation_white`：`图标索引 → 动画资源`（`.../ui/common/resource/impl/AnimIconProvider.java:53`）；
> 3. 按索引语义（`0 sunny / 2 partly_cloud / 4 cloudy / 5 fog / 6 rain / 7 shower / 8 partly_sunny_with_shower / 9 thunderstorm / 11 light_snow / 13 snow / 15 ice / 16 hot / 17 cold / 19 rain_and_thunder / 20 heavy_rain / 21 sand_storm / 25 mostly_cloudy / 26 mostly_cloudy_night / 27 heavy_snow / 28 rain_and_sleet / 29 hail`）给每个 QWeather icon 选最贴近的动画，再反查 `internalCode`。
>
> 断言脚本：`bash scripts/mod/test-icon-map.sh`（59 条全量用例，含 `305→4`、`306→4`、`104→25`）。

| QWeather icon | 天气 | internalCode | 渲染动画 | 备注 |
| --- | --- | --- | --- | --- |
| `100, 150` | 晴 | `0` | `sunny` | 夜间由 `ForecastTime.isDayOrNight` 转 `clear` |
| `102, 103, 152, 153` | 少云 / 晴间多云 | `1` | `partly_cloud` | — |
| `101, 151` | 多云 | `2` | `cloudy` | — |
| `104` | 阴 | `25` | `mostly_cloudy` | mod.11 曾错用 `4`（→ 索引 6 rain） |
| `305, 306, 309, 399` | 小雨 / 中雨 / 毛毛雨 / 雨 | `4` | `rain` | **本次真机 bug 修复点**（原 `10` → 小雪） |
| `300, 301` | 阵雨 | `5` | `shower` | — |
| `302, 303` | 雷阵雨 | `8` | `thunderstorm` | 原 `12`（→ 索引 12 阵雪） |
| `304` | 雷阵雨伴冰雹 | `27` | `hail` | 原 `12` |
| `307, 308, 310~312, 314~318` | 大雨 / 暴雨级 | `21` | `heavy_rain` | 原 `11`（→ 小雪） |
| `313` | 冻雨 | `16` | `ice` | 原 `11` |
| `400, 407, 408` | 小雪 / 阵雪 / 小到中雪 | `10` | `light_snow` | — |
| `401, 409, 499` | 中雪 / 中到大雪 / 雪 | `13` | `snow` | 原 `15`（→ 雨夹雪） |
| `402, 403, 410` | 大雪 / 暴雪 / 大到暴雪 | `28` | `heavy_snow` | 原 `16`（→ 冻雨） |
| `404, 405` | 雨夹雪 / 雨雪 | `15` | `rain_and_snow` | 原 `17`（→ hot） |
| `406` | 阵雨夹雪 | `26` | `rain_and_sleet` | 原 `17` |
| `500, 501, 509, 510, 514, 515` | 雾 / 浓雾 / 大雾 | `3` | `fog` | — |
| `502, 511, 512, 513` | 霾（各强度） | `3` | `fog` | 官方无独立霾图标，取雾 |
| `503, 504, 507, 508` | 扬沙 / 浮尘 / 沙尘暴 / 强沙尘暴 | `22` | `sand_storm` | 原 `20`（→ 雷雨） |
| `900` | 热 | `17` | `hot` | 原未覆盖 |
| `901` | 冷 | `18` | `cold` | 原未覆盖 |
| 其它 | 未知 | `-1` | 默认 | 官方 `table` 里 `-1 → 0`（晴） |

> `externalCode` 始终保留 QWeather 原始 `icon`，便于回溯；`iconNum` 仍为 `-1`，由官方按 `internalCode` 查表。

## 7. QWeather → WearDto/WearWeatherDto 字段映射

### 7.1 单位换算总则

| 量 | QWeather 原始单位 | App 实体单位 | 换算/处理 |
| --- | --- | --- | --- |
| 温度 | 字符串 ℃（`temp/feelsLike/tempMax/tempMin/dew`） | `float` ℃ | 直接 `parseFloat`；无效填 `999.0f` 哨兵 |
| 风速 | `windSpeed`，km/h | `Wind.speed` float | 公制 km/h 直填；若 `windSpeedUnit=MS(2)` 需 ÷3.6 转 m/s（目标单位以手表设置为准，未确认） |
| 风向 | `windDir` 中文文案、`wind360` 角度 | `Wind.levelText`（罗盘码）、`description`（中文风向） | mod.15 起 `levelText` 输出 `E/N/S/W/NE/NW/SE/SW/NO`（`wind360` 优先、16 方位四舍五入；0/无风→`NO`；无角度时中文映射 8 方位；无法解析给 `""`）；官方图标仅核验 8 方位+NO，中间码图标待真机确认 |
| 风力 | `windScale`（`"2"` 或 `"1-3"` 区间串） | 无独立数值字段 | 可记入 `Wind.phrase`；风级→速度换算未确认 |
| 湿度 | 字符串 %（`humidity`） | `Humidity.value` float | 直填数值 |
| 气压 | 字符串 hPa（`pressure`） | `Pressure.value` float | 公制 hPa 直填；英制换算未确认 |
| 能见度 | 字符串 km（`vis`） | `Visibility.value` float | 公制 km 直填 |
| 降水 | `precip` mm；`pop` 概率 % | `PrecipitationIndex.amount/probability` float | 直填；概率 0~100 |
| 云量 | `cloud` % | 实体无对应字段 | 暂不映射（落点未确认） |
| 紫外线 | 逐日 `uvIndex`（7d `daily[0]`，字符串数字） | `UV.value` float、`levelText` 中文等级 | mod.15 起直填数值并给中文等级；`level` 可留 0（官方 `GetTwcUV` 按 value 自算）；0 是有效值，缺失/负值/解析失败省略该 type |
| 时间 | ISO8601 带偏移（`obsTime/fxTime`）；`fxDate` 日期；`sunrise/sunset` `HH:mm` | `ForecastTime` 各 long 毫秒 | 解析后 ×1000 转 epoch 毫秒；日出日落拼当日日期 |

### 7.2 实时观测（`now` → `currentObservation`）

| WearDto 路径 | QWeather 字段 | 换算 / 兜底 |
| --- | --- | --- |
| `location.cityName` | （样例未含城市名） | 定位结果/缓存回填；样例占位「佛山」，未确认；经纬度无则空串 |
| `location.updateTime` | `updateTime` | 解析为 epoch 毫秒 |
| `condition.temp` / `condition.feelsLikeTemp` | `now.temp` / `now.feelsLike` | parseFloat |
| `condition.weatherText` | `now.text` | 直填 |
| `condition.externalCode` | `now.icon` | parseInt 保留原始 icon |
| `condition.internalCode` | `now.icon` | 按 §6.3 兜底映射；`iconNum=-1` |
| `condition.maxTemp/minTemp` | `daily[0].tempMax/tempMin` | 当日最高/最低 |
| `lifeIndex.humidity/dewPoint/pressure/visibility.value` | `humidity` / `dew` / `pressure` / `vis` | parseFloat |
| `lifeIndex.wind.speed/direction` | `now.windSpeed` / `now.windDir` | 按 §7.1 |
| `lifeIndex.precipitation.amount` | `now.precip` | parseFloat；概率无 `pop` 时填 `0` |
| `time.epochTime` / `updateTime` | `now.obsTime` / `updateTime` | epoch 毫秒 |
| `time.sunRiseTime/sunSetTime` | `daily[0].sunrise/sunset` | 拼当日日期 → 毫秒 |
| `webUrl` | `fxLink` | 直填 |

### 7.3 逐小时（`hourly[]` → `hourlyObservations[]`）

| WearDto 路径 | QWeather 字段 | 说明 |
| --- | --- | --- |
| `condition.temp` | `hourly[].temp` | parseFloat |
| `condition.weatherText` | `hourly[].text` | 直填 |
| `condition.externalCode/internalCode/iconNum` | `hourly[].icon` | 同 §7.2 |
| `lifeIndex.humidity/pressure/dewPoint.value` | `humidity` / `pressure` / `dew` | parseFloat |
| `lifeIndex.wind.speed/direction` | `windSpeed` / `windDir` | 同 §7.1 |
| `lifeIndex.precipitation.amount/probability` | `precip` / `pop` | parseFloat；`time.epochTime` ← `fxTime`（毫秒），`time.updateTime` 取顶层 `updateTime` |

### 7.4 逐日（`daily[]` → `dailyObservations[]`）

| WearDto 路径 | QWeather 字段 | 说明 |
| --- | --- | --- |
| `dayCondition.temp` / `nightCondition.temp` | `tempMax` / `tempMin` | parseFloat |
| `dayCondition.weatherText` / `nightCondition.weatherText` | `textDay` / `textNight` | 直填 |
| `dayCondition.externalCode/internalCode` | `iconDay` | §6.3 映射；夜间用 `iconNight` |
| `lifeIndex.humidity/pressure/visibility.value` | `humidity` / `pressure` / `vis` | parseFloat |
| `lifeIndex.uv.value/level` | `daily[].uvIndex` | 直填数值；级别文案未确认 |
| `lifeIndex.wind.speed/direction` | 白天 `windSpeedDay/windDirDay`；夜间 `windSpeedNight/windDirNight` | 同 §7.1 |
| `celestialInfo.sunIndex` / `moonIndex` 各 `epochTime` | `sunrise/sunset/moonrise/moonset` | 拼 `fxDate` → 毫秒；`moonIndex.phase.code/phrase` ← `moonPhaseIcon/moonPhase` |
| `time.epochTime` | `daily[].fxDate` | 取当日 12:00 本地 → 毫秒（样例做法） |

### 7.5 无 QWeather 对应项的兜底

| WearDto 字段 | 兜底策略 |
| --- | --- |
| `alerts` | mod.15 起由 `/weatheralert/v1/current` 映射（§4.8）；接口失败/空结果写 `[]`，不构造占位 |
| `insightContentDtos` | mod.16 起由 now/7d/air/alert 离线确定性模板生成 1 条 28 型洞察（schema 见 §3.8）；仅当 now 与 day0 全缺且无预警时写 `[]`，不影响基础天气展示 |
| `forecastChange` | 默认空对象：`uuid=""`, `code=0`, `title=""`, `description=""`, `expireTime=0` |
| `condition.indexList` | mod.12 起 5 条日月；mod.15 起 14 条（+1/27/18/59/58/24、26/16/17，顺序见 §4.3.2）；某生活/空气项缺失时**省略对应 type**，不写 0 占位 |
| `condition.airPollution` | 保留 mod.14 既有嵌套空对象（value=0/空文案）作为 DTO 结构占位；空气真实数据走 indexList 26/16/17。该嵌套对象不入库，DB 回读默认 999（OBS-MOD15-01 见 §4.3.2） |
| `settings` / `profile` | 可空；样例给公制缺省单位与最简机型信息（§3.4~3.6） |
| `condition.yesterdayMaxTemp/yesterdayMinTemp` | `999.0f` 哨兵（无昨日数据） |

### 7.6 mod.15 新增 v1 接口（空气 / 预警）

旧 `/v7/air/now`、`/v7/warning/now` 实测 403 deprecated，不再使用。新接口路径参数为 **lat/lon**（非 `location=lon,lat`），成功判定为 HTTP 200 且结构存在（无 `code` 字段），鉴权与 gzip 同 §7 主链路：

| 接口 | 关键字段 | 落到 DTO |
| --- | --- | --- |
| `GET /airquality/v1/current/{lat}/{lon}?lang=zh` | `indexes[code=cn-mee].aqi`（数值）、`level`（**字符串**）、`category`、`health.effect`；`pollutants[code=pm2p5/pm10].concentration.value`（µg/m³）、`subIndexes[code=cn-mee].aqi` | indexList 26（AQI）、17（PM2.5）、16（PM10）；PM 等级由 subIndex 按 HJ 633-2012 阈值推导。失败/无 cn-mee 时三条全部省略 |
| `GET /weatheralert/v1/current/{lat}/{lon}?lang=zh` | `alerts[]`：`id/senderName/issuedTime/eventType{name,code}/severity/effectiveTime/expireTime/headline/description`；空结果 `metadata.zeroResult=true` 且 `alerts=[]` | `weather.alerts` 9 键（映射见 §4.8）；失败/空写 `[]` |

两接口为核心三接口成功后的尽力拉取：各自 try/catch，失败仅 `Log.d`（`air fetch failed city=` / `alert fetch failed city=`），不影响核心天气与缓存。

## 8. 样例 JSON

- 文件：`work/samples/wearmessage-from-qweather.json`；生成脚本 `work/samples/build_wearmessage_sample.py`（读三份样例，可重复执行）。
- 结构：外层 `WearMessageDto`（`msgType="SET"`、`dataType="weather_message_detail"`、`value` 为序列化后的 `WearDto` JSON 字符串）；内层 `WearDto` 含 1 条 `WearWeatherDto`、24 条逐小时、7 条逐日。字段来源逐条对应 §7.2~7.4，脚本内有注释。
- 样例 `value` 是**未压缩**可读 JSON；真实发送链路需按 §2.3 GZIP。`value` 最终是直接 JSON 串还是 GZIP 字节的文本封装**未确认**，联调以接收侧 `toWearDto` 入参为准。

## 9. 未确认与待办清单

1. `msgType/dataType` 发送侧实际取值组合、`value` 是否携带 GZIP 文本封装：需查手机端发送代码或抓包。
2. 内部 code `0~28` 与天气现象的一一对应、图标 drawable 绑定表：本 APK 未内置，需设备对照或获取手机端天气库。
3. 风速/气压英制换算目标：以手表 `WearUnitsDto` 设置为准，当前样例按公制直填。
4. `Alert.severityCode/significance` 取值表、`Index.category/type` 编码表：未在本 APK 定位。
5. `WearNotiDto.duration` 时间单位：未确认。
6. 城市名/经纬度在无定位时的填充策略：依赖后续定位模块接入。
