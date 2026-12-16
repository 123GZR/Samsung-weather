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
