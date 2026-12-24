# standalone 门禁清单与 mod.9（详情页「设置」去蓝牙）

> 目的：把「不配手机、不连蓝牙」时手表端 UI 仍会弹「请连接蓝牙」的入口逐个列清，标出落点与现状；本文件是 mod.9 的逆向线交付（DEVELOPMENT.md §14）。
> 基线：`1.1.30.60` / `com.samsung.android.watch.weather`；改造包 mod.0 → mod.9 同一反编译目录 `reverse/apk-mod`。

---

## 1. 判定口径

- 弹窗载体只有一处：`ConditionUi` 实现 `LL2/f.a(Activity, Continuation)` → `LL2/d.show(..., "BtConnectionDialog")`，布局 `LF2/d;->bt_connection_dialog`（资源 `layout/bt_connection_dialog`）。
- 因此「是否有蓝牙门禁」= 该 Activity 路径上**是否可能走到 `LL2/f` 或 `LL2/h`**。
- 结果码（`Condition$Result`）：`BT_PROVIDER_DISABLE=17`、`BT_CONNECTION_FAILED=18`、`MOBILE_UNSTABLE=19`，其余 17/18 之外不弹蓝牙框。
- 场景链来自 `ConditionConstantsKt.toCondition`，`Scenario$*` 的 `_init_$lambda$0` 给出下一跳。
- `DeviceProfile.isStandAlone()` 的真实语义（`R2/m` → `R2/g.a()`）：
  `isKidsMode() || isDetachMode() || DataStore("mode") == 1`。
  官方手表与手机配对时三者皆为 false（remote）；通用模拟器没有三星框架，`isDetachMode()` 恒 true，所以模拟器上这条链**天然走 standalone**，无法复现 remote 分支（与 `docs/vm.md` §1「蓝牙/手机硬件行为模拟器无参考价值」一致）。

## 2. 入口盘点（无手机 / 无蓝牙）

| # | 用户入口 | 链路 | 是否弹蓝牙 | 现状 |
| --- | --- | --- | --- | --- |
| 1 | 主页面卡片 → 详情页打开 | `DetailProcessScenario`：IDLE(0)→NOTIFICATION_PERMISSION(20)→BACKGROUND_RESTRICT(6)→COMPLETE(17)，另有 APP_UPDATE(12)→LOCATION_PROVIDER(4)→REACH_TO_DETAIL_REFRESH_TIME(25)→COMPLETE | 否 | 正常（mod.5 起主页面/详情页渲染官方 DTO） |
| 2 | 详情页下拉/刷新 | `Scenario$Refresh`：IDLE(0)→BACKGROUND_RESTRICT(6)→APP_UPDATE(12)→REFRESH_COUNT(14)→LOCATION_PROVIDER(4)→LOCATION_PERMISSION(5)→COMPLETE(17) | 否 | 正常（QWeather 自取数） |
| 3 | 空态「添加」 | mod.8 改为 `ModEntry.openAddCity`（AddCityActivity，本地 geo + GPS） | 否 | 已解决（mod.8） |
| 4 | 官方添加页「添加当前位置」 | `K2/g` 条件链；mod.6 令 `StandaloneCondition` 恒 `IS_STANDALONE(34)`，`X2/w.invoke` 恒选 standalone | 否 | 已解决（mod.6） |
| 5 | 详情页底部「管理位置」 | `BottomButtonsViewHolder` → `DetailSideEffect$Nav$Locations` → 官方地点页 | 否 | 已解决（mod.8 恢复入口） |
| 6 | 地点页 footer「城市管理」 | mod.8 改为 `ModEntry.openAddCity`；原 `LocationsViewModel.launchManageOnPhone()`（发手机消息 → `LocationsSideEffect$ShowCheckYourBluetooth` → `LL2/f`）不再可达 | 否 | 已解决（mod.8） |
| 7 | **详情页底部「设置」** | 见 §3 | **是（未修前）** | **mod.9 修复** |
| 8 | 磁贴手动刷新失败页 `TileErrorActivity` | 仅 17/18 → 蓝牙框、19 → 检查手机；当前刷新场景链无 BT 条件，17/18 不产生 | 否（不可达） | 保留原逻辑 |
| 9 | DeepLink 入口 `DeepLinkFragment` | `getCheckYourPhone()`（检查手机框，非蓝牙） | 否 | 保留（非本项目主链路） |
| 10 | 设置页内部 | `setting/settings/*` 无 `LL2/f`/`LL2/h` 引用 | 否 | 无需改动 |

