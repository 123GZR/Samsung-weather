# 部署记录（mod 线）

本文件记录各 mod 版本在真机/模拟器上的部署方式与回滚。mod.15 之前的详细真机流程见 `docs/verify-on-device.md`、`docs/parts/standalone.md` 与 `docs/logs/verify-mod*.md`；mod.15 的完整静态取证与真机清单见 `docs/logs/mod15-test.md`。

## mod.15（详情页生活指数/空气/预警补全）

- 产物：`build/Weather-1.1.30.60-mod.15.apk`（29026123 B）
- SHA-256：`a7a62dc1d47a462c45e6a0ee8747b3e9a8287f037b61e5f3ac2849074e946c0c`
- 包名/版本：`com.samsung.android.watch.weather` / `1.1.30.60`（versionCode `113060000`）
- 签名：v3 only，证书 `CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN`，SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`（与 mod.9~14 一致）
- 分支/HEAD：`feat/mod9-detail-standalone` @ `67edb9e`（构建提交 `checkpoint(build): mod.15 ...`）

### 无线 ADB 连接（Galaxy Watch 4 Classic LTE，Wear OS 6 / One UI 8）

```bash
# 手表：设置 → 系统 → 开发者选项 → 无线调试 → 打开 → 使用配对码配对设备
adb pair 192.168.x.x:37xxx          # 输入 6 位配对码
adb connect 192.168.x.x:5555        # 端口以无线调试页当前显示为准
adb devices -l
```

### 安装（覆盖、保留城市数据）

```bash
# APK 在执行 adb 的电脑上
adb install -r -t build/Weather-1.1.30.60-mod.15.apk

# 或先 push 到手表再装（APK 仅在云电脑时）
adb push build/Weather-1.1.30.60-mod.15.apk /sdcard/Download/
adb install -r -t /sdcard/Download/Weather-1.1.30.60-mod.15.apk
```

- 同签名、同 versionCode，`-r` 覆盖安装，城市配置（`weather_mod_cities.xml`）保留；正常无需卸载/清数据。
- 安装成功判据：`Success`。

### 触发刷新与日志

- 手动：详情页刷新按钮，或 mod.10 自有「设置」页「立即刷新」。
- 自动：默认 `refresh.minutes=60`（约 60 分钟，可在 `local.properties`/设置调整）。
- 日志 tag 实际为 **`[WEATHER-MOD]`**（不是 `WeatherMod`；静态取证确认该字面量不存在）：

```bash
adb logcat -v threadtime | grep -E '\[WEATHER-MOD\]'
adb logcat -v threadtime | grep -E 'air fetch failed city=|alert fetch failed city='
```

成功标志：`mod refresh: source=` → `save weathers ok` → `data sync ok`。air/alert 为尽力拉取，失败仅 `Log.d`（`air fetch failed city=` / `alert fetch failed city=`），不影响核心天气；核心三接口失败时 `fetch failed city=` / `all city fetch failed, keep cached data` 走缓存兜底。

### 真机验收要点

进入城市详情向下滚动：生活指数 UV/湿度/风速风向/露点/气压/能见度；空气 AQI/PM2.5/PM10；有预警城市（如北京）出现预警卡片。截图：

```bash
adb exec-out screencap -p > mod15-detail.png
# 或设备端落盘后 pull：
adb shell screencap -p /sdcard/mod15-detail.png && adb pull /sdcard/mod15-detail.png ./
```

已知待真机确认：16 方位中间码图标、预警 `issueTime` 本地化渲染、PM 等级边界口径。详见 `docs/logs/mod15-test.md` §7–§8。

### 回滚

同签名旧版可直接覆盖：

```bash
adb install -r -t build/Weather-1.1.30.60-mod.14.apk
```

若签名不一致（非本 mod 线证书），需先卸载再安装（会清除本地城市数据）。

## mod.16（AI 洞察卡片 + 原生设置页恢复 / 说明项）

- 产物：`build/Weather-1.1.30.60-mod.16.apk`（29026050 B）
- SHA-256：`b92fa49711006e58bf89e3dd74ec9f757c2e7fcd78bc03648e4bbfd51b906a30`
- 包名/版本：`com.samsung.android.watch.weather` / `1.1.30.60`（versionCode `113060000`，minSdk 30 / targetSdk 36）
- 签名：v3 only，证书 `CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN`，SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`（与 mod.9~15 一致）
- 分支/HEAD：`feat/mod9-detail-standalone` @ `04a000b`（构建提交 `checkpoint(build): mod.16 AI 洞察与原生设置页恢复`）
- 相对 mod.15：移除 mod.10 自建设置页（`ModSettingsActivity`/`ModSettingsClick`/`mod_settings.xml`），设置入口恢复官方 `SettingsFragment`；详情页新增 28 型「AI 洞察」卡片；设置页底部追加 3 条原厂样式说明项；刷新间隔统一为 30 分钟。

