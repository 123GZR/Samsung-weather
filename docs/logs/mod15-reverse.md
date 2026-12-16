# mod.15 逆向线报告：详情页「生活指数 / 空气」indexList 契约与和风新接口可用性

- 日期：2026-12-16（CST）
- 分支：`feat/mod9-detail-standalone`（基线 `15e5c5a`，mod.14 代码提交 `8bf7d8f`）
- 范围：仅静态反编译核验 + 只读 HTTP 实测；**未改任何 Java/脚本/APK，未启动虚拟机/adb**
- 凭据：仅从仓库根 `local.properties` 读取 `qweather.api.key`（长度 32，报告不打印）与 `qweather.api.host`（私有开发域名，报告不展开）；实测脚本内联执行，未落盘、未打印 key
- 反编译产物：`reverse/jadx/sources`（Java）、`reverse/apk/smali_classes2`（smali，行号以 smali 为准）

> 计数说明：任务描述称「11 个 index 条目」，但括号实际枚举为 **9 个待新增 type（1/16/17/18/24/26/27/58/59）+ 5 个 mod.12 已实现 type（13/14/55/56/57）= 14 个**。本报告按实际枚举全量列契约（见 §6）。

---

## 1. 结论摘要（TL;DR）

1. **生活指数卡片只读 `condition.indexList` 中 6 个 type**：`1=UV`、`27=湿度`、`18=风`、`59=露点`、`58=气压`、`24=能见度`。分发与 setter 全部在 `DbToLifeIndex.smali` 核验（§2.1）。
2. **空气卡片只读 3 个 type**：`26=AQI`、`16=PM10`、`17=PM2.5`，三者都走同一个 `GetAQI` 转换器（§2.2）。
3. **各 Get* 实际读取字段不同**：UV 读 `value/levelText/description/webUrl`，且 **level 由 value 实时计算、不读 `index.level`**；风读 `value/levelText/description/webUrl`，其中 `levelText` 是罗盘方向码（`E/N/NE/.../NO`）；湿度/露点/气压/能见度只读 `value/description/webUrl`；AQI/PM 读 `value/level/levelText/webUrl`，PM 的数值是浓度（µg/m³），AQI 数值是指数本身（§3）。
4. **持久化**：`Index` 11 个 JSON 字段经 `IndexJsonAdapter` 解析；**字段显式为 JSON null 会抛异常，缺字段走 Kotlin 默认值（字符串 `""`、数值 `0/0f`）**。落库 `IndexEntity` 仅 11 列，`Index.unit`（字符串）与 `unitType` 均**不入库**（`toIndexEntity` 第 11 个参数固定 `null`）；`unitType` 在 DB→UI 读侧由 `DbToIndex` 按单位重新推导（§4）。
5. **存储单位口径（固定 providerName=TWC/全球 metric）**：温度 °C、风速 km/h、能见度 km、气压 mbar（=hPa，数值相等）、湿度 %、PM µg/m³；QWeather `now` 原生即此口径，写入无需换算。`DbToIndex` 仅在用户显示单位为英制等时做存储→显示换算；metric→metric 为恒等（§5）。
6. **接口实测（2026-12-16，北京 39.90/116.40、佛山 23.02/113.12）**：
   - 旧 `/v7/air/now`、`/v7/warning/now` 均 **HTTP 403**，`error.type` 指向 deprecated 文档，title=`Deprecated`（§7.1）。
   - 新 `/airquality/v1/current/{lat}/{lon}?lang=zh` **HTTP 200**，`indexes[]`（CN-MEE AQI，`level` 为**字符串**）+ `pollutants[]`（PM 浓度 + `subIndexes[].aqi`）（§7.2）。
   - 新 `/weatheralert/v1/current/{lat}/{lon}?lang=zh` **HTTP 200**；北京 `alerts` 2 条、`metadata.zeroResult=false`；佛山 `alerts=[]`、`metadata.zeroResult=true`（§7.3）。
   - 新接口用 `X-QW-Api-Key` 请求头或 `key` query 参数均可（实测 query 方式同样 200）。
7. **预警 DTO 映射**：域 `Alert` 9 字段、`AlertEntity` 仅 8 列——`phenomena/significance` **不落库**；QWeather v1 无 `linkURL` 字段；`severity` 是字符串（实测 `minor`），app 内未找到字符串→int 的官方映射，需 mod 自定义（§8、§9）。
8. **空气失败策略建议**：`/airquality` 失败时**省略 16/17/26 三个 index 条目**（不要写 `value=0/level=0` 占位，0 是合法 AQI/浓度且会渲染成「优/0」）；但需构建线确认 mod.14 现有嵌套 `airPollution` 空对象与 DB 整表替换行为（§9 风险 R3、R4）。

---

## 2. type 分发核验（DbToLifeIndex / DbToAirPollution）

两个转换器都遍历 `condition.getIndexList()`，按 `Index.getType()` 精确匹配；**未匹配的 type 直接跳过（不报错、不赋值）**。

### 2.1 生活指数 `DbToLifeIndex`

文件：`reverse/apk/smali_classes2/com/samsung/android/weather/data/source/local/converter/sub/DbToLifeIndex.smali`
（Java 反编译因 invoke 被跳过：`reverse/jadx/sources/com/samsung/android/weather/data/source/local/converter/sub/DbToLifeIndex.java`）

| type | 含义 | 常量行（smali） | 转换器调用行 | setter 行 | 转换器实现 |
| --- | --- | --- | --- | --- | --- |
| 1 | UV | `176: const/4 v5, 0x1` | `339: GetUV.invoke(Index)` | `343: LifeIndex.setUv` | `GetTwcUV` / `GetHuaUV` |
| 27 | 湿度 | `365: const/16 v9, 0x1b` | `405: GetHumidity.invoke(Index, HumidityUnits)` | `425: setHumidity` | `GetHumidityImpl` |
| 18 | 风 | `457: const/16 v8, 0x12` | `497: GetWind.invoke(Index, SpeedUnits)` | `521: setWind` | `GetWindImpl`（TWC 分支 `getWind`） |
| 59 | 露点 | `552: const/16 v7, 0x3b` | `576: GetDewPoint.invoke(Index)` | `580: setDewPoint` | `GetDewPointImpl` |
| 58 | 气压 | `602: const/16 v7, 0x3a` | `642: GetPressure.invoke(Index, PressureUnits)` | `662: setPressure` | `GetPressureImpl` |
| 24 | 能见度 | `686: const/16 v4, 0x18` | `726: GetVisibility.invoke(Index, DistanceUnits)` | `740: setVisibility` | `GetTwcVisibility` |

