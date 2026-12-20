# mod.16 逆向线报告：Insight 卡片契约 + 原生设置页闪退根因与最小补丁方案

- 日期：2026-12-20（CST）
- 分支：`feat/mod9-detail-standalone`（基线 HEAD 为 mod.16 任务板提交）
- 范围：仅静态反编译核验（Java jadx + smali）；**未改任何 Java/脚本/资源/smali/APK，未启动虚拟机/adb，未联网实测**
- 凭据：未读取 `local.properties` 内任何密钥；本报告不打印 host/key
- 反编译产物：`reverse/jadx/sources`（Java）、`reverse/apk/smali*`（未打补丁原始对照）、`reverse/apk-mod/smali*`（已打 mod.1~15 补丁）、`reverse/apk-mod/res`

> 行号口径：Java 以 `reverse/jadx/sources/...` 文件行号为准；smali 以 `reverse/apk-mod/smali*` 文件行号为准。未注明 mod 改动的类，原始 `reverse/apk/smali*` 与 `apk-mod` 一致（已抽查 diff）。

---

## 1. 结论摘要（TL;DR）

### A. 详情页「AI 洞察」Insight 卡片

1. **顶层位置**：`insightContentDtos` **不在** `WearDto` 顶层；`WearDto` 顶层仅 `weathers / settings / profile / timeStamp`（`WearDto.java:17-20`）。洞察条目挂在每个 `WearWeatherDto` 的 `insightContentDtos` 字段（`WearWeatherDto.java:31`，第 7 个构造参数）。
2. **Schema 共 13 字段**：2 个 int（`insightType/order`）、4 个 boolean（`showNotification/showWidget/showDetail/showDefault`）、7 个 String（`title/content/shortContent/defaultContent/url/timeDescription/additionalInfoJson`）。缺字段走 Kotlin 合成默认值（int=0、boolean=false、String=`""`）；**字段显式写 JSON `null` 一律抛 `JsonDataException`**（适配器逐字段 `if (x == null) throw f.m(...)`，`WearInsightContentDtoJsonAdapter.java:66-153`）。
3. **回读链路不丢字段**：DTO→domain→Room→domain 全链已核；`insightType=28` 走 `default → EmptyAdditionalInfo`（`InsightContentKt.java:27-28`），`additionalInfoJson=""` 双向安全；落库按 `locationKey` 隔离，不会串城市。
4. **展示门禁有两道**：
   - 卡片可见性：`DetailInsightCardStateProvider.invoke` 里 `insightContent.isEmpty() || weatherRegion.isChina()` → `Gone`（`DetailInsightCardStateProvider.java:448`；smali `DetailInsightCardStateProvider.smali:2737-2766`）。**手表 profile countryCode=CN 时该卡片被整体隐藏**，这是 28 型卡片在真机 CN 表上不显示的主门禁。
   - 条目过滤：`showDetail=true`（`:188`）、`!isExpired`（`:194`，仅 `ShortTermPrecipitation` 型才过期，28 型恒 false，`isExpired` `:100-103`）；type 28 固定走 `toAIInsight`（`:201,267-268`），只读 `card.title / card.content`，`additionalInfo` 不参与渲染。
5. **文案约束**：title/content 不得为空串、不得含不可见字符；`url` 在 28 型被忽略（`Uri.EMPTY`）；`additionalInfoJson` 传 `""`。建议 1 条确定性离线模板文案，最多 3 套分支规则（雨/UV/AQI/温差/风/兜底），所有分支必须产出非空 title+content。

### B. 原生设置页恢复 + 真机闪退根因

1. **已证实的闪退链**：`SettingsPrefFragment.onCreate` → `intent.getAppUpdateState()`（`SettingsPrefFragment.smali:557`）→ 侧效应 → `SettingsViewModel.getAppUpdateState()`（`SettingsViewModel.java:342-356`）→ `GetAppUpdateState.invoke(0)`（`GetAppUpdateState.java:333-336`）→ 闸门 `invoke$6` 先查 `appStoreManager.getAvailable()`（`GetAppUpdateState$invoke$6.smali:169-173`）。
2. **模拟器为何不崩**：镜像无三星框架，`com.sec.android.app.samsungapps` 不可用，`getAvailable()=false` → 抛 `NotSupport` → 被 `invoke$7` 白名单捕获 → 状态码 0（`GetAppUpdateState.java:246-248,282-290`）。
3. **真机为何崩**：真机装了 Galaxy Store，`getAvailable()=true` → 过闸门后走 `storeRepo.fetch()` → `GalaxyStoreRemoteDataSource` 经 `GetOAId` 绑定 `com.samsung.android.deviceidservice.DeviceIdService`（`GetOAId.java:28-29,111-153`）或远端 XML 接口；重签名/受限环境下抛 `SecurityException`/其他非白名单 `Throwable`。`invoke$7` 只白名单 `NotSupport / NoNetwork / UnknownNetwork / ResponseParse / HttpNetwork`，**其余 `throw th` 原样上抛**（`GetAppUpdateState.java:287-288`；smali `GetAppUpdateState$invoke$7.smali` 同名分支）→ lifecycleScope 协程未捕获 → FATAL。
4. **最小补丁（首选）**：把 `GalaxyStoreManager.getAvailable()Z` 恒返回 `false`（`GalaxyStoreManager.smali:119-165`），让 `invoke$6` 恒走 `NotSupport` 捕获路径；单点改动，不碰协程/远端/账号链。
5. **入口回滚**：mod.10 在 `BottomButtonsViewHolder` 把官方 `LC2/a(p0,1)` 监听换成 `ModSettingsClick`（`apk-mod` 行 131-135）；回滚需恢复官方监听器构造（old/new 见 §3.3）。mod.9 的 `Nav$Setting` force-standalone 补丁**保留**（`DetailFragment$observeSideEffect$1$1.smali:564-567`），直达官方 `SettingsFragment`。
6. **设置页 3 条说明项**：新增 `PreferenceCategory` + 3 条 `CustomPreference`；资源走 `mod/res/values*/mod_strings.xml` 幂等拷贝；版本号建议单一来源 `mod/mod-version.txt`，由补丁脚本生成 `@string/mod_settings_version`。
7. **刷新间隔口径不符**：`local.properties` 当前**未配** `mod.refresh.minutes`；`ModConfig.java:45` 默认 60、`inject-config.sh:15` `REFRESH=60`、`ModScheduler.java:27` 按分钟换算。文案「每 30 分钟」与行为（60 分钟）不一致，需同步改三处（§3.4.5）。