### 无线 ADB 连接（Galaxy Watch 4 Classic LTE，Wear OS 6 / One UI 8）

```bash
# 手表：设置 → 系统 → 开发者选项 → 无线调试 → 打开 → 使用配对码配对设备
adb pair 192.168.x.x:37xxx          # 输入 6 位配对码
adb connect 192.168.x.x:5555        # 端口以无线调试页当前显示为准
adb devices -l
```

### 安装（覆盖、保留城市数据）

```bash
# APK 在执行 adb 的电脑上
adb install -r -t build/Weather-1.1.30.60-mod.16.apk

# 或先 push 到手表再装（APK 仅在云电脑时）
adb push build/Weather-1.1.30.60-mod.16.apk /sdcard/Download/
adb install -r -t /sdcard/Download/Weather-1.1.30.60-mod.16.apk
```

- 同签名、同 versionCode，`-r` 覆盖安装，城市配置保留；正常无需卸载/清数据。
- 若提示签名与已安装版本不一致（非本 mod 线证书），需先卸载再安装（会清除本地城市数据）；尽量沿用既有 mod 安装方式覆盖升级。
- 安装成功判据：`Success`。

### 设置入口与原生设置页回归

路径：主表盘 → 天气 → 详情页 → 底部「设置」。

- 预期**不闪退**，直达官方 `SettingsFragment`（单位 / 使用当前位置 / 自动刷新 / 隐私 / 权限 / 关于）。
- 滚动到底部 `MOD_INFO` 区，3 条说明项：刷新方式 — 每 30 分钟 · 手动；版本 — 1.1.30.60-mod.16；说明 — 独立联网版：不依赖手机与蓝牙。
- 表圈可正常滚动/聚焦；点击说明项无跳转、无副作用。重启后多次进出设置页（≥3 次）复核 mod.9 闪退修复。
- logcat 过滤：

```bash
adb logcat -v threadtime | grep -E 'AndroidRuntime|FATAL EXCEPTION|SettingsFragment|GalaxyStoreManager'
```

预期无 `FATAL EXCEPTION`；`GalaxyStoreManager.getAvailable()` 恒 false，不进入 `fetch()`/`GetOAId`/deviceidservice 链。

### AI 洞察卡片

刷新后进入详情页向下滚动：预期出现独立「AI 洞察」卡片（CN 门禁已绕过）；title/content 为中文，按预警 → 雨雪雷 → UV → 空气质量 → 温差 → 大风 → 兜底分支随实际天气变化；多城市时每城只含本城洞察。

### 截屏取证

```bash
adb exec-out screencap -p > mod16-native-settings.png   # 设置页
adb exec-out screencap -p > mod16-detail-insight.png    # 详情页洞察卡片
# 备选：设备端落盘后 pull
adb shell screencap -p /sdcard/mod16-detail-insight.png && adb pull /sdcard/mod16-detail-insight.png ./
```

### 回滚

同签名旧版可直接覆盖：

```bash
adb install -r -t build/Weather-1.1.30.60-mod.15.apk
```

若签名不一致（非本 mod 线证书），需先卸载再安装（会清除本地城市数据）。

### 待真机确认

R-1 `supportInsightCard` 二次拦截、R-2 家长同意远端、R-4 三星框架路径镜像内不可复现、R-7 30 分钟功耗、表圈焦点/布局、预警过期后文案回退。完整静态取证与清单见 `docs/logs/mod16-test.md` §7–§8。

## mod.17（真机设置页闪退静态收敛 + MOD_INFO 说明项修复）

