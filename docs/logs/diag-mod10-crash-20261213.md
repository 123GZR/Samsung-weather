# mod.9 真机「点设置立即闪退」虚拟机复现诊断（remote 强制探针）

- 时间：2026-12-13 15:02–15:20（UTC+8）
- 环境：云电脑 QEMU TCG 通用 Wear OS 3 镜像（无三星框架、无配对手机、BT OFF、无 companion），`wearos3`
- 探针：`/tmp/probe-remote.apk`，29,017,858 B，SHA-256 `b7ebd94f7b413a2547a220f76dbead44aa0483c6011f1d87b874f4b90b32a05d`
  - 与 mod.9 唯一差异：`R2/m.isStandAlone()` 直接 `return 0`（全局强制 remote）。同签名，`install -r` 成功，设备 `base.apk` 哈希一致。
- 恢复：`avd-restore.sh`（latest = `wearos3-20261213-0042-mod.9已验-探针后.tar.gz`）。
- 约束：仅诊断；探针不入库、不进 `build/`；**未存快照、虚拟机保持运行**。

---

## 1. 结论（先看）

**未在模拟器复现真机的「点设置立即闪退」。**

- 强制全局 `isStandAlone()=false` 后：
  - 主页面正常渲染（佛山 14°），但城市名右侧出现 remote 模式的「>」入口箭头（`mod10-probe-01-main.png`），说明 `R2/m` 探针确实生效。
  - 详情页慢滑到底点 `btn_settings_layout`（中心 200,290），**设置页正常打开并完整走完生命周期**，天气进程（pid 3116）在点击后 10s 及之后持续存活，无 `FATAL EXCEPTION`、无 `Force finishing`、无进程重启。
  - 截图：`mod10-probe-02-bottom.png`（点击前）、`mod10-probe-03-after10s.png`（点击后设置页）、`mod10-probe-04-settings-scroll.png`（滚动后：单位/使用当前位置/自动刷新/隐私政策）。
- 原因（两点，均为环境/补丁结构限制，非“真机崩溃不存在”）：
  1. **mod.9 在 `DetailFragment$observeSideEffect$1$1` 的 Nav$Setting 分支把判断硬编码为 `const/4 p1,0x1`，优先于全局 `R2/m.isStandAlone()`。** 因此即使全局强制 remote，点设置仍走 `actionDetailToSettings`（本地 `SettingsFragment`），不会进入手机消息/remote 设置链路。日志佐证：`navigateToSetting → [SideEffect] Setting → SettingsFragment ON_CREATE/START/RESUME`，且**没有** `WatchRemoteDataSourceImpl.launchSettings` / `weather_message_settings`。
  2. 真机崩溃的触发条件（已配对手机、`SepwDeviceService`/`PhoneTypeHelper.getPhoneDeviceType()==3`、`Settings.Global paired_device_os_type`、三星框架与手机侧状态）在通用 AOSP 镜像上不存在；模拟器无法构造“已配对手机 + remote 设备态”，也无法实例化三星专属服务/方法。真机上 `isStandAlone()==false` 时进入的设置路径及其依赖，无法在本镜像静态/动态复现。
- 模拟器内仅有的两条**天气进程**异常都不是“设置闪退”，且都属于“通用镜像缺三星框架方法”这一已知类问题（见 §3、§4）：
  - 一条**历史** `data_app_crash`（时间戳 **2026-12-13 00:02:19**，上一轮 mod.9 重启首启，非本次 remote 探针）：`NoSuchMethodError: Toast.semSetToastUiType(I)`，发生在刷新网络条件的 toast 路径。
  - 本次探针会话的后台 Worker 异常（15:12:54，被 WorkManager 捕获、**非致命、UI 未崩**）：`NoSuchMethodError: Notification.setSmallIcon(I)`，位于 `BackgroundRefreshWorker.getForegroundInfo`。
- 另有大量 `com.google.android.gms` 的 `NfcAdapter is null` FATAL（GMS 自身后台线程，与天气无关），已从天气结论中剔除。

> 因此：**真机设置闪退的精确堆栈（类/方法/行号）在本模拟器取不到**；需要真机在崩溃瞬间的 `logcat -b crash` / `dropbox data_app_crash`（或 `adb bugreport`）。若要在模拟器继续逼近，需要可构造“已配对手机/remote 设备态”的环境（当前通用镜像不具备），或提供真机堆栈后做静态定位。