补充：每个分支前都有 `if-eqz` 判空（index 为 null 则跳过），例如 UV 分支 `DbToLifeIndex.smali:168-172` 一带。`GetHumidity/GetWind/GetPressure/GetVisibility` 传入的单位参数来自 `ConvertStorageToDisplay`（见 §5）。

### 2.2 空气 `DbToAirPollution`

文件：`reverse/apk/smali_classes2/com/samsung/android/weather/data/source/local/converter/sub/DbToAirPollution.smali`
（Java：`reverse/jadx/sources/com/samsung/android/weather/data/source/local/converter/sub/DbToAirPollution.java`）

| type | 含义 | 常量行 | 转换器调用行 | setter 行 |
| --- | --- | --- | --- | --- |
| 26 | AQI | `213: const/16 v8, 0x1a` | `247: GetAQI.invoke(Index)` | `271: AirPollution.setAqi` |
| 16 | PM10 | `302: const/16 v7, 0x10` | `336: GetAQI.invoke(Index)` | `356: setPm10` |
| 17 | PM2.5 | `380: const/16 v4, 0x11` | `414: GetAQI.invoke(Index)` | `428: setPm25` |

三个 type 都调用同一个 `GetAQI` 接口；具体格式化由 `GetAQIImplKt` 按 `index.getType()` 分流（§3.7）。

---

## 3. Get* 转换器实际读取的 Index 字段

> 行号均为 jadx Java 行；这些类在 `reverse/jadx/sources/com/samsung/android/weather/ui/common/converter/`。

### 3.1 UV — `GetTwcUV.java:28`（TWC/默认）、`GetHuaUV.java:28`（HUA）

`new UV(icon, title, index.getValue(), 显示字符串, level, index.getLevelText(), 10, index.getDescription(), index.getWebUrl())`

- 读取：`value`、`levelText`、`description`、`webUrl`。
- **不读 `index.level`**：TWC 的 level 由 value 实时计算（`GetTwcUV.java:28`）：
  - `value < 0` → `110`；`<=2` → `112`；`<=5` → `113`；`<=7` → `114`；`<=10` → `115`；其余 `116`。
  - HUA 分支固定 `110`（`GetHuaUV.java:28`）。
- 显示数值为 `Math.floor(value)` 的整数串（`AbstractC0560a.l0`）。
- 哨兵：**UV 没有 999 哨兵**；唯一特殊判定是负值（`<0` 视为无数据/最低档）。QWeather `uvIndex` 为字符串数字（实测 `'2'`，见 §7.4），解析失败应视为缺失而非 0。

### 3.2 风 — `GetWindImpl.java`

- TWC 路径 `getWind(Index, SpeedUnits)`，`GetWindImpl.java:163-168`：
  `new Wind(icon, title, value, toWindSpeedPhrase(value, ctx, unit), index.getLevelText(), getWindDirectionIcon(index.getLevelText()), index.getDescription(), index.getWebUrl())`
- 读取：`value`、`levelText`（**同时用作方向文案与方向图标 key**）、`description`、`webUrl`；不读 `level`。
- 方向码集合（`getWindDirectionIcon`，`GetWindImpl.java:171-216+`）：`E/N/S/W/NE/NW/SE/SW/NO`（`NO`=无风，`2497` 分支）。**QWeather `windDir` 是中文（实测「南风」），不能直接塞进 `levelText`**；需用 `wind360`（角度）或中文映射到上述英文码，否则方向图标走默认。
- 风速文案 `toWindSpeedPhrase`（`GetWindImpl.java:267-281` 一带）支持 `MS/MPH/KMH/GRADE`；存储口径为 KMH（§5）。
- HUA 路径（`getHuaWind`，约 `:120-160`）在 OneUI≥70000 且 `description` 非空时优先用 `description` 作为风向文案；mod 固定 TWC provider，走 `getWind`。

### 3.3 湿度 — `GetHumidityImpl.java:34`

`new Humidity(icon, index.getValue(), title, toPercentPhrase(value, ctx), index.getDescription(), index.getWebUrl())`

- 读取：`value`、`description`、`webUrl`；**不读 `level/levelText`**。百分比文案由 `toPercentPhrase` 生成。

### 3.4 露点 — `GetDewPointImpl.java:27-30`

`new DewPoint(icon, title, value, toTempDegreePhrase(value, ctx), description, webUrl)`

- 读取：`value`、`description`、`webUrl`；不读 level/levelText。温度单位由系统温度设置决定（读侧换算，见 §5）。

### 3.5 气压 — `GetPressureImpl.java:26-44`

`toPressurePhrase(value, ctx, pressureUnit)`（`:26-37`）；构造在 `:44`：
`new Pressure(icon, title, value, phrase, description, webUrl)`

- 读取：`value`、`description`、`webUrl`。支持 `MB/IN/HPA`；`MB` 与 `HPA` 数值相等（`UnitConverter.mbToHpa` 为恒等，见 §5.3）。

### 3.6 能见度 — `GetTwcVisibility.java:19-53`

- 常量：`TWC_UNLIMITED_VALUE_KM = 16.1d`（`:19`）、`TWC_UNLIMITED_VALUE_MILES = 10`（`:20`）。
- `getValueUnlimitedPhrase`（`:25-44`）：KM 口径下 `value*10` 四舍五入后 `<16.1` 显示数值，否则显示「无限制/极佳」类文案；MI 口径阈值 10。
- 构造 `:53`：`new Visibility(icon, title, value, phrase, description, webUrl)`；韩国区域走 `VisibilityUtils`。
- 读取：`value`、`description`、`webUrl`。