## 3. mod.9：详情页「设置」的蓝牙门禁

### 3.1 未修链路（实测/静态确认）

```
btnSettingsLayout.onClick                     BottomButtonsViewHolder(LC2/a id=1)
  -> DetailIntent.navigateToSetting()
  -> DetailSideEffect$Nav$Setting
  -> DetailFragment$observeSideEffect$1$1.emit()
       DeviceProfile.isStandAlone() == false   （DataStore "mode" != 1，项目从未置 mode）
       -> getWatchRepo().j(callback)            N2/a.j -> O2/b.j
          -> P2/c.j("WatchRemoteDataSourceImpl.launchSettings")
             -> WearMessageDto("REQUEST","weather_message_settings")
             -> P2/c.h -> WearRemoteService.sendMessage(weather_path_message)
       -> 无手机/蓝牙断开发送失败 -> callback(false)
  -> DetailFragment$observeSideEffect$1$1$3$1.invokeSuspend($result=false)
     -> getCheckYourBluetooth() = LL2/f
        -> LL2/f.a() -> LL2/d.show(..., "BtConnectionDialog")
```

`$result=true` 走 `LL2/h`（检查手机框），`false` 走 `LL2/f`（蓝牙框）；无手机时二者都不该出现在 standalone 设备上。

### 3.2 落点与最小改动

| # | 文件（smali） | 位置 | 改动 | 效果 |
| --- | --- | --- | --- | --- |
| 1 | `smali/.../detail/fragment/DetailFragment$observeSideEffect$1$1.smali` | `Nav$Setting` 分支 | `isStandAlone()` 判断结果固定为 `true`（`const/4 p1, 0x1`），保留原 `if-eqz p1, :cond_11` | 恒走官方 standalone 分支 `actionDetailToSettings` → 手表本地设置页 |

- 与 mod.6 同一策略：**只在调用点 force-standalone**，不全局改 `R2/m.isStandAlone()`，避免 `B3/u` 保存门禁、`B3/q` 删除非当前地点、standalone 文案等副作用。
- 改动带注释 `# [MOD] mod.9 ...`，补丁脚本幂等：`scripts/mod/patch-detail-standalone.py`。

### 3.3 复现命令

```bash
cd /home/user/samsung-weather
bash scripts/mod/inject-config.sh
python3 scripts/mod/patch-smali.py
python3 scripts/mod/patch-manifest.py
python3 scripts/mod/patch-add-city-bt.py
python3 scripts/mod/patch-fgs-notification.py
python3 scripts/mod/patch-add-city-ui.py
python3 scripts/mod/patch-detail-standalone.py
bash scripts/mod/build-mod-apk.sh reverse/apk-mod build/Weather-1.1.30.60-mod.9.apk
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.9.apk reverse/apk-mod/AndroidManifest.xml
```

### 3.4 虚拟机如何验证 remote 分支（对照探针，已执行）

- 模拟器 `isDetachMode()==true`，mod.8 直接走本地设置，**不能**靠「装旧包」复现门禁。为得到可复现证据，用同源码编一个「对照探针包」：唯一差异是把 mod.9 的 `const/4 p1, 0x1` 改为 `0x0`（强制 remote 分支），其余字节码完全一致。
- 探针只用于实验，不发布、不入库：`/tmp/probe-settings-phone.apk`，29,017,858 B，SHA-256 `37ce0af1818f3cf902658ef8d50e25228df2f2861cad7da47813ee5666a712b4`。
- 实测结果（2026-12-13，无手机 / 蓝牙 OFF / 无 companion）：

| 包 | 点击详情页「设置」 | 关键日志 | 结论 |
| --- | --- | --- | --- |
| 探针（强制 false） | 约 10s 弹出 `bt_connection_dialog`：「请使用蓝牙连接，然后重试。」，按钮「确定」 | `launchSettings` → `weather_message_settings` → `[WearApi] find node success but no isNearby device` | PASS：false 分支确实会弹蓝牙框 |
| 发布包 mod.9 | 直达本地 `SettingsFragment`（单位/使用当前位置/自动刷新） | `navigateToSetting → [SideEffect] Setting → SettingsFragment ON_CREATE/ON_RESUME`；4 个蓝牙/手机关键字 0 | PASS：门禁已消除 |

- 证据：`docs/evidence/mod9-probe-06-dialog.png`、`mod9-probe-key-lines.txt`、`mod9-04-after-tap.png`、`mod9-settings-logcat.txt`；完整过程 `docs/logs/verify-mod9-20261213.md`。

