# mod.17 构建线记录：原生设置页崩溃静态收敛 + MOD_INFO 运行时填充

- 日期：2026-12-22（CST）
- 分支：`feat/mod9-detail-standalone`
- 基线：`fbfd033`（mod.16 文档回填）；逆向提交 `62f8bff`
- 提交信息：`checkpoint(build): mod.17 原生设置页崩溃收敛与说明项修复`
- 范围：`mod/src/.../ModSettingsSupport.java`、`mod/mod-version.txt`、`scripts/mod/patch-mod17.py`、`scripts/mod/selfcheck.py`、`patches/mod17-settings-crash-hardening.patch`、本日志与任务板；`reverse/apk-mod` 为 gitignored 工作副本，按补丁脚本重建；未读取/打印密钥。

## 1. 产物

| 项 | 值 |
| --- | --- |
| APK 绝对路径 | `/home/user/samsung-weather/build/Weather-1.1.30.60-mod.17.apk` |
| 大小 | `29026050` 字节 |
| SHA-256 | `ba4e2584ea2d34d2ea3100ce8430f28ad1d44ca843416a3ad64fbbf917216d8a` |
| versionName / versionCode | `1.1.30.60` / `113060000`（与 mod.16/原版一致；minSdk 30 / targetSdk 36） |
| 签名 | `apksigner verify` = Verifies；v3=true，v1/v2/v3.1/v4=false，证书 SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`（与历史一致） |
| dex 取证 | `classes4.dex` 82180 B，含 `Lcom/samsung/android/watch/weather/mod/ModSettingsSupport;`、`renderModInfo`、`logRenderError`；不含 `ModSettingsActivity`/`ModSettingsClick` |

## 2. 改动文件清单

### mod 源码 / 版本

| 文件 | 改动 |
| --- | --- |
| `mod/src/com/samsung/android/watch/weather/mod/ModSettingsSupport.java` | 新增（反射）：`renderModInfo(Object)` 依次 `findPreference(MOD_INFO_REFRESH/VERSION/ABOUT)` → `setVisible(true)` → `setTitle(String)` / `setSummary(String)`；`logRenderError(Throwable)`；全程 try/catch，缺资源/反射失败只打 `ModSettings` 日志不抛 |
| `mod/mod-version.txt` | `16` → `17`（单一来源；`patch-mod16.py` 刷新 `mod_settings_version` 为 `1.1.30.60-mod.17`，中英同值） |

### 脚本

| 文件 | 改动 |
| --- | --- |
| `scripts/mod/patch-mod17.py` | 新增幂等补丁：① `X2/j.smali`（IsKidsMode）`invoke` 恒 `Boolean.FALSE`；② `CustomPreference.setTitle/setSummary` null→`""`；③ `EulaTextProviderImpl.getEulaTitle()` try/catch + null 回退 `GetEulaDefaultText.getEulaTitle()`；④ `SettingsStateProvider.getUnitName()` `:cond_5` 回退 metric 文案；⑤ `SettingsPrefFragment.onCreateView$lambda$2` 用 try/catch(Throwable) 包 `renderer.invoke`，catch 调 `ModSettingsSupport.logRenderError`，随后恒调 `ModSettingsSupport.renderModInfo(fragment)`；⑥ MOD_INFO 3 条 `CustomPreference` 增 key `MOD_INFO_REFRESH`/`MOD_INFO_VERSION`/`MOD_INFO_ABOUT`（保持 `persistent=false`）；所有均带标记、可重复运行 |
| `scripts/mod/selfcheck.py` | 默认 APK 改 mod.17；`REQUIRED_CLASSES` 增 `ModSettingsSupport`；mod.16 版本/资源断言改为读取 `mod/mod-version.txt` 动态期望（=17）；新增 `mod17_checks()`：IsKidsMode/空安全/Eula fallback/unit fallback/渲染保护/XML keys/源码/classes4 dex 十六项断言 |

### 资源 / 配置

- `reverse/apk-mod/res/xml/weather_settings_preference.xml`：MOD_INFO 3 条 `CustomPreference` 增 `android:key`；其余 mod.16 内容不变。
- `reverse/apk-mod/res/values*/mod_strings.xml`：`mod_settings_version=1.1.30.60-mod.17`（中英同值；`mod_info_*` 沿用 mod.16 文案）。
- `reverse/apk-mod/assets/mod/config.properties`：`refresh.minutes=30`（host/key 未打印，已隐藏）。

## 3. 门禁输出摘要（复现命令）

```bash
cd /home/user/samsung-weather
source scripts/env-toolchain.sh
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
python3 scripts/mod/patch-mod17.py
bash scripts/mod/gen-payload-jvm.sh
python3 scripts/mod/check-index-schema.py
python3 scripts/mod/check-keys.py
bash scripts/mod/test-icon-map.sh
bash scripts/mod/build-mod-apk.sh reverse/apk-mod build/Weather-1.1.30.60-mod.17.apk
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.17.apk
```

关键输出：

- 全量补丁：既有 mod.1~16 补丁均 skip/幂等；mod.16 版本刷新 `mod_settings_version=1.1.30.60-mod.17`；`patch-mod17.py` 首次 6 项全 patched，第二次运行 6 项全 skip（幂等通过）。
- `gen-payload-jvm.sh`：`work/out/wear-dto-jvm.json` 1 weather/14 index；`wear-dto-jvm-2c.json` 2 weather/28 index。
- `check-index-schema.py`：`index schema ok (11 fields non-null, 14 current types, alerts 9 keys, insights 13 keys)`（退出 0）。
- `check-keys.py`：`key set matches sample: 0 missing, 0 extra`；sample 656 / generated 689。
- `test-icon-map.sh`：`icon map: 59/59 cases ok`；`305->4 306->4 104->25`。
- `build-mod-apk.sh`：apktool 2.12.1 重编译成功、classes4.dex 注入、zipalign、apksigner v3 签名成功。
- `selfcheck.py build/Weather-1.1.30.60-mod.17.apk`：退出 0，`SELFCHECK PASSED`，**271 PASS / 0 FAIL**（255 行原有 + 16 行 mod.17 新增；日志 `build/mod17-selfcheck.log`）。

## 4. 补丁锚点 marker（均在 smali 注释中，供 selfcheck 复核）

1. `X2/j.smali`：`# [MOD] mod.17 force non-kids mode`
2. `CustomPreference.smali`：`# [MOD] mod.17 null-safe setTitle/setSummary: null -> empty`
3. `EulaTextProviderImpl.smali`：`# [MOD] mod.17 EulaTextProvider safe fallback`
4. `SettingsStateProvider.smali`：`# [MOD] mod.17 unknown unit fallback`
5. `SettingsPrefFragment.smali`：`# [MOD] mod.17 keep settings render alive + runtime MOD_INFO`
6. `weather_settings_preference.xml`：`android:key="MOD_INFO_REFRESH|MOD_INFO_VERSION|MOD_INFO_ABOUT"`

## 5. 已知边界

- 构建期 apktool 只做 smali 汇编；已用 `dexdump -d` 确认 mod.17 补丁方法在 APK 内字节码链完整（IsKidsMode.invoke 仅 `sget-object FALSE; return-object`；EulaTextProviderImpl.getEulaTitle 含 try/catch；SettingsPrefFragment lambda 含 catch + `ModSettingsSupport.renderModInfo`）。
- 无真机/adb，无法在构建线做运行期验证；真机复核清单见 `docs/logs/mod17-test.md` 与 `docs/deploy.md` mod.17 节。
