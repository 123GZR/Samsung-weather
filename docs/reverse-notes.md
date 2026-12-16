# 逆向记录（reverse-notes）

> 跨 mod 的反编译核验流水。完整证据见各 `docs/logs/modNN-reverse.md`；本文件只存结论索引与关键行号。

## mod.15 — 生活指数/空气 indexList 契约与和风新接口（2026-12-16）

完整报告：[`docs/logs/mod15-reverse.md`](logs/mod15-reverse.md)。分支 `feat/mod9-detail-standalone`。

- **type 分发**：`DbToLifeIndex.smali` 中 1=UV(`:176`/invoke `:339`/setUv `:343`)、27=湿度(`:365`/`:405`/`:425`)、18=风(`:457`/`:497`/`:521`)、59=露点(`:552`/`:576`/`:580`)、58=气压(`:602`/`:642`/`:662`)、24=能见度(`:686`/`:726`/`:740`)；`DbToAirPollution.smali` 中 26=AQI(`:213`/`:247`/`:271`)、16=PM10(`:302`/`:336`/`:356`)、17=PM2.5(`:380`/`:414`/`:428`)。
- **字段读取**：UV 读 value/levelText/description/webUrl，level 由 value 自算（`GetTwcUV.java:28`，负值→110）；风 levelText 是罗盘码 E/N/NE/.../NO（`GetWindImpl.java:167,171-216`）；湿度/露点/气压/能见度只读 value/description/webUrl；AQI/PM 读 value/level/levelText/webUrl（`GetTwcAQI.java:25-33`），PM 数值为 µg/m³ 浓度，26 为 AQI 指数。
- **AQI 分级**：中国 HJ6332012，level 1..6（`AQIC.java:240-272`），`getMaxValue=500`、`aboveNormal=level>=5`；等级由服务端给，app 不按数值判级。QWeather 新接口 `indexes[0].level` 是**字符串** `"2"`、`category` 是中文；PM 等级需由 `pollutants[].subIndexes[].aqi` 推导。
- **持久化**：`IndexJsonAdapter` 11 字段显式 null 抛异常、缺字段走默认（字符串 `""`）；`toIndexEntity`（`WeatherToDbExtKt.java:340-342`）把 `unit` 固定传 null、`unitType` 不入库；`IndexEntity` 仅 11 列。读侧 `DbToIndex`（`:18-58`，smali `:99-310`）对 24/27/58/59/16/17/18 换算或重写 unitType；type 1/26/59 等不被改写（59 仅温度换算）。
- **单位口径（providerName=TWC 全球 metric）**：C、km/h、km、mbar(=hPa)、%、µg/m³（`GetStorageUnits.java:25-31`）；QWeather now 原生同口径，写入不换算；英制由读侧 `DbToIndex` 转换。枚举码：UGM3/KMH/KM/MB/PERCENT=0，HPA=2，CELSIUS=1。
- **接口实测（2026-12-16）**：旧 `/v7/air/now`、`/v7/warning/now` 均 403 deprecated；新 `/airquality/v1/current/{lat}/{lon}?lang=zh` 200（`indexes`+`pollutants`）；新 `/weatheralert/v1/current/{lat}/{lon}?lang=zh` 200，北京 2 条、佛山 `metadata.zeroResult=true` 且 `alerts=[]`。新接口支持 `X-QW-Api-Key` 头或 query key；v1 无顶层 `code`，成功看 HTTP 200。
- **预警**：域 `Alert` 9 字段（`Alert.java:18-26`，字符串非空、severityCode int、expireTime long）；`AlertEntity` 仅 8 列，`phenomena/significance` 不入库（`WeatherToDbExtKt.java:60-62`）；QWeather v1 无 linkURL，severity 为字符串（实测 `minor`）且无官方 int 映射；`issuedTime/expireTime` 为 UTC ISO。
- **失败策略建议**：air 失败时省略 16/17/26（勿写 0 占位）；需构建线确认嵌套 `airPollution` 空对象与 Index 表整表替换。详见报告 §9 风险 R1-R11。
