# mod.16 构建线记录：AI 洞察卡片 + 原生设置页恢复 / 说明项

- 日期：2026-12-21（CST）
- 分支：`feat/mod9-detail-standalone`
- 基线：`4270f26 checkpoint(reverse): mod.16 Insight 与原生设置契约`
- 提交信息：`checkpoint(build): mod.16 AI 洞察与原生设置页恢复`
- 范围：仅改 `mod/src`、`mod/res`、`mod/mod-version.txt`、`scripts/mod/*`、`local.properties`、`reverse/apk-mod`（补丁工作副本）、`patches/`、`build/`、本日志与任务板；未改其他文档章节；未启动虚拟机 / adb；未读取或打印密钥。

## 1. 产物

| 项 | 值 |
| --- | --- |
| APK 绝对路径 | `/home/user/samsung-weather/build/Weather-1.1.30.60-mod.16.apk` |
| 大小 | `29026050` 字节（约 27.68 MiB） |
| SHA-256 | `b92fa49711006e58bf89e3dd74ec9f757c2e7fcd78bc03648e4bbfd51b906a30` |
| versionName / versionCode | `1.1.30.60` / `113060000`（aapt badging 与原版一致；minSdk 30 / targetSdk 36） |
| 签名 | apksigner `Verifies`；v3=true，v1/v2/v3.1/v4=false（与 mod.9~mod.15 历史构建一致的既有签名形态） |
| 证书 | `CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN`；SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79` |
| dex 取证 | `classes4.dex` 内含 `insightContentList` 方法与 `insightContentDtos` 字面量；不含 `ModSettingsActivity` / `ModSettingsClick` |

> `build/`、`work/`、`reverse/`、`local.properties` 均被 `.gitignore` 忽略，APK 与样例不进 git。

## 2. 改动文件清单

### mod 源码（`mod/src/com/samsung/android/watch/weather/mod/`）

| 文件 | 改动 |
| --- | --- |
| `WearDtoBuilder.java` | 新增 `insightContentList(now, day0, air, alert)` / `aiInsight(...)` 及文案辅助方法（`containsAny / windClause / num / appendClause / truncate / clean`）；每个 weather 对象写 `insightContentDtos`，1 条 28 型洞察；13 键全部非空、类型正确；不破坏既有 `indexList / alerts / airPollution / solar` 字段 |
| `ModConfig.java` | `refresh.minutes` 默认值 60 → **30** |
| `ModEntry.java` | 删除 `openSettings` 与 `ModSettingsActivity` import |
| `ui/ModSettingsActivity.java` | **删除**（mod.10 自建设置页废止） |
| `ui/ModSettingsClick.java` | **删除** |

### mod 资源 / 版本来源

| 文件 | 改动 |
| --- | --- |
| `mod/mod-version.txt` | 新增，单行 `16`（版本号单一来源） |
| `mod/res/values/mod_strings.xml` | 追加 `mod_info_refresh_title/summary`、`mod_info_version_title`、`mod_info_about_title/summary`（英文 fallback） |
| `mod/res/values-zh-rCN/mod_strings.xml` | 追加同 5 条中文（`刷新方式 / 每 30 分钟 · 手动 / 版本 / 说明 / 独立联网版：不依赖手机与蓝牙。`） |
| `mod/res/layout/mod_settings.xml` | **删除**（mod.10 自建页布局） |

### 脚本（`scripts/mod/`）

| 文件 | 改动 |
| --- | --- |
| `patch-mod16.py` | 新增幂等补丁：① `GalaxyStoreManager.getAvailable()Z` 恒 false；② `DetailInsightCardStateProvider` 调用点把 `isChina()` 结果覆盖为 `const/4 v1, 0x0`；③ 设置 XML 插入 `MOD_INFO` Category（3 条 `CustomPreference`）；④ 按 `mod/mod-version.txt` 生成 `mod_settings_version`；⑤ 清理残留 `res/layout/mod_settings.xml` |
| `patch-settings-ui.py` | 改写为 mod.10 回滚：底部「设置」监听恢复官方 `LC2/a(p0,1)`；已是官方则 skip |
| `patch-manifest.py` | 移除 `ModSettingsActivity` 注入分支；幂等删除 manifest 中已存在的该 `<activity>` 声明 |
| `check-index-schema.py` | 新增 `insightContentDtos` 校验：每城市 1 条、13 键齐全非空类型正确、`showDetail=true`、`insightType=28`、`additionalInfoJson=""`、title/content 含中文且无换行/制表；保留既有 14 type / alerts 9 键校验 |
| `check-keys.py` | 键集合回归白名单补充 `insightContentDtos[*]` 13 字段（样例为空数组，属预期新增） |
| `inject-config.sh` | `REFRESH=60` → **30** |
| `selfcheck.py` | 移除 mod.10 自定义设置页断言（改为验证已回滚 / 已移除）；新增 `mod16_checks()`：源码、补丁文件、payload 实跑、APK 资源 / dex 四层断言；保留 mod.1~15 全部门禁 |

### 配置

- `local.properties` 追加 `mod.refresh.minutes=30`（gitignored）；注入产物 `reverse/apk-mod/assets/mod/config.properties`：

```
qweather.host=<host，不打印>
qweather.key=<hidden>
refresh.minutes=30
```

## 3. 补丁锚点与 marker（均幂等，可重复运行）

1. **GalaxyStoreManager 恒 false**（`smali_classes2/.../interworking/store/galaxy/GalaxyStoreManager.smali`）
   - 方法 `getAvailable()Z` 整段替换为 `.locals 1` + `const/4 v0, 0x0` + `return v0`；
   - marker：`# [MOD] mod.16 force Galaxy Store unavailable: ...`；
   - 效果：更新检查闸门恒走 `NotSupport` 白名单捕获路径，不再进入 `fetch() / GetOAId / deviceidservice` 链。