---

## 2. A. Insight 卡片契约核验

### 2.1 DTO Schema（WearInsightContentDto，13 字段）

文件：`reverse/jadx/sources/com/samsung/android/weather/wear/service/model/WearInsightContentDto.java`；适配器 `.../WearInsightContentDtoJsonAdapter.java`；字段清单对照 `docs/parts/model.md` §3.8。

| # | JSON key | 类型 | 合成默认值 | 缺失字段 | 显式 JSON `null` | 域映射目标 |
|---|---|---|---|---|---|---|
| 1 | `insightType` | int | `0` | 走默认 0 | 抛 `JsonDataException`（adapter:66-69） | `InsightContent.insightType`（决定 additionalInfo 解析类） |
| 2 | `order` | int | `0` | 走默认 0 | 抛异常（adapter:73-76） | `InsightContent.order`（回读时按它升序） |
| 3 | `showNotification` | boolean | `false` | 走默认 false | 抛异常（adapter:80-83） | `InsightContent.showNotification` |
| 4 | `showWidget` | boolean | `false` | 走默认 false | 抛异常（adapter:87-90） | `InsightContent.showWidget` |
| 5 | `showDetail` | boolean | `false` | 走默认 false | 抛异常（adapter:94-97） | `InsightContent.showDetail`（**详情页卡片过滤项**） |
| 6 | `showDefault` | boolean | `false` | 走默认 false | 抛异常（adapter:101-104） | `InsightContent.showDefault` |
| 7 | `title` | String | `""` | 走默认 `""` | 抛异常（adapter:108-111） | `Card.title` |
| 8 | `content` | String | `""` | 走默认 `""` | 抛异常（adapter:115-118） | `Card.content` |
| 9 | `shortContent` | String | `""` | 走默认 `""` | 抛异常（adapter:122-125） | `Card.shortContent` |
| 10 | `defaultContent` | String | `""` | 走默认 `""` | 抛异常（adapter:129-132） | `Card.defaultContent` |
| 11 | `url` | String | `""` | 走默认 `""` | 抛异常（adapter:136-139） | `Card.url` |
| 12 | `timeDescription` | String | `""` | 走默认 `""` | 抛异常（adapter:143-146） | `Card.timeDescription` |
| 13 | `additionalInfoJson` | String | `""` | 走默认 `""` | 抛异常（adapter:150-153） | `Card.additionalInfo`（28 型恒 `EmptyAdditionalInfo`） |

- 合成构造掩码：`8191`（`WearInsightContentDto.java:243`）；无参构造 `:32-34` 把 13 个字段全部置默认。
- **写入侧约束（mod 拼装 JSON 时必须遵守）**：
  - 不要给任何 String 字段写 `null`；缺省给 `""`，不要省略会导致默认值的字段也可省略（缺省安全）。
  - `insightType` 必须给合法 int；`showDetail=true` 才会在详情页出现。
  - `additionalInfoJson` 对 28 型固定 `""`；不要塞附加 JSON。
- 顶层挂载点：`WearWeatherDto.insightContentDtos: List<WearInsightContentDto>`（`WearWeatherDto.java:31,35`）；`WearDto.weathers: List<WearWeatherDto>`（`WearDto.java:20`）。

### 2.2 回读链路（JSON → domain → Room → domain → UI）

#### 2.2.1 DTO → domain（WearConverterKt）

文件：`reverse/jadx/sources/com/samsung/android/weather/wear/service/converter/WearConverterKt.java`

- `toCard(WearInsightContentDto, int)`（`:95-105`）：`additionalInfoJson` 空串或解析结果为 null → `EmptyAdditionalInfo`（`:100`）；否则按 `insightType` 取解析类；Card 7 个文案字段逐一搬运（`:105` 返回）。
- `toInsightContent(List<WearInsightContentDto>)`（`:112-116`）：逐 DTO 转 `InsightContent` 列表；`Weather` 构造挂载点 `:200`。
- 域实体：`Weather.insightContent: List<InsightContent>`（`Weather.java:35`，构造第 12 参数 `:47`）。

#### 2.2.2 domain → Room（WeatherToDbExtKt，写侧）

文件：`reverse/jadx/sources/com/samsung/android/weather/data/source/local/converter/WeatherToDbExtKt.java`

- `toInsightEntity(InsightContent, locationKey)`（`:344-345`）：14 列 `InsightContentEntity`（`key=locationKey, insightType, order, showNotification, showWidget, showDetail, showDefault, title, text, shortText, defaultText, url, timeDescription, serializedJson`）；写侧调用点 `:417`，`key=weather.getLocation().getKey()`。
- `toJsonStr(Card, insightType)`（`:348-365`）：`additionalInfo instanceof EmptyAdditionalInfo` → 直接返回 `""`（`:354`）；否则 Moshi 按 `getParseClass(type)` 序列化，null/空对象回落 `""`（`:361-364`）。
- **28 型安全性**：`getParseClass(28)` 命中 `default → EmptyAdditionalInfo.class`（`InsightContentKt.java:27-28`）；`additionalInfoJson=""` 落库，回读不解析附加 JSON，**安全**。

