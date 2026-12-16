# mod.15 独立验收日志（离线 / 静态 / JVM 边界）

- 验收时间：2026-12-17（Asia/Shanghai）
- 仓库：`/home/user/samsung-weather`
- 分支：`feat/mod9-detail-standalone`
- HEAD：`ad81f3eebe544981904a66ef70cf49caf40931a1`（测试线交接点）
- 验收对象：`build/Weather-1.1.30.60-mod.15.apk`、`work/out/wear-dto-jvm.json`、`work/out/wear-dto-jvm-2c.json`
- 验收方式：只读仓库；独立 Python 契约脚本 + `/tmp/user` 临时 JVM harness + reverse jadx/smali 静态链路复核。未启动 VM/adb，未连接真机，未修改代码、脚本、APK 或其他文档。

## 1. 复跑门禁

命令：

```bash
cd /home/user/samsung-weather
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.15.apk
python3 scripts/mod/check-index-schema.py
bash scripts/mod/test-icon-map.sh
```

结果：

| 门禁 | 退出码 | 关键输出 |
| --- | ---: | --- |
| `selfcheck.py` | 0 | `SELFCHECK PASSED`；APK/dex/Manifest/Badging/Builder/UI patch/mod.11–15 检查均 PASS；`mod.15` 段包含 type 常量、`lifeIndexList/airIndexList/alertList/compass16/windDirTo8/hjLevel/severityCode/parseAqiLevel`、air/alert v1 接口、best-effort 抓取、9 个 alert 字段等检查 |
| `check-index-schema.py` | 0 | `checked wear-dto-jvm.json: 1 weathers, 14 index elements`；`checked wear-dto-jvm-2c.json: 2 weathers, 28 index elements`；`index schema ok (11 fields non-null, 14 current types, alerts 9 keys)` |
| `test-icon-map.sh` | 0 | `icon map: 59/59 cases ok`；`305->4 306->4 104->25` |

产物哈希：

```text
a7a62dc1d47a462c45e6a0ee8747b3e9a8287f037b61e5f3ac2849074e946c0c  build/Weather-1.1.30.60-mod.15.apk
3e2c56a9d60cc6a3689015a886e45e65ec55c6ffe1b779d5dd44fa687661a83e  work/out/wear-dto-jvm.json
a5b59ade7d01badeb5ffe01cf2a49d07840e9f4bf72497ab53dd13614071b5a5  work/out/wear-dto-jvm-2c.json
```

## 2. 独立 DTO 契约断言

临时脚本：`/tmp/user/verify_contract.py`（验收结束后已清理）。

- SHA-256：`83f81ee08ab1e93b6a407536128f3bfc432cde370c0d696d9c70ef2204526a8a`
- 行数：256
- 不 import `scripts/mod/check-index-schema.py`，直接读取两份 payload、`work/qweather-samples/{now,7d,air,alert}.json`，并用 `git show 8bf7d8f:...WearDtoBuilder.java` 提取 mod.14 方法源码做逐字比较。

命令：

```bash
python3 /tmp/user/verify_contract.py
```

输出：

```text
independent contract assertions: 1266 checks, 0 failures
PASS: 14 current types/order, 11 non-null fields, UV/humidity/vis/pressure/dew/wind/AQI/PM, 2 alerts x9; 2-city complete; mod.14 solar/index source unchanged
```

### 2.1 城市与 index 集合

两份 payload 均通过：

- 单城市：`weathers=1`，current `indexList=14`。
- 双城市：`weathers=2`，每城 `indexList=14`，合计 28。
- 顺序固定为：

```text
13, 14, 55, 56, 57, 1, 27, 24, 58, 59, 18, 26, 16, 17
```

每个 current index 的 11 个字段均存在且类型正确：`type/category/level/priority/unitType/extra` 为整数，`value` 为数值，`levelText/webUrl/unit/description` 为字符串；未出现 JSON `null`。

### 2.2 mod.14 生活指数语义

`git show 8bf7d8f:mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java` 与当前 HEAD 中的以下方法逐字一致：

- `solarIndexList(JSONObject day0, String tz) throws Exception`
- `index(int type, String levelText, long epochMs) throws Exception`

因此 13/14/55/56/57 的生成逻辑未被 mod.15 改动。样例值与 `7d.json` 一致：

- 13 日出 `06:53`、14 日落 `17:41`。
- 55 月出 `14:20`、56 月落 `01:12`。
- 57 月相文案 `上弦月`，`level=8`、`value=-1`。

说明：官方 `Index.value` 是 float，epoch ms 超过 2^31 后存在 float32 量化；本样例时间戳误差在约 65.5 秒以内，且 `levelText` 精确匹配。该行为是 mod.14 既有实现，不是 mod.15 引入的字段语义反转。

### 2.3 mod.15 新增数值