2. **Insight China 门禁绕过**（`smali/.../detail/state/provider/DetailInsightCardStateProvider.smali`）
   - `isChina()Z` 调用后的 `move-result v1` 改为 `const/4 v1, 0x0`；保留 `isEmpty()` 空数据门禁；
   - marker：`# [MOD] mod.16 force insight card visible regardless of region (skip isChina gate)`。
3. **设置入口回滚**（`smali/.../detail/adapter/viewholder/BottomButtonsViewHolder.smali`）
   - mod.10 `ModSettingsClick` 监听段整段恢复官方 `LC2/a;-><init>(BottomButtonsViewHolder, I)`；mod.9 `Nav$Setting` force-standalone 补丁保留不动。
4. **设置页说明项**（`res/xml/weather_settings_preference.xml`）
   - `PRIVACY` Category 之后、末尾空 `PreferenceCategory` 之前插入 `MOD_INFO` Category；
   - 3 条 `CustomPreference`：刷新方式（`mod_info_refresh_title/summary`）、版本（`mod_info_version_title` + `mod_settings_version`）、说明（`mod_info_about_title/summary`）；`android:persistent="false"`、`app:seslwIsResizeEnabled="true"`，无业务 key、未加 `selectable=false`；
   - marker：`<!-- [MOD] mod.16 mod info category -->`。
5. **版本串**：读取 `mod/mod-version.txt`（`16`）→ `1.1.30.60-mod.16`，幂等写入 `res/values/mod_strings.xml` 与 `res/values-zh-rCN/mod_strings.xml`；在 `patch-add-city-ui.py` 拷贝 mod 资源之后由 `patch-mod16.py` 执行。

## 4. 洞察文案规则（离线确定性模板，无 AI 服务）

优先级命中即停，最多 1 条；字段缺失分句安全回落，保证 title/content 非空、无占位符、无换行/制表：

| 优先级 | 条件 | title | content 模板 |
| --- | --- | --- | --- |
| 1 | 预警数组条数 > 0 | `天气提醒` | `当前有 {n} 条预警，请留意天气变化。` |
| 2 | now/day 文本含 雨/雪/雷 | `出行留意` | `{text}，{windDir} {windSpeed}，出门记得带好雨具。` |
| 3 | `uvIndex ≥ 6` | `紫外线强` | `今日紫外线较强（{uvIndex}），外出注意防晒。` |
| 4 | `aqi ≥ 100` 或 category 非 优/良 | `空气质量` | `当前空气 {category}（AQI {aqi}），{health.effect}。` |
| 5 | `tempMax−tempMin ≥ 10` | `温差提醒` | `今日 {tempMin}~{tempMax}℃，昼夜温差较大，注意增减衣物。` |
| 6 | `windSpeed ≥ 20` 或 `windScale ≥ 5` | `风力提醒` | `{windDir} {windSpeed}，风力较大，请注意防风。` |
| 7 | 兜底 | `今日天气` | `{text}，{temp}℃，体感 {feelsLike}℃，{windDir} {windSpeed}。`；全缺则 `天气平稳，出行前请留意最新预报。` |