#### 2.2.3 Room → domain（DbToWeatherExtKt，读侧）

文件：`reverse/jadx/sources/com/samsung/android/weather/data/source/local/converter/DbToWeatherExtKt.java`

- `toInsightContent(WeatherEntity)`（`:676-689`）：先按 `order` 升序排序（`:677-683`），逐条 `toInsightContent(InsightContentEntity)`（`:687`）。
- `toCard(InsightContentEntity, int)`（`:94-104`）：`serializedJson` 为 null/空串/解析 null → `EmptyAdditionalInfo`（`:99`）；title/text/shortText/defaultText/url/timeDescription 逐字段 null→`""`（`:109-122`）。
- **不串城市**：实体 `key=locationKey`，查询按当前 `WeatherEntity` 隔离；`insightEntities` 属该 Weather 实体（`:676`），其他城市条目不进入本卡片。
- **字段保全核对**：title/content/shortContent/defaultContent/url/timeDescription 全列落库并回读；`showNotification/showWidget/showDetail/showDefault/order/insightType` 全列保全；无字段在写侧被丢弃。

#### 2.2.4 domain → UI（DetailInsightCardStateProvider）

文件：`reverse/jadx/sources/com/samsung/android/watch/app/detail/state/provider/DetailInsightCardStateProvider.java`

- 取 `weather.getInsightContent()`（`:185`）；过滤 `showDetail=true`（`:188`）、`!isExpired`（`:194`）。
- `isExpired` 仅对 `ShortTermPrecipitation` 型返回 true（`:100-103`）；**28 型恒 false，不会过期**。
- type 分发：`insightType != 28` 走 `switch`（`:201-265`）；**`==28` 走 `toAIInsight`**（`:267-268`）。
- `toAIInsight`（smali `DetailInsightCardStateProvider.smali:427-471`；Java 同名方法）：
  - `title = Card.title`（smali `:440-442`）；`content = Card.content`（`:448-450`）；
  - `linkUri = Uri.EMPTY`（`:452`）；`contentDescription = ""`（`:464`）；trackingEvent=`EVENT_CLICK_INSIGHT`、trackingEventDetail=`AI Insight`（`:458-460`）；
  - **`additionalInfo` 完全不读**；`url` 被忽略。
- `InsightViewHolder`（`InsightViewHolder.java`）：绑定 `itemState` 首条；title 直接 `setText`（`:51`）、content 直接 `setText`（`:52`）；空串渲染为空文本，无长度校验、无 URL 跳转处理。AIInsight 非 `TextInfoInsight`/`BarInfoInsight`，图标/分组不展开（`:61-62`）。

### 2.3 展示门禁全量核查

| 检查点 | 文件 / 位置 | 结论 |
|---|---|---|
| 卡片可见性（China 门禁） | `DetailInsightCardStateProvider.java:448`；smali `DetailInsightCardStateProvider.smali:2737-2766` | **存在门禁**：`isEmpty() \|\| isChina()` → Gone。CN profile 下卡片整体隐藏。补丁点见 §2.3.1。 |
| 条目过滤 `showDetail` | `DetailInsightCardStateProvider.java:188` | 需 `showDetail=true`；28 型拼装时必须置 true。 |
| 条目过期 `isExpired` | `:100-103,194` | 28 型恒 false，无需额外处理。 |
| 卡片类型清单（China/Global/Japan） | `DetailCardTypeHelper.java`：`Watch$Insight` 在 `cardListChina`（`:61`）、Global、Japan 清单均收录；smali `DetailItemStateProvider.smali:1592-1614` 按 `isChina()` 选清单后 `indexFilteredCardList` | Insight 类型**已在 China 清单内**，无需改清单；China 门禁只在 provider.invoke 的可见性判断。 |
| `DetailItemStateProvider` China 判断 | `DetailItemStateProvider.smali:1592` | 仅选卡片排序清单，不隐藏 Insight；`Watch$Insight` 条目在 `:1667` 构造，可见状态读 provider.invoke（`:1675-1679`）。 |
| `InsightViewHolder` 其他门禁 | `InsightViewHolder.java` | 无 `supportInsightCard/supportDynamicDetail/narrative` 二次门禁；空 itemState 直接 return（`:43` 一带）。 |
| Profile 规则开关 `supportInsightCard` | `WearProfileDto` 规则位（`docs/parts/model.md` §3.9） | 本 mod 拼装的 profile 未下发该规则位；当前反编译路径上**未见** provider 再读 profile 规则卡 Insight 的二次拦截。若真机发现卡片仍不显示，需补查 `WearProfileDto` 规则位是否被官方首页/详情路径消费（列入 §4 未决项）。 |

#### 2.3.1 China 门禁补丁锚点（最小改法）

文件：`reverse/apk-mod/smali/com/samsung/android/watch/app/detail/state/provider/DetailInsightCardStateProvider.smali`
方法：`invoke(Lcom/samsung/android/weather/domain/entity/weather/Weather;)Lcom/samsung/android/weather/ui/common/detail/state/DetailInsightCardState;`（smali `:2726-2789`）。

现状（`if-nez` 为「不等于 0 跳转」，即条件为真 → Gone）：

```smali
# :2737  v1 = weather.getInsightContent().isEmpty()
invoke-virtual {v1}, Ljava/util/List;->isEmpty()Z
move-result v1
if-nez v1, :cond_0              # isEmpty()==true → :cond_0 (Gone)

# :2747  v1 = weatherRegion.isChina()
iget-object v1, p0, Lcom/.../DetailInsightCardStateProvider;->weatherRegion:Lcom/samsung/android/weather/domain/WeatherRegionProvider;
invoke-virtual {v1}, Lcom/samsung/android/weather/domain/WeatherRegionProvider;->isChina()Z
move-result v1
if-nez v1, :cond_0              # isChina()==true → :cond_0 (Gone)

# :2755  两条都为 false → Visible
sget-object v1, Lcom/.../DetailCardVisibleState;->Visible:Lcom/.../DetailCardVisibleState;
```

