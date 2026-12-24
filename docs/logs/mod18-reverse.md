# mod.18 逆向线日志：设置页「瞬间退回添加界面」根因收敛

- 日期：2026-12-25
- 基线：`feat/mod9-detail-standalone` HEAD `88b917a`（mod.17 已交付）
- 结论：真机反馈不是崩溃，而是 **`privacy_policy_agreement != 1` 触发的官方导航重定向**。

## 1. 根因链路（静态 + 运行期双向确认）

```
SettingsViewModel.init
  └─ userPolicyConsentRepo.observeUclAgreement()
       └─ WeatherUserPolicyConsentDataSource.observeUclAgreement()
            └─ settingsDao.observePrivacyPolicyAgreement()
                 └─ Room settings 表列 `privacy_policy_agreement`（smali 字段映射
                    COL_SETTING_SHOW_USE_LOCATION_POPUP，DB=WeatherClock / TABLE_SETTING_INFO）
  └─ combine 家长同意态 → SettingsIntent.reducePpAgreement(isAgree, isWaiting)
       └─ isAgree == false 分支：emit(SettingsSideEffect.Nav.AddLocation)
            └─ SettingsPrefFragment.observeSideEffect（$observeSideEffect$2.smali）
                 └─ SettingsPrefNavigation.navToAddLocation()
                      └─ NavController.navigate(R$id.action_global_to_add_location, null)
                           └─ popUpTo(nav_graph, inclusive=true) → @id/addlocation
```

- 独立改造包的真机从未走过官方隐私同意流程，`privacyPolicyAgreement` 大概率为 0（真机反馈与 mod.9 以来的重复症状一致）。
- VM 旧快照里该值曾为 1（`docs/verify.md` 提到早期点过同意），因此此前模拟器一直难以复现——这是 mod.16/17 静态排查偏到 GalaxyStore/IsKidsMode 的原因；这两个补丁与本次真机症状**无直接主因关系**，保留为防御性修复。
- settings 表任意变化都会让 Room Flow 重新发射；只要值为 0，重定向会反复触发。

## 2. 调用面核对

- `SettingsPrefNavigation.navToAddLocation()V` 位于
  `reverse/apk-mod/smali/com/samsung/android/watch/app/setting/settings/fragment/SettingsPrefNavigation.smali`。
- 全工程 `navToAddLocation` 引用仅：
  - 接口声明 `SettingsNavigation`
  - Intent 信号 `SettingsIntent` / `SettingsIntent$navToAddLocation$1`
  - 唯一实际执行处 `SettingsPrefFragment$observeSideEffect$2.smali:195`
- 「添加城市」入口仍走 `ModEntry.openAddCity` / 独立 `AddCityActivity`（从主页空态「添加」按钮），不依赖该官方导航方法，因此把它改为 no-op 不影响添加城市。

## 3. mod.18 补丁点

1. `SettingsPrefNavigation.navToAddLocation()V` → `.locals 0` + `return-void`，带 `# [MOD] mod.18` 注释。
   其余 `navToUnit` / `navToAbout` / `navToEula` / `navToPrivacy` 等保持原样（selfcheck 断言仍包含 invoke）。
2. 版本可辨识：
   - `mod/mod-version.txt` = `18`
   - 中英文 `mod_settings_version` = `1.1.30.60-mod.18`
   - `reverse/apk-mod/apktool.yml` `versionInfo.versionCode`：`113060000` → **`113060018`**（`versionName` 保持 `1.1.30.60`）。模拟器已证实旧 mod.9 / mod.17 同 versionCode=113060000，无法从系统设置/`dumpsys package` 判断是否覆盖安装成功。
3. 保留 mod.17 全部补丁：`X2/j`（IsKidsMode=false）、`CustomPreference` 空安全、`EulaTextProviderImpl` 回退、`SettingsStateProvider` 单位回退、`SettingsPrefFragment` renderer try/catch、`ModSettingsSupport` 反射渲染 MOD_INFO、GalaxyStoreManager=false、XML MOD_INFO key 等。

## 4. versionCode 影响静态核对

- `AppUpdateResult` / `GetAppUpdateState` 读取本机 `versionCode` 仅用于与远端（Galaxy Store）`AppUpdateInfo` 比较是否「有更新」；本地 versionCode 升高不会触发任何强制更新或弹窗。
- mod.16 已把 `GalaxyStoreManager.getAvailable()` 强制为 false；运行期日志显示 `app update state : NOT_SUPPORT`。
- `versionCode=113060018` 仍在 int 范围内，不影响 Android 安装/签名校验，且可以让 `adb install -r` 的升级语义显式生效。

## 5. 运行期确认（关键日志）

- 复现（mod.17，`privacyPolicyAgreement=0`）：
  `00:10:29.071 SettingsPrefFragment ON_CREATE` → `00:10:31.444 setting mvi side effect : SettingsSideEffect$Nav$AddLocation` → `00:10:31.920 ON_PAUSE` → `00:10:32.428 ON_DESTROY` → `00:10:32.671 AddLocationViewModel`；无 `FATAL EXCEPTION`。截图 `docs/evidence/mod18/mod17-06-settings-tap.png` 回到天气页。
- 修复后（mod.18，同 DB 仍为 0）：
  `00:13:29.471 SettingsPrefFragment ON_CREATE`，`00:13:30.678` 仍出现 `Nav$AddLocation` 副作用但页面保持 `设置`；00:29:21 刷新后再次进入也保持设置页，无重定向。
- 初始 DB 该列值：VM 快照 0010 为 1，测试前通过 root `sqlite3` 置 0；修复版本验证全程保持 0（设置页 UI 显示「使用当前位置：不同意」）。