### 3.7 AQI / PM — `GetTwcAQI.java:25-33` + `GetAQIImplKt.java`

`GetTwcAQI.invoke`（`:25-33`）：

```java
String airPollutant = GetAQIImplKt.toAirPollutant(index.getValue(), ctx, index.getType()); // :25
AQICategory cat = AQICategoryKt.countryToAQICategory(countryCode);                        // :26
String title = GetAQIImplKt.toAirPollutionTitle(countryCode, ctx, index.getType());        // :29
float value = index.getValue();                                                          // :30
int level = index.getLevel();                                                            // :31
String levelText = index.getLevelText();                                                 // :32
new AQI(icon, name, title, value,
        cat.getCategory().getMaxValue(GetAQIImplKt.getAQIType(index)),
        level, levelText, airPollutant,
        cat.getCategory().getLevelRange(),
        index.getLevelText() + "(" + airPollutant + ")",                                  // :33
        index.getWebUrl());
```

- 读取：`value`、`level`、`levelText`、`webUrl`；`description` 未被该构造使用（AQI 实体无 description 入参）。
- `getAQIType`（`GetAQIImplKt.java:19-22`）：`16→PM10`、`17→PM25`、其它（含 26）→`AQI`。
- `toAirPollutant`（`:31-34`）：type=26 时把 value 格式化为整数 AQI 串；16/17 走 `toUgM3Phrase`（µg/m³ 浓度文案）。
- `toAirPollutionTitle`（`:36-39`）：16→PM10 标题资源、17→PM2.5 标题资源（非韩国）、26→AQI 标题。
- **level 不由转换器计算**：`GetTwcAQI` 直接用 `index.level`。中国区分类为 HJ 633-2012（见 §3.8）。

### 3.8 中国 AQI 等级（HJ 633-2012）

- 国家→分类映射：`AQICategoryKt.java:110-118`，`CN`（及 `HK` 等）→ `AQICategory.HJ6332012`。
- `AQIC.HJ6332012`（`reverse/jadx/.../api/unit/AQIC.java:240-272`）：
  - 常量：`EXCELLENT=1`、`GOOD=2`、`LIGHTLY_POLLUTED=3`、`MODERATELY_POLLUTED=4`、`HEAVILY_POLLUTED=5`、`SEVERELY_POLLUTED=6`（`:243-248`）。
  - `aboveNormal(level)= level>=5`（`:252-254`）；`getMaxValue(any)=500`（`:256-259`）；`getScaleColor` 1..6 对应 `hj6332012_cat_color_1..6`，default 回退 color_2（`:260-270`）。
- 标准数值分界（app 反编译中**未找到**按 AQI 数值判级的函数；等级由数据源/服务端给出，mod 需自行实现时采用国标）：
  `0-50=1 优`、`51-100=2 良`、`101-150=3 轻度污染`、`151-200=4 中度污染`、`201-300=5 重度污染`、`>300=6 严重污染`。
- 官方 TWC 空气 index 构造（`ConvertCurrentAqiIndex.java`）：
  - AQI type=26：`:104` `new Index(26, category=2, level=aqi.level, levelText=aqi.levelLocalText, value=aqi.index, priority=0, webUrl, unit=null, unitType=0, extra=aqi.levelColor, description=null, mask=1440)`。
  - PM10 type=16：`:116`（`level=pm10.level`、`levelText=pm10.levelLocalText`、`value=浓度`、`unit="µg/m3"`、`unitType=UGM3(0)`、`extra=0`，mask=1568）。
  - PM2.5 type=17：`:126` 同构。
  - 单位字符串资源：`getUnitString`（`:166-183`），UGM3→`"µg/m3"`（U+00B5 + 数字 3，注意与 QWeather 的 `"μg/m³"` 字形不同）。
  - 注意：`extra` 在 TWC 空气路径承载 `levelColor`（int），mod 可留 0（颜色也可由 level 经 `getScaleColor` 推导）。

---

## 4. Index 数据结构、JSON 契约与持久化

### 4.1 域模型字段

`reverse/jadx/sources/com/samsung/android/weather/domain/entity/weather/Index.java:19-29`：
`category(int)`、`description(String)`、`extra(int)`、`level(int)`、`levelText(String)`、`priority(int)`、`type(int)`、`unit(String)`、`unitType(int)`、`value(float)`、`webUrl(String)`。

主构造（`:228`）参数顺序：
`(type, category, level, levelText, value, priority, webUrl, unit, unitType, extra, description)`。

### 4.2 JSON adapter（mod 注入 payload 的硬约束）

`reverse/jadx/sources/com/samsung/android/weather/domain/entity/weather/IndexJsonAdapter.java`

- 11 个 JSON key（`:28` options）：`type, category, level, levelText, value, priority, webUrl, unit, unitType, extra, description`。
- 解析循环（`:63-139`）：**字段存在但 JSON null 时，对非空字段抛 `JsonDataException`**（如 `:85-88` levelText、`:106-109` webUrl、`:113-116` unit、`:134-137` description；数值字段同样判 null，`:75-78` value 报错名 `value__`）。
- 字段**缺失**时走 Kotlin 合成构造默认值（`:143-165` 一带）：字符串 `""`、数值 `0/0f`、`unitType=-1` 等（具体以合成构造 mask 为准；mod.14 已统一显式给值，不依赖缺省）。
- 结论：mod 写 `indexList` 时**所有字符串给 `""`，数值给 0/0f，绝不能用 `JSONObject.NULL`**（mod.14 已在 `WearDtoBuilder.index()` 落实，见 `mod/src/.../WearDtoBuilder.java:327-341`）。

### 4.3 落库映射

`WeatherToDbExtKt.toIndexEntity`（`reverse/jadx/.../data/source/local/converter/WeatherToDbExtKt.java:340-342`）：

```java
new IndexEntity(locationKey, index.getType(), index.getLevelText(),
    Float.valueOf(index.getValue()), Integer.valueOf(index.getPriority()),
    Integer.valueOf(index.getLevel()), index.getWebUrl(), index.getCategory(),
    Integer.valueOf(index.getExtra()), index.getDescription(),
    null, 1024, null);   // 第 11 个真实参数 unit 固定 null；1024=默认值 mask
```