最小补丁（二选一，建议 A）：

- **A. 调用点把 China 判断结果恒置 false**：在 `invoke-virtual {v1}, ...->isChina()Z` 之后、`move-result v1` 处，改为 `const/4 v1, 0x0`，使 `isChina()` 恒为 false；保留 `isEmpty()` 门禁（无洞察数据仍隐藏空卡片）。
  - OLD（`:2749-2753` 一带）：
    ```smali
    invoke-virtual {v1}, Lcom/samsung/android/weather/domain/WeatherRegionProvider;->isChina()Z
    move-result v1

    if-nez v1, :cond_0
    ```
  - NEW：
    ```smali
    invoke-virtual {v1}, Lcom/samsung/android/weather/domain/WeatherRegionProvider;->isChina()Z

    const/4 v1, 0x0

    if-nez v1, :cond_0
    ```
  - Marker：`# [MOD] mod.16 force insight card visible regardless of region (skip isChina gate)`。
- **B. 全局 `WeatherRegionProvider.isChina()` 恒 false**：不建议（同 mod.6/mod.9 立场，避免污染 AQI 分类、文案、standalone 判定等副作用面）。

> 备选核查：若补丁 A 后卡片仍不出现，再核 `DetailItemStateProvider` 清单过滤与 profile 规则位（§4 R-3）。

### 2.4 中文文案生成约束（离线确定性模板，无 AI 服务）

#### 2.4.1 可用原始字段（mod `WearDtoBuilder` 现有输入）

| 来源 | 已解析字段（builder 内 JSON key） | 位置 |
|---|---|---|
| now | `temp`、`feelsLike`、`text`、`windDir`、`windSpeed`、`humidity`、`vis` | `WearDtoBuilder.java:740-746,216-218,267,271,558` |
| 当日 daily[0] | `tempMax`/`tempMin`、`textDay`、`uvIndex`、`precip` | `:528,850-861,244,254` |
| air（cn-mee） | `aqi`、`category`、`level`、`health.effect`、`pm2p5`、`pm10` | `:584,587-588,475-485` |
| alert | `alert` 对象内预警数组长度（条数） | `:43,52,58`（mod.15，拉取失败为 null → 空数组） |

#### 2.4.2 文案硬性约束

- `title`：非空、非空白；建议 4–10 个汉字，不带标点尾巴；`content`：非空、1–2 句（建议 ≤40 汉字），不复述 title。
- 禁止空串、纯空格、`\n/\t/ ` 等不可见字符；禁止未替换占位符 `%1$s`。
- 28 型 `url=""`、`timeDescription=""`、`additionalInfoJson=""`；`shortContent/defaultContent` 可给 `""`。
- `showDetail=true`、`showNotification/showWidget/showDefault=false`、`order=0`。
- **省略条件建议**：仅当 `now` 整体缺失（无 temp/text 且无 day0）时不生成洞察条目；其余情况至少出 1 条兜底文案（保证基本信息可见）。

#### 2.4.3 确定性规则模板（按优先级匹配，命中即停；最多 1 条）

| 优先级 | 分支条件 | title 候选 | content 模板（字段占位） |
|---|---|---|---|
| 1 | 有预警 `alerts.length>0` | 「天气提醒」 | 「当前有 {n} 条预警，请留意天气变化。」 |
| 2 | 有雨/雪天气 `text` 含雨/雪/雷 | 「出行留意」 | 「{text}，{windDir} {windSpeed}，出门记得带好雨具。」 |
| 3 | UV 高 `uvIndex ≥ 6` | 「紫外线强」 | 「今日紫外线较强（{uvIndex}），外出注意防晒。」 |
| 4 | AQI 差 `aqi ≥ 100` 或 category 非优 | 「空气质量」 | 「当前空气 {category}（AQI {aqi}），{health.effect}。」 |
| 5 | 温差大 `tempMax−tempMin ≥ 10` | 「温差提醒」 | 「今日 {tempMin}~{tempMax}℃，昼夜温差较大，注意增减衣物。」 |
| 6 | 大风 `windSpeed` 偏大或 `windDir` 含大风等级 | 「风力提醒」 | 「{windDir} {windSpeed}，风力较大，请注意防风。」 |
| 7 | 兜底 | 「今日天气」 | 「{text}，{temp}℃，体感 {feelsLike}℃，{windDir} {windSpeed}。」 |

- 所有数值/字符串占位在拼装前做空值回落（温度缺省省略该分句，不要出现「℃」前空值）。
- 模板数量 ≤3 套实现即可（雨/UV/AQI/温差/风/兜底覆盖上表分支）；不需要 AI 联网服务。
- 文案语言：手表 profile 为 CN 时出中文；英文 fallback 留待后续（当前 mod 无多语资源通道）。

---

## 3. B. 原生设置页恢复 + 真机闪退根因

### 3.1 调用链与异常传播证据

#### 3.1.1 打开路径（设置页 onCreate 即触发更新检查）

```
SettingsPrefFragment.onCreate(Bundle)
  └─ getViewModel().getIntent().getAppUpdateState()      [SettingsPrefFragment.smali:557]
       → 发 SettingsSideEffect.GetUpdateState
SettingsPrefFragment.observeSideEffect(...)              [SettingsPrefFragment.java:136-211]
  └─ AnonymousClass1 → viewModel.getAppUpdateState(this)  [SettingsPrefFragment.java:165]
SettingsViewModel.getAppUpdateState(d)                   [SettingsViewModel.java:342-356]
  └─ GetAppUpdateState.invoke(0L)                         [GetAppUpdateState.java:333-336]
       k(...) 链：invoke$1(storeRepo.getInfo) → invoke$2(过期则 fetch)
         → invoke$6(闸门: getAvailable / checkNetwork)
         → invoke$7(异常白名单映射)
```