以 `now.json`、`7d.json`、`air.json`、`alert.json` 为独立基准：

| type | 断言结果 |
| --- | --- |
| 1 UV | `value=4`，`levelText=中等` |
| 27 湿度 | `value=55`，与 `now.humidity` 一致 |
| 24 能见度 | `value=25`，与 `now.vis` 一致 |
| 58 气压 | `value=1015`，与 `now.pressure` 一致 |
| 59 露点 | `value=15`，与 `now.dew` 一致 |
| 18 风 | `value=11`；`levelText=SE`；`description=东南风`；`wind360=135` 罗盘码正确 |
| 26 AQI | `value=11`、`level=1`、`levelText=优`、`description=air.indexes[cn-mee].health.effect`（样例为 `空气令人满意，基本无污染`） |
| 16 PM10 | `value=6`、`level=1`、`levelText=优`、`unit=µg/m3` |
| 17 PM2.5 | `value=3`、`level=1`、`levelText=优`、`unit=µg/m3` |

### 2.4 预警

每城 `alerts=2`，每条均为 9 键且无 `null`：

```text
detailKey, eventDescription, severityCode, expireTime, issueTime,
issueTimeZone, linkURL, phenomena, significance
```

独立从 `alert.json` 计算并比对：

- `severityCode`：`minor=1`、`moderate=2`。
- `expireTime`：由 ISO8601 UTC 时间转 epoch ms。
- `issueTime`：保留原始 `issuedTime`。
- `issueTimeZone="UTC"`。
- `linkURL=""`。
- `phenomena=eventType.name`。
- `significance=severity`。
- `detailKey` 为原始 `id`；缺失时回退 `eventType.code + issuedTime`。

双城市的 28 条 index 与 4 条 alert 均完整。

## 3. 临时 JVM 边界测试

临时 harness：`/tmp/user/BoundaryHarness.java`。

- SHA-256：`3ba40387187acafdfedc7c5060de74dffed3fe8637648e80399143d246da86ef`
- 行数：212
- 编译：`source scripts/env-toolchain.sh` 后，用 `.cache/json.jar` 编译 `mod/src/.../WearDtoBuilder.java`、`mod/src/.../CityData.java` 和 harness 到 `/tmp/user/classes`。
- 仅反射调用私有方法 `lifeIndexList/airIndexList/alertList`，并通过公共 `buildWearDtoJson(...)` 验证 air/alert 为 null 的完整装配。

命令：

```bash
cd /home/user/samsung-weather
source scripts/env-toolchain.sh
mkdir -p /tmp/user/classes
javac -encoding UTF-8 -cp .cache/json.jar -d /tmp/user/classes \
  mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java \
  mod/src/com/samsung/android/watch/weather/mod/CityData.java \
  /tmp/user/BoundaryHarness.java
java -cp .cache/json.jar:/tmp/user/classes BoundaryHarness work/qweather-samples
```

输出：

```text
boundary harness checks=79, failures=0
PASS: air=null/alert=null, wind fallback/calm/missing, UV 0/missing/negative, PM thresholds, alert missing/null fields
```

逐项结论：

1. **air=null**：完整 payload 的 current `indexList=11`，类型为 `13,14,55,56,57,1,27,24,58,59,18`；不含 16/17/26，也没有 JSON `null` value 占位。直接调用 `airIndexList(null)` 返回空数组。
2. **alert=null**：完整 payload `alerts=[]`；直接调用 `alertList(null)` 也为空数组。
3. **风回退**：
   - 缺 `windSpeed`：不生成 type18。
   - `windSpeed=0` 且有风向：`levelText=NO`。
   - `windDir="无风"`：`levelText=NO`。
   - 有中文风向、无 `wind360`：`东南风 -> SE`，`description=东南风`。
   - `wind360=135`：优先得到 `SE`。
4. **UV**：
   - `uvIndex=0` 仍保留 type1，`value=0`、`levelText=弱`。
   - 字段缺失或为负数时省略 type1。
5. **PM 等级阈值**：构造最小 `cn-mee` air JSON，对 subIndex 50/51/100/101/150/151/200/201/300/301 实测，PM10 与 PM2.5 均得到：

```text
50->1, 51->2, 100->2, 101->3, 150->3, 151->4,
200->4, 201->5, 300->5, 301->6
```

6. **alert 缺省/显式 null**：
   - 无 `alerts` 数组：输出空数组。
   - `alerts=[{}]`：生成 1 条对象，9 键齐全且无 JSON null；`severityCode=0`、`expireTime=0`。
   - 字段显式为 `null`：同样不产生 null 字段，`issueTimeZone="UTC"`、`linkURL=""`。

## 4. 详情页可见性静态链路

### 4.1 生活指数卡片

