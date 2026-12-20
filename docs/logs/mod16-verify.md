# mod.16 独立验收日志（离线 / 静态 / JVM 边界）

- 验收时间：2026-12-21（Asia/Shanghai）
- 仓库：`/home/user/samsung-weather`
- 分支：`feat/mod9-detail-standalone`
- HEAD：`59a54d40e5b16b3ac6f7ae08d796593e07ad347c`（短 `59a54d4`，测试线交接点）
- 验收对象：`build/Weather-1.1.30.60-mod.16.apk`、`work/out/wear-dto-jvm.json`、`work/out/wear-dto-jvm-2c.json`、`work/samples/wearmessage-from-qweather.json`
- 验收方式：只读仓库；独立 Python 契约脚本 + `/tmp` 临时 JVM harness（反射调用 builder 私有方法 + 公共构建路径集成）+ smali/APK 解码静态链路复核。未启动 VM/adb、未连接真机；未修改代码、脚本、APK 或其他文档；临时测试代码仅置于 `/tmp/mod16v/`，验收结束清理；未读取/打印 `local.properties` / `config.properties` 中的 host/key。

## 0. 产物完整性对照

| 项 | 交接值 | 实测 | 一致 |
| --- | --- | --- | --- |
| APK 字节数 | `29026050` | `29026050` | ✅ |
| APK SHA-256 | `b92fa49711006e58bf89e3dd74ec9f757c2e7fcd78bc03648e4bbfd51b906a30` | 同左 | ✅ |
| 单城市 payload SHA-256 | — | `7d98a5ccb30208592e5b1ce2733a0b49dc1f5ed353032763d3ffc2ac38973f0e` | 记录 |
| 双城市 payload SHA-256 | — | `dcef9f6211f7389c5248f5e737bbd5310f749742974d1cf3ac990c27be4d2454` | 记录 |

## 1. 复跑门禁

命令：

```bash
cd /home/user/samsung-weather
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.16.apk
python3 scripts/mod/check-index-schema.py
bash scripts/mod/test-icon-map.sh
python3 scripts/mod/check-keys.py
```

| 门禁 | 退出码 | 关键输出（实测） |
| --- | ---: | --- |
| `selfcheck.py` | 0 | `SELFCHECK PASSED`；`PASS:` 前缀 255 行、`FAIL:` 0 行；覆盖 APK/dex、Manifest、Badging、Builder、UI patch、mod.11–15 既有门禁、mod.16 洞察 + 原生设置、Config、JSON key set；mod.16 段含双城市 `insightType=28 order=0`、布尔位、`additionalInfoJson` 空、title/content 非空中文且无换行/制表、`mod_settings_version=1.1.30.60-mod.16`、关于摘要、`insightContentDtos`/`insightContentList` 字面量、无 mod.10 设置类 |
| `check-index-schema.py` | 0 | `checked wear-dto-jvm.json: 1 weathers, 14 index elements`；`checked wear-dto-jvm-2c.json: 2 weathers, 28 index elements`；`index schema ok (11 fields non-null, 14 current types, alerts 9 keys, insights 13 keys)` |
| `test-icon-map.sh` | 0 | `icon map: 59/59 cases ok`；`305->4 306->4 104->25` |
| `check-keys.py` | 0 | `sample keys: 656, generated keys: 689`；`key set matches sample: 0 missing, 0 extra` |

> 计数口径：本线实测 selfcheck `PASS=255 / FAIL=0`（构建报告 256 PASS 的差额为汇总行前缀统计口径差异，测试线 §5.1 同口径 255）。

## 2. 洞察契约独立断言（Python，不复用仓库门禁代码）

临时脚本：`/tmp/mod16v/verify_insight.py`（独立声明 schema 与断言，结束后清理）。

对两个生成 payload 与官方原样例逐城市断言：

