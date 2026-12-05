# 真机自查手册：替换是否成功 + 链路排障判据（mod.3）

> 适用设备：Galaxy Watch 4 Classic LTE，Wear OS 6 / One UI Watch 8。
> 目标：不用虚拟机，在真机上用 adb 判断「包是否替换成功」「mod 注入是否真的跑起来」「卡在链路哪一环」。
> mod 日志 TAG：`[WEATHER-MOD]`（`ModConfig.TAG`）。下文命令在 PC 端执行，手表已开「开发者选项 → USB 调试」并通过 WLAN/ADB 配对连接。

## 1. 连接与基础确认

```bash
adb devices                       # 看到手表设备且状态 device
adb shell getprop ro.build.version.release
```

## 2. 判断 mod 包是否替换成功

### 2.1 包信息与签名

```bash
adb shell dumpsys package com.samsung.android.watch.weather \
  | grep -E "versionName|versionCode|firstInstallTime|lastUpdateTime|signatures"
```

- 期望：`versionCode=113060000`、`versionName=1.1.30.60`；`lastUpdateTime` 为本次侧载时间。
- `signatures` 段的证书 DN 应为 `CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN`（自签调试证书）；若仍是原厂三星证书，说明替换未生效。

### 2.2 安装路径（侧载 vs 系统应用）

```bash
adb shell pm path com.samsung.android.watch.weather
```

- `/data/app/~~.../com.samsung.android.watch.weather-.../base.apk`：**侧载安装**（我们的包生效在这个路径）。
- `/system/priv-app/...` 或 `/system/app/...`：**仍是系统分区原厂包**，mod 没有装上。

### 2.3 判据汇总

| 现象 | 结论 |
| --- | --- |
| pm path 在 `/data/app`，签名是自签调试证书，版本号一致 | 替换成功 |
| pm path 在 `/system/...` | 替换未成功（系统分区只读，需侧载覆盖或先 `pm uninstall --user 0` 再装，见 §6） |
| dumpsys 里找不到该包 | 未安装或包名不符 |

## 3. 看 mod 注入是否真的跑起来

### 3.1 清空日志后手动触发一轮

```bash
adb logcat -c
adb shell am broadcast -a com.samsung.android.watch.weather.mod.ACTION_REFRESH \
  -p com.samsung.android.watch.weather
adb logcat -d | grep WEATHER-MOD
```

> 也可直接挂着看周期闹钟 / 重启 / 网络恢复后的自动触发：
> `adb logcat -s WEATHER-MOD`（若 `-s` 按标签过滤不到，改用 `adb logcat | grep WEATHER-MOD`）。

### 3.2 关键日志行与判据

| 日志片段 | 含义 / 判据 |
| --- | --- |
| `ModBridge.handler not registered, skip save` | 两处 smali 打桩未生效（或进程尚未重建）：官方 DI 实例没登记到 mod，落库链没触发。先强制停止应用再触发一轮；仍复现说明打桩未进 dex。 |
| `save weathers ok` | 反射落库链（`X2/s.invoke`）已被调用。 |
| `save weathers failed: <异常类名>: <message>` | 落库反射失败；把异常类名与 message 回传。常见：`NoSuchMethodException`（方法签名漂移）、`NullPointerException`（实例未登记）。 |
| `save profile ok` / `restore auto refresh ok` / `data sync ok` | 后续步骤逐个触发；失败只记日志，不阻断其它步骤。 |
| `injected key=cityId:represent weathers=N representExist=<bool> daoCount=<n>` | **自检主行**：`weathers=N` 解析出的天气条数；`representExist=true` 代表地点已在本地库；`daoCount=n` 本地天气行数。 |
| `representExist=false` | DTO 已生成但代表地点没落库：查上一行 `save weathers` 是否失败；可能需要 B2 补 `SettingsRepo` 字段。 |
| `representExist=unknown` | 诊断查询本身反射不到 `WeatherDao`（链路可达性问题），不代表落库失败；结合 `save weathers ok/failed` 判断。 |
| `toWearDto returned null, abort round` | Moshi 解析失败（字段缺失/类型不符），本轮放弃；需对照 `docs/parts/model.md` §7 字段集。 |
| `empty weathers, abort round` | 解析出的 weathers 为空，未进入落库。 |
| `mod updater failed: <异常类名>` | 取数/组装阶段异常；看类名区分网络（`IOException`）、配置（key/host 缺失）、解析（`JSONException`）。 |

