# mod.15 测试线记录：包体/签名/静态取证与真机部署取证清单

- 日期：2026-12-17（CST）
- 分支：`feat/mod9-detail-standalone`
- HEAD：`67edb9e90ff48fa103547b264eaa259a12940585`（短 `67edb9e`）
- 构建交接：`docs/logs/mod15-build.md`
- 被测产物：`build/Weather-1.1.30.60-mod.15.apk`（29026123 B）
- 测试性质：**只读静态取证 + 回归脚本 + 夹具安全断言**。未启动 QEMU/AVD、未执行 `adb install`、未连接真机；运行期渲染/联网/真机日志留待用户侧按 §7 清单执行。

## 0. 结论摘要

| 项 | 结果 |
| --- | --- |
| 分支/HEAD | 与构建线一致：`feat/mod9-detail-standalone` @ `67edb9e`，工作区干净（取证时） |
| 环境 | `adb devices` 为空（无真机/模拟器）；无 `qemu`/`emulator` 进程（VM 空闲） |
| APK 完整性 | SHA-256、字节数与构建报告**完全一致**；`apksigner verify` = `Verifies`，仅 v3 签名 |
| 版本/包名 | `com.samsung.android.watch.weather`，versionName `1.1.30.60`，versionCode `113060000`，minSdk 30 / targetSdk 36 |
| dex 注入隔离 | 相对 mod.14，仅 `classes4.dex` 内容变化；`classes.dex`/`classes2.dex`/`classes3.dex` 哈希逐字节相同；原始包无 `classes4.dex` |
| 新增方法/URL | `WearDtoBuilder`（`lifeIndexList`/`airIndexList`/`alertList`/`indexValue`/`alerts` 键）、`QWeatherClient.fetchAir/fetchAlert`、`ModUpdater` 内 `invoke-virtual` 调用均在 `classes4.dex` 反汇编中确认 |
| 废弃接口 | `classes4.dex` 中 `/v7/air/now`、`/v7/warning/now` 字符串计数均为 **0**；新路径 `/airquality/v1/current/`、`/weatheralert/v1/current/` 各 1 处 |
| 回归 | `test-icon-map.sh` 59/59 PASS；`check-index-schema.py` 退出 0（14/28 index、alerts 9 键） |
| 夹具安全 | `air.json`/`alert.json` 不含真实 key（32 位）、无凭据字段、无 `X-QW-Api-Key` 头文本 |
| 待真机验证 | 16 方位中间码图标、`issueTime` 渲染、PM 等级边界、预警卡片实际展示、联网失败降级（见 §8） |

> **对任务书的一处事实修正（重要）**：任务书要求按 logcat tag `WeatherMod` 过滤，但对 `classes4.dex` 做字符串与反汇编取证，**不存在 `WeatherMod` 字面量（计数 0）**。mod.15 实际使用的日志 tag 是 **`[WEATHER-MOD]`**（`const-string ... "[WEATHER-MOD]"`，string@01cd），`air fetch failed city=` / `alert fetch failed city=` 与成功日志均挂在该 tag 下。真机过滤请用 `[WEATHER-MOD]` 或直接 grep 消息体（见 §7.3）。

---

## 1. 环境取证（无设备 / VM 空闲）

命令（先加载工具链）：

```bash
cd /home/user/samsung-weather
source scripts/env-toolchain.sh
adb devices -l
ps aux | grep -i 'qemu\|emulator' | grep -v grep
```

原始输出：

```text
===ADB DEVICES===
List of devices attached

exit=0
===QEMU/EMU===
grep_exit=1
```

判定：

- `adb devices -l` 表头后无任何设备行，`adb` 退出码 0 → **当前无真机、无模拟器连接**（也无 offline/unauthorized 设备）。
- `ps aux | grep -i 'qemu\|emulator' | grep -v grep` 无输出，grep 退出码 1（无匹配）→ **无 QEMU/模拟器进程，VM 未被占用**。

> 按任务约束，本线**不启动** QEMU/AVD（已知无 KVM + TCG 启动约 195s、TLS 受限），也不执行安装。

## 2. APK 校验（只读）

### 2.1 文件与哈希

```bash
ls -l build/Weather-1.1.30.60-mod.15.apk
sha256sum build/Weather-1.1.30.60-mod.15.apk
stat -c '%s bytes' build/Weather-1.1.30.60-mod.15.apk
```

输出：