样例 payload（佛山 / 广州，预警 2 条 → 命中分支 1）：

```json
{
  "insightType": 28,
  "order": 0,
  "showNotification": false,
  "showWidget": false,
  "showDetail": true,
  "showDefault": false,
  "title": "天气提醒",
  "content": "当前有 2 条预警，请留意天气变化。",
  "shortContent": "",
  "defaultContent": "",
  "url": "",
  "timeDescription": "",
  "additionalInfoJson": ""
}
```

仅当 now 与 day0 都完全缺失且 alerts 为空时不生成该条（`insightContentDtos=[]`）。

## 5. 门禁输出摘要（复现命令）

```bash
cd /home/user/samsung-weather
bash scripts/mod/inject-config.sh
python3 scripts/mod/patch-smali.py
python3 scripts/mod/patch-manifest.py
python3 scripts/mod/patch-add-city-bt.py
python3 scripts/mod/patch-fgs-notification.py
python3 scripts/mod/patch-add-city-ui.py
python3 scripts/mod/patch-detail-standalone.py
python3 scripts/mod/patch-refresh-scheduler.py
python3 scripts/mod/patch-foreground-refresh.py
python3 scripts/mod/patch-settings-ui.py
python3 scripts/mod/patch-mod16.py
bash scripts/mod/gen-payload-jvm.sh
python3 scripts/mod/check-index-schema.py
python3 scripts/mod/check-keys.py
bash scripts/mod/test-icon-map.sh
bash scripts/mod/build-mod-apk.sh reverse/apk-mod build/Weather-1.1.30.60-mod.16.apk
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.16.apk
```

- `check-index-schema.py`：`index schema ok (11 fields non-null, 14 current types, alerts 9 keys, insights 13 keys)`；单城市 14 / 双城市 28 个 index 元素。
- `check-keys.py`：`key set matches sample: 0 missing, 0 extra`。
- `test-icon-map.sh`：`59/59 cases ok`。
- `selfcheck.py`：**SELFCHECK PASSED**，256 项 PASS / 0 FAIL；覆盖 APK/dex、Manifest、Badging、Builder、UI patch、mod.11~mod.15 既有门禁、mod.16 洞察 + 原生设置、Config、JSON key set。
- 幂等：补丁序列在当前 apk-mod 状态上重复运行两轮，除版本串重写（同值 upsert）外全部 skip，产物一致。

## 6. 已知风险（承接逆向 §4，待真机 / 带框架镜像复测）

| 编号 | 风险 | 处置 |
| --- | --- | --- |
| R-1 | China 门禁补丁只改 provider.invoke 调用点；未核 `WearProfileDto` 规则位 `supportInsightCard` 是否在其他路径二次拦截 | 真机装包后先看 Insight 卡片是否出现；若仍隐藏，补查 profile 规则位消费链 |
| R-2 | 家长同意远端 `getRemoteParentConsentState` 为条件触发（Waiting 态），重签名环境理论上也可能抛非白名单异常 | 设置页真机复测；若仍崩，按堆栈定位后再加家长同意链兜底 |
| R-4 | 模拟器无三星框架，`getAvailable()` 路径镜像内天然 false；补丁效果只能真机 / 带框架镜像复测 | 测试线按真机清单取证：设置页打开不崩、3 条说明项可见、洞察卡片 CN 表可见 |
| R-7 | 刷新间隔改 30 分钟更耗电；AlarmManager 周期在 WLAN 常驻场景下的功耗未实测 | 记录在案；如后续要回调 60 分钟，需同步改文案与三处配置 |
| R-5 | `LC2/a` 为混淆内部类名；本轮回滚整段对拷 `reverse/apk` 原始 smali，未手敲类名 | 若后续重编译出现混淆名漂移，以原始 smali 整段对拷为准 |

## 7. 补丁归档

- 相对当前 HEAD 的 diff 归档：`patches/mod16-insight-native-settings.patch`。