`DetailIndexCardStateProvider` 对 UV/Humidity/Wind/DewPoint/Pressure/Visibility 的分支均为“策略开关 + 实体 `isNotEmpty()`”：

- `reverse/jadx/sources/.../DetailIndexCardStateProvider.java`
  - UV：约 82–119 行。
  - Humidity：约 121–158 行。
  - Wind：约 160–197 行。
  - DewPoint：约 199–236 行。
  - Pressure：约 238–275 行。
  - Visibility：约 277–314 行。
- 实体判空均为 `value == 999.0f`；Wind 的 `isNotEmpty()` 判 `speed == 999.0f`。对应：
  - `UV.java`、`Humidity.java`、`Wind.java`、`DewPoint.java`、`Pressure.java`、`Visibility.java`。
- 中国区策略 `ChinaPolicy.smali`：
  - `supportUV()`：1006 行，返回 1。
  - `supportHumidity()`：502 行，返回 1。
  - `supportWind()`：1052 行，返回 1。
  - `supportDewpoint()`：386 行，OneUI 版本门槛判断。
  - `supportPress()`：850 行，OneUI 版本门槛判断。
  - `supportVisibility()`：1030 行，OneUI 版本门槛判断。
  - 门槛常量为 `0xea60`（60000）；目标 Wear OS 6 / One UI 8 预期满足，但本次无真机/系统属性证据，列为待真机确认。

本次成功样例值为 UV=4、湿度=55、风速=11、露点=15、气压=1015、能见度=25，均不等于 999；边界值 UV=0、风速=0 也不是 999，因此不会被实体判空逻辑隐藏。

### 4.2 空气卡片

`DetailAirIndexCardStateProvider` 的中国区分支：

```java
if (weatherRegion.isChina()) {
    addAqi(...);
    addPm25(...);
}
```

- `reverse/jadx/sources/.../DetailAirIndexCardStateProvider.java` 约 84–101 行：CN 分支只添加 AQI 与 PM2.5。
- `ChinaPolicy.smali`：
  - `supportAQI()` 264 行返回 1。
  - `supportPM25()` 788 行返回 1。
  - `supportPM10()` 780 行返回 0。
- `AQI.isNotEmpty()` 仅在 `value == 999.0f` 时为空（`AQI.java` / `AQI.smali` 约 978–988 行）。

因此：

- 成功载荷 AQI=11、PM2.5=3 均非 999，CN 详情页静态链路具备显示条件。
- **PM10=6 已正确写入 indexList 并通过契约，但中国区官方策略 `supportPM10=false` 且 CN provider 不调用 `addPm10`，所以 CN 详情页不会渲染 PM10。** 这是官方区域策略，不是字段解析错误；若产品要求 CN 详情也展示 PM10，需要构建线/产品另行确认是否调整策略或 provider，本次验收未改代码。

### 4.3 预警卡片

`DetailAlertCardStateProvider` 的显示条件为：

```java
if (policyManager.supportAlert() && !weather.getAlerts().isEmpty()) {
    // 生成可见预警卡片
}
```

- `ChinaPolicy.smali` 280 行 `supportAlert()` 返回 1。
- 成功载荷 `alerts=2`，每条 9 键非空，静态链路满足显示条件。
- `alerts=[]` 时不会生成卡片。

### 4.4 空气接口失败时的 0 值占位风险（重要未决项）

生成 JSON 的 `condition.airPollution` 是 mod.14 既有空对象结构，三个 AQI 子对象均为 `value=0`、`level=0`、空文案；成功样例中也仍保留该结构。独立检查输出：

```json
{"aqi":{"value":0,"level":0,"levelText":"","title":"","phrase":"",...},
 "pm10":{"value":0,...},
 "pm25":{"value":0,...}}
```

但持久化与 DB 回读链路如下：

1. `WeatherToDbExtKt.toWeatherEntity(...)` 约 393–398 行把当前 `condition.indexList` 写入 `lifeIndexEntities`；`ForecastEntity.aqiIndex` 仅从 type26 取整数 AQI，缺失时为 -1。Room 实体没有持久化 `condition.airPollution` 嵌套对象。
2. `DbToWeatherExtKt.toCondition(...)` 约 126–149 行用 index 列表构造 Condition，并把 `airPollution` 传为 null。
3. `Condition.smali` 约 593–624 行在默认参数位创建 `AirPollution`；`AirPollution` 默认构造为三个 `AQI`，`AQI.smali` 约 227–236 行把默认 `value` 设为 `999.0f`。
4. `DbToAirPollution.smali` 仅在 indexList 中找到 type26/16/17 时调用对应 setter；缺失时保留默认 999。
5. `ConvertStorageToDisplay.reviseDetailCondition(...)` 约 173 行调用 `dbToAirPollution`，随后详情 provider 再判 `isNotEmpty()`。