```text
-rw-r--r-- 1 user user 29026123 Dec 17 00:29 build/Weather-1.1.30.60-mod.15.apk
a7a62dc1d47a462c45e6a0ee8747b3e9a8287f037b61e5f3ac2849074e946c0c  build/Weather-1.1.30.60-mod.15.apk
29026123 bytes
```

与 `docs/logs/mod15-build.md` §1 报告逐项一致：SHA-256 `a7a62dc1…e946c0c`、大小 `29026123` B。

### 2.2 签名

```bash
apksigner verify --print-certs -v build/Weather-1.1.30.60-mod.15.apk
```

输出（节选）：

```text
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): false
Verified using v3 scheme (APK Signature Scheme v3): true
Verified using v3.1 scheme (APK Signature Scheme v3.1): false
Verified using v4 scheme (APK Signature Scheme v4): false
Verified for SourceStamp: false
Number of signers: 1
Signer #1 certificate DN: CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN
Signer #1 certificate SHA-256 digest: 0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79
Signer #1 certificate SHA-1 digest: 9ed399b89f681cf4f62b419f31b2f9d737300cba
Signer #1 certificate MD5 digest: daec2db1852f57cb049d195e2daa1a71
Signer #1 key algorithm: RSA
Signer #1 key size (bits): 2048
```

判定：`Verifies`，仅 v3 为 true，与 mod.9~mod.14 既有签名形态、证书 DN/SHA-256 完全一致（同签名可 `adb install -r` 覆盖、保留城市数据）。

### 2.3 badging

```bash
aapt dump badging build/Weather-1.1.30.60-mod.15.apk \
  | grep -E '^(package|sdkVersion|targetSdkVersion|application-label|uses-permission)'
```

输出（首行与 SDK；权限为节选）：

```text
package: name='com.samsung.android.watch.weather' versionCode='113060000' versionName='1.1.30.60' platformBuildVersionName='16' platformBuildVersionCode='36' compileSdkVersion='36' compileSdkVersionCodename='16'
sdkVersion:'30'
targetSdkVersion:'36'
uses-permission: name='android.permission.INTERNET'
uses-permission: name='android.permission.ACCESS_NETWORK_STATE'
uses-permission: name='android.permission.ACCESS_FINE_LOCATION'
uses-permission: name='android.permission.ACCESS_BACKGROUND_LOCATION'
...（其余为既有三星/穿戴权限，未新增）
```

判定：包名、versionName/versionCode 与构建报告及原版一致；`INTERNET`/定位等权限为既有声明，本线未新增权限。

## 3. dex 级取证

### 3.1 解包（临时目录，结束清理）

```bash
TMP=$(mktemp -d /tmp/mod15-forensics.XXXXXX)   # 本次为 /tmp/mod15-forensics.fLyuuQ
unzip -q build/Weather-1.1.30.60-mod.15.apk -d "$TMP/m15"
ls -l "$TMP/m15"/*.dex
xxd -l 8 "$TMP/m15/classes4.dex"
```

```text
-rw-r--r-- 1 user user 8199492 ... classes2.dex
-rw-r--r-- 1 user user  418872 ... classes3.dex
-rw-r--r-- 1 user user   80348 ... classes4.dex
-rw-r--r-- 1 user user 8726032 ... classes.dex
00000000: 6465 780a 3033 3900  dex.039.
```

`classes4.dex` 为合法 DEX（magic `dex\n039\0`），体积小（约 80 KB），符合“mod 注入 dex”特征。

### 3.2 官方 dex 是否被误改（original / mod.14 / mod.15 内容哈希）

对每个 APK 内 dex 条目按**解压后字节**计算 SHA-256（`unzip -p … | sha256sum`）：

| dex | 原始 `work/Weather-1.1.30.60-original.apk` | mod.14 | mod.15 |
| --- | --- | --- | --- |
| `classes.dex` | `7b32d5f767781e41c1236a3fe223334c378230af4dbe08e34d2532fdfc98fd7a` | `ed43fcb8653a247d0626bd261fe37c51b2535afaf3f6c58a1f6b21ef3af22cca` | `ed43fcb8653a247d0626bd261fe37c51b2535afaf3f6c58a1f6b21ef3af22cca` |
| `classes2.dex` | `9ba86f6179f9a8f6bd581c47f6152183a853ba249d0273659b5e9793ac1c090f` | `86319618d3d120be54fc40162ab4e089b998313db30a07e812184293c68397c8` | `86319618d3d120be54fc40162ab4e089b998313db30a07e812184293c68397c8` |
| `classes3.dex` | `698a5ef89f14513eccd83a1737d403556b466251f0846de877d48c43a8eb52ac` | `ff24e344d4610689883fdbdf097389758cb4a2dc64a3e45b5605bfac80a18ca6` | `ff24e344d4610689883fdbdf097389758cb4a2dc64a3e45b5605bfac80a18ca6` |
| `classes4.dex` | **原始包不存在** | `4a4425da3c96fc91c37e4c495fd095c22b4dee479e7a6998b8853e81a2bbd066` | `3bf889cc512f75f0444d38aec282325a42f4607da6149958674ba9efe047c3a5` |

