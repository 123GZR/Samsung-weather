# mod.17 逆向线记录：真机设置页闪退根因与 MOD_INFO 修复边界

- 日期：2026-12-22（CST）
- 分支：`feat/mod9-detail-standalone`
- 基线：`fbfd033`（mod.16 文档回填提交）
- 触发：真机安装 mod.16，详情页点「设置」仍直接闪退并退回「添加城市」界面。
- 方法：只读核对 `reverse/jadx/sources/**` 与 `reverse/apk-mod/smali*/**`（实际打包字节码）；无真机 adb/logcat，结论为静态调用链证据 + 多层兜底。

## 1. 结论（primary suspect）

**mod.16 的 GalaxyStoreManager 补丁没有命中真正闪退点。** `SettingsViewModel.getAppUpdateState()` 本身对更新检查流带 `.catch`（`SettingsViewModel$getAppUpdateState$...`），且 `SettingsStateProvider.getAppUpdateResult()` 只读本地 `SettingsQueryDataSource.getAppUpdateStatus()`；Galaxy Store 远端异常不会成为设置页 FATAL 的必要路径。mod.16 只补丁 Galaxy Store，所以真机仍崩是预期结果。

**真正与「真机配对/登录态」强相关、且模拟器不会走到的路径：`IsKidsMode.invoke()` → 三星账号/家庭远端链。**

调用链：

1. 设置页入口（ViewModel 构造即启动，`viewModelScope.launch`，无外层 catch）：
   - `SettingsViewModel$1` 合并流：`userPolicyConsentRepo.observeUclAgreement()` + 条件 `isKidsMode.invoke()` + `observeParentConsentState()`；`isKidsMode` 结果一旦抛异常会直接打崩协程。
   - `SettingsStateProvider.invoke()` / `getPrivacyPolicy()` 也调用 `isKidsMode.invoke()` 生成初始 `SettingsState`。
2. `X2/j.smali`（`IsKidsMode` 实现，`implements IsKidsMode`）：
   - 第 112 行 `WeatherPolicy.supportKidsMode()`；所有区域策略（China/Global/Korea/Japan）默认返回 `true`（`WeatherRegionPolicy$DefaultImpls.supportKidsMode`）。
   - 第 126 行 `WeatherAccountManager.hasAccount()` → `SamsungAccountManager.hasAccount()` 查 `AccountManager.getAccountsByType(三星账号类型)`；模拟器无三星账号 → `false` → 立即返回 `false`（不复现）；真机配对了手机/登录三星账号 → `true` → 继续。
   - 第 139 行 `getAccountCountryCode()`；非 KOR 后第 168 行 `isChildAccount()`。
3. `SamsungAccountManager.isChildAccount()`（`smali_classes2`，行 966 起）：
   - 行内 `.catch Ljava/lang/Exception` 只包住 `getAccountInfo()`（`try_start_0`/`try_start_1`）；
   - 之后在 try 之外调用 `getFamilyMembers()`（行 711，三星账号家庭服务/远端）。该调用若因账号服务/网络/JSON/框架缺失（含 `Error`）抛出，`isChildAccount` 的 `catch (Exception)` 接不住，异常一路回到 `X2/j.invoke`，再进入 ViewModel/StateProvider 协程 → **未捕获异常 → 进程 FATAL**。
   - 同为三星账号 SDK 入口的 `G2/f` 构造使用 `Lz6/e;->a()`；`G2/c` catch 后仍 `throw p0`，并不会吞异常。
4. R-2（家长同意远端）：`ObserveParentConsentState` 只在 `isKidsMode == true` 时才被收集；本根因链与 R-2 共用 `IsKidsMode` 入口，强制 false 后该远端条件路径整体短路。

**为何模拟器/此前静态验证没发现**：模拟器无三星账号 → `hasAccount=false`，`IsKidsMode` 短路为 false，不进入账号/家庭服务；且无 KVM/无 adb，无法复现真机配对态。mod.16 的 GalaxyStore 补丁只覆盖了另一条已被 flow.catch 兜住的路径。

## 2. MOD_INFO 三条 CustomPreference 的静态结论（用户猜测点 1）

- **不是 androidx 膨胀/状态恢复崩溃源**：
  - `androidx.preference.PreferenceGroup.addPreference` 不禁止 null key；`Preference.dispatchSaveInstanceState`/`Preference.onSaveInstanceState` 会先判断 `hasKey()`；`android:persistent="false"` 时也不会读写 SharedPreferences。
  - `MOD_INFO` 是合法 `PreferenceCategory`，3 条 `CustomPreference` 的 `android:title/@string` 引用都存在于 `mod_strings.xml`（中英）。
- **但确实有展示 BUG（mod.16 说明项实际空白）**：
  - `CustomPreference` 重写 `getTitle()/getSummary()` 返回子类私有字段 `title/summary`（构造初值 `""`）；XML 的 `android:title/android:summary` 只写入父类 `Preference.mTitle/mSummary`。
  - 官方 `SettingsPrefRenderer.invoke` 只遍历 `SettingsPrefKeys.prefKeys` 里的业务 key 并调用 `setTitle/setSummary`；mod.16 的 3 条既无 key 也不在列表，永远不会被 `setTitle/setSummary`，`onBindViewHolder` 读到空串，所以显示空白/无文案。
  - 同时无 key 也使 `findPreference("MOD_INFO_*")` 找不到它们，不能运行时填充。