### 3.5 判据

1. 详情页点「设置」→ 直接进入手表本地设置页（`SettingsFragment`，应用内无 `SettingsActivity`），**不出现** `BtConnectionDialog`。
2. logcat 关键字 `BtConnectionDialog|CheckYourBluetooth|weather_message_settings` 计数为 0。
3. 详情页、主页面、添加/删除城市、重启恢复无回归。

## 4. 未修项与理由

- `TileErrorActivity` 的 17/18 分支：当前无场景产生 BT 结果码，保留原厂逻辑，避免无谓改动。
- `DeepLinkFragment` 的「检查你的手机」：官方深链（手机侧下发）在 standalone 下不可用，属非目标功能。
- 官方设置页里个别「在手机上管理」类文案由 `isStandAlone()` 分支控制；因不置全局 mode，文案仍按 remote 显示，但入口已不再发手机消息（mod.9 只改详情页入口），后续如需统一文案再单独评估。

## 5. 经验（写给后续轮次）

1. 模拟器上「无手机 = standalone」是 `isDetachMode()` 造成的假象，**任何依赖 `isStandAlone()` 的门禁都不能靠装旧包复现**；要用「单分支反转探针」取得对照证据。
2. 探针包必须与发布包同签名、仅一个分支不同，装完实验后立刻重装发布包并重新存快照，避免快照被探针污染。
3. 不要用 `adb root` 读 DataStore：adbd 重启会连带 QEMU 退出（见 `docs/vm.md` §11）。

## 6. mod.10：设置入口改接自有设置页（真机闪退后的收口）

> **历史记录（已被 mod.16 取代）**：本节记录 mod.10 在闪退根因未定位时，把设置入口临时改接到自有 `ModSettingsActivity` 的过渡方案；mod.16 已定位真机闪退根因（Galaxy Store 更新检查链）并修好官方设置页，自有设置页方案整体废止、入口回滚官方监听器。旧节保留以追溯决策过程，当前行为以 §7 为准。

### 6.1 问题（真机反馈，2026-12-13）
- 用户装 `Weather-1.1.30.60-mod.9.apk`（SHA `55fff3b8…df5f`）：详情页底部「设置」**不再弹蓝牙提示**（mod.9 生效），但**点击后立即闪退**。
- 静态排查结论：`settings` 包（`SettingsFragment` → `SettingsPrefFragment` → `SettingsViewModel`）**没有任何** `isStandAlone()` / `getMode()` 分支；导航 `action_detail_to_settings → @id/settings` 目标是 `com.samsung.android.watch.app.setting.settings.fragment.SettingsFragment`，`onCreate` 里直接 `new SettingsPrefFragment()`、`onViewCreated` 调 `FragmentTransitionHelper.setTransitionOnViewCreated`。因此崩溃不是 mode 分支差异，而更像真机环境差异（已配对手机 / 三星账号 / Galaxy Store / 重签名后替换系统应用）。
- **为什么模拟器查不出来**：通用镜像无三星框架，`isDetachMode()` 恒 true；官方设置页在这台镜像上从来只被 standalone 路径走过，remote 相关依赖（配对态、账号态）根本不存在。用「全局 `R2/m.isStandAlone()=0`」的诊断探针实测也**未复现**闪退，因为 mod.9 在 `DetailFragment$observeSideEffect$1$1` 的 `Nav$Setting` 分支已硬编码 `p1=1`，先于全局判定（见 `work/out/diag-mod10-crash.md`）。

### 6.2 方案：入口不再进官方 settings 组件
- 在**点击监听**处换绑，而不是继续在导航分支里做判断：
  `BottomButtonsViewHolder.smali` 里 `btnSettingsLayout` 的监听由 `new-instance LC2/a(bottomViewHolder, 1)` 换成 `new-instance Lcom/samsung/android/watch/weather/mod/ui/ModSettingsClick;`。