#### 3.1.2 闸门与异常白名单（已核 smali/Java）

- 闸门 `invoke$6`（`GetAppUpdateState$invoke$6.smali:163-211`）：
  - `appStoreManager.getAvailable()`（`:169`）；`false` → `:cond_1` 抛 `NotSupport`（`:207-209`）；
  - `true` → 查 `checkNetwork`，无网抛 `NoNetworkException`（`:197-204`）。
- 白名单 `invoke$7`（`GetAppUpdateState.java:282-290`；smali `GetAppUpdateState$invoke$7.smali`）：
  - `NotSupport` → 0；`NoNetworkException` → 5；`UnknownNetwork/ResponseParse/HttpNetwork` → 4；
  - **其余任何 `Throwable` 不捕获，`throw th` 原样上抛**（`:287-288`）。
- 上游可抛异常的远端点：
  - `AppStoreRepoImpl.fetch()` → `GalaxyStoreRemoteDataSource.fetch()`（`AppStoreRepoImpl.java:30-32`；`GalaxyStoreRemoteDataSource.java:98-100`）；
  - `GalaxyStoreRemoteDataSource` 注入 `GetGalaxyExtukId`（`=GetOAId`，`GalaxyStoreRemoteDataSource.java:28,80`）；`GetOAId.bind` 绑定 `com.samsung.android.deviceidservice.DeviceIdService`（`GetOAId.java:28-29,111-153`），`getOAID/getAAID/getVAID` 走 binder transact（`:183-370`）；
  - 远端 XML 接口经 `GalaxyStoreRetrofitService`（`AppStoreModule.java` provide 链）。
- **模拟器不崩**：镜像无三星框架 → `com.sec.android.app.samsungapps` 不存在 → `GalaxyStoreManager.getAvailable()` 仅捕 `NameNotFoundException` 返回 false（`GalaxyStoreManager.java:35-40`；smali `:122-162`）→ `NotSupport` 被白名单捕获 → 状态 0，不进远端。
- **真机崩溃**：Galaxy Store 存在 → `getAvailable()=true` → 过闸门进 fetch；重签名/受限环境下 binder/远端抛 `SecurityException`、`NullPointerException` 或其他非白名单 `Throwable` → `invoke$7` 上抛 → lifecycleScope 协程未捕获 → FATAL（与 `docs/logs/diag-mod10-crash-20261213.md`、`docs/parts/standalone.md` §6.2 记录一致）。

#### 3.1.3 打开路径上的其他真机专属外部依赖（残留风险排查）

| 调用点 | 文件 | 依赖性质 | 打开时是否必触发 |
|---|---|---|---|
| `ObserveParentConsentState`（家长同意） | `ObserveParentConsentState.java:146` `getRemoteParentConsentState` | 账号/parentalcare 远端；仅 `Waiting` 态触发远端 | 初始态多为 Idle/Success，**非必触发**；列入 R-2 残留观察 |
| `IsKidsMode` / `UserPolicyConsentRepo.observeUclAgreement` | `SettingsViewModel.java:113-117` | 本地 prefs/DB 为主 | 本地，无三星外部服务 |
| `statusRepo.getStatus(CURRENT)` | `SettingsViewModel.java:235` | 本地 DB | 本地 |
| `settingsRepo.observeUnitType` | `SettingsViewModel.java:182` | 本地 prefs | 本地 |
| 账号/Account 绑定 | 设置页 onCreate 路径未见直接 Account 绑定调用 | — | 未发现打开即触发的账号链 |

> 结论：已证实的必崩外部依赖是 Galaxy Store / deviceidservice 链；家长同意远端为条件触发，非本次必崩点，但真机需复测（§4 R-2）。

### 3.2 最小补丁方案（首选：GalaxyStoreManager.getAvailable 恒 false）

#### 3.2.1 定位

文件：`reverse/apk-mod/smali_classes2/com/samsung/android/weather/interworking/store/galaxy/GalaxyStoreManager.smali`
方法：`getAvailable()Z`（`:119-165`）。DI 绑定：`AppStoreModule.provideAppStoreManager` 在 `Build.TYPE=user` 下 `new GalaxyStoreManager(application)`（`AppStoreModule.java:62-64`）；`MockStoreManager` 仅在 `devOpts.isAvailable()` 时包装，生产包不使用（`MockStoreManager.java:26-28` 读 DevOpts，不走 Galaxy 包装器）。

#### 3.2.2 OLD（现状方法体，`:119-165`）

```smali
.method public getAvailable()Z
    .locals 4

    const/4 v0, 0x0

    :try_start_0
    iget-object p0, p0, Lcom/samsung/android/weather/interworking/store/galaxy/GalaxyStoreManager;->application:Landroid/app/Application;

    invoke-virtual {p0}, Landroid/content/Context;->getPackageManager()Landroid/content/pm/PackageManager;

    move-result-object p0

    const-string v1, "com.sec.android.app.samsungapps"

    const/16 v2, 0x80

    invoke-virtual {p0, v1, v2}, Landroid/content/pm/PackageManager;->getPackageInfo(Ljava/lang/String;I)Landroid/content/pm/PackageInfo;

    move-result-object p0
    :try_end_0
    .catch Landroid/content/pm/PackageManager$NameNotFoundException; {:try_start_0 .. :try_end_0} :catch_0

    if-eqz p0, :cond_0

    const/4 v0, 0x1

    goto :goto_0

    :catch_0
    move-exception p0
    ...（SLog 记录，省略）
    :cond_0
    :goto_0
    return v0
.end method
```

#### 3.2.3 NEW（恒返回 false）