---

## 2. 本次 remote 探针设置点击的生命周期日志（无异常）

文件：`docs/evidence/mod10-probe-settings-lifecycle.txt`（摘自 `mod10-probe-full-logcat.txt`）

```text
12-13 15:16:49.454  3116  3263 I [WEATHER_WEAR]: [DetailIntent] navigateToSetting
12-13 15:16:49.496  3116  3116 I [WEATHER_WEAR]SourceFile(2):  [SideEffect] Setting
12-13 15:16:50.983  3116  3116 I [WEATHER_WEAR]SourceFile(2):  setting mvi side effect : ...SettingsSideEffect$GetUpdateState@67a606d
12-13 15:16:51.106  3116  3116 I [WEATHER_WEAR]: [SettingsFragment] ON_CREATE
12-13 15:16:51.111  3116  3116 I [WEATHER_WEAR]: [SettingsPrefFragment] ON_CREATE
12-13 15:16:51.131  3116  3116 I [WEATHER_WEAR]: [SettingsFragment] ON_START
12-13 15:16:51.133  3116  3116 I [WEATHER_WEAR]: [SettingsPrefFragment] ON_START
12-13 15:16:51.551  3116  3116 I [WEATHER_WEAR]: [SettingsFragment] ON_RESUME
12-13 15:16:51.554  3116  3116 I [WEATHER_WEAR]: [SettingsPrefFragment] ON_RESUME
```

点击后 10s 进程仍为同一 PID 3116（`ps` 有输出、窗口焦点仍为 `WeatherActivity`）。设置页可见项：单位、使用当前位置（始终同意）、自动刷新、隐私政策。

---

## 3. 历史天气崩溃原文（dropbox，2026-12-13 00:02:19，非本次探针、非设置路径）

来源：`docs/evidence/mod10-probe-dropbox-data_app_crash.txt`（dropbox 持久化，时间为上一轮 mod.9 重启后首启；`adb logcat -b crash -c` 只清 logcat 缓冲、不清 dropbox）。

```text
2026-12-13 00:02:19 data_app_crash (text, 3179 bytes)
Process: com.samsung.android.watch.weather
PID: 1724
UID: 10067
Flags: 0x20c83e44
Package: com.samsung.android.watch.weather v113060000 (1.1.30.60)
Foreground: Yes
Process-Runtime: 121613
Build: google/sdk_gwear_x86/generic_x86_arm:11/RWDA.230114.008.S4/10486519:userdebug/dev-keys

java.lang.NoSuchMethodError: No virtual method semSetToastUiType(I)V in class Landroid/widget/Toast; or its super classes (declaration of 'android.widget.Toast' appears in /system/framework/framework.jar!classes3.dex)
	at L2.Z.a(Unknown Source:38)
	at L2.Z.b(Unknown Source:11)
	at L2.g.a(Unknown Source:33)
	at K2.k.invokeSuspend(Unknown Source:394)
	at K2.k.invoke(Unknown Source:37)
	at com.samsung.android.weather.condition.conditions.NetworkConnectionCondition.check(Unknown Source:183)
	at com.samsung.android.weather.condition.ConditionManager.start(Unknown Source:97)
	at K2.j.invokeSuspend(Unknown Source:180)
	at K2.j.invoke(Unknown Source:39)
	at com.samsung.android.weather.condition.conditions.StandaloneCondition.check(Unknown Source:98)
	at com.samsung.android.weather.condition.ConditionManager.start(Unknown Source:97)
	at K2.l.a(Unknown Source:35)
	at com.samsung.android.watch.app.detail.fragment.DetailFragment$startRefreshScenario$1.invokeSuspend(Unknown Source:86)
	at O4.a.resumeWith(Unknown Source:7)
	at w6.a.h(Unknown Source:137)
	at l4.a.m(Unknown Source:11)
	at q6.a.f0(Unknown Source:90)
	at q6.x.r(Unknown Source:35)
	at com.samsung.android.watch.app.detail.fragment.DetailFragment.startRefreshScenario(Unknown Source:11)
	at com.samsung.android.watch.app.detail.fragment.DetailFragment.access$startRefreshScenario(Unknown Source:0)
	at com.samsung.android.watch.app.detail.fragment.DetailFragment$observeSideEffect$1$1$1$1$1.invokeSuspend(Unknown Source:13)
	at com.samsung.android.watch.app.detail.fragment.DetailFragment$observeSideEffect$1$1$1$1$1.invoke(SourceFile:1)
	at com.samsung.android.watch.app.detail.fragment.DetailFragment$observeSideEffect$1$1$1$1$1.invoke(SourceFile:2)
	at com.samsung.android.watch.app.detail.handler.DetailProcessScenarioHandler$invoke$2.invokeSuspend(Unknown Source:73)
	at com.samsung.android.watch.app.detail.handler.DetailProcessScenarioHandler$invoke$2.invoke(SourceFile:1)
	at com.samsung.android.watch.app.detail.handler.DetailProcessScenarioHandler$invoke$2.invoke(SourceFile:2)
	at com.samsung.android.weather.condition.conditions.CompleteCondition.check(Unknown Source:99)
	at com.samsung.android.weather.condition.ConditionManager.start(Unknown Source:97)
	at com.samsung.android.weather.condition.ConditionManager$start$1.invokeSuspend(Unknown Source:12)
	at O4.a.resumeWith(Unknown Source:7)
	at q6.E.run(Unknown Source:112)
	at android.os.Handler.handleCallback(Handler.java:938)
	at android.os.Handler.dispatchMessage(Handler.java:99)
	at android.os.Looper.loop(Looper.java:223)
	at android.app.ActivityThread.main(ActivityThread.java:7660)
	at java.lang.reflect.Method.invoke(Native Method)
	at com.android.internal.os.RuntimeInit$MethodAndArgsCaller.run(RuntimeInit.java:592)
	at com.android.internal.os.ZygoteInit.main(ZygoteInit.java:947)
	Suppressed: w6.g: [r0{Cancelling}@aab857e, Dispatchers.Main.immediate]
```