`IndexEntity`（`reverse/jadx/.../persistence/database/models/forecast/IndexEntity.java:14-35`）共 11 列：
`key(String), type(int), text(=levelText), value(Float), priority(Integer), level(Integer), url(=webUrl), category(int), extra(Integer), description(String), unit(Integer)`。

关键事实：

- **`Index.unit`（字符串）与 `Index.unitType`（int）不写入 IndexEntity**：`unit` 列是 `Integer` 且映射固定传 `null`；表中没有 unitType 列。读侧 `DbToIndex` 按当前单位重新推导 `unitType`（§5）。
- 保存入口：`WeatherToDbExtKt.java:397` 对 `condition.getIndexList()` 逐条 `toIndexEntity` 后批量插入（是否先删旧行由 Room DAO/Repository 决定，**构建线需确认整表替换语义**，见 R3）。

### 4.4 读侧单位换算 `DbToIndex`

`reverse/jadx/sources/com/samsung/android/weather/data/source/local/converter/sub/DbToIndex.java:18-58`
smali：`reverse/apk/smali_classes2/.../sub/DbToIndex.smali`（分发 `:99-121`，各分支 `:200-310`）。

入参顺序：`invoke(List<Index> indicies, WeatherUnits displayUnit, WeatherUnits storageUnits)`（`:18`）。

| type | 读侧动作（jadx 行） | smali 证据 |
| --- | --- | --- |
| 24 能见度 | `convertDistanceByUnit(value, storage.visibility, display.visibility)`；`setUnitType(display.visibility)`（`:25-27`） | `:270-298` |
| 27 湿度 | `setUnitType(HumidityUnits.PERCENT=0)`（`:28-29`）；**不换算数值** | `:259-265` |
| 58 气压 | `convertPressureByUnit(...)`；`setUnitType(display.pressure)`（`:30-32`） | `:226-254` |
| 59 露点 | `convertTempByUnit(value, storage.temp, display.temp)`（`:52-53`）；**不 setUnitType** | `:203-221` |
| 16/17 PM | `setUnitType(AirPollutantUnits.UGM3=0)`（`:35-38`）；**不换算浓度**，随后 `continue` | `:188-198` |
| 18 风 | `convertSpeedByUnit(...)`；`setUnitType(display.windSpeed)`（`:39-42`），`continue` | `:159-187` |
| 47/48 降水 | 降水量换算（`:45-49`），与 mod.15 无关 | — |
| 1/26/13/14/55/56/57 等 | **无换算、无 unitType 改写**（未命中任何分支，smali `:121 goto :goto_0`） | `:117-121` |
| type=0（及 packed-switch 默认） | `setUnitType(ProbUnits.PERCENT=0)`（jadx `:56`；smali `:300-310` 的 `:cond_4/:pswitch_3`） | `:99` 跳转 |

> 反编译注意：jadx 把 `:56` 的 `setUnitType(PERCENT)` 显示在 `if(type!=0)` 块之外，易误读为「所有未 continue 的 type 都被改成 PERCENT」。**以 smali 为准**：24/27/58/59/16/17/18 每个分支末尾都是 `goto/16 :goto_0`（`:221/254/265/298`），PERCENT 仅由 `type==0`（`:99 if-eqz :cond_4`）及 switch 默认路径到达。type=1/26/59 等不会被覆盖 unitType（59 仅做温度换算）。

### 4.5 单位枚举整数码

`reverse/jadx/sources/com/samsung/android/weather/api/unit/`（各 `super(n)`）：

- `AirPollutantUnits`：`UGM3=0`、`PPM=2`、`MGM3=3`、`MGL=1`、`PPB=4`。
- `SpeedUnits`：`KMH=0`、`MPH=1`、`MS=2`、`GRADE=3`。
- `DistanceUnits`：`KM=0`、`MI=1`。
- `PressureUnits`：`MB=0`、`IN=1`、`HPA=2`。
- `HumidityUnits`：`PERCENT=0`、`GM3=1`。
- `TempUnits`：`CELSIUS=1`、`FAHRENHEIT=0`。

换算公式（`reverse/jadx/.../domain/UnitConverter.java`）：风速 `:123-138`、距离 `:140-157`、气压 `:159-176`（`mbToHpa` 为恒等，约 `:79-81`）、温度 `:178-191`（C↔F 线性）。

---

## 5. 固定 providerName=TWC 时的存储单位口径

### 5.1 存储单位来源

`GetStorageUnits.invoke(type, cpType)`（`reverse/jadx/.../api/unit/usecase/GetStorageUnits.java:57-109`）：

- `cpType` 为 `HUA/BW` → `getChinaUnits()`（`:21-23`）：`METRIC, C, GRADE, KM, MB, MM`。
- `cpType` 为 `JP/JP_V4/KOR` → `getWniUnits()`（`:33-35`）：`METRIC, C, MS, KM, HPA, MM`。
- **其它（含 TWC/全球默认）→ `getGlobalUnits(type)`（`:25-31`）**：
  - 英制显示（`StandardUnitType.IMPERIAL`）：`C, KMH, MI, IN, IN`（`:28`）；
  - 公制（默认）：`C, KMH, KM, MB, MM`（`:30`）。

`ConvertStorageToDisplay.invoke`（`reverse/jadx/.../local/converter/ConvertStorageToDisplay.java:180-260`）取 `settingsRepo.getUnits()` 作为显示单位、`GetStorageUnits` 作为存储单位，再对当前天气执行 `DbToIndex`。

### 5.2 mod 口径结论

- 项目固定 `providerName="TWC"`（协议码，非品牌；见 `docs/parts/datasource.md:27`），且国内公制环境下存储口径为：
  **温度 °C、风速 km/h、能见度 km、气压 mbar（=hPa）、湿度 %、降水量 mm、PM µg/m³**。