- `ModSettingsClick.onClick` → `ModEntry.openSettings(context)` → `ModSettingsActivity`（`res/layout/mod_settings.xml`：`SwipeDismissFrameLayout` + 标题 + `ScrollView`）。
- 页面内容（全为自力数据，零官方 settings 依赖）：管理城市（跳 `AddCityActivity`）、立即刷新（`ModUpdater.refreshIntent()` + `setPackage` 广播 → `ModReceiver`）、数据来源（和风天气）、刷新方式（30 分钟 / 手动）、版本 `1.1.30.60-mod.10`、说明（不依赖手机与蓝牙）。
- 脚本 `scripts/mod/patch-settings-ui.py`（幂等，精确锚点唯一性校验）；`patch-manifest.py` 追加 `ModSettingsActivity` 声明；`selfcheck.py` 追加 4 条断言（两个 mod 类存在、manifest 声明、设置按钮绑 `ModSettingsClick` 且块内不再出现 `LC2/a`）。
- mod.9 的 `patch-detail-standalone.py` 保留但已成死代码（`Nav$Setting` 分支不再被触发），不给上游行为留悬念，也不额外扩大改动面。

### 6.3 取舍与风险（如实记录）
- 代价：官方设置页里的「单位 / 使用当前位置 / 自动刷新 / 隐私政策」等偏好项**暂时不可达**（它们依赖官方 `SettingsViewModel` 与 DataStore 写入链路，而正是这条链路在真机上崩）。mod.10 只保留「确实能自力完成」的项。
- 待真机堆栈到位后，若崩溃点是单一可窄修的依赖（如 Galaxy Store / 账号 / 某个三星框架方法），可考虑「修好官方页 + 恢复入口」；届时 mod.10 页面可作为兜底（后续可在自有页加一个「官方设置（实验）」入口）。
- 风险：新页面是新 UI（动态 `TextView` 行），可能出现排版/滚动小瑕疵，不影响功能；回滚方式 = 重装 mod.9（会回到闪退态）或 mod.8。

### 6.4 真机抓堆栈（交给用户执行，无线 adb）
```bash
# 1) 手表：设置 → 系统 → 开发者选项 → 无线调试 → 打开 →「使用配对码配对设备」，记下 IP:端口 和 6 位码
adb pair 192.168.x.x:37xxx          # 输入配对码
adb connect 192.168.x.x:5555        # 无线调试页上的「IP 地址和端口」
adb devices                         # 看到 device 即通

# 2) 复现：手表上打开 天气 → 城市详情 → 滚到底 → 点「设置」，等 5 秒

# 3) 抓取（三条，任一条成功即可，第 1 条最关键）
adb logcat -b crash -d -v threadtime            > watch-crash.txt
adb logcat -d -v threadtime | grep -E "AndroidRuntime|FATAL|com\.samsung\.android\.watch\.weather" > watch-log.txt
adb shell dumpsys dropbox --print data_app_crash > watch-dropbox.txt
```
- 需要的是 `watch-crash.txt` 里**最新一条** `FATAL EXCEPTION: main` 起的整段，包含 `Process: com.samsung.android.watch.weather`、`Caused by:` 与 `at ...` 行；`watch-dropbox.txt` 末尾同一条作为对照（真机常因 crash buffer 被清而只剩 dropbox）。
- 若 `adb connect` 报 `failed to connect`：确认手表与电脑同一 Wi-Fi、无线调试开关保持打开、端口用无线调试页当前显示的那个（每次开关注册会变）。

## 7. mod.16：恢复官方 SettingsFragment 与真机闪退根因修复

> 证据基线：`docs/logs/mod16-reverse.md` §3、`docs/logs/mod16-build.md` §2–4、`docs/logs/mod16-test.md` §3–4、`docs/logs/mod16-verify.md` §4；验收矩阵 `docs/verify.md` §13，部署清单 `docs/deploy.md` mod.16 节。本节取代 §6 的自有设置页过渡方案（§6 保留为历史记录）。

### 7.1 闪退根因证据链（含文件行号）

打开原生设置页即触发更新检查，链路如下（Java 行号以 `reverse/jadx/sources/...`，smali 行号以 `reverse/apk-mod/smali*` 为准）：

```
SettingsPrefFragment.onCreate
  └─ intent.getAppUpdateState()                        SettingsPrefFragment.smali:557
       → SettingsSideEffect.GetUpdateState
  SettingsViewModel.getAppUpdateState(d)                SettingsViewModel.java:342-356
  └─ GetAppUpdateState.invoke(0)                        GetAppUpdateState.java:333-336
       invoke$6 闸门: appStoreManager.getAvailable()    GetAppUpdateState$invoke$6.smali:169-173
         false → :cond_1 抛 NotSupport                  :207-209
         true  → checkNetwork / fetch()
  GalaxyStoreRemoteDataSource.fetch()                   GalaxyStoreRemoteDataSource.java:98-100
  └─ GetOAId（=GetGalaxyExtukId）绑定                   GalaxyStoreRemoteDataSource.java:28,80
       com.samsung.android.deviceidservice.DeviceIdService
                                                     GetOAId.java:28-29,111-153
       getOAID/getAAID/getVAID binder transact          :183-370
  invoke$7 异常白名单映射                               GetAppUpdateState.java:282-290
       NotSupport→0；NoNetworkException→5；UnknownNetwork/ResponseParse/HttpNetwork→4
       其余任何 Throwable：throw th 原样上抛           :287-288
  → lifecycleScope 协程未捕获 → FATAL
```