```smali
.method public getAvailable()Z
    .locals 1

    # [MOD] mod.16 force Galaxy Store unavailable: skip update-check remote/deviceidservice chain on real device
    const/4 v0, 0x0

    return v0
.end method
```

- 效果：`invoke$6` 恒走 `NotSupport` → `invoke$7` 映射状态 0；不再进入 `fetch()` / `GetOAId` / 远端 XML。
- 附带影响：`goToStore(Activity, pkg)` 内 `getAvailable()` 同为 false 时不跳转（`GalaxyStoreManager.java:76-87`）；本 mod 无跳商店入口，无副作用。
- 等价备选（不首选）：在 `GetAppUpdateState$invoke$6.smali:169-173` 把 `getAvailable()` 结果恒置 0（`const/4 p1, 0x0` 后跳过分支判断）；但 `getAvailable()` 被 `goToStore` 复用，改 manager 单点更干净。

#### 3.2.4 残留风险与其他调用点核查

- `GalaxyStoreManager` 其他方法：`getIntent/getName/getServerType/getUri/goToStore` 不被设置页打开路径调用；补丁不改动。
- 若 DevOpts mock 路径被打开：`MockStoreManager.getAvailable()` 读 DevOpts 实体（`MockStoreManager.java:26-28`），不经本类；生产包 `devOpts.isAvailable()=false`，不受影响。
- 修复后设置页仍需复测：家长同意远端（R-2）、隐私/权限/关于子条目点击（均为点击后导航，打开时不执行）。

### 3.3 入口回滚：恢复官方设置监听器

#### 3.3.1 mod.10 现状（`apk-mod`，已 diff 原始 `reverse/apk`）

文件：`reverse/apk-mod/smali/com/samsung/android/watch/app/detail/adapter/viewholder/BottomButtonsViewHolder.smali`

现状（mod.10，行 129-137）：

```smali
iget-object p1, p2, Lcom/.../databinding/DetailBottomButtonsViewHolderBinding;->btnSettingsLayout:Landroid/widget/LinearLayout;

# [MOD] mod.10 open mod-owned settings page (official SettingsFragment crashes on real device)
new-instance p2, Lcom/samsung/android/watch/weather/mod/ui/ModSettingsClick;

invoke-direct {p2}, Lcom/samsung/android/watch/weather/mod/ui/ModSettingsClick;-><init>()V

invoke-virtual {p1, p2}, Landroid/view/View;->setOnClickListener(Landroid/view/View$OnClickListener;)V
```

#### 3.3.2 回滚 OLD（原始 `reverse/apk/smali/.../BottomButtonsViewHolder.smali:131-135`）

```smali
new-instance p2, LC2/a;

const/4 v0, 0x1

invoke-direct {p2, p0, v0}, LC2/a;-><init>(Lcom/.../BottomButtonsViewHolder;I)V
```

#### 3.3.3 NEW（回滚后目标）

```smali
new-instance p2, LC2/a;

const/4 v0, 0x1

invoke-direct {p2, p0, v0}, LC2/a;-><init>(Lcom/.../BottomButtonsViewHolder;I)V
```

- 寄存器：`p2`=监听器实例、`p0`=holder、`v0=1`；与原始一致（`LC2/a` 为官方点击监听器内部类，反射/混淆名以 `reverse/apk` 原始 smali 为准，回滚时整段对拷原始 3 行）。
- Marker 移除：删除 mod.10 注释行 `# [MOD] mod.10 open mod-owned settings page ...`。

#### 3.3.4 保留的 mod.9 直达链路（不要回滚）

- 文件：`reverse/apk-mod/smali/com/samsung/android/watch/app/detail/fragment/DetailFragment$observeSideEffect$1$1.smali`
- `Nav$Setting` 分支：`:545` 命中 `DetailSideEffect$Nav$Setting`；`:564-567` mod.9 补丁 `const/4 p1, 0x1`（marker `# [MOD] mod.9 open in-watch Settings in standalone: skip isStandAlone()/phone message`）→ 恒走 standalone 分支 `actionDetailToSettings()`（`:601-607`）→ 直达官方 `SettingsFragment`。
- 该补丁保留；回滚监听器后，点击底部「设置」→ 官方导航动作 → `SettingsFragment`（经 §3.2 补丁避开更新检查崩溃）。

#### 3.3.5 ModSettings 残留清理清单（避免残留）

| 项 | 位置 | 处理 |
|---|---|---|
| Manifest 活动声明 | `reverse/apk-mod/AndroidManifest.xml:332` `com.samsung.android.watch.weather.mod.ui.ModSettingsActivity`；`scripts/mod/patch-manifest.py:20` `SETTINGS_ACTIVITY_CLASS` + `:36-37,76-77` 注入块 | 移除该 `<activity>` 行；脚本删除 `SETTINGS_ACTIVITY_CLASS` 常量与注入分支 |
| 点击监听替换 | `scripts/mod/patch-settings-ui.py:46-59`（marker `# [MOD] mod.10 open mod-owned settings page`） | 回滚为官方 `LC2/a(p0,1)`；脚本删除 mod.10 监听替换段 |
| mod 源码类 | `mod/src/com/samsung/android/watch/weather/mod/ui/ModSettingsActivity.java`、`ModSettingsClick.java` | 构建线删除两个文件及对应 dex 注入引用 |
| 包名一致性备注 | manifest 类名 `com.samsung.android.watch.weather.mod.ui.ModSettingsActivity`；smali 路径 `com/samsung/android/watch/weather/mod/ui/`（与源码 package `com.samsung.android.watch.weather.mod.ui` 一致） | 删除后无需再对齐 |
| 自检 | `scripts/mod/selfcheck.py` 对 manifest 活动/接收器的断言 | 移除 ModSettingsActivity 相关断言 |

### 3.4 原生设置页新增 3 条说明项

#### 3.4.1 现有设置 XML 与样式