- 崩溃类/方法：`L2.Z.a`（Toast 封装）调用三星扩展 `Toast.semSetToastUiType(int)`，AOSP 框架无此方法。
- 触发组件：刷新条件链 `DetailFragment.startRefreshScenario → StandaloneCondition → NetworkConnectionCondition.check → L2.g.a/L2.Z.b/L2.Z.a`（网络异常提示 toast）。
- 与设置闪退关系：**无关**（发生在详情刷新/网络条件判定，且为历史会话）。但它说明“三星框架专属方法在通用镜像缺失”是本模拟器的系统性限制，真机不会有该 `NoSuchMethodError`。

---

## 4. 本次 remote 探针会话的后台 Worker 异常（非致命，原文）

文件：`docs/evidence/mod10-probe-worker-stack.txt`（`mod10-probe-full-logcat.txt` 15:12:54，pid 3116）

```text
12-13 15:12:54.076  3116  3411 E WM-WorkerWrapper: Work [ id=79d78a69-..., tags={ com.samsung.android.weather.sync.worker.BackgroundRefreshWorker } ] failed because it threw an exception/error
12-13 15:12:54.076  3116  3411 E WM-WorkerWrapper: java.lang.NoSuchMethodError: No virtual method setSmallIcon(I)V in class Landroid/app/Notification; or its super classes (declaration of 'android.app.Notification' appears in /system/framework/framework.jar)
12-13 15:12:54.076  3116  3411 E WM-WorkerWrapper: 	at com.samsung.android.weather.sync.worker.utils.ForegroundInfoKt.getRefreshForegroundInfo(Unknown Source:21)
12-13 15:12:54.076  3116  3411 E WM-WorkerWrapper: 	at com.samsung.android.weather.sync.worker.BackgroundRefreshWorker.getForegroundInfo(Unknown Source:9)
12-13 15:12:54.076  3116  3411 E WM-WorkerWrapper: 	at h1.g.invokeSuspend(Unknown Source:28)
	...（协程/WorkManager 框架帧）...
12-13 15:12:54.371  3116  3116 D WM-Processor: e 79d78a69-... executed; reschedule = false
```

