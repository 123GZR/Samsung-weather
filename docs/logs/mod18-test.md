# mod.18 测试线日志：QEMU 运行期复现 + 修复后验证

- 日期：2026-12-25（北京时间）
- 环境：QEMU TCG Wear OS 3 模拟器 `emulator-5554`（无 KVM，AVD 快照恢复）
- 测试 APK：
  - 复现：`build/Weather-1.1.30.60-mod.17.apk`（versionCode=113060000）
  - 修复：`build/Weather-1.1.30.60-mod.18.apk`（versionCode=113060018，SHA-256 `18ca56ef…b75b0845`）
- 证据目录：`docs/evidence/mod18/`

## 1. 环境与前值

- 从 `/home/user/vmdisk/wearos3-20261213-0010-mod.9已验.tar.gz` 恢复（该快照含佛山城市数据 101280805，但 mod.9 无 mod 自定义城市 prefs）。
- 初始 `TABLE_SETTING_INFO.COL_SETTING_SHOW_USE_LOCATION_POPUP`（privacy_policy_agreement）= **1**，与真机不同；安装前通过模拟器 `su 0 sqlite3` 置 **0**，此后全程保持 0。
- 快照旧数据 `TABLE_INSIGHT_CONTENT_INFO=0`（mod.16 之前数据）；为做 AI 洞察回归，后半程额外做**仅测试环境**的两项操作（不改 APK）：
  1. 将宿主信任的 volcengine 根 CA 通过 `mount --bind` 挂到模拟器 `/system/etc/security/cacerts`（Android 11 旧 CA 库不信任该专属 QWeather Host 的私有 CA；`docs/verify.md` §14 已记录该限制）。
  2. 按实际 app 写入 `shared_prefs/weather_mod_cities.xml`（佛山 101280805，lat 23.02/lon 113.12），使 ModUpdater 能联网刷新。
- 模拟器操作只读/不落盘到仓库的凭据；截图与日志均在本目录。

## 2. mod.17 复现（根因验证）

1. 安装 mod.17：`adb install -r -t build/Weather-1.1.30.60-mod.17.apk` 成功；`dumpsys` versionCode 仍为 `113060000`，`lastUpdateTime=2026-12-25 00:04:07`；DB privacy=0、佛山 1 条保留。
2. 启动 `WeatherActivity`，主页显示「佛山 14°」（`mod17-02-main.png`）。
3. 上滑进详情并滚到底部：出现「管理位置」「设置」按钮（`mod17-05-detail-bottom.png`）。
4. 点击「设置」（200,290）后：
   - 截图 `mod17-06-settings-tap.png` 显示回到天气主界面，设置页未停留；
   - `mod17-logcat.txt`：
     - `00:10:29.071 [SettingsPrefFragment] ON_CREATE`
     - `00:10:29.444 [SettingsPrefFragment] ON_RESUME`
     - `00:10:31.444 setting mvi side effect : SettingsSideEffect$Nav$AddLocation`
     - `00:10:31.920 [SettingsPrefFragment] ON_PAUSE` → `00:10:32.428 ON_DESTROY`
     - `00:10:32.671/32.998 [AddLocationViewModel]`
     - `00:10:33.169 [DetailFragment] onCreate`
   - 无 `FATAL EXCEPTION`；复现了真机「点设置瞬间被踢出到 addlocation」的导航重定向（本地快照有城市数据，因此 addlocation 再回到天气/详情）。

## 3. mod.18 修复后验证

### 3.1 安装与版本辨识
- `adb install -r -t build/Weather-1.1.30.60-mod.18.apk` 成功（增量安装完成）；`dumpsys package`：
  `versionCode=113060018`、`versionName=1.1.30.60`、`lastUpdateTime=2026-12-25 00:11:10`。
- 证明 versionCode 递增生效，用户/系统可明确区分 mod.17 与 mod.18，避免「同版本号没装上」的假象。