判定：

- **mod.15 相对紧邻上一版 mod.14，`classes.dex`/`classes2.dex`/`classes3.dex` 哈希完全相同**，本构建线未改动这三个 dex；唯一变化是注入 dex `classes4.dex`（`4a4425da…` → `3bf889cc…`）。
- 原始官方包只有 `classes.dex`/`classes2.dex`/`classes3.dex`，**无 `classes4.dex`**；`classes4.dex` 是 mod 线新增的注入 dex（mod.9 起的自有类载体）。
- mod.15 的 `classes/2/3` 与原始包不同，是 **mod.9~mod.14 各历史线累积修改**所致（非本线误改）；本线改动面隔离在 `classes4.dex`，与构建报告“仅改 3 个 Java”一致。

### 3.3 classes4 类清单

```bash
dexdump "$TMP/m15/classes4.dex" | grep "Class descriptor" \
  | grep -iE "WearDtoBuilder|QWeatherClient|ModUpdater"
```

```text
: 'Lcom/samsung/android/watch/weather/mod/ModUpdater$$ExternalSyntheticLambda0;'
: 'Lcom/samsung/android/watch/weather/mod/ModUpdater$1;'
: 'Lcom/samsung/android/watch/weather/mod/ModUpdater;'
: 'Lcom/samsung/android/watch/weather/mod/QWeatherClient;'
: 'Lcom/samsung/android/watch/weather/mod/WearDtoBuilder$CityWeather;'
: 'Lcom/samsung/android/watch/weather/mod/WearDtoBuilder;'
```

### 3.4 关键字符串计数（`strings -a`，dex 字符串池每串唯一）

```bash
for tok in lifeIndexList airIndexList alertList indexValue fetchAir fetchAlert \
  "/airquality/v1/current/" "/weatheralert/v1/current/" \
  "/v7/air/now" "/v7/warning/now" \
  "air fetch failed city=" "alert fetch failed city="; do
  printf '%-32s %s\n' "$tok" "$(strings -a classes4.dex | grep -F -c "$tok")"
done
```

```text
lifeIndexList                    1
airIndexList                     1
alertList                        1
indexValue                       1
fetchAir                         1
fetchAlert                       1
/airquality/v1/current/          1
/weatheralert/v1/current/        1
/v7/air/now                      0
/v7/warning/now                  0
air fetch failed city=           1
alert fetch failed city=         1
```

补充：

- 预警 JSON 键 `alerts` 精确存在 1 次（`strings | grep -F -x alerts` 命中）。
- 路径相关字符串去重后为：`/airquality/v1/current/`、`/weatheralert/v1/current/`、`/v7/weather/`（保留的核心 now/24h/7d 接口前缀），以及错误文案 `!QWeather airquality indexes empty`。**未出现**已废弃的 `/v7/air/now`、`/v7/warning/now`；`/v7/weather/` 是既有核心三接口，不属于被禁的 air/warning 路径。

### 3.5 方法定义与调用关系（dexdump -d 反汇编）

```bash
dexdump -d "$TMP/m15/classes4.dex" > "$TMP/d4-disasm.txt"
```

`QWeatherClient` 方法定义：

```text
6080:      name          : 'fetchAir'
6088: ... QWeatherClient.fetchAir:(Lcom/samsung/android/watch/weather/mod/CityData;)Lorg/json/JSONObject;
6115:      name          : 'fetchAlert'
6123: ... QWeatherClient.fetchAlert:(Lcom/samsung/android/watch/weather/mod/CityData;)Lorg/json/JSONObject;
```

`WearDtoBuilder` 方法定义（含 8/10 参 `buildWearDtoJson` 重载）：

```text
6355:      name          : 'airIndexList'
6421:      name          : 'alertList'
6657/6819/6855: name : 'buildWearDtoJson'   # 多个重载（含新增 10 参 air/alert）
8226:      name          : 'indexValue'
8350:      name          : 'lifeIndexList'
```

