# mod.17 测试线记录：APK 取证、门禁回归与真机复核清单

- 日期：2026-12-22（CST）
- 分支：`feat/mod9-detail-standalone`
- 基线：`774fa90`（构建提交 `checkpoint(build): mod.17 原生设置页崩溃收敛与说明项修复`）
- 被测产物：`build/Weather-1.1.30.60-mod.17.apk`
- 环境：云主机无 `/dev/kvm`；`adb devices -l` 无设备；未启动 VM/AVD/模拟器，未连接真机。测试性质为只读静态取证 + 构建门禁回归；运行期真机项列入 §6 清单。
- 凭据：未打印/落盘 host/key；`config.properties` 仅显示 `refresh.minutes=30`。

## 1. 结论摘要

| 项 | 结果 |
| --- | --- |
| APK 大小 | `29026050` B（与构建报告一致） |
| SHA-256 | `ba4e2584ea2d34d2ea3100ce8430f28ad1d44ca843416a3ad64fbbf917216d8a` |
| 签名 | `apksigner verify` = `Verifies`；仅 v3=true；证书 `CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN` / SHA-256 `0ad7b890…aee4c79`（与 mod.9~16 一致） |
| 包名/版本 | `com.samsung.android.watch.weather` / `1.1.30.60`（versionCode `113060000`，minSdk 30 / targetSdk 36） |
| 自检 | `python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.17.apk` 退出 0，`SELFCHECK PASSED`，**271 PASS / 0 FAIL**（日志 `build/mod17-selfcheck.log`） |
| 其余门禁 | schema 单城 14/双城 28 index + alerts 9 键 + insights 13 键；keys 0 missing / 0 extra；icon map 59/59；payload 生成成功 |
| 配置 | `assets/mod/config.properties` 共 3 行：host/key（hidden）+ `refresh.minutes=30` |
| 残留清理 | APK 四 dex 中 `ModSettingsActivity`/`ModSettingsClick` 字符串计数 = 0；APK 无 `mod_settings.xml` |
| 待真机验证 | §6 清单（无 adb，无法在本机执行） |

## 2. 文件 / 签名 / badging 取证

```bash
stat -c '%s' build/Weather-1.1.30.60-mod.17.apk                 # 29026050
sha256sum build/Weather-1.1.30.60-mod.17.apk                    # ba4e2584…d8a
apksigner verify --print-certs -v build/Weather-1.1.30.60-mod.17.apk
aapt dump badging build/Weather-1.1.30.60-mod.17.apk | grep -E '^package|sdkVersion|targetSdkVersion'
```

- `Verifies`；v1/v2=false、v3=true、v3.1/v4=false、SourceStamp=false、1 signer；证书 DN/SHA 与历史一致。
- badging：`package name='com.samsung.android.watch.weather' versionCode='113060000' versionName='1.1.30.60'`；`sdkVersion:'30'`、`targetSdkVersion:'36'`。

## 3. dex 对比与补丁字节码取证

| dex | mod.16 SHA-256 | mod.17 SHA-256 | 结论 |
| --- | --- | --- | --- |
| `classes.dex` | `02d31bcd…c4206` | `9beba314…bc121` | 变化（IsKidsMode/CustomPreference/SettingsPrefFragment/SettingsStateProvider 补丁 + 重编译重排） |
| `classes2.dex` | `c302abc3…8cee3` | `e99c128d…87d01a` | 变化（EulaTextProviderImpl 补丁 + 重编译重排；GalaxyStore 补丁保留） |
| `classes3.dex` | `ff24e344…a18ca6` | `ff24e344…a18ca6` | 逐字节相同 |
| `classes4.dex` | `d70e0fc5…f19dc` | `5293e52e…6d89e` | 变化：82180 B，新增 `ModSettingsSupport` 类/字符串 |

`dexdump -d` 复核（APK 内字节码）：