- QWeather `/v7/weather/now` 实测返回的正是这套单位（`temp` °C、`humidity` %、`dew` °C、`pressure` hPa、`vis` km、`windSpeed` km/h；`unit=m`），因此 **mod 写入 indexList 时直接使用原始数值，不做写入侧换算**；metric→metric 读侧换算为恒等。
- 当用户把显示单位切到英制（mph/mi/in/F）时，`DbToIndex` 在读侧自动把存储值换算为显示值；mod 不应在写入时按用户单位转换，否则会被二次换算。
- 气压：QWeather `pressure` 单位 hPa，与存储 `MB` 数值相等（1 mbar = 1 hPa），无需乘除；`unitType` 写 0（MB）或 2（HPA）均可，读侧 `DbToIndex:32` 会按显示单位重写。
- 湿度/PM：百分比与 µg/m³ 无换算，`unitType` 由读侧固定为 0。
- 温度（露点 59）：存储 °C（`TempUnits.CELSIUS=1`）；QWeather `dew` 即 °C。

---

## 6. mod.15 indexList 契约表（14 个 type）

> 通用字段：`category=2`（与官方 TWC 空气 index 一致，`ConvertCurrentAqiIndex.java:104/116/126`；mod.14 `WearDtoBuilder.index():330` 已统一为 2）、`priority=0`、`webUrl=""`、`unit=""`、`extra=0`、`description=""`（缺值一律空串，见 §4.2）。`level` 为 int；`value` 为 float。
> 「可选/失败策略」中「省略」指**不向 indexList 追加该 type**（而不是写 0）。

### 6.1 本次新增 9 条

| type | 卡片/读取器 | value 来源与单位 | level | levelText | description / webUrl | unit / unitType | 可选与失败策略 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **1** UV | `GetTwcUV`（§3.1） | `/v7/weather/7d` `daily[0].uvIndex`（字符串数字）→ float；**now 无此字段** | 可不填（0）；转换器按 value 自算 110/112/113/114/115/116 | 可填 UV 等级文案，缺省 `""`（转换器不依赖） | `description=""`、`webUrl=""` | `unit=""`、`unitType=0`（DbToIndex 不改写） | **可选**；uvIndex 缺失/解析失败时省略该条。勿用 0 冒充缺失（0 是有效等级）；负值才是官方无数据语义 |
| **16** PM10 | `GetTwcAQI`→PM10（§3.7） | `/airquality/v1/current` `pollutants[code=pm10].concentration.value`，µg/m³（实测 75.0） | 由该污染物 `subIndexes[code=cn-mee].aqi` 按 HJ 阈值推导 1..6；QWeather 不直接给 PM 等级 | 对应等级中文（优/良/…）；官方用 `levelLocalText`，缺省 `""` 时 AQI 短语退化为 `"(75)"` 类拼接 | `description` 可放健康提示（`indexes[0].health.effect`），`webUrl=""` | `unit="µg/m3"`（不入库）、`unitType=0`（UGM3，读侧强制） | **air 接口失败/无 pm10 时省略**；不要写 value=0 占位 |
| **17** PM2.5 | 同上→PM25 | `pollutants[code=pm2p5].concentration.value`，µg/m³（实测 50.0） | 同上，取 `pm2p5.subIndexes[].aqi` 推导 | 同上 | 同上 | 同上 | 同上；失败省略 |
| **18** 风 | `GetWindImpl.getWind`（§3.2） | `now.windSpeed`，km/h（实测 6） | 不读 level，填 0 | **必须是罗盘码** `E/N/S/W/NE/NW/SE/SW/NO`；由 `wind360` 角度或 `windDir` 中文映射；无法映射给 `""`（方向图标走默认） | `description` 可放 `windDir` 中文/`windScale`（TWC 路径 description 仅作辅助）；`webUrl=""` | `unitType=0`（KMH，读侧按显示单位换算） | 可选；now 失败则整轮放弃（mod 现有策略），无需单独省略 |
| **24** 能见度 | `GetTwcVisibility`（§3.6） | `now.vis`，km（实测 6） | 不读 level，0 | 可留 `""` | `description=""`、`webUrl=""` | `unitType=0`（KM，读侧换算） | 可选；缺失省略。≥16.1km 时 UI 自动显示「无限制」 |
| **26** AQI | `GetTwcAQI`（§3.7） | `indexes[code=cn-mee].aqi`（数值，实测 80） | **int**：`indexes[0].level` 是**字符串** `"2"`，需 `parseInt`；范围 1..6 | `indexes[0].category`（实测 `"良"`） | `description` 可取 `health.effect`；`webUrl=""`；`extra` 可打包 `color`（可选，官方存 levelColor） | `unitType=0`（AQI 无量纲，DbToIndex 不改写） | **air 失败时省略 26/16/17 三条**（见 R3）；避免 mod.14 的 `emptyAqi()` 零值占位被当成真实 AQI |
| **27** 湿度 | `GetHumidityImpl`（§3.3） | `now.humidity`，%（实测 78） | 不读 level，0 | 不读，`""` | `description=""`、`webUrl=""` | 读侧强制 `HumidityUnits.PERCENT=0`；写入 `unitType=0` | 可选；缺失省略 |
| **58** 气压 | `GetPressureImpl`（§3.5） | `now.pressure`，hPa（实测 1021），与 mbar 等值 | 不读 level，0 | 不读，`""` | `description=""`、`webUrl=""` | 存储 MB=0；读侧按显示压力单位重写（HPA=2/IN=1） | 可选；缺失省略 |
| **59** 露点 | `GetDewPointImpl`（§3.4） | `now.dew`，°C（实测 -11） | 不读 level，0 | 不读，`""` | `description=""`、`webUrl=""` | 读侧仅做温度换算、**不写 unitType**；可填 `CELSIUS=1` 保持一致 | 可选；缺失省略 |

### 6.2 mod.12 已实现 5 条（回归对照，勿改语义）

来源：`mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java:290-315`（`solarIndexList`）、`index()` `:327-341`。