- **真机为何崩**：装有 Galaxy Store → `getAvailable()=true` → 过闸门进 `fetch()`；重签名/受限环境下 binder 或远端 XML 抛 `SecurityException`/`NullPointerException` 等非白名单异常，`invoke$7` 不捕获、原样上抛。
- **模拟器为何不复现**：镜像无三星框架（`com.sec.android.app.samsungapps` 不存在），`GalaxyStoreManager` 仅捕 `NameNotFoundException` 返回 false（`GalaxyStoreManager.java:35-40`；smali `:122-162`）→ `NotSupport` 被白名单捕获 → 状态 0，不进远端链。故该路径在模拟器/无框架镜像内天然 false，补丁效果只能真机或带三星框架镜像复测（R-4）。

### 7.2 GalaxyStoreManager 补丁

- 文件：`smali_classes2/.../interworking/store/galaxy/GalaxyStoreManager.smali`，方法 `getAvailable()Z`（原 `:119-165`）。
- 整段替换为：`.locals 1` + marker `# [MOD] mod.16 force Galaxy Store unavailable: skip update-check remote/deviceidservice chain on real device` + `const/4 v0, 0x0` + `return v0`。
- 效果：闸门恒走 `NotSupport` 白名单捕获路径，不再进入 `fetch()/GetOAId/deviceidservice` 链；单点改动，不碰协程/远端/账号链。`goToStore` 复用同一方法但本 mod 无跳商店入口，无附带副作用。
- 等价备选（未采用）：在 `invoke$6.smali:169-173` 把 `getAvailable()` 结果恒置 0；因 `getAvailable()` 被 `goToStore` 复用，改 manager 单点更干净。

### 7.3 入口回滚（保留 mod.9 直达补丁）

- `BottomButtonsViewHolder.smali`：mod.10 换绑的 `ModSettingsClick` 监听段（mod.10 现状 `:129-137`）整段恢复官方内部类 `LC2/a`：`new-instance p2, LC2/a;` → `const/4 v0, 0x1` → `invoke-direct {p2, p0, v0}, LC2/a;-><init>(BottomButtonsViewHolder;I)V`（与原始 `reverse/apk/.../BottomButtonsViewHolder.smali:131-135` 一致，整段对拷原始 smali，不手敲混淆类名）。
- **保留** mod.9 `Nav$Setting` force-standalone 补丁：`DetailFragment$observeSideEffect$1$1.smali:564-567` `const/4 p1, 0x1`（marker `# [MOD] mod.9 open in-watch Settings in standalone: skip isStandAlone()/phone message`）→ `actionDetailToSettings()`（`:601-607`）直达官方 `SettingsFragment`；手表侧不弹手机蓝牙提示。该补丁不随本轮回滚。

### 7.4 清理清单

| 项 | 位置 | 处理 |
| --- | --- | --- |
| mod 源码类 | `mod/src/com/samsung/android/watch/weather/mod/ui/ModSettingsActivity.java`、`ModSettingsClick.java` | 删除 |
| 自建设置页布局 | `mod/res/layout/mod_settings.xml` | 删除；APK 解包 `find res -name mod_settings.xml` 无结果 |
| Manifest 活动声明 | `reverse/apk-mod/AndroidManifest.xml:332` `ModSettingsActivity`；`patch-manifest.py:20,36-37,76-77` 注入分支 | 移除 `<activity>` 行；脚本删除常量与注入分支，幂等清理已存在声明 |
| 点击监听替换 | `patch-settings-ui.py:46-59`（mod.10 marker） | 回滚为官方 `LC2/a(p0,1)`；已是官方则 skip |
| `ModEntry` 引用 | `ModEntry.java` `openSettings` 与 `ModSettingsActivity` import | 删除 |
| 自检断言 | `selfcheck.py` mod.10 自建页断言 | 废弃，改为验证已回滚/已移除 |

全 dex 扫描 `ModSettingsActivity`/`ModSettingsClick` 符号计数为 0；manifest 解码 XML 中 `ModSettings` 计数为 0。

