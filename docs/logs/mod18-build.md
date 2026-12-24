# mod.18 构建线日志：增量补丁与 versionCode 可辨识

- 日期：2026-12-25
- 基线：HEAD `88b917a`
- 变更：新增 `scripts/mod/patch-mod18.py`（幂等，marker `# [MOD] mod.18`），更新 `mod/mod-version.txt=18`、`scripts/mod/selfcheck.py`、`scripts/mod/build-mod-apk.sh`。

## 1. 补丁脚本

`scripts/mod/patch-mod18.py` 在现有 `reverse/apk-mod` 工作副本上增量执行：
1. 将 `SettingsPrefNavigation.navToAddLocation()V` 替换为纯 `return-void`（`.locals 0`）。
2. 将 `reverse/apk-mod/apktool.yml` 的 `versionInfo.versionCode` 设为 `113060000 + mod`（18 → `113060018`），保持 `versionName=1.1.30.60`。
3. 若 manifest 显式带 `android:versionCode` 则同步（当前 apktool.yml 权威，manifest 无该属性）。
4. 幂等：重复执行输出 skip；本次构建链跑完 patch-mod18 后又重放一次确认幂等。

## 2. 构建链

在 `/home/user/samsung-weather` 下执行：
- `source scripts/env-toolchain.sh`
- `bash scripts/mod/inject-config.sh`（凭据只从 `local.properties` 读取，未打印/落盘）
- 依次重放既有 patch 脚本（`patch-smali.py` … `patch-mod16.py`、`patch-mod17.py`）→ `patch-mod18.py`
- `bash scripts/mod/gen-payload-jvm.sh`
- `python3 scripts/mod/check-index-schema.py`、`check-keys.py`、`bash scripts/mod/test-icon-map.sh`
- `bash scripts/mod/build-mod-apk.sh reverse/apk-mod build/Weather-1.1.30.60-mod.18.apk`
- `python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.18.apk`

构建脚本新增断言：按 `mod/mod-version.txt` 计算 `EXPECT_VC=113060000+mod`，用 `aapt dump badging` 校验 `versionCode` 与 `versionName` 一致，失败直接退出。

## 3. 产物与门禁

| 项目 | 结果 |
|---|---|
| APK | `/home/user/samsung-weather/build/Weather-1.1.30.60-mod.18.apk` |
| 大小 | `29,026,050` B |
| SHA-256 | `18ca56ef51d2c023da3f05ed71bef86db4a235b53b297c4ffe95f6a2b75b0845` |
| badging | `name='com.samsung.android.watch.weather' versionCode='113060018' versionName='1.1.30.60' sdkVersion=30 targetSdk=36` |
| 签名 | v3 only，`Verifies`；证书 SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`（与历史自签证书一致） |
| selfcheck | **283 PASS / 0 FAIL**（`SELFCHECK PASSED`；含 mod.18 新断言：marker、no-op、其它导航保留、apktool versionCode、资源版本串、dexdump 仅 return-void） |
| check-index-schema | 14/28 + 9 + 13 PASS |
| check-keys | 0 missing / 0 extra；sample 656, generated 689 |
| test-icon-map | 59/59 PASS |
| dexdump | `docs/logs/mod18-dexdump-nav.txt`：`navToAddLocation:()V` 仅 `0000: return-void`，`catches: (none)` |

## 4. 版本一致性

- `mod/mod-version.txt` = 18
- `res/values/mod_strings.xml` 与 `res/values-zh-rCN/mod_strings.xml` 的 `mod_settings_version` = `1.1.30.60-mod.18`
- `apktool.yml` versionCode = `113060018`，versionName = `1.1.30.60`
- APK badging 校验一致