### 3.3 取数阶段排查

- 网络失败：日志含 `QWeather now/24h/7d HTTP <code>` 或 `business code=<...>`；检查手表联网、`config.properties` 内 host/key、限额与域名绑定。
- 配置缺失：`config not found, use built-in defaults` 表示 assets 配置没注入，回退到内置默认坐标。

## 4. 点「添加」时抓失败链路

### 4.1 复现前先开日志捕获

```bash
adb logcat -c
# 手表上操作：打开天气主页面 → 点「添加」→ 弹出蓝牙对话框
adb logcat -d -v time | grep -iE "failConditionType|TileError|AddLocation|Condition|Standalone|Remote"
```

### 4.2 当前界面确认

```bash
adb shell dumpsys activity top | grep -E "ACTIVITY|Fragment|mResumedActivity"
```

- 主链路界面：`AddLocationFragment` / `AddLocationViewModel`（`com.samsung.android.watch.app.addlocation`）。
- 磁贴错误页：`com.samsung.android.watch.tile.error.TileErrorActivity`；其 extra `EXTRA_FAIL_CONDITION_TYPE` 对应关系见 `docs/parts/add-city.md` §2.4（17/18 = 蓝牙对话框，19 = check_your_phone，1 = addLocationOnYourPhone，2 = 网络不可用，29 = 个人数据授权）。

### 4.3 截图

```bash
adb exec-out screencap -p > watch-add-city.png
```

## 5. 触发时机说明（为什么新装后可能要手动发广播）

- `MY_PACKAGE_REPLACED` 只在**覆盖升级**时触发；全新安装不触发。
- `BOOT_COMPLETED` 要等手表重启后才触发。
- `CONNECTIVITY_CHANGE` 依赖网络状态变化。
- 因此新装/重置后首次拉取，用 §3.1 的手动广播触发；之后周期闹钟（默认 60 分钟）与重启续排会自动跑。

## 6. 无 root 时的卸载 / 重装可行性与代价

### 6.1 恢复原厂系统应用（侧载覆盖场景）

若天气在系统分区且被侧载覆盖，无 root 可执行：

```bash
# 对当前用户卸载侧载覆盖（保留 /system 镜像，原厂版本随用户分区恢复）
adb shell pm uninstall --user 0 com.samsung.android.watch.weather
# 重新侧载 mod 包
adb install Weather-1.1.30.60-mod.3.apk
```

- 代价：`--user 0` 卸载会清掉该应用在用户分区的数据（本地缓存、设置）；不影响 `/system` 只读镜像。
- 注意：部分运营商/企业定制固件禁用 `pm uninstall --user 0`，命令返回 `Failure [not allowed]` 时无 root 无法移除覆盖，需走官方恢复或刷机。

### 6.2 回滚到旧 mod 版本

`build/` 保留 mod.0 / mod.1 / mod.2 / mod.3 四份 APK；回滚即 `adb install -r <旧版本 apk>`（签名一致可直接覆盖；签名不一致需先卸载再装）。

## 7. 回传给开发者的最小证据清单

遇到问题时只需收集两条日志 + 两份状态：

1. `adb logcat -d | grep WEATHER-MOD` 全量输出（一轮手动触发前后）。
2. 点「添加」复现时：`adb logcat -d -v time | grep -iE "failConditionType|TileError|AddLocation|Condition"`。
3. `adb shell pm path com.samsung.android.watch.weather` 与 §2.1 的 dumpsys 片段。
4. 复现瞬间截图（`watch-add-city.png`）。

> 判据速记：**`/data/app` + 自签证书 = 包替换成功；`save weathers ok` + `representExist=true` = 注入落库成功；主页面直接显示佛山天气 = 链路闭环。**