### 3.2 设置连续进出 ≥3 次（privacy=0）
| 次 | 结果 | 证据 |
|---|---|---|
| 1 | 00:13:29.471 ON_CREATE / 00:13:29.668 ON_RESUME；`00:13:30.678 Nav$AddLocation` 仍发出但页面停留设置（单位/使用当前位置/自动刷新） | `mod18-04-settings-enter1.png` |
| 2 | 00:13:58.866 ON_CREATE / 00:13:59.116 ON_RESUME；BACK 回详情后再进仍停留设置 | `mod18-05-settings-enter2.png`、`mod18-17-detail-after-settings-back.png` |
| 3 | 00:14:21.927 ON_CREATE / 00:14:22.322 ON_RESUME；停留设置 | `mod18-06-settings-enter3.png` |
| 刷新后再次进入 | 00:29:21.429 `Nav$AddLocation` 发出、00:29:21.819 ON_RESUME，页面保持设置且仍显示「使用当前位置：不同意」（privacy=0 佐证） | `mod18-35-settings-after-refresh.png`、`mod18-settings-entry-logcat.txt` |

无 `AddLocationViewModel`、无 `SettingsFragment ON_DESTROY`、无 `FATAL EXCEPTION`。

### 3.3 MOD_INFO 三条文案 + 表圈
- UI 层级 dump（`mod18-11-ui.xml`）精确包含：
  - `刷新方式` / `每 30 分钟 · 手动`
  - `版本` / `1.1.30.60-mod.18`
  - `说明` / `独立联网版：不依赖手机与蓝牙。`
- 表圈注入 `virtio_input_rotary`（`/dev/input/event13`，REL_WHEEL）：`mod18-12-rotary-up.png` 中三条 MOD_INFO 完整同屏可读；`mod18-13-rotary-down.png` 可反向滚动。

### 3.4 子页与返回
- 设置页点「单位」→ 子页 `mod18-15-units-page.png`（公制/英制，公制选中）；BACK 返回设置页 `mod18-16-settings-after-units-back.png`，无重定向。
- 设置页 BACK 返回详情底部 `mod18-17-detail-after-settings-back.png`（管理位置/设置按钮仍在）。

### 3.5 联网刷新、AI 洞察与其它卡片回归
- 测试环境完成 CA 信任 + 城市 prefs 后，在详情底部点击刷新按钮（bounds `update_button [282,92][310,120]`，中心 296,106）：
  - `00:24:01.733 [DetailIntent] refreshWeather withContent : true, refreshState : ManualRefreshing`
  - `00:24:02.524 [WEATHER-MOD] mod refresh: source=foreground start`
  - `00:24:15.451 save weathers ok` / `save profile ok` / `data sync ok` / `set favorite=cityId:101280805`
  - `00:24:15.986 mod refresh: source=foreground done in 13462ms`
  - `00:24:17.588 saved key=cityId:101280805 weathers=1 ...`
  - 见 `mod18-refresh-logcat.txt`、`mod18-logcat.txt`。
- DB 洞察行：`cityId:101280805 | type=28 | showDetail=1 | 天气提醒 | 当前有 1 条预警，请留意天气变化。`（`TABLE_INSIGHT_CONTENT_INFO=1`）。
- 详情页 AI 洞察卡片实际渲染：`mod18-32-insight-card.png`（天气提醒 / 当前有 1 条预警，请留意天气变化。）。
- 其它卡片回归：空气质量「优(28)」（`mod18-27-after-refresh-mid.png`）、风 4-5 级/日出日落（`mod18-28-after-refresh-cards.png`）、紫外线「中等」/湿度 82%/风（`mod18-33-after-refresh-bottom.png`）、底部记录与按钮（`mod18-34-after-refresh-bottom2.png`）；无 FATAL/Exception。

## 4. 备注与边界

- 首启 TCG 冷启动偶发 ANR/黑屏为已知模拟器性能现象（mod.9 已记录），二次启动正常；与 mod.18 补丁无关。
- 模拟器无三星框架/无真实表圈硬件；真机仍需复测三星账号态、实际表圈手感与 30 分钟电池功耗。
- 为主机隐私，本日志未记录 QWeather Host/key；仅记录本地 DB 状态与日志行。