**结论**：在“WearDto → Room 持久化 → DB 回读 → 详情页”的主链路中，空气接口失败且省略 16/17/26 时，不会把嵌套 JSON 的 0 当作有效 AQI/PM 卡片；默认 999 会被隐藏。

**残留风险（OBS-MOD15-01，未升级为已复现 BUG）**：`WearConverterKt.toWeather(...)` 约 175–200 行直接保留 `CurrentObservation`，因此若某条 UI/内存数据源路径在落库和 DB 回读之前直接使用该转换对象，嵌套 `airPollution.value=0` 可能通过 `AQI.isNotEmpty()`，出现空标题/0 值空气项。本次无真机、无集成测试，不能证明该内存路径被详情页使用。建议构建线在真机/集成测试中覆盖“空气接口失败”场景；若复现直接内存读取假 0 卡片，应升级为 BUG，并优先考虑空气失败时将 `emptyAqi()` 的 value 设为 999（或在转换层按 indexList 重建 AirPollution），本次验收未自行修改。

## 5. 验收矩阵

| 项 | 结果 | 证据 |
| --- | --- | --- |
| APK 自检 | PASS | `selfcheck.py` exit 0，`SELFCHECK PASSED` |
| index schema | PASS | 1 城 14 元素、2 城 28 元素，9 键 alert |
| 图标映射回归 | PASS | 59/59 |
| 独立 DTO 契约 | PASS | 1266 checks / 0 failures |
| 双城市完整性 | PASS | 每城 14 index、2 alerts；合计 28 index、4 alerts |
| UV/湿度/能见度/气压/露点/风 | PASS | 样例数值、文案、罗盘码与描述一致 |
| AQI/PM10/PM2.5 | PASS（数据层） | 11/1、6/1、3/1，等级文案正确 |
| 预警 9 键与时间/时区/链接 | PASS | 2 条；severity、epoch ms、UTC、空 linkURL 均断言 |
| 空气 null 边界 | PASS（indexList 层） | 11 个 type，无 16/17/26，无 value=null/0 占位 |
| alert null/缺字段/显式 null | PASS | `[]` 或 9 键非空对象；severity/expire 默认 0 |
| 风缺失/无风/中文回退/360 | PASS | 79 项 JVM 断言全过 |
| UV=0/缺失/负数 | PASS | 0 保留；缺失/负数省略 |
| PM 等级阈值 | PASS | 50/51/100/101/150/151/200/201/300/301 映射正确 |
| 详情页生活指数显示条件 | 静态 PASS，真机待验 | policy=true；实体仅 999 为空；样例无 999 |
| 详情页空气显示条件 | 静态 PASS（DB 主链路），内存路径待验 | CN 仅 AQI+PM25；AQI/PM25 非 999；DB 默认 999 |
| CN PM10 展示 | 官方策略不展示 | `supportPM10=false`，CN provider 不 addPm10；数据仍已落 indexList |
| 预警卡片显示条件 | 静态 PASS，真机待验 | `supportAlert=true` 且 alerts 非空；空数组隐藏 |
| 真机视觉/交互 | 未验证 | 未启动 VM/adb，无设备；需截图、表圈、点击与日志复核 |

## 6. 未决项与离线边界

1. **OBS-MOD15-01：空气失败的内存直读风险**。DB 回读主链路静态判定为默认 999 隐藏；WearConverter 直转内存对象仍带 0，需集成测试或真机确认是否存在落库前 UI 路径。若复现假 0 空气卡片，退回构建线修复。
2. **OBS-MOD15-02：CN PM10 不渲染**。这是官方 `supportPM10=false` 与 CN provider 分支的既有行为；若产品要求 CN 显示 PM10，需另行确认需求并改策略/UI。
3. **OBS-MOD15-03：float32 时间戳量化**。13/14/55/56 等 epoch ms 存在秒级量化，mod.14 已如此；显示文案精确。若后续要求毫秒级时间戳，应改字段类型或使用字符串时间。
4. **真机视觉未验证**：卡片布局、表圈滚动、预警展开、空气失败空态、PM 等级颜色、16 方位图标、issueTime 展示均需在 Wear OS 6 / One UI 8 目标设备或可复现 VM 上截图验证。
5. 本次未启动 VM/adb，未打印任何密钥；临时文件位于 `/tmp/user`，验收结束后清理。

## 7. 结论

**离线/静态验收结论：PASS（带 3 项观察项与真机验证边界）。**

门禁、独立契约、JVM 边界和详情页持久化/策略链路未发现字段语义反转、解析异常或成功数据被 999 误隐藏的阻断级问题。空气接口失败时的 indexList 省略与 Room 回读默认 999 路径成立；但“WearConverter 内存直读”路径的假 0 风险需真机/集成测试闭环，若复现应升级为 BUG 并退回构建线。