- 产物：`build/Weather-1.1.30.60-mod.17.apk`（29026050 B）
- SHA-256：`ba4e2584ea2d34d2ea3100ce8430f28ad1d44ca843416a3ad64fbbf917216d8a`
- 包名/版本：`com.samsung.android.watch.weather` / `1.1.30.60`（versionCode `113060000`，minSdk 30 / targetSdk 36）
- 签名：v3 only，证书 `CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN`，SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`
- 分支/HEAD：`feat/mod9-detail-standalone` @ `774fa90`（构建提交 `checkpoint(build): mod.17 原生设置页崩溃收敛与说明项修复`）
- 相对 mod.16：
  - IsKidsMode（`X2/j`）恒 false，切断真机三星账号/家庭/家长同意远端链（mod.9/16 真机设置页闪退主因候选）；
  - 渲染兜底：`SettingsPrefFragment` 渲染回调 try/catch；`CustomPreference.setTitle/setSummary` null→`""`；`EulaTextProviderImpl.getEulaTitle` 回退默认标题；`getUnitName` 未知单位回退 metric；
  - MOD_INFO 3 条说明项补 `android:key` 并由 `ModSettingsSupport` 运行时 `setTitle/setSummary` 填充（修复 mod.16 因 `CustomPreference` 子类字段未赋值而空白的问题）；
  - `GalaxyStoreManager.getAvailable()=false` 补丁保留作纵深冗余（但不再是主修复）。

### 安装（覆盖、保留城市数据）

```bash
adb logcat -c
adb install -r -t build/Weather-1.1.30.60-mod.17.apk
# 或 push 后安装
adb push build/Weather-1.1.30.60-mod.17.apk /sdcard/Download/
adb install -r -t /sdcard/Download/Weather-1.1.30.60-mod.17.apk
```

### 真机验收（配对手机 + 登录三星账号态）

1. 详情页 → 底部「设置」：进入官方原生设置页，不闪退、不退回添加城市页。
2. 连续进出 ≥3 次；表圈滚动/聚焦正常；原厂设置项可操作。
3. 底部 `MOD_INFO` 3 条实际显示：`刷新方式 / 每 30 分钟 · 手动`、`版本 / 1.1.30.60-mod.17`、`说明 / 独立联网版：不依赖手机与蓝牙。`
4. logcat：`adb logcat -v threadtime | grep -E 'AndroidRuntime|FATAL EXCEPTION|ModSettings|SettingsPref'` 无 FATAL；如异常抓完整栈回报。
5. 回归 AI 洞察卡片与天气刷新正常。


## mod.18（设置页「退回添加」导航重定向根因修复 + versionCode 可辨识）

- 产物：`build/Weather-1.1.30.60-mod.18.apk`（29,026,050 B）
- SHA-256：`18ca56ef51d2c023da3f05ed71bef86db4a235b53b297c4ffe95f6a2b75b0845`
- 包名/版本：`com.samsung.android.watch.weather` / `1.1.30.60`（**versionCode `113060018`**，minSdk 30 / targetSdk 36）
- 签名：v3 only，证书 `CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN`，SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`
- 相对 mod.17：
  - `SettingsPrefNavigation.navToAddLocation()` 改纯 `return-void`：阻断 `privacy_policy_agreement=0` 时官方 `Nav.AddLocation` 重定向，进入设置页不再被踢回「添加」页/天气页；
  - **versionCode 113060000 → 113060018**，与旧版可区分；`versionName` 保持 `1.1.30.60`；`mod_settings_version=1.1.30.60-mod.18`；
  - 保留 mod.17 全部补丁（IsKidsMode、空安全/回退、renderer catch、MOD_INFO 反射渲染、GalaxyStore 恒 false）。

### 安装（覆盖、保留城市与设置数据）

```bash
adb logcat -c
adb install -r -t build/Weather-1.1.30.60-mod.18.apk
# 或 push 后安装
adb push build/Weather-1.1.30.60-mod.18.apk /sdcard/Download/
adb install -r -t /sdcard/Download/Weather-1.1.30.60-mod.18.apk
adb shell dumpsys package com.samsung.android.watch.weather | grep -E 'versionCode|versionName'  # 应见 113060018 / 1.1.30.60
```

- 同签名、versionCode 已递增（113060018 > 113060000），`-r` 覆盖安装保留 `weather_mod_cities.xml` 与 Room 数据；无需卸载/清数据。
- 若系统仍有旧包（同 ver 113060000）残留，安装后以 `dumpsys` 的 versionCode=113060018 为准。

### 真机验收清单

1. 详情页 → 底部「设置」：进入官方原生设置页并稳定停留，不再瞬间回到「添加」或天气页；连续进出 ≥3 次；即使未同意隐私政策（设置页「使用当前位置：不同意」）也停留。
2. 底部 MOD_INFO 3 条实际显示：`刷新方式 / 每 30 分钟 · 手动`、`版本 / 1.1.30.60-mod.18`、`说明 / 独立联网版：不依赖手机与蓝牙。`；表圈可滚动聚焦。
3. 「单位」等子页进入/返回正常；返回详情底部正常。
4. 回归：AI 洞察卡片、空气/风/日出日落/紫外线/湿度等卡片、手动刷新与 30 分钟刷新、功耗正常。
5. logcat：`adb logcat -v threadtime | grep -E 'FATAL EXCEPTION|SettingsPref|Nav\\$AddLocation|AddLocation'` 无 FATAL；设置页可在 `Nav$AddLocation` 发出后继续停留。