### 7.5 设置页 3 条说明项（XML / 资源 / 版本来源 / 刷新口径）

- XML：`res/xml/weather_settings_preference.xml` 在 `PRIVACY` Category 之后、末尾空 `PreferenceCategory` 之前插入 `MOD_INFO` Category（marker `<!-- [MOD] mod.16 mod info category -->`），3 条 `CustomPreference`：`android:persistent="false"`、`app:seslwIsResizeEnabled="true"`、无业务 `android:key`、未加 `selectable=false`（保持可聚焦以兼容表圈导航；点击为未知 key，`onPreferenceClick` 返回 false，无跳转/副作用）。

| 标题（中 / 英） | 摘要（中 / 英） |
| --- | --- |
| 刷新方式 / Refresh | 每 30 分钟 · 手动 / Every 30 minutes · Manual |
| 版本 / Version | `1.1.30.60-mod.16`（中英同值，资源 key `mod_settings_version`） |
| 说明 / About | 独立联网版：不依赖手机与蓝牙。 / Standalone online mode: no phone or Bluetooth required. |

- 资源：文案入 `mod/res/values/mod_strings.xml`（英文 fallback）与 `mod/res/values-zh-rCN/mod_strings.xml`（中文），经既有幂等拷贝流程进 `reverse/apk-mod/res/`。
- 版本单一来源：`mod/mod-version.txt`（单行整数 `16`）；`patch-mod16.py::patch_version_strings()` 读该文件格式化为 `1.1.30.60-mod.%d`，对两个 locale 资源正则 upsert。下一版本只改 `mod/mod-version.txt` 并重跑补丁脚本，无需改脚本/XML；非整数内容被脚本拒绝。
- 刷新口径：`ModConfig` 默认 `refresh.minutes=30`（`:46`）、`inject-config.sh` `REFRESH=30`（`:15`）、`local.properties` `mod.refresh.minutes=30`、注入产物 `assets/mod/config.properties` `refresh.minutes=30`，四处一致；与设置页「每 30 分钟 · 手动」文案对齐。

### 7.6 真机验证判据与已知风险

真机（Galaxy Watch 4 Classic LTE，Wear OS 6 / One UI 8）按 `docs/logs/mod16-test.md` §7 清单取证：

1. 详情页点底部「设置」**不闪退**，直达官方 `SettingsFragment`（单位/使用当前位置/自动刷新/隐私/权限/关于）；重启后多次进出（≥3 次）不复现 FATAL。
2. 滚动到底部 `MOD_INFO` 区可见 3 条说明项；表圈可逐项滚动/聚焦，无误触高亮、无布局溢出；点击说明项无跳转、无副作用。
3. logcat 无 `AndroidRuntime`/`FATAL EXCEPTION`；`GalaxyStoreManager.getAvailable()` 路径不再进入 `fetch()/GetOAId/deviceidservice` 链。
4. 详情页 AI 洞察卡片在 CN profile 下出现；多城市各只含本城洞察。

已知风险/待验项：

| 编号 | 风险 | 静态证据 | 真机观察点 |
| --- | --- | --- | --- |
| R-1 | `WearProfileDto` 规则位 `supportInsightCard` 是否在其他路径二次拦截 Insight；China 门禁补丁只改 provider.invoke 调用点 | 静态反编译未见 provider 再读该规则位 | 卡片若仍隐藏，补查 profile 规则位消费链 |
| R-2 | 家长同意远端 `getRemoteParentConsentState`（`ObserveParentConsentState.java:146`）条件触发（Waiting 态），重签名环境理论上可能抛非白名单异常 | 初始态多为 Idle/Success，非打开必触发 | 多次进出、重启后复测；若崩按堆栈定位再加家长同意链兜底 |
| R-4 | 模拟器/本云主机无三星框架，`getAvailable()` 镜像内天然 false，闸门补丁效果只能真机/带框架镜像复测 | `/dev/kvm` 不存在；无 VM/adb 设备；smali + dex 双证恒 false | 真机打开设置页不崩、不进 deviceidservice 链即视为生效 |
| R-7 | 30 分钟刷新间隔功耗未实测（AlarmManager 周期在 WLAN 常驻场景耗电） | 配置四处统一为 30 | 长待机观察电量与刷新频率；回调 60 分钟需同步改文案与三处配置 |
| — | 表圈焦点/选中高亮/长文案换行；无预警城市走 UV/AQI/温差/大风/兜底分支的实际文案与空值回落 | 资源未加 `selectable=false`；离线模板 7 分支确定性生成 | 表圈逐项聚焦；无预警城市逐分支对照 title/content |
| R-3 | 28 型洞察不随时间过期（`isExpired` 仅覆盖 ShortTermPrecipitation） | 28 型 `isExpired` 恒 false | 本版不处理；接入时效型洞察时再评 |

