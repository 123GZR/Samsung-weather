# mod.15 构建线记录：详情页生活指数 / 空气 / 预警补全

- 日期：2026-12-17（CST）
- 分支：`feat/mod9-detail-standalone`（任务板原写 `feat/build`，实际在当前分支提交，见任务板说明）
- 基线：`e679f8d checkpoint(reverse): mod.15 index 契约与接口可用性`
- 提交信息：`checkpoint(build): mod.15 详情页生活指数/空气/预警补全`
- 范围：仅改逆向交接允许的 3 个 Java、3 个脚本、本日志与任务板；未改反向源码、未改其他文档章节；未启动虚拟机/adb。

## 1. 产物

| 项 | 值 |
| --- | --- |
| APK 绝对路径 | `/home/user/samsung-weather/build/Weather-1.1.30.60-mod.15.apk` |
| 大小 | `29026123` 字节（约 27.68 MiB） |
| SHA-256 | `a7a62dc1d47a462c45e6a0ee8747b3e9a8287f037b61e5f3ac2849074e946c0c` |
| versionName / versionCode | `1.1.30.60` / `113060000`（aapt badging 与原版一致） |
| 签名 | apksigner `Verifies`；v3=true，v1/v2/v3.1/v4=false（与 mod.9~mod.14 历史构建完全一致，minSdk 30 下的既有签名形态） |
| 证书 | `CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN`；SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79` |
| dex 方法核验 | `classes4.dex` 内含 `fetchAir`/`fetchAlert`/`indexValue`/`lifeIndexList`/`airIndexList`/`alertList`/`severityCode` |

> `build/` 与 `work/` 均被 `.gitignore` 忽略，APK 与 `air.json`/`alert.json` 样例不进 git（与既有 `now/24h/7d.json` 样例一致）。

## 2. 真实接口样例（本地保存，不含 key）

凭据仅从仓库根 `local.properties` 读取（`qweather.api.key` / `qweather.api.host`），请求带 `X-QW-Api-Key` 头与 `key` query，手动解 gzip；响应体不含 key。

- `work/qweather-samples/air.json`：佛山 `23.02/113.12`，`GET /airquality/v1/current/23.02/113.12?lang=zh` → HTTP 200；`indexes[code=cn-mee]` AQI=11、`level="1"`、`category="优"`、`health.effect` 非空；`pollutants` 含 `pm2p5`（浓度 3.0，subIndex cn-mee aqi=5）、`pm10`（浓度 6.0，subIndex aqi=6）。
- `work/qweather-samples/alert.json`：北京 `39.90/116.40`，`GET /weatheralert/v1/current/39.90/116.40?lang=zh` → HTTP 200，`alerts` 2 条（`metadata.zeroResult=false`），均 `severity=minor`、`color.code=blue`、`eventType.name=大风`。
- 复现：见 `docs/logs/mod15-reverse.md` §10（只读、不打印 key）；把路径换成上述两个 v1 路径即可。

## 3. JVM payload 关键值（佛山样例，单/双城市一致）

`currentObservation.condition.indexList` 顺序为 solar(13/14/55/56/57) → life(1/27/24/58/59/18) → air(26/16/17)，共 14 条；13/14/55/56/57 与 mod.12 完全一致。

| type | value | level | levelText | description / unit |
| --- | --- | --- | --- | --- |
| 1 UV | 4 | 0（GetTwcUV 自算） | `中等` | 7d `daily[0].uvIndex`；0 为有效值，缺失/负值/解析失败省略 |
| 27 湿度 | 83 | 0 | `""` | `%`，缺失省略 |
| 24 能见度 | 21 | 0 | `""` | km，缺失省略 |
| 58 气压 | 1013 | 0 | `""` | hPa（与 mbar 等值），缺失省略 |
| 59 露点 | 8 | 0 | `""` | °C，缺失省略 |
| 18 风 | 11 | 0 | `SE`（wind360=135 四舍五入 16 方位） | description=`东南风`；风速 0/含「无风」→`NO`；无角度时中文映射 8 方位；无法解析 `""` |
| 26 AQI | 11 | 1（parseInt `"1"`） | `优` | description=`空气质量令人满意，基本无空气污染。` |
| 16 PM10 | 6 | 1（subIndex aqi=6 按 HJ 推导） | `优` | unit=`µg/m3` |
| 17 PM2.5 | 3 | 1（subIndex aqi=5 推导） | `优` | unit=`µg/m3` |

预警 `weather.alerts` 2 条，每条 9 键齐全且无 JSON null：

- `detailKey`=原始 `id`；`eventDescription`=description（空则回退 headline）；`severityCode`=1（minor；unknown=0/minor=1/moderate=2/severe=3/extreme=4，缺失按 color blue=1/yellow=2/orange=3/red=4 兜底）。
- `expireTime` 为 epoch ms long：`2026-12-17T22:00Z`→`1797544800000`、`2026-12-17T08:05Z`→`1797494700000`（解析失败 0L）。
- `issueTime`=`2026-12-16T09:10Z`/`2026-12-16T08:17Z`；`issueTimeZone="UTC"`；`linkURL=""`；`phenomena="大风"`；`significance="minor"`。

双城市 payload（`wear-dto-jvm-2c.json`）两个 weather 均含完整 14 type 与 2 条预警。

## 4. 门禁输出（复现命令）

```bash
cd /home/user/samsung-weather
source scripts/env-toolchain.sh
bash scripts/mod/gen-payload-jvm.sh
python3 scripts/mod/check-index-schema.py
bash scripts/mod/build-mod-apk.sh reverse/apk-mod build/Weather-1.1.30.60-mod.15.apk
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.15.apk
```

- gen：`JVM payload -> work/out/wear-dto-jvm.json`、`...-2c.json`（JVM 编译同一份 `WearDtoBuilder.java` + `CityData.java`）。
- schema：
  - `checked wear-dto-jvm.json: 1 weathers, 14 index elements`
  - `checked wear-dto-jvm-2c.json: 2 weathers, 28 index elements`
  - `index schema ok (11 fields non-null, 14 current types, alerts 9 keys)`，退出 0。
- build：`[5/5] apksigner sign + verify` → `Verifies`；退出 0。
- selfcheck：`180 PASS / 0 FAIL`，`SELFCHECK PASSED`，退出 0。其中 `mod15_checks()` 覆盖：9 个 type 常量、7 个新方法、CityWeather 4/6 参构造、buildWearDtoJson 8/10 参重载、air 空值/cn-mee 门控且无 `emptyAqi()` 零占位、PM 单位、预警 9 键与 severity/color 映射、v1 路径、旧 `/v7/air/now`、`/v7/warning/now` 禁止出现、ModUpdater 两条尽力拉取日志与 6 参组装、核心 `fetchAll` 语义保留；并实跑 schema + 读取单/双城市 payload 断言上述关键值。

## 5. 代码改动要点

- `WearDtoBuilder`：`CityWeather` 增可空 `air`/`alert`，保留 4 参构造（delegate null）并新增 6 参；`buildWearDtoJson` 保留 8 参签名（delegate null）并新增 10 参（air/alert）重载，多城市改用 `item.air/item.alert`；当前观测 `indexList = solarIndexList + lifeIndexList(now,day0) + airIndexList(air)`，13/14/55/56/57 实现原样保留（3 参 `index()` 未改，新增条目走独立 `indexValue()`）；`condition.airPollution` 既有空对象结构未动；`weather.alerts` 由 `alertList()` 生成，缺失/空写 `[]`。
- `QWeatherClient`：新增 `fetchAir`/`fetchAlert`，路径 `/airquality/v1/current/{lat}/{lon}`、`/weatheralert/v1/current/{lat}/{lon}`（lat/lon 路径参数），带 `X-QW-Api-Key` 头与 key query、手动 gzip、HTTP 200 判定；air 要求 `indexes` 非空否则 IOException；`fetchAll` 核心三接口任一失败即抛的语义不变。
- `ModUpdater.refreshCities`：核心 `fetchAll` 成功后，air/alert 各自 try/catch，失败仅 `Log.d` 输出 `air fetch failed city=...` / `alert fetch failed city=...` 并传 null，不影响整轮；以 6 参构造组装 `CityWeather`。

## 6. 已知问题 / 未决

1. 未启动虚拟机/adb，未做真机或模拟器渲染取证；本线验证到 JVM payload、schema、dex 方法、APK 构建/签名与静态自检。详情页卡片实际显示（尤其 16 方位中间码图标、预警时间格式）需测试线/真机复核。
2. PM10/PM2.5 等级按污染物 `subIndexes[code=cn-mee].aqi` 与 HJ 633-2012 阈值推导（逆向 R1）；QWeather 不直接给 PM 等级文案，边界值（50/100/150/200/300）与官方 TWC 服务端 `levelLocalText` 可能存在口径差异。
3. 风 `levelText` 按题面输出 16 方位码；官方 `GetWindDirectionIcon` 仅核验到 8 方位 + `NO`（逆向 §3.2），NNE/ENE 等中间方位的图标可能回退默认，但 `description` 中文风向仍展示。
4. `phenomena`/`significance` 不写入 `AlertEntity`（仅 8 列，逆向 R4），DB 回读恒为空；`issueTime` 保留原始 UTC ISO、`issueTimeZone="UTC"`，UI 如何解析/格式化待真机确认（R6）。
5. air/alert 为尽力拉取：air 失败或无 cn-mee 时 16/17/26 全部省略（不写 0 占位）；alert 失败或空结果写 `[]`。旧 `/v7/air/now`、`/v7/warning/now` 已 403 deprecated，本线未接入。
6. `work/`、`build/` 被 gitignore：`air.json`/`alert.json` 与 APK 仅存本地，未随提交入库（与 `now/24h/7d.json` 一致）；需复现可按 §2/§4 重新抓取与构建。