## 3. 其它静态排查过的真机路径与处置

| 路径 | 结论 | 处置 |
| --- | --- | --- |
| `SettingsPrefRenderer.loadUseCurrentLocation` → `eulaTextProvider.getEulaTitle()` | `EulaTextProviderImpl.getEulaTitle()` 用 `runBlocking` 取 `ProfileRepo.getLegalTitle()`；`ProfileRoomDao.getLegalTitle` 查询 `TABLE_PROFILE_LEGAL`，无行时返回 null；`CustomPreference.setTitle(String)` 以 Kotlin `Intrinsics.checkNotNullParameter` 校验，null 会抛 `IllegalArgumentException`。真机若 legal 表空（独立模式跳过官方引导时可能）即崩。 | 两重兜底：`getEulaTitle` null/Throwable 回退 `GetEulaDefaultText`；`CustomPreference.setTitle/setSummary` 空安全 null→`""`。 |
| `SettingsStateProvider.getUnitName(unit,country)` | `StandardUnitType` 为 4 分支 `when`；unit 为 null/未知时走到 `:cond_5` 的 `throw G1.a`（`NoWhenBranchMatchedException`）。 | `:cond_5` 改为 metric 默认文案 fallback。 |
| `SettingsPrefFragment.onCreateView$lambda$2` → `renderer.invoke(state)` | 直接在主线程 Observer 回调内渲染，任一渲染项抛异常 → FATAL，无 catch。 | 整段 `try/catch(Throwable)` 捕获渲染异常并只记日志；随后仍执行 `ModSettingsSupport.renderModInfo`，页面保持打开。 |
| `SettingsPrefFragment.onCreate` → `getViewModel().getIntent().getAppUpdateState()` | 走 `SettingsSideEffect.GetUpdateState`；真正的 `GetAppUpdateState` 收集流有 `.catch`；`SettingsStateProvider.getAppUpdateResult()` 仅读本地状态。 | 保留 mod.16 的 `GalaxyStoreManager.getAvailable()=false` 作为纵深冗余，但不把它当主修复。 |
| `SettingsViewModel$1` 的 `UserPolicyConsentRepo.observeUclAgreement()` / `SettingsViewModel$2 observeUnitType` / `$3 StatusRepo.getStatus` | 均本地 DataStore/Room 流；无三星账号/远端调用。 | 不改。 |
| `EulaTextProviderImpl.getEulaAgreeBtnResId/getEulaDisagreeBtnResId` → `GetEulaDefaultText.invoke` | 读 DeviceService 国家码选 CN/Global 资源；资源 id 均存在；即便异常也被 `SettingsPrefFragment` 渲染外层 catch 拦住，页面不崩。 | 不改；外层 catch 兜底。 |

## 4. mod.17 最小修复方案（均已落地，脚本幂等）

1. **`X2/j.smali`（IsKidsMode）`invoke(LM4/d;)Ljava/lang/Object;` 恒返回 `Boolean.FALSE`**：立刻切断真机三星账号 country/family/child 远端链（含 R-2 家长同意条件），模拟器/真机行为一致。
2. **`CustomPreference.setTitle/setSummary` 空安全**：null → `""`；`notifyChanged()` 保留。
3. **`EulaTextProviderImpl.getEulaTitle()`**：原逻辑包 try/catch(Throwable)，null/异常时回退 `getEulaDefaultText.invoke().getEulaTitle()`。
4. **`SettingsStateProvider.getUnitName()`**：`:cond_5` 未知/空 unit 回退 `R.string.settings_units_metric_c_mm_kmh`。
5. **`SettingsPrefFragment.onCreateView$lambda$2`**：`try { renderer.invoke(state); } catch (Throwable) { ModSettingsSupport.logRenderError(t); }`，之后恒调用 `ModSettingsSupport.renderModInfo(fragment)`。
6. **`weather_settings_preference.xml`**：MOD_INFO 3 条 `CustomPreference` 增 `android:key="MOD_INFO_REFRESH|MOD_INFO_VERSION|MOD_INFO_ABOUT"`（仅用于查找/运行时填充，`persistent=false` 保持）。
7. **`ModSettingsSupport.java`（classes4.dex）**：反射 `findPreference(key)` + `setTitle(String)` + `setSummary(String)` + `setVisible(true)`，标题/摘要取中英 `mod_strings` 与 `mod_settings_version`；全程 try/catch，缺资源/反射失败仅打日志不抛。
8. 版本来源：`mod/mod-version.txt` 17 → `1.1.30.60-mod.17`（中英同值）。

## 5. 风险与真机复核判据

- 无真机 logcat/stacktrace，IsKidsMode 链为静态证据最强的主因；若真机仍有别的三星框架异常，settings 渲染外层 catch 与空安全兜底可避免崩溃，但可能造成个别条目空白；届时请抓 `adb logcat | grep -E 'FATAL EXCEPTION|ModSettings|SettingsPref'`。
- 真机需重复验证：配对手机+登录三星账号状态下，详情页→设置连续进出 ≥3 次不闪退；原生设置项可操作；底部 MOD_INFO 3 条文案中英显示正常；表圈滚动/聚焦正常。