| type | 含义 | value | level | levelText | 备注 |
| --- | --- | --- | --- | --- | --- |
| 13 | 日出 | 当天日出 epoch ms（float） | 0 | `sunrise` HH:mm | `DbToCelestialInfo` 读 type=13 setSunIndex |
| 14 | 日落 | 日落 epoch ms | 0 | `sunset` HH:mm | type=14 setSunset |
| 55 | 月出 | 月出 epoch ms | 0 | `moonrise` | type=55 setMoonIndex |
| 56 | 月落 | 月落 epoch ms | 0 | `moonset` | type=56 setMoonIndex |
| 57 | 月相 | `-1.0f`（未知月光率） | `moonPhaseIcon-799`（1..8，兜底 8） | `moonPhase` 文案 | 官方 `new Index(57, 2, level, "月相", -1f, ...)` |

> 题面「11 条」与实际 14 个 type 的差异已在文首说明；若 Organizer 所指「11」另有口径（例如只计生活指数 6 + 空气 3 + 月相 2），请在构建线开工前确认。

---

## 7. QWeather 接口实测证据

实测时间 2026-12-16（CST），凭据从 `local.properties` 读取（key 仅用于请求，不打印、不落盘）。请求方式：`GET https://{host}<path>`，`Accept-Encoding: gzip`，新接口带 `X-QW-Api-Key` 头（query `key=` 同样可用）。

### 7.1 旧接口（已废弃，403）

- `GET /v7/air/now?location=116.40,39.90&lang=zh&key=***` → **HTTP 403**
- `GET /v7/warning/now?location=116.40,39.90&lang=zh&key=***` → **HTTP 403**
- 响应体（两接口同构）：

```json
{"error":{"status":403,"type":"https://dev.qweather.com/docs/resource/error-code/#deprecated",
"title":"Deprecated",
"detail":"This API has been deprecated and is no longer available. Please use the latest version instead, see https://dev.qweather.com/docs/api/"}}
```

结论：mod.15 不应再接入 `/v7/air/now`、`/v7/warning/now`（与线索一致）。

### 7.2 新空气质量接口（200）

`GET /airquality/v1/current/39.90/116.40?lang=zh`（路径参数为 **lat/lon**，非 `location=lon,lat`）→ **HTTP 200**。

顶层键：`metadata`、`indexes`、`pollutants`。

- `metadata`：`{"tag":"<64hex>","attributions":["https://developer.qweather.com/attribution.html"]}`（无 `code` 字段，成功判定看 HTTP 200 与 `indexes/pollutants` 存在）。
- `indexes`（北京实测 1 条，`code="cn-mee"`）：

```json
{
  "code": "cn-mee", "name": "AQI (CN)",
  "aqi": 80, "aqiDisplay": "80",
  "level": "2", "category": "良",
  "color": {"red":255,"green":255,"blue":0,"alpha":1},
  "primaryPollutant": {"code":"pm2p5","name":"PM 2.5","fullName":"细颗粒物（PM2.5）"},
  "health": {"effect": "空气质量可接受，但某些污染物可能对极少数异常敏感人群健康有较弱影响……"}
}
```

注意：**`level` 是字符串 `"2"`，需 `parseInt`**；`aqi` 是数值；`category` 是中文等级文案；`health.effect` 可作 description。

- `pollutants`（6 条：`pm2p5/pm10/no2/o3/so2/co`），PM 示例：

```json
{"code":"pm2p5","name":"PM 2.5","fullName":"细颗粒物（PM2.5）",
 "concentration":{"value":50.0,"unit":"μg/m³"},
 "subIndexes":[{"code":"cn-mee","aqi":80,"aqiDisplay":"80"}]}
{"code":"pm10","name":"PM 10","fullName":"可吸入颗粒物（PM10）",
 "concentration":{"value":75.0,"unit":"μg/m³"},
 "subIndexes":[{"code":"cn-mee","aqi":68,"aqiDisplay":"68"}]}
```

`co` 的单位为 `mg/m³`（mod.15 不使用）。PM 的等级需由 `subIndexes[].aqi` 按 §3.8 推导；QWeather 未直接给 PM 等级字符串。

### 7.3 新预警接口（200，含空结果特征）

`GET /weatheralert/v1/current/39.90/116.40?lang=zh` → **HTTP 200**，`metadata.zeroResult=false`，`alerts` 长度 2。

单条 alert 键：`id, senderName, issuedTime, messageType{code,supersedes}, eventType{name,code}, urgency, severity, certainty, icon, color{code,red,green,blue,alpha}, effectiveTime, onsetTime, expireTime, headline, description, criteria, responseTypes, instruction`。

北京实测（节选）：

```json
{
 "id":"202612161710008602904291",
 "senderName":"东城区气象台",
 "issuedTime":"2026-12-16T09:10Z",
 "messageType":{"code":"alert","supersedes":[]},
 "eventType":{"name":"大风","code":"1006"},
 "urgency":null, "severity":"minor", "certainty":null,
 "effectiveTime":"2026-12-16T09:10Z","onsetTime":"2026-12-16T09:10Z",
 "expireTime":"2026-12-17T22:00Z",
 "headline":"东城区气象台发布大风蓝色预警",
 "description":"东城区气象台16日17时10分发布大风蓝色预警……",
 "criteria":"……","responseTypes":[],"instruction":"……"
}
```

佛山 `GET /weatheralert/v1/current/23.02/113.12?lang=zh` → **HTTP 200**：

```json
{"metadata":{"tag":"<64hex>","attributions":["国家预警信息发布中心","当前预警数据可能存在延迟或信息过时，以官方数据发布为准。"],"zeroResult":true},
 "alerts":[]}
```

空结果特征：`metadata.zeroResult === true` 且 `alerts === []`（注意 `zeroResult` 位于 `metadata` 内，不是顶层）。

### 7.4 生活指数字段复核（now / 7d）

`GET /v7/weather/now?location=116.40,39.90&lang=zh&unit=m` → 200，`now` 键含：
`cloud, dew, feelsLike, humidity, icon, obsTime, precip, pressure, temp, text, vis, wind360, windDir, windScale, windSpeed`（实测 `humidity="78"`、`dew="-11"`、`pressure="1021"`、`vis="6"`、`windSpeed="6"`、`windDir="南风"`、`wind360="180"`、`windScale="2"`；均为**字符串数字**）。