- 性质：WorkManager 捕获的后台任务失败（`WM-Processor executed`），**不杀 UI 进程**；与“点设置立即闪退”无关。
- 备注：mod.7 的前台通知补丁（`patch-fgs-notification.py`）覆盖的是前台服务通知构造；`BackgroundRefreshWorker.getForegroundInfo → ForegroundInfoKt.getRefreshForegroundInfo` 这条 Worker 前台信息路径仍直接调用 `Notification.setSmallIcon(int)`（三星/旧签名），在 AOSP 镜像抛 `NoSuchMethodError`。若后续要在模拟器验证后台刷新，可另开任务处理；真机上该方法存在，不构成真机崩溃。

---

## 5. 为什么真机设置闪退在本模拟器取不到堆栈

1. **导航分支被 mod.9 调用点补丁固定**：`DetailFragment$observeSideEffect$1$1` 的 Nav$Setting 分支为 `const/4 p1,0x1`，`if-eqz p1,:cond_11` 恒不进入 `cond_11`（发手机消息/remote 回调）。全局把 `R2/m.isStandAlone()` 改 0 只影响其它调用点（如 `BottomButtonsViewHolder`、设置页内部、刷新条件等），**不改变设置导航**。本次日志无 `launchSettings`/`weather_message_settings` 即证明。
2. **真机 remote/配对态无法模拟**：`isDetachMode` 来自 `SepwDeviceService` 构造，依赖 `PhoneTypeHelper.getPhoneDeviceType()==3` 与 `Settings.Global paired_device_os_type`；通用镜像无三星设备服务、无配对手机。`R2/m` 强制 return 0 只能改布尔返回值，无法提供真机配对连接、手机侧设置数据或三星设置页依赖。
3. **设置页本身在 AOSP 可创建**：`SettingsFragment`/`SettingsPrefFragment` 正常 ON_CREATE/RESUME，未触发任何设置相关异常；因此真机“立即闪退”更可能是配对/remote 数据态或三星专属设置依赖在真机上的 NPE/资源/方法问题，需真机堆栈定位，不能由本镜像推断具体行号。

### 建议的下一步（供 Organizer 决策，非本次执行）

- 取真机崩溃瞬间：`adb logcat -b crash -d -v threadtime` 与 `adb shell dumpsys dropbox --print data_app_crash`（或 `adb bugreport`），重点看 `FATAL EXCEPTION` 中 `com.samsung.android.watch.app.setting.*` / `SettingsViewModel` / `SettingsFragment` / `DetailFragment` 的首个 `Caused by` 与行号。
- 若需在模拟器逼近 remote 导航：需同时回退 DetailFragment 的 `p1=1`（即此前 `/tmp/probe-settings-phone.apk` 的做法）并提供“已连接手机”的消息通道；无手机时该路径只会复现蓝牙框（已验证），到不了真机的 remote 设置页。
- 若真机堆栈指向 `SettingsFragment`/`SettingsViewModel` 的某个三星方法或空数据，再按真机行号做最小补丁；当前模拟器证据不足以确定修复点。

---

## 6. 证据清单（`/home/user/samsung-weather/docs/evidence/`，前缀 `mod10-probe-`）

- `mod10-probe-prep.txt`：恢复后环境（电量 65、BT OFF）
- `mod10-probe-install.log`：remote 探针安装 + `b7ebd94f…` 校验
- `mod10-probe-01-main.png`：强制 remote 主页（城市名带「>」）
- `mod10-probe-02-bottom.png`：详情底部「管理位置/设置」
- `mod10-probe-03-after10s.png`：点击设置 10s 后（本地设置页，未崩）
- `mod10-probe-04-settings-scroll.png`：设置页滚动后条目
- `mod10-probe-live-logcat.txt`：后台持续抓取的全量日志（11920 行）
- `mod10-probe-full-logcat.txt`：点击后 `adb logcat -d -v threadtime` 全量（11921 行）
- `mod10-probe-crash-buffer.txt`：`logcat -b crash`（仅 GMS NFC 噪声）
- `mod10-probe-dropbox-data_app_crash.txt`：dropbox 天气历史崩溃（00:02 `semSetToastUiType`）
- `mod10-probe-dropbox-system_app_crash.txt`：system_app_crash（无天气条目）
- `mod10-probe-settings-lifecycle.txt`：设置页生命周期关键行
- `mod10-probe-worker-stack.txt`：本次后台 Worker `setSmallIcon` 异常

虚拟机按要求**保持运行、未存快照**。