| 断言项 | 结果 | 证据 |
| --- | --- | --- |
| 每城市 `insightContentDtos` 恰好 1 条 | PASS | 单城市 1/1；双城市 佛山 1/1、广州 1/1 |
| 13 键齐全且集合精确相等 | PASS | `insightType, order, showNotification, showWidget, showDetail, showDefault, title, content, shortContent, defaultContent, url, timeDescription, additionalInfoJson`；无缺键、无多余键 |
| 类型正确（int/bool/string） | PASS | 2 int、4 boolean、7 String；无布尔冒充 int |
| 无 JSON null | PASS | 13 字段均非 null（adapter 逐字段 null 即抛 `JsonDataException`） |
| 值契约 | PASS | `insightType=28`、`order=0`、`showDetail=true`、`showNotification/showWidget/showDefault=false`、`additionalInfoJson=""`；`shortContent/defaultContent/url/timeDescription=""` |
| title/content 非空非空白、含中文 | PASS | 三城 title/content 均含 CJK；无纯空格 |
| 无换行/制表/回车、无未替换占位符 | PASS | 无 `\n/\t/\r`；无 `%1$s`、`{placeholder}`、`{}`；无首尾空白 |
| 长度上限 | PASS | title ≤10 汉字；content ≤50 字 |
| 与逆向 §2.4.3 分支一致（预警 2 条 → 天气提醒） | PASS | 三城均 `title=天气提醒`；`content=当前有 2 条预警，请留意天气变化。`（与 alerts 条数一致） |
| 双城市互不串 | PASS | `location.key`：`cityId:101280805`（佛山）/ `cityId:101280806`（广州），互不相同；洞察文案不含另一城市名 |
| 既有 `indexList`/`alerts` 校验仍通过 | PASS | 递归扫描 indexList 元素合计 42（14×3 城），11 键非空；alerts 合计 6 条（2×3 城），9 键非空；官方样例 `insightContentDtos=[]`、alerts 0，解析正常 |

结论：`VERIFY PASS: insight contract holds on both payloads and sample`（退出 0）。

## 3. JVM harness 边界测试（7 分支 + 回落）

环境：复用 `mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java` + `CityData.java`，编译到 `/tmp/mod16v/classes`，classpath 复用 `.cache/json.jar`；harness `/tmp/mod16v/BoundaryCheck.java` 反射调用私有静态 `insightContentList(now, day0, air, alert)`，另走公共 `buildWearDtoJson(...)` 集成路径核对既有字段不被破坏。未改动仓库任何源码。

### 3.1 分支矩阵（期望 title 为该分支标题；负例期望不命中该分支）

| 用例 | 输入要点 | 期望 | 实测 title | 实测 content | 结果 |
| --- | --- | --- | --- | --- | --- |
| B1 预警>0 | now/day0/air=null，alert 2 条 | 天气提醒 | 天气提醒 | 当前有 2 条预警，请留意天气变化。 | PASS |
| B2 雨 | now `text=小雨`、东北风 11，day0 `textDay=晴` | 出行留意 | 出行留意 | 小雨，东北风 11出门记得带好雨具。 | PASS |
| B2b 雷 | now `text=雷阵雨` | 出行留意 | 出行留意 | 雷阵雨出门记得带好雨具。 | PASS |
| B3 UV=6 | now 晴，day0 `uvIndex=6` | 紫外线强 | 紫外线强 | 今日紫外线较强（6），外出注意防晒。 | PASS |
| B3b UV=5 不命中 | day0 `uvIndex=5` | 非紫外线强 | 今日天气 | 晴。 | PASS（未命中 UV，落兜底） |
| B4 AQI=100 | mee `aqi=100 category=轻度污染` | 空气质量 | 空气质量 | 当前空气，轻度污染（AQI 100），对敏感人群不友好。 | PASS |
| B4b category 差 | mee `aqi=80 category=轻度污染` | 空气质量 | 空气质量 | 当前空气，轻度污染（AQI 80）。 | PASS（category 分支命中） |
| B4c 优/AQI11 不命中 | mee `aqi=11 category=优` | 非空气质量 | 今日天气 | 晴。 | PASS |
| B4d 良/AQI50 不命中 | mee `aqi=50 category=良` | 非空气质量 | 今日天气 | 晴。 | PASS |
| B5 温差=10 | day0 `tempMax=25 tempMin=15` | 温差提醒 | 温差提醒 | 今日 15~25℃，昼夜温差较大，注意增减衣物。 | PASS |
| B5b 温差=9 不命中 | day0 `tempMax=24 tempMin=15` | 非温差提醒 | 今日天气 | 晴。 | PASS |
| B6 windSpeed=20 | now `windSpeed=20 北风` | 风力提醒 | 风力提醒 | 北风 20，风力较大，请注意防风。 | PASS |
| B6b windScale=5 | now `windScale=5` | 风力提醒 | 风力提醒 | 风力较大，请注意防风。 | PASS |
| B7 兜底 | now 晴/22/体感23/北风 6 | 今日天气 | 今日天气 | 晴，22℃，体感 23℃，北风 6。 | PASS |
| F1 仅预警、now/day0 缺失 | now/day0/air=null，alert 1 条 | 仍生成天气提醒 | 天气提醒 | 当前有 1 条预警，请留意天气变化。 | PASS |
| F2 全缺且无预警 | now/day0/air/alert 全 null | 不生成（空数组） | — | `insightContentDtos=[]` | PASS |
| F3 空对象无要素 | now=`{}`、day0=`{}`、无 air/alert | 兜底平稳文案 | 今日天气 | 天气平稳，出行前请留意最新预报。 | PASS |