`GET /v7/weather/7d` → 200，`daily[0].uvIndex` 存在，原始类型为字符串（`repr='2'`），`fxDate="2026-12-17"`。

### 7.5 鉴权方式

- 新接口 `X-QW-Api-Key: <key>` 头：200。
- 新接口 `?key=<key>` query：同样 200（实测 `/airquality/v1/current/...?lang=zh&key=***`）。
- 旧接口仅 query key 即返回 403（deprecated，与鉴权无关）。
- mod 现有 `QWeatherClient`（`mod/src/.../QWeatherClient.java:51-62`）已同时带 query key 与 `X-QW-Api-Key` 头、gzip 手动解压；新增两个 v1 接口可复用其连接/解压/超时骨架，但 URL 形态改为 path 经纬度、且成功判定不能只看 `code=="200"`（v1 无 `code` 字段）。

---

## 8. weatheralert → 域 Alert / AlertEntity 映射契约

### 8.1 域模型与持久化

- 域 `Alert`：`reverse/jadx/.../domain/entity/weather/Alert.java:18-26`，9 字段：
  `detailKey(String)`、`eventDescription(String)`、`severityCode(int 原始类型)`、`expireTime(long 原始类型)`、`issueTime(String)`、`issueTimeZone(String)`、`linkURL(String，可变)`、`phenomena(String)`、`significance(String)`。
  主构造（`:163-170`）对全部参数做非空检查；合成默认构造（`:172-184`）把字符串默认 `""`、`severityCode=0`、`expireTime=0L`。**显式 null 字符串会抛 NPE，缺字段走默认值。**
- JSON adapter：`AlertJsonAdapter.java:27` options 同为 9 个 key；`severityCode` 为 int（`:30`，显式 null 抛错，`:75`）。
- DB 实体 `AlertEntity`：`reverse/jadx/.../persistence/database/models/forecast/AlertEntity.java:14-25`，**仅 8 列**：`key, detailKey, description, severityCode(Integer), expireTime(Long), issueTime, issueTimeZone, linkURL`。
- 落库 `WeatherToDbExtKt.toAlertEntity`（`:60-62`）：

```java
new AlertEntity(locationKey, alert.getDetailKey(), alert.getEventDescription(),
    Integer.valueOf(alert.getSeverityCode()), Long.valueOf(alert.getExpireTime()),
    alert.getIssueTime(), alert.getIssueTimeZone(), alert.getLinkURL());
```

  **`phenomena`、`significance` 不入库**（AlertEntity 无对应列）。
- 回读 `DbToWeatherExtKt.toAlert`（`:58-75`）：从实体还原；`phenomena/significance` 经合成构造 mask 传默认 `""`（`:74` 一带 `new Alert(..., null, null, 384, null)`）。
- 官方网络→域转换 `ConvertAlert.java`：
  - TWC（`:32-39`）：`detailKey/eventDescription/severityCode` 直传，`expireTime=Instant.toEpochMilli()`，`issueTime/issueTimeZone` 传 `null`（合成构造默认 `""`），`linkURL = restrictWebLink?null:webLink`（null 时转 `""`），`phenomena=twc.getPhenomena()`、`significance=twc.getSignificance()`。
  - Src（`:24-31`）：`issueTime/issueTimeZone` 来自 `SrcAlert`；WJP/WKR（`:40-56`）severity 强制 0。

### 8.2 QWeather v1 → Alert 建议映射

| 域字段（类型/非空） | QWeather v1 来源 | 说明 |
| --- | --- | --- |
| `detailKey` String（非空，缺省 `""`） | `id`（实测如 `202612161710008602904291`）；缺失时用 `eventType.code + issuedTime` 拼 | 去重/更新键；app 内 `detailKey` 也用于告警标识 |
| `eventDescription` String（非空） | `description`；为空回退 `headline` | 长文本正文；勿传 null |
| `severityCode` int（原始，缺省 0） | `severity` 字符串：实测 `"minor"`；文档取值 `unknown/minor/moderate/severe/extreme` | **app 内未找到字符串→int 官方映射**（见 R5）；建议 mod 自定义并与 UI 核对，例如 `unknown=0, minor=1, moderate=2, severe=3, extreme=4`（**待确认**） |
| `expireTime` long（epoch ms，缺省 0L） | `expireTime`（ISO-8601 带 `Z`，如 `2026-12-17T22:00Z`）解析为 epoch milli | 与 `ConvertAlert:28/36` 口径一致；解析失败给 0L |
| `issueTime` String（非空，缺省 `""`） | `issuedTime` 原始 ISO（或按设备时区格式化） | 官方 TWC 路径实际置空；mod 可保留原始串或格式化，UI 如何渲染需验证（R6） |
| `issueTimeZone` String（非空，缺省 `""`） | 固定 `"UTC"`（`Z`）或转换后的偏移/`Asia/Shanghai` | 官方 TWC 置空；建议存时区标识 |
| `linkURL` String（非空，可变） | **QWeather v1 无 URL 字段**；固定 `""`（或后续接官方预警详情页） | 不可传 null；`restrictWebLink` 策略 mod 不涉及 |
| `phenomena` String（非空，缺省 `""`） | `eventType.name`（实测 `"大风"`）；回退 `headline` | **不入库**，仅内存/域 JSON 保留；DB 回读为空（R4） |
| `significance` String（非空，缺省 `""`） | `severity` 原文（如 `"minor"`）或 `eventType.code` | 同样**不入库**；若 UI 依赖该字段做颜色/文案，需评估是否改用 `severityCode` 或扩展表（超出 mod.15 逆向范围） |

预警空结果：`metadata.zeroResult=true` 或 `alerts` 为空数组时，应写空预警列表（或不写），不要构造占位 Alert。

---

## 9. 风险与未决项（交构建/测试线）

