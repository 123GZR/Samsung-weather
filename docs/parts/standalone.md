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

1. 详情页点「设置」→ 直接进入手表本地设置页（`SettingsActivity`），**不出现** `BtConnectionDialog`。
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