## 8. mod.17：原生设置页真机闪退收敛（IsKidsMode 账号链主因）与 MOD_INFO 修复

> 历史：§6（mod.10 自有设置页过渡方案）已被 §7（mod.16 恢复官方 SettingsFragment）取代；本节在 §7 基础上校正 mod.16 的根因判断并补齐渲染兜底。证据：`docs/logs/mod17-reverse.md`、`mod17-build.md`、`mod17-test.md`、`mod17-verify.md`；验收 `docs/verify.md` §14，部署清单 `docs/deploy.md` mod.17 节。

### 8.1 mod.16 GalaxyStore 结论校正

- mod.16 将闪退主因归于 Galaxy Store 更新检查链并补丁 `GalaxyStoreManager.getAvailable()=false`。mod.17 复核：`SettingsViewModel.getAppUpdateState()` 流自带 `.catch`，`SettingsStateProvider.getAppUpdateResult()` 只读本地状态，Galaxy Store 远端异常不构成 FATAL 必要路径。该补丁保留为纵深冗余，但真机仍崩的主因不在此链。
- 真正真机专属、模拟器走不到的路径是 IsKidsMode 三星账号/家庭远端链（§8.2）。

### 8.2 主因链与补丁点

**调用链**（静态证据，无真机 logcat）：

```
SettingsViewModel$1 / SettingsStateProvider.getPrivacyPolicy
  └─ isKidsMode.invoke()
X2/j（IsKidsMode）
  ├─ supportKidsMode() 全区域默认 true
  ├─ hasAccount() → SamsungAccountManager.hasAccount()
  │    模拟器无账号 → false 短路；真机配对/登录 → true
  ├─ getAccountCountryCode() → isChildAccount()
  └─ SamsungAccountManager.isChildAccount()
       catch(Exception) 仅包 getAccountInfo()
       try 外 getFamilyMembers()（家庭服务/远端）抛异常未被接住 → 协程 FATAL
```

- 补丁①：`X2/j.smali` `invoke` 恒 `Boolean.FALSE`，切断 country/family/child 远端链；同时短路 R-2 家长同意远端条件路径（`ObserveParentConsentState` 仅 kids=true 时收集）。
- 补丁②：`CustomPreference.setTitle/setSummary` null → `""` 空安全。
- 补丁③：`EulaTextProviderImpl.getEulaTitle()` try/catch(Throwable)，null/异常回退 `GetEulaDefaultText.getEulaTitle()`。
- 补丁④：`SettingsStateProvider.getUnitName()` 未知/空 unit 回退 metric 默认文案。
- 补丁⑤：`SettingsPrefFragment.onCreateView$lambda$2` try/catch(Throwable) 包 `renderer.invoke`，异常只记 `logRenderError`，随后恒调 `ModSettingsSupport.renderModInfo`，页面保持打开。
- 补丁⑥：XML MOD_INFO 3 条补 key `MOD_INFO_REFRESH/MOD_INFO_VERSION/MOD_INFO_ABOUT`（`persistent=false`）；`ModSettingsSupport`（classes4.dex）反射 `findPreference` + `setVisible(true)` + `setTitle/setSummary`，全程 try/catch。
- 版本：`mod/mod-version.txt`=17 → `mod_settings_version=1.1.30.60-mod.17`（中英同值）。

### 8.3 MOD_INFO 空白结论（补充 §7.5）

- 无 `android:key` 不是 androidx 膨胀/状态恢复崩溃源（PreferenceGroup 不禁止 null key；save state 先 `hasKey()`；`persistent=false` 不持久化）。
- 空白根因：`CustomPreference` 标题/摘要读子类私有字段（初值 `""`），XML 只写父类字段；官方 renderer 只对业务 key 填充。补 key 后由 `ModSettingsSupport` 运行时反射写入子类字段，3 条说明项才能真正显示。

### 8.4 风险与真机判据