- 文件：`reverse/apk-mod/res/xml/weather_settings_preference.xml`（原始 `reverse/apk/res/xml/` 未留存，以 apk-mod 工作副本为准）。
- 现有条目均用 `com.samsung.android.watch.app.view.CustomPreference`（`CustomPreference.java`），属性：`android:persistent="false"`、`android:title`、`android:key`、`android:summary=" "`、`app:seslwIsResizeEnabled="true"`。
- `CustomPreference` 构造默认 `title=""`、`summary=""`、`setLayoutResource(R.layout.custom_preference)`；`onBindViewHolder` 把 title/summary 绑到 `R.id.title/R.id.summary`（`:56-70`，字段 `:23-24`）。
- 说明项**不需要可点击导航**：`onPreferenceClick` 只识别 `UNIT/PRIVACY_POLICY/PERMISSION/ABOUT/USE_CURRENT_LOCATION` 已知 key（`SettingsPrefFragment.java:288-327`），未知 key 返回 false，不触发任何逻辑。新条目不给业务 key 动作即可。

#### 3.4.2 建议插入的 XML（新 PreferenceCategory `MOD_INFO`）

插入到 `PRIVACY` Category 之后、末尾空 `PreferenceCategory` 之前：

```xml
    <PreferenceCategory android:key="MOD_INFO">
        <com.samsung.android.watch.app.view.CustomPreference
            android:persistent="false"
            android:title="@string/mod_info_refresh_title"
            android:summary="@string/mod_info_refresh_summary"
            app:seslwIsResizeEnabled="true" />
        <com.samsung.android.watch.app.view.CustomPreference
            android:persistent="false"
            android:title="@string/mod_info_version_title"
            android:summary="@string/mod_settings_version"
            app:seslwIsResizeEnabled="true" />
        <com.samsung.android.watch.app.view.CustomPreference
            android:persistent="false"
            android:title="@string/mod_info_about_title"
            android:summary="@string/mod_info_about_summary"
            app:seslwIsResizeEnabled="true" />
    </PreferenceCategory>
```

- 不设 `android:key`（说明项无业务偏好）；不设 `selectable` 相关属性。
- **selectable 与表圈焦点评估**：Preference 行的聚焦/选中由 `Preference.isSelectable()` 与 itemView 焦点驱动；强行 `selectable=false`/不可聚焦可能破坏表圈（旋转表圈）在条目间的焦点移动。建议**保持可聚焦但点击无动作**（未知 key → `onPreferenceClick` 返回 false），避免滚动/焦点回归；若后续实测出现误触高亮，再评估 `app:selectable` 类属性。
- 样式对齐：`seslwIsResizeEnabled="true"` 与现有带 summary 条目一致；`summary` 有文案，无需空格占位。

#### 3.4.3 字符串资源（中 / 英 fallback）

`mod/res/values/mod_strings.xml`（英文 fallback）与 `mod/res/values-zh-rCN/mod_strings.xml`（中文）新增：

英文（`values/mod_strings.xml`）：

```xml
<string name="mod_info_refresh_title">Refresh</string>
<string name="mod_info_refresh_summary">Every 30 minutes · Manual</string>
<string name="mod_info_version_title">Version</string>
<string name="mod_info_about_title">About</string>
<string name="mod_info_about_summary">Standalone online mode: no phone or Bluetooth required.</string>
<!-- mod_settings_version 由补丁脚本生成，格式 1.1.30.60-mod.N -->
```

中文（`values-zh-rCN/mod_strings.xml`）：

```xml
<string name="mod_info_refresh_title">刷新方式</string>
<string name="mod_info_refresh_summary">每 30 分钟 · 手动</string>
<string name="mod_info_version_title">版本</string>
<string name="mod_info_about_title">说明</string>
<string name="mod_info_about_summary">独立联网版：不依赖手机与蓝牙。</string>
<!-- mod_settings_version 由补丁脚本生成，格式 1.1.30.60-mod.N -->
```

- 版本值：`@string/mod_settings_version`，建议文本 `1.1.30.60-mod.16`（N 取当前 mod 号）。
- 单一来源建议：新增 `mod/mod-version.txt`（单行，如 `16`）；补丁脚本读取后：
  1. 生成 `reverse/apk-mod/res/values/mod_strings.xml` 内 `<string name="mod_settings_version">1.1.30.60-mod.16</string>`（英文/中文同值）；
  2. 下一版本只需改 `mod/mod-version.txt`，不必改脚本/XML。

#### 3.4.4 资源注入机制（复用现有幂等流程）

- 现状：`scripts/mod/patch-add-city-ui.py` 的 `copy_tree()` 把 `mod/res/layout`、`mod/res/drawable`、`mod/res/values/mod_strings.xml`、`mod/res/values-zh-rCN/mod_strings.xml` 拷贝进 `reverse/apk-mod/res/`（`patch-add-city-ui.py:33-53`）；`build-mod-apk.sh:20-21` 用 `apktool b` 从 `res/` 重建资源。
- 建议：
  - 新增字符串只放 `mod/res/values*/mod_strings.xml`，由补丁脚本（新 `patch-settings-ui.py` 或并入 `patch-add-city-ui.py`）幂等拷贝；不要直接手改 `reverse/apk-mod/res/` 内文件。
  - 新增 `weather_settings_preference.xml` 条目由补丁脚本对 `reverse/apk-mod/res/xml/weather_settings_preference.xml` 做锚点插入（marker 注释 `# [MOD] mod.16 mod info category`），幂等可重放。
  - 版本字符串在资源拷贝后由脚本写入 `mod_settings_version`（读 `mod/mod-version.txt`）。

#### 3.4.5 刷新间隔事实核对（文案 vs 行为）