- `X2/j.invoke(LM4/d;)Ljava/lang/Object;`：仅 3 个 16-bit code units：`sget-object v0, Ljava/lang/Boolean;.FALSE` + `return-object v0`；无 `WeatherAccountManager`/`isChildAccount`/`getFamilyMembers` 调用，无 catch。→ IsKidsMode 恒 false。
- `CustomPreference.setTitle(String)` / `setSummary(String)`：`if-eqz p1` 分支写 `const-string ""` 后 `iput-object`，再 `notifyChanged()`（空安全）。
- `EulaTextProviderImpl.getEulaTitle()`：29 code units，包含原 `runBlocking` 取 legalTitle、`if-eqz` 判空、catch handler 与 `GetEulaDefaultText.invoke().getEulaTitle()` 回退链。
- `SettingsPrefFragment.onCreateView$lambda$2`：26 code units，含 `.catch Ljava/lang/Throwable` handler（调用 `ModSettingsSupport.logRenderError`），之后调用 `ModSettingsSupport.renderModInfo`。
- `classes4.dex` 字符串/类描述符：含 `Lcom/samsung/android/watch/weather/mod/ModSettingsSupport;`、`renderModInfo`、`logRenderError`、`MOD_INFO_REFRESH/VERSION/ABOUT`。

## 4. APK 内 XML / 资源取证

```bash
aapt dump xmltree build/Weather-1.1.30.60-mod.17.apk res/xml/weather_settings_preference.xml | grep -E 'MOD_INFO|mod_info_'
```

输出：

- `android:key="MOD_INFO"`
- 子项 `android:key="MOD_INFO_REFRESH"`、`"MOD_INFO_VERSION"`、`"MOD_INFO_ABOUT"`

资源字符串：`values` 与 `values-zh-rCN` 的 `mod_settings_version = 1.1.30.60-mod.17`；中文 `刷新方式 / 每 30 分钟 · 手动 / 版本 / 说明 / 独立联网版：不依赖手机与蓝牙。`；英文 fallback 在位（selfcheck 已断言）。

## 5. 门禁回归摘要

- `patch-mod17.py` 幂等：连续两次运行，首轮 6 项 patch、次轮 6 项 skip。
- `gen-payload-jvm.sh`：1 城 14 index / 2 城 28 index；`check-index-schema.py` 退出 0（14 current types、alerts 9 keys、insights 13 keys）。
- `check-keys.py`：sample 656 / generated 689，`0 missing, 0 extra`。
- `test-icon-map.sh`：`59/59 cases ok`。
- `selfcheck.py`：271 PASS / 0 FAIL；新增 mod.17 断言 16 项（IsKidsMode、CustomPreference×2、Eula fallback、unit fallback、fragment guard、3 XML key、ModSettingsSupport 源码/方法/classes4 dex）。
- 未启动 VM/adb（无设备）；未打印密钥。

## 6. 真机复核清单（需用户侧执行）

前置：Galaxy Watch 4 Classic LTE（Wear OS 6 / One UI 8），与手机配对且手表已登录三星账号（**必须保留该账号态复测，这是 mod.17 的主修复路径**）。

```bash
adb logcat -c
adb install -r -t build/Weather-1.1.30.60-mod.17.apk
adb logcat -v threadtime | grep -E 'AndroidRuntime|FATAL EXCEPTION|ModSettings|SettingsPref|IsKidsMode|SamsungAccount'
```

1. 详情页底部点「设置」：应进入官方原生设置页，**不闪退**、不退回「添加城市」界面。
2. 连续进出设置页 ≥3 次 + 熄屏/亮屏后再进：均不崩。
3. 原生设置项可用：单位、使用当前位置、自动刷新、权限、隐私（按区域）、关于；表圈滚动/聚焦正常。
4. 滚动到底部 `MOD_INFO` 3 条（这次应真正有文字）：
   - 刷新方式 — `每 30 分钟 · 手动`
   - 版本 — `1.1.30.60-mod.17`
   - 说明 — `独立联网版：不依赖手机与蓝牙。`
5. 中文/英文系统语言各看一次（或至少中文）；确认无空行、无重叠、表圈可聚焦。
6. logcat 中无 `FATAL EXCEPTION`；如仍异常，抓完整 `AndroidRuntime` 栈与 `ModSettings` 日志回报。
7. 回归 mod.16 能力：详情页 AI 洞察卡片仍显示；刷新后天气/生活指数/空气/预警正常。