### 3.2 条目级 schema 断言（每个生成条目）

13 键集合精确相等；int/boolean/string 类型正确；无 null；`insightType=28`、`order=0`、`showDetail=true`、其余布尔 false、`additionalInfoJson=""`、四个可选 String 为空；title/content 非空含中文、无换行/制表/占位符、title ≤10 汉字、content ≤50 字。

### 3.3 公共构建路径集成（不破坏既有 indexList/alerts）

以真实样例 `work/qweather-samples/{now,24h,7d,air,alert}.json` 调 `buildWearDtoJson(...)`：

- `indexList=14`、`alerts=2`、`insights=1`；洞察条目通过 3.2 全部 schema 断言。
- 结论：洞察注入未破坏既有 14 type indexList 与 alerts 映射。

harness 汇总：`BOUNDARY PASS total=35 fail=0`（退出 0）。

### 3.4 回落规则与实现/逆向口径对照

- 逆向 §2.4.2：仅当 now 整体缺失（无 temp/text 且无 day0）时不生成；实现 `insightContentList` 条件为 `now==null && day0==null && alertCount==0 → []`（`WearDtoBuilder.java:746`）。F1（有预警、now/day0 缺失）仍出「天气提醒」；F2（全缺无预警）空数组；F3（空对象非 null）走兜底平稳文案。与实现/逆向规则一致。
- 28 型 `isExpired` 恒 false（逆向 §2.3），洞察不随时间过期；本版不处理时效型文案。

## 4. 原生设置契约复核

### 4.1 smali / dex 补丁核验

| 检查点 | 结果 | 证据 |
| --- | --- | --- |
| 底部「设置」监听恢复官方 `LC2/a(p0,1)` | PASS | `reverse/apk-mod/.../BottomButtonsViewHolder.smali:131-137`：`new-instance p2, LC2/a;` → `const/4 v0, 0x1` → `invoke-direct {p2, p0, v0}, LC2/a;-><init>(...BottomButtonsViewHolder;I)V`；与原始 `reverse/apk/.../BottomButtonsViewHolder.smali:131-135` 一致；整仓 `ModSettingsClick` 引用计数 0，无 mod.10 marker |
| mod.9 直达 standalone 补丁保留 | PASS | `DetailFragment$observeSideEffect$1$1.smali:564` marker `# [MOD] mod.9 open in-watch Settings in standalone...`；`:565 const/4 p1, 0x1`；`:603 actionDetailToSettings()`；未被回滚 |
| `GalaxyStoreManager.getAvailable()Z` 恒 false | PASS（smali + APK dex 双证） | smali `smali_classes2/.../galaxy/GalaxyStoreManager.smali`：`.locals 1` + marker + `const/4 v0, 0x0` + `return v0`，方法体内无 `getPackageManager`/`getPackageInfo`/`com.sec.android.app.samsungapps` 查询。APK `classes2.dex` dexdump：`getAvailable:()Z`，registers 2、insns size 2，`const/4 v0, #int 0` / `return v0`，无包查询调用 |
| 洞察 China 门禁调用点跳过 `isChina()`，`isEmpty` 门禁保留 | PASS | `DetailInsightCardStateProvider.smali:2741-2745` `isEmpty()→move-result v1` 空列表门禁保留；`:2749 invoke isChina()Z` 后无 `move-result v1`，`:2751` marker、`:2752 const/4 v1, 0x0` 覆盖判定结果；`:2756 Visible` / `:2764 Gone` 分支保留 |

### 4.2 Manifest / dex / 残留布局