`ModUpdater.refreshCities` 内对 air/alert 的**实际调用**（`invoke-virtual`）：

```text
005e7e: ... invoke-virtual {v4, v9}, Lcom/.../QWeatherClient;.fetchAir:(Lcom/.../CityData;)Lorg/json/JSONObject; // method@00d0
005ed6: ... invoke-virtual {v4, v9}, Lcom/.../QWeatherClient;.fetchAlert:(Lcom/.../CityData;)Lorg/json/JSONObject; // method@00d1
```

失败分支（try/catch，尽力拉取，仅 `Log.d` 后传 null）：

```text
005e5e: const-string v7, "[WEATHER-MOD]" // string@01cd
005ea2: const-string v13, "air fetch failed city="   // 拼接 city.name + 异常
005ece: invoke-static {v7, v0}, Landroid/util/Log;.d:(Ljava/lang/String;Ljava/lang/String;)I
005efa: const-string v14, "alert fetch failed city="
005f26: invoke-static {v7, v0}, Landroid/util/Log;.d:(...)I
```

成功/落库日志（同 tag `[WEATHER-MOD]`）：

```text
"mod refresh: source="   （refresh 触发/来源）
"save weathers ok"       （string@0420，line 5156）
"data sync ok"           （string@0256，line 5218）
```

核心 `fetchAll` 失败语义保留（任一核心接口失败即抛）：

```text
"fetch failed city="
"all city fetch failed, keep cached data"
"toWearDto returned null, abort round"
"empty weathers, abort round"
"refresh cities failed: "
```

判定：任务要求的新增类/方法与调用链在字节码层面全部成立；air/alert 为核心 `fetchAll` 成功后的尽力拉取，失败不阻断整轮。

## 4. 回归脚本（只读运行，未改文件）

```bash
source scripts/env-toolchain.sh
bash scripts/mod/test-icon-map.sh
python3 scripts/mod/check-index-schema.py
```

输出与退出码：

```text
icon map: 59/59 cases ok
305->4 306->4 104->25
icon_exit=0

checked wear-dto-jvm.json: 1 weathers, 14 index elements
checked wear-dto-jvm-2c.json: 2 weathers, 28 index elements
index schema ok (11 fields non-null, 14 current types, alerts 9 keys)
schema_exit=0
```

说明：`check-index-schema.py` 读取 `work/out/wear-dto-jvm*.json`（构建线已生成的 JVM payload），本线仅执行校验，未重新生成或修改任何文件。

## 5. 样例夹具密钥安全断言

凭据仅从仓库根 `local.properties` 读取（`qweather.api.key` / `qweather.api.host`）；`local.properties`、`work/`、`build/` 均被 `.gitignore` 忽略。

断言方式（Python 内联；**只输出属性名与长度，不打印 key 值**）：

1. 从 `local.properties` 解析 `qweather.api.key`（长度 32）。
2. 对 `work/qweather-samples/air.json`、`alert.json`：
   - 断言真实 key 子串**不存在**于响应文本；
   - 扫描凭据类 JSON 字段名（`key/token/secret/apikey/api_key/X-QW-Api-Key` 等，仅列字段名）；
   - 断言不含 `X-QW-Api-Key` 请求头文本；
   - 仅列出顶层 JSON 键名。

结果：

```text
qweather.api.key present in local.properties: True (length=32)
--- air.json: bytes=2583
    contains real api key value: False
    credential-like JSON field names: none
    contains X-QW-Api-Key header text: False
    top-level JSON keys: ['indexes', 'metadata', 'pollutants']
--- alert.json: bytes=3223
    contains real api key value: False
    credential-like JSON field names: none
    contains X-QW-Api-Key header text: False
    top-level JSON keys: ['alerts', 'metadata']
FIXTURE SECURITY ASSERTION: PASS (no key value / credential fields)
```

判定：两份样例仅含和风响应体（air：`indexes/metadata/pollutants`；alert：`alerts/metadata`），无 key 泄漏。

## 6. 取证产物与清理

- 解包临时目录：`/tmp/mod15-forensics.fLyuuQ/`（含 `m15/` 与 `d4-disasm.txt`）。**取证结束后已删除**（见 §9）。
- 本线未在仓库内新增 APK/样例副本（`build/`、`work/` 被 gitignore）；未修改代码、脚本、APK 或其他文档。

## 7. 真机（Galaxy Watch 4 Classic LTE）无线 ADB 部署与取证清单