- **待真机（必须配对+登录三星账号态，主修复路径）**：详情页 → 设置连续进出 ≥3 次（含熄屏/亮屏后再进）不闪退、不退回「添加城市」；原生设置项可操作；MOD_INFO 3 条文案（刷新方式/每 30 分钟 · 手动；版本/1.1.30.60-mod.17；说明/独立联网版：不依赖手机与蓝牙。）中英显示正常，表圈可聚焦；AI 洞察卡片回归正常。
- **OBS-MOD17-01**：无真机 logcat，主因基于静态最强证据；外层 catch 可避免未知渲染异常崩溃，但可能使个别条目空白。若真机仍崩或出现空白，抓 `adb logcat | grep -E 'FATAL EXCEPTION|ModSettings|SettingsPref|IsKidsMode|SamsungAccount'` 回溯后二轮定位。
- R-7（30 分钟周期功耗）仍为既有观察项；无真机/adb/KVM，本轮未做运行期验证。


## 9. mod.18 根因更正：隐私同意门禁触发的官方导航重定向（非闪退）

> 本节覆盖 §6/§7/§8 对本次真机症状主因的判断：mod.16 的 GalaxyStore 与 mod.17 的 IsKidsMode 三星账号/家庭链**均不是**「详情页点设置瞬间退回『添加』界面」的主因；这些补丁属于纵深防御，全部保留。

### 9.1 真机症状的真实链路

1. `SettingsViewModel.init` 收集 `userPolicyConsentRepo.observeUclAgreement()`，底层读 Room `WeatherClock` 的 `TABLE_SETTING_INFO.privacy_policy_agreement`（smali 字段 `COL_SETTING_SHOW_USE_LOCATION_POPUP`）。
2. 与家长同意态 combine 后调用 `SettingsIntent.reducePpAgreement(isAgree, isWaiting)`；当 `isAgree == false`（独立联网改造从未走官方隐私同意流程，值大概率 0）时发出 `SettingsSideEffect.Nav.AddLocation`。
3. `SettingsPrefFragment.observeSideEffect` 收到后调用 `SettingsPrefNavigation.navToAddLocation()` → `NavController.navigate(R$id.action_global_to_add_location)`；该全局 action `popUpTo=@id/nav_graph, inclusive=true`，落到 `@id/addlocation`（官方 `AddLocationFragment` 空态「添加」页）。
4. settings 表任何改动都让 Room Flow 重新发射；0 值会反复触发，所以表现为「点设置瞬间退回」而非一次性异常。若真机此前恰好点过同意（值=1），不会触发；VM 旧快照正是 1，故此前模拟器未复现。

### 9.2 mod.18 修复

- `reverse/apk-mod/smali/.../SettingsPrefNavigation.smali`：`navToAddLocation()V` 改为 `.locals 0` + `return-void`（`# [MOD] mod.18`）。全工程仅 `SettingsPrefFragment$observeSideEffect$2` 实际调用；`navToUnit/navToAbout/navToEula/navToPrivacy` 不动；添加城市走 `ModEntry.openAddCity` / `AddCityActivity`，不受影响。
- 版本可辨识：`mod/mod-version.txt=18`、`mod_settings_version=1.1.30.60-mod.18`、`apktool.yml versionCode=113060018`（原 113060000 → 原版/mod.9~17 同码无法区分）；`versionName` 保持 `1.1.30.60`。构建脚本/selfcheck 增加 versionCode 断言。更新检查读取本地 versionCode 但 GalaxyStore 恒 false（`app update state : NOT_SUPPORT`），升高无副作用。
- mod.17 的 6 项补丁 + `ModSettingsSupport` 全部保留。

### 9.3 运行期证据（模拟器）

- 复现（mod.17，privacy=0）：`SettingsPrefFragment ON_RESUME` 后出现 `SettingsSideEffect$Nav$AddLocation` → fragment `ON_PAUSE/ON_DESTROY` → `AddLocationViewModel`；无 FATAL。`docs/evidence/mod18/mod17-logcat.txt`、`mod17-06-settings-tap.png`。
- 修复后（mod.18，privacy=0）：同一 `Nav$AddLocation` 仍发出但页面保持设置；连续进出 3 次 + 刷新后再次进入均停留（`mod18-04/05/06/35`、`mod18-settings-entry-logcat.txt`）。UI dump 验证 MOD_INFO 3 条文案；表圈注入可滚动；单位子页/返回正常；测试环境联网刷新后 AI 洞察卡片「天气提醒」与其他卡片正常。
- 真机待用户复测：覆盖安装 mod.18 后观察设置页停留、版本显示 `1.1.30.60-mod.18`、MOD_INFO 3 条、表圈手感与 30 分钟刷新功耗。