| 检查点 | 结果 | 证据 |
| --- | --- | --- |
| Manifest 无 `ModSettingsActivity` | PASS | `reverse/apk-mod/AndroidManifest.xml` 计数 0；apktool 解码 APK `AndroidManifest.xml` 中 `ModSettings` 计数 0 |
| 全部 dex 无 `ModSettingsActivity`/`ModSettingsClick` | PASS | 对 APK `classes.dex/classes2.dex/classes3.dex/classes4.dex` 逐文件 `grep -ao`，两类符号计数均为 0；`mod/src/.../mod/ui/` 仅剩 `AddCityActivity/CityAdapter/CityRow/Ui`，无 ModSettings 源文件 |
| `mod_settings.xml` 不在 APK | PASS | 解包 APK `find res -name mod_settings.xml` 无结果；`mod/res/layout/` 仅剩 `mod_add_city.xml/mod_city_item.xml/mod_section_header.xml` |
| `ModEntry` 无自建页引用 | PASS | `ModEntry.java` 无 `ModSettings`/`openSettings` 引用；`patch-manifest.py` 仅保留幂等移除旧声明逻辑，无注入分支 |

### 4.3 设置页 XML 与字符串资源

APK 经 `apktool d -s` 解码（`/tmp/mod16v/apktool`，结束清理）：

`res/xml/weather_settings_preference.xml` 顺序：`GENERAL` → `PRIVACY` → **`MOD_INFO`**（3 条 `CustomPreference`）→ 3 个空 `androidx.preference.PreferenceCategory`。`MOD_INFO` 位于 PRIVACY 之后、空 Category 之前，符合逆向 §3.4.2 锚点。3 条均 `android:persistent="false"`、`app:seslwIsResizeEnabled="true"`，无业务 `android:key`、未加 `selectable=false`。

| 资源 key | 中文（values-zh-rCN，实测） | 英文 fallback（values，实测） | 要求逐字比对 |
| --- | --- | --- | --- |
| `mod_info_refresh_title` | 刷新方式 | Refresh | ✅ |
| `mod_info_refresh_summary` | 每 30 分钟 · 手动 | Every 30 minutes · Manual | ✅ |
| `mod_info_version_title` | 版本 | Version | ✅ |
| `mod_info_about_title` | 说明 | About | ✅ |
| `mod_info_about_summary` | 独立联网版：不依赖手机与蓝牙。 | Standalone online mode: no phone or Bluetooth required. | ✅ |
| `mod_settings_version` | `1.1.30.60-mod.16`（中英同值） | 同左 | ✅ |

XML 三条 summary/title 的 `@string` 引用与上表 key 一一对应，无悬空引用。

### 4.4 版本号单一来源与 mod.17 生成可行性

- 实现：`scripts/mod/patch-mod16.py::patch_version_strings()` 读 `mod/mod-version.txt`（单行整数 `16`），格式化为 `1.1.30.60-mod.%d`，对 `values` 与 `values-zh-rCN` 两个 `mod_strings.xml` 做正则 upsert（已有标签替换，无则插至 `</resources>` 前）。
- `/tmp` 副本可行性测试（不污染仓库）：版本文件写 `17` → 两 locale 生成 `1.1.30.60-mod.17`；再写 `18` → upsert 替换为 `1.1.30.60-mod.18`，旧值消失；非整数内容被 `int()` 拒绝（脚本内 `RuntimeError` 分支保留）。结论：下一版本仅改 `mod/mod-version.txt` 即可，无需改脚本/XML。

### 4.5 刷新间隔口径（文案 ↔ 行为一致）

| 来源 | 实测值 | 结果 |
| --- | --- | --- |
| `ModConfig.java` 默认 `refresh.minutes` | `30`（`:46`） | ✅ |
| `inject-config.sh` `REFRESH` | `30`（`:15`） | ✅ |
| `local.properties` `mod.refresh.minutes` | `30`（值不打印） | ✅ |
| APK `assets/mod/config.properties` | `refresh.minutes=30`（计数 1；另两行 host/key 未读取） | ✅ |

文案「每 30 分钟 · 手动」与调度行为口径一致，无 30/60 漂移。

## 5. 残留风险与真机验证项（R-1 / R-2 / R-4 等）

静态/JVM 无法覆盖运行期与真机框架路径，下列项需用户侧在 Galaxy Watch 4 Classic LTE（Wear OS 6 / One UI 8）按 `docs/logs/mod16-test.md` §7 清单取证：