> 适用：真机 Wear OS 6 / One UI 8，与构建签名一致（v3，证书 SHA-256 `0ad7b890…c79`）。以下命令在**能访问该 APK 的电脑**上执行；APK 当前仅在云电脑 `build/` 下，若在本地 Windows 执行，需先把 APK 取到本地（或 `adb push` 到手表可访问位置）。本测试线**未执行**以下任何安装/连接动作。

### 7.1 无线 ADB 连接（手表端）

1. 手表：设置 → 系统 → 开发者选项 → 无线调试 → 打开；点「使用配对码配对设备」，记录 `IP:端口` 与 6 位配对码。
2. 电脑（与手表同一 Wi-Fi）：

```bash
adb pair 192.168.x.x:37xxx        # 输入配对码
adb connect 192.168.x.x:5555      # 用无线调试页当前显示的连接端口（每次开关可能变化）
adb devices -l                    # 出现 device 即通
```

- 若 `failed to connect`：确认同网段/Wi-Fi、无线调试保持打开、端口为当前页显示值；必要时重新配对。
- 参考既有流程：`docs/parts/standalone.md` §6.4。

### 7.2 安装（覆盖、保留城市数据）

```bash
# 方式 A：APK 已在执行 adb 的电脑本地
adb install -r -t build/Weather-1.1.30.60-mod.15.apk

# 方式 B：APK 仍在云电脑，先取到本地；或推到手表后安装（按实际路径）
adb push build/Weather-1.1.30.60-mod.15.apk /sdcard/Download/
adb install -r -t /sdcard/Download/Weather-1.1.30.60-mod.15.apk
```

- 与 mod.14 同签名、同 versionCode（`113060000`），`-r` 覆盖安装保留 `weather_mod_cities.xml` 等城市数据；**不要**加 `-r` 之外的清数据参数，除非明确要重置。
- 若出现签名不一致（如误装了其他签名包），需先卸载再装（会清数据）；本包与 mod.9~14 同证书，正常不会触发。
- 安装成功判据：`Success`；可记录 `adb shell dumpsys package com.samsung.android.watch.weather | grep -E 'versionCode|lastUpdateTime'`。

### 7.3 触发刷新与 logcat

**触发方式（二选一，优先手动）：**

- 前台：打开天气 → 进入任一城市详情 → 点刷新按钮；或在 mod.10 自有「设置」页点「立即刷新」（`ModUpdater.refreshIntent()` 广播）。
- 自动：等待一个刷新周期。`ModConfig` 默认 `refresh.minutes=60`（`mod/src/.../ModConfig.java`），即约 60 分钟；若设置页改过间隔以实际为准。

**抓日志（tag 以静态取证为准，是 `[WEATHER-MOD]`，不是 `WeatherMod`）：**

```bash
# 实时看 mod 全部日志（推荐）
adb logcat -v threadtime | grep -E '\[WEATHER-MOD\]'

# 只看 air/alert 失败（消息体过滤，最稳）
adb logcat -v threadtime | grep -E 'air fetch failed city=|alert fetch failed city='

# 按 tag 精确过滤（注意 tag 含方括号，需引号）
adb logcat -s '[WEATHER-MOD]:D'

# 刷新后导出全量缓冲备查
adb logcat -d -v threadtime > mod15-logcat.txt
```

**预期日志：**

- 成功链路：`mod refresh: source=...` → `save weathers ok` → `data sync ok`（均 tag `[WEATHER-MOD]`）。
- air 失败（尽力拉取，不影响核心天气）：`air fetch failed city=<城市名><异常>`；此时该城市 AQI/PM2.5/PM10 省略（**不写 0 占位**）。
- alert 失败：`alert fetch failed city=<城市名><异常>`；预警写 `[]`。
- 核心三接口失败：`fetch failed city=` / `all city fetch failed, keep cached data`，沿用旧缓存。
- 若过滤 `WeatherMod` 无输出属**预期**——该 tag 不存在；请改用 `[WEATHER-MOD]` 或消息体 grep。

### 7.4 详情页卡片逐项检查（进入城市详情后向下滚动）

| 分区 | 期望卡片/字段（type） | 核对点 |
| --- | --- | --- |
| 生活指数 | UV（1）、湿度（27）、风速风向（18）、露点（59）、气压（58）、能见度（24） | 数值与单位（UV 等级、%、风向中文+风速、°C、hPa、km）；缺失项应**省略**而非显示 0/空壳 |
| 空气 | AQI（26）、PM2.5（17）、PM10（16） | AQI 数值+等级文案（如「优」）；PM 浓度与 `µg/m3` 单位；等级按 subIndex/HJ 推导 |
| 预警 | 预警卡片（`weather.alerts`） | 用**有预警的城市（如北京）**应出现预警卡片：现象（大风等）、等级/颜色、描述、时间；无预警城市应无卡片或空态，不报错 |