| 项 | 文件:行 | 当前值 | 说明 |
|---|---|---|---|
| `local.properties` | `local.properties`（gitignore） | **未配** `mod.refresh.minutes` | 运行时回落 `ModConfig` 默认 |
| `ModConfig.java:45` | `parsedLong(p.getProperty("refresh.minutes"), 60, ...)` | 默认 **60** 分钟 | 配置键为 `refresh.minutes` |
| `inject-config.sh:15` | `REFRESH=60`；`:23` 读 `mod.refresh.minutes`；`:31` 写 `refresh.minutes=$REFRESH` | **60** | 注入 `assets/mod/config.properties` |
| `ModScheduler.java:27` | `interval = max(1, refreshMinutes) * 60_000L` | 按配置换算 | 无独立默认值，跟随 `ModConfig` |

- **结论**：文案「每 30 分钟」与行为（默认 60 分钟）**不符**。建议统一为 30 分钟，三处同步改：
  1. `ModConfig.java:45` 默认值 `60` → `30`；
  2. `inject-config.sh:15` `REFRESH=60` → `REFRESH=30`；
  3. `local.properties` 增加 `mod.refresh.minutes=30`（本机覆盖，不提交）；
  4. 若产品决定保留 60 分钟，则文案改为「每 1 小时 · 手动」，二选一，避免文案与调度口径长期漂移。
- 附带核对：`ModScheduler` 为 AlarmManager 周期刷新；间隔单位为分钟，无秒级换算隐患。

---

## 4. 风险与未决项

| 编号 | 风险 / 未决项 | 证据 | 建议处置 |
|---|---|---|---|
| R-1 | China 门禁补丁只改 provider.invoke 调用点；未核 profile 规则位 `supportInsightCard` 是否在其他路径二次拦截 | §2.3 表 | 真机装包后先看卡片是否出现；若仍隐藏，补查 `WearProfileDto` 规则位消费链 |
| R-2 | 家长同意远端 `getRemoteParentConsentState` 为条件触发（Waiting 态），重签名环境下理论上也可能抛非白名单异常 | `ObserveParentConsentState.java:146`；`SettingsViewModel.java:113-117` | §3.2 补丁后真机复测设置页；若仍崩，堆栈定位后再加家长同意链的兜底（恒 Idle/捕获异常） |
| R-3 | `isExpired` 仅覆盖 ShortTermPrecipitation；28 型无过期概念，文案不随时间失效；若后续接入时效型洞察需重评 | `DetailInsightCardStateProvider.java:100-103` | 记录在案，28 型不处理 |
| R-4 | 模拟器无三星框架，`getAvailable()` 路径在镜像内天然 false，**补丁效果只能真机/带框架镜像复测**；本报告未跑 adb/VM | §3.1.2、`docs/parts/standalone.md` §6.1 | 测试线按真机清单取证：设置页打开不崩、3 条说明项可见、洞察卡片 CN 表可见 |
| R-5 | 回滚监听器后，`LC2/a` 为混淆内部类名；若 apktool 重编译/混淆名漂移，以 `reverse/apk` 原始 smali 整段对拷为准 | §3.3.2 | 构建线回滚时 diff 原始 smali，不手敲类名 |
| R-6 | 版本号单一来源（`mod/mod-version.txt`）为新增建议；当前仓库无版本文件，构建线需补脚本生成 `mod_settings_version` | §3.4.3 | 实现时保留英文/中文同值，避免多语版本文案漂移 |
| R-7 | 刷新间隔改 30 分钟会更耗电；AlarmManager 周期在 WLAN 常驻场景下的功耗未实测 | `ModScheduler.java:27` | 产品决策后再定 30/60；文案先与行为对齐 |

## 5. 复现 / 交接命令（只读核查用，不改产物）

```bash
cd /home/user/samsung-weather

# 反编译对照（已存在）
ls reverse/jadx/sources/com/samsung/android/weather/wear/service/model/WearInsightContentDto.java
ls reverse/apk-mod/smali/com/samsung/android/watch/app/detail/state/provider/DetailInsightCardStateProvider.smali
ls reverse/apk-mod/smali_classes2/com/samsung/android/weather/interworking/store/galaxy/GalaxyStoreManager.smali

# 链路关键类
grep -n "getAvailable" reverse/apk-mod/smali_classes2/com/samsung/android/weather/interworking/store/galaxy/GalaxyStoreManager.smali
grep -n "NotSupport\|throw th\|instanceof" reverse/jadx/sources/com/samsung/android/weather/interworking/store/usecase/GetAppUpdateState.java
grep -n "Nav\$Setting\|const/4 p1, 0x1" reverse/apk-mod/smali/com/samsung/android/watch/app/detail/fragment/DetailFragment\$observeSideEffect\$1\$1.smali

# 资源与配置
grep -n "refresh.minutes\|REFRESH" scripts/mod/inject-config.sh mod/src/com/samsung/android/watch/weather/mod/ModConfig.java
ls mod/res/values mod/res/values-zh-rCN
```

## 6. 交接给构建线的落点清单（仅供实现，本线不改）

1. 补丁：`GalaxyStoreManager.getAvailable()Z` 恒 false（§3.2.3）；Insight China 门禁调用点跳过 `isChina()`（§2.3.1）。
2. 回滚：`BottomButtonsViewHolder` 监听器恢复官方 `LC2/a(p0,1)`（§3.3.2）；清理 ModSettingsActivity/Click/manifest/脚本残留（§3.3.5）。
3. 资源：设置页新增 `MOD_INFO` Category 3 条 `CustomPreference`；字符串入 `mod/res/values*/mod_strings.xml`；版本号读 `mod/mod-version.txt` 生成 `mod_settings_version`（§3.4）。
4. 配置：刷新间隔默认 30 分钟（ModConfig + inject-config + local.properties），或文案改 60 分钟（§3.4.5）。
5. 文案：按 §2.4.3 模板生成 1 条 28 型洞察；`showDetail=true`、`additionalInfoJson=""`、title/content 非空。