| 编号 | 风险 / 未决项 | 静态证据 | 真机观察点 | 可接受性 |
| --- | --- | --- | --- | --- |
| R-1 | China 门禁补丁只改 provider.invoke 调用点；未核 `WearProfileDto` 规则位 `supportInsightCard` 是否在其他路径二次拦截 Insight | 静态反编译未见 provider 再读 profile 规则卡 Insight（逆向 §2.3） | 装包进详情页滚动，看 AI 洞察卡片是否出现；若仍隐藏，补查 profile 规则位消费链 | 静态通过；真机不出现则降级为缺陷排查 |
| R-2 | 家长同意远端 `getRemoteParentConsentState` 条件触发（Waiting 态），重签名环境理论上可能抛非白名单异常 | 初始态多为 Idle/Success，非设置页打开必触发（逆向 §3.1.3） | 设置页多次进出、重启后复测；若崩，抓 `FATAL EXCEPTION` 堆栈定位后再加家长同意链兜底 | 非本次必崩点；真机复测确认 |
| R-4 | 模拟器/本云主机无三星框架，`getAvailable()` 镜像内天然 false，Galaxy Store 闸门补丁效果只能真机/带框架镜像复测 | `/dev/kvm` 不存在；无 VM/adb 设备；补丁 smali + dex 双证恒 false | 真机打开设置页不崩、不进入 `fetch()/GetOAId/deviceidservice` 链；logcat 无 `AndroidRuntime`/`FATAL EXCEPTION` | 静态通过；真机不崩即视为修复生效 |
| — | 表圈焦点/布局：3 条说明项保持可聚焦以兼容表圈导航，焦点移动、选中高亮、长文案换行未真机核验 | 资源未加 `selectable=false`（逆向 §3.4.2） | 表圈逐项滚动聚焦；无误触高亮、无布局溢出 | 待真机 |
| — | 无预警城市走 UV/AQI/温差/大风/兜底分支的实际文案与空值安全回落 | 离线模板 7 分支确定性生成（§3 矩阵） | 无预警城市刷新后逐分支对照 title/content | 待真机 |
| R-7 | 30 分钟刷新间隔功耗：AlarmManager 周期在 WLAN 常驻场景耗电未实测 | 配置四处统一为 30 | 长待机观察电量与刷新频率；如回调 60 分钟需同步改文案与三处配置 | 记录在案 |
| R-3 | 28 型洞察不随时间过期（`isExpired` 仅覆盖 ShortTermPrecipitation） | 28 型 `isExpired` 恒 false | 本版不处理；接入时效型洞察时再评 | 记录在案 |

## 6. 观察项（非阻断，不影响 PASS 结论）

1. `OBS-MOD16-01`：雨/雷分支 content 中，风分句与「出门记得带好雨具。」之间缺标点（实测「小雨，东北风 11出门记得带好雨具。」「雷阵雨出门记得带好雨具。」）。条目非空、含中文、无占位符/换行，契约不违约；可读性可后续文案打磨。
2. `OBS-MOD16-02`：空气分支 content 为「当前空气，轻度污染（AQI 100）…」，「空气」后逗号接等级，读感略顿；非空、长度合规，非阻断。
3. `OBS-MOD16-03`：负例（UV5 / 优良空气 / 温差9 等）未命中前置分支时统一落兜底「今日天气」，仅带已观测要素；与实现优先级表一致，真机文案观感按需再调。

## 7. 验收结论

**PASS（离线/静态），无阻断 BUG。**

- 门禁 4 项退出码全 0；洞察契约独立断言通过；JVM 边界 35 项检查 0 失败；原生设置回滚/闪退闸门/门禁绕过/说明项/资源版本/刷新口径静态复核全部通过。
- 未发现需要退回构建线的代码/契约缺陷；§5 列出的 R-1/R-2/R-4 及表圈、功耗、空态文案属真机/带框架镜像待验项，承接测试线 §7–§8 清单。

## 8. 复现命令与清理

```bash
cd /home/user/samsung-weather
source scripts/env-toolchain.sh

# 门禁
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.16.apk
python3 scripts/mod/check-index-schema.py
bash scripts/mod/test-icon-map.sh
python3 scripts/mod/check-keys.py

# 产物哈希
sha256sum build/Weather-1.1.30.60-mod.16.apk work/out/wear-dto-jvm.json work/out/wear-dto-jvm-2c.json

# JVM 边界（临时 harness，/tmp 内）
javac -cp .cache/json.jar -d /tmp/mod16v/classes \
  mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java \
  mod/src/com/samsung/android/watch/weather/mod/CityData.java /tmp/mod16v/BoundaryCheck.java
java -cp .cache/json.jar:/tmp/mod16v/classes BoundaryCheck work/qweather-samples

# APK 解码复核（临时）
apktool d -f -s build/Weather-1.1.30.60-mod.16.apk -o /tmp/mod16v/apktool

# 清理
rm -rf /tmp/mod16v
```