- 多城市：切换城市后各城市卡片独立（双城市 payload 已验证 2×14 index、2×alerts）。
- 滚动到底部确认无崩溃、无空白占位、无布局重叠；表圈（旋转）可正常滚动。

### 7.5 截屏取证

```bash
# 真机：exec-out 直接取帧（可能较慢，约分钟级；失败可改用下面的设备端落盘+pull）
adb exec-out screencap -p > mod15-detail.png

# 备选：设备端截图后 pull
adb shell screencap -p /sdcard/mod15-detail.png
adb pull /sdcard/mod15-detail.png ./mod15-detail.png
adb shell rm /sdcard/mod15-detail.png
```

> `adb emu screenrecord screenshot` 是**模拟器专用**（`adb emu`），真机不适用；真机用上述 `screencap`。建议每个关键状态各存一张：主页面、详情页顶部、生活指数区、空气区、预警区（北京）、无预警城市空态。

### 7.6 预期视觉与异常判定

**通过判据：**

- 详情页生活指数 6 项、空气 3 项按上述顺序/单位渲染；AQI 等级文案与颜色正常；北京等有预警城市出现预警卡。
- 刷新成功有 `save weathers ok`/`data sync ok`；断网或 air/alert 接口异常时核心天气仍可用、失败仅 `Log.d`，不弹崩溃、不阻塞整轮。
- 覆盖安装后城市数据与设置保留；表圈滚动流畅。

**异常判定（任一出现即记录并回传日志+截图）：**

- 卡片缺失但接口实际有值（解析/字段映射问题）；出现 `0` 占位、`null`、`undefined`、单位错误。
- 空气/预警区域崩溃、详情页无法滚动、切换城市串数据。
- 北京有预警却无预警卡，或预警时间显示异常（如原始 ISO 未本地化、`issueTime` 空白）。
- 日志出现 `FATAL EXCEPTION`、`refresh cities failed` 且无缓存兜底、或 `air/alert fetch failed` 高频出现（网络/key/路径问题）。

## 8. 已知未验证项（本线静态/JVM 无法覆盖，需真机确认）

1. **16 方位中间码图标**：风 `levelText` 输出 16 方位码（如 NNE/ENE），但官方 `GetWindDirectionIcon` 仅核验到 8 方位 + `NO`；中间方位图标可能回退默认，中文风向描述（如「东南风」）应仍正常显示。
2. **预警 `issueTime` 渲染**：payload 保留原始 UTC ISO 与 `issueTimeZone="UTC"`，UI 如何解析/格式化、是否转本地时区未真机验证；`phenomena`/`significance` 不写入 `AlertEntity`（仅 8 列），DB 回读可能为空。
3. **PM 等级边界**：PM10/PM2.5 等级由污染物 `subIndexes[code=cn-mee].aqi` 按 HJ 633-2012 阈值推导，边界值（50/100/150/200/300）与官方 TWC 服务端 `levelLocalText` 可能存在口径差异。
4. **运行期联网与真机渲染**：本线无 adb 设备、未启 VM，未验证真实网络请求、刷新按钮、60min 自动刷新、详情页实际布局与表圈交互；JVM payload/schema/dex 静态证据不能替代真机截图。
5. **air/alert 尽力拉取的降级表现**：air 无 `cn-mee` 或失败时 16/17/26 全部省略（不写 0）；alert 失败/空结果写 `[]`，其在 UI 上的空态样式需真机确认。

## 9. 复现命令与清理

```bash
cd /home/user/samsung-weather
source scripts/env-toolchain.sh
adb devices -l
ps aux | grep -i 'qemu\|emulator' | grep -v grep
sha256sum build/Weather-1.1.30.60-mod.15.apk
apksigner verify --print-certs -v build/Weather-1.1.30.60-mod.15.apk
aapt dump badging build/Weather-1.1.30.60-mod.15.apk
bash scripts/mod/test-icon-map.sh
python3 scripts/mod/check-index-schema.py
# dex 解包/哈希/反汇编：见 §3；临时目录用完即删
rm -rf /tmp/mod15-forensics.*
```

清理确认：`/tmp/mod15-forensics.fLyuuQ` 已删除；未改动 `build/`、`work/`、`local.properties` 及任何代码/脚本。