- **R1 PM 等级推导**：QWeather 新接口不直接给 PM10/PM2.5 的 HJ 等级与分类文案，只有 `subIndexes[].aqi`；需按 §3.8 阈值推导并生成 `levelText`。阈值边界（50/100/150/200/300）与「PM 等级用污染物分指数还是浓度 IAQI」需产品/构建确认；官方 TWC 用服务端 `pm.level/levelLocalText`（`ConvertCurrentAqiIndex.java:107-126`）。
- **R2 风向码映射**：`levelText` 必须是 `E/N/NE/.../NO`（`GetWindImpl.java:171-216`），QWeather 给中文 `windDir` 与角度 `wind360`；需新增角度→8 方位（含 NO）映射，否则方向图标为默认。`description` 可放中文风向/风力。
- **R3 空气失败与旧值替换**：建议 `/airquality` 失败时**省略 16/17/26**（不写 0 占位）。但 mod.14 现状在 `condition.airPollution` 嵌套对象写了三个 `emptyAqi()`（`WearDtoBuilder.java:154-168,363-367`），且 `indexList` 尚无空气 type；需确认：(a) 嵌套 `airPollution` 是否随 `WeatherEntity` JSON 落库并在 DB 回读时被 `DbToAirPollution` 覆盖；(b) 保存时 Index 表是否按 location 整表删除重建（否则失败轮次可能残留上一次的 16/17/26）。
- **R4 phenomena/significance 持久化缺口**：两字段不进 `AlertEntity`（`WeatherToDbExtKt.java:60-62`），DB 回读恒为空；若详情页预警卡片依赖现象/严重度文案，仅靠 `severityCode` 与 `eventDescription`。是否需要扩表不在本次「只改文档」范围。
- **R5 severity 映射无官方依据**：app 内未检索到 QWeather 字符串 severity→int 的映射（`severityCode` 为 TWC 服务端 int 直传，`ConvertAlert.java:30/38`）。自定义映射需与 UI 颜色/排序逻辑核对；`urgency/certainty` 实测可能为 `null`，不要假设非空。
- **R6 时间字段格式**：`issueTime/issueTimeZone` 官方 TWC 路径置空（`ConvertAlert.java:38`），QWeather 为 UTC ISO；mod 写入的格式需与预警卡片实际解析方式对齐（测试线取证）。`expireTime` 必须是 epoch 毫秒 long。
- **R7 UV 来源与缺失语义**：`uvIndex` 仅在 7d day0（字符串），now 无；0 是有效等级，缺失应省略条目而非置 0；负值是官方无数据档位（`GetTwcUV.java:28`）。
- **R8 单位与英制**：写入固定 metric 原生单位；不要在写入侧做英制换算。`pressure` hPa 与存储 MB 数值相等。`Index.unit` 字符串与 `unitType` 不入库，读侧 `DbToIndex` 重算；type=59/1/26 不被改写 unitType（59 仅温度换算）。
- **R9 计数口径**：题面「11 条」与枚举 14 个 type 不一致（§6），需 Organizer 确认是否只要求 9 新增或另有裁剪。
- **R10 未覆盖项**：`GetTwcUV` 的 `levelText` 官方文案资源、`GetWindDirectionIcon` 全部 8 个分支的图标反转语义、`health` 字段完整子结构（advice 等）未逐行展开；不影响主契约，构建期如遇显示问题再补证。
- **R11 接口稳定性**：新 v1 接口为私有域名（`qweather.api.host`），实测 200；需在构建线确认鉴权头/query 二选一的长期有效性与限流；旧 v7 air/warning 已确认 403 deprecated，不应回退。

---

## 10. 复现方式（只读，不打印 key）

在仓库根执行（Python3，凭据仅从 `local.properties` 读取；输出不含 key）：

```bash
cd /home/user/samsung-weather
python3 - <<'PY'
import urllib.request, urllib.error, gzip, json
p={}
for line in open('local.properties'):
    line=line.strip()
    if line and not line.startswith('#') and '=' in line:
        k,v=line.split('=',1); p[k.strip()]=v.strip()
key,host=p['qweather.api.key'],p['qweather.api.host']
def get(path, header=True):
    r=urllib.request.Request(f"https://{host}{path}")
    r.add_header('Accept-Encoding','gzip')
    if header: r.add_header('X-QW-Api-Key', key)
    try:
        with urllib.request.urlopen(r, timeout=12) as resp:
            raw=resp.read()
            if resp.headers.get('Content-Encoding')=='gzip': raw=gzip.decompress(raw)
            return resp.status, raw.decode('utf-8','replace')
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode('utf-8','replace')
for lat,lon in [("39.90","116.40"),("23.02","113.12")]:
    for path in [f"/airquality/v1/current/{lat}/{lon}?lang=zh",
                 f"/weatheralert/v1/current/{lat}/{lon}?lang=zh"]:
        st,body=get(path); print(lat,lon,path.split('?')[0],st,body[:200])
st,body=get("/v7/air/now?location=116.40,39.90&lang=zh&key="+key, header=False)
print("old air", st, body[:200])
PY
```

静态核验入口：

```bash
# type 常量与 setter
grep -n "const/16\|GetUV;->invoke\|GetHumidity;->invoke\|GetWind;->invoke\|GetDewPoint;->invoke\|GetPressure;->invoke\|GetVisibility;->invoke\|setUv\|setHumidity\|setWind\|setDewPoint\|setPressure\|setVisibility" \
  reverse/apk/smali_classes2/com/samsung/android/weather/data/source/local/converter/sub/DbToLifeIndex.smali
grep -n "const/16\|GetAQI;->invoke\|setAqi\|setPm10\|setPm25" \
  reverse/apk/smali_classes2/com/samsung/android/weather/data/source/local/converter/sub/DbToAirPollution.smali
```

---

## 11. 产物与提交

- 本报告：`docs/logs/mod15-reverse.md`
- 逆向记录追加：`docs/reverse-notes.md`（该文件此前不存在，本次新建并写入 mod.15 节）
- 任务板：`docs/logs/mod15-board.md`（逆向线置 done）
- 提交：当前分支 `feat/mod9-detail-standalone`，信息 `checkpoint(reverse): mod.15 index 契约与接口可用性`；仅包含上述 3 个文档文件。
- 未改动：`mod/` 代码、`scripts/`、`build/`、APK；未启动虚拟机/adb。
