# mod.17 独立验收记录（离线/静态）

- 日期：2026-12-22（CST）
- 分支/HEAD：`feat/mod9-detail-standalone` @ `9db95d6`（test 提交；构建提交 `774fa90`）
- 产物：`build/Weather-1.1.30.60-mod.17.apk`（29026050 B，SHA-256 `ba4e2584ea2d34d2ea3100ce8430f28ad1d44ca843416a3ad64fbbf917216d8a`）
- 边界：无真机/adb、无 KVM，未启动 VM；运行期真机验证由用户侧按 `docs/deploy.md` mod.17 节 / `docs/logs/mod17-test.md` §6 执行。

## 1. 验收结论

**PASS（离线/静态），无阻断 BUG；核心真机崩溃修复需真机复测确认。** 本版本不声称已取得真机 logcat 证明；静态证据定位到真机专属三星账号链（IsKidsMode → SamsungAccountManager → getFamilyMembers），并加多层渲染/空值兜底。交付判据为：APK 可安装、静态补丁链完整、门禁 0 FAIL；真机判据见清单。

## 2. 验收矩阵

| 验收项 | 结果 | 证据 |
| --- | --- | --- |
| 构建可复现 / APK 一致 | PASS | 构建报告与测试实测字节数 29026050、SHA-256 `ba4e2584…d8a` 完全一致；apksigner `Verifies`（v3 only）；badging 包名/versionName/versionCode/minSdk/targetSdk 与 mod.16/原版一致 |
| 自检门禁 | PASS | `selfcheck.py` 退出 0，`SELFCHECK PASSED`，**271 PASS / 0 FAIL**（含 mod.17 新增 16 项断言） |
| 回归门禁 | PASS | schema：单城 14 / 双城 28 index、alerts 9 键、insights 13 键；keys 0 missing / 0 extra；icon 59/59 |
| 真机闪退主因链修复 | 静态 PASS，真机待验 | `X2/j`（IsKidsMode）`invoke` 字节码仅 `Boolean.FALSE; return-object`（smali + classes.dex dexdump 双证）；无账号/家庭远端调用；同时短路 `SettingsViewModel$1` 的 kids 分支与 `SettingsStateProvider.getPrivacyPolicy` 的家长同意远端（R-2） |
| MOD_INFO 空白 BUG 修复 | 静态 PASS，真机待验 | XML 3 条补 key `MOD_INFO_REFRESH/VERSION/ABOUT`（APK aapt xmltree 已见）；`SettingsPrefFragment` 渲染回调后恒调用 `ModSettingsSupport.renderModInfo`；`classes4.dex` 含 `ModSettingsSupport`/`renderModInfo`/`logRenderError` 与 3 个 key 字符串；文案资源中英与版本 `1.1.30.60-mod.17` 在位 |
| 渲染兜底 | PASS | `SettingsPrefFragment.onCreateView$lambda$2` 含 `try/catch(Throwable)`（dexdump 可见 catch），异常只调 `logRenderError`，页面不 FATAL；`CustomPreference.setTitle/setSummary` null→`""`；`EulaTextProviderImpl.getEulaTitle` null/throw 回退默认标题；`getUnitName` 未知单位回退 metric |
| 既有能力保持 | PASS（静态） | `GalaxyStoreManager.getAvailable()=false` 补丁保留；AI 洞察 schema/13 键/每城 1 条经 payload + schema 门禁通过；ModSettingsActivity/Click 残留 = 0；30 分钟配置一致 |
| 安全 / 凭据 | PASS | 测试/验收日志未出现 host/key；config 仅显示 `refresh.minutes=30`；APK 未重打包凭据明文 |

## 3. 复核的边界与风险

1. **主因确定性**：无真机 logcat/stacktrace，无法 100% 排除其它真机框架路径；但 IsKidsMode 链是唯一同时满足「模拟器无账号短路、真机配对账号必走、存在未受 catch 保护的远端 `getFamilyMembers`、mod.9 与 mod.16 共同未修」四个条件的路径；且 mod.16 的 GalaxyStore 路径本就被 `SettingsViewModel.getAppUpdateState` 的 `.catch` 兜住，不是 FATAL 源。
2. **兜底副作用**：渲染外层 catch 若在真机捕获到未知异常，设置页将保持打开但部分条目可能空白；不会闪退。若用户真机看到空白条目，需抓 logcat `ModSettings`/`AndroidRuntime` 回溯。
3. **强制 IsKidsMode=false**：独立魔改手表不启用儿童模式，正常设置/隐私分支走非 kids（CN→QR 隐私入口）；家长同意相关远端路径被整体关闭，符合本项目脱离手机/三星账号依赖的方向。
4. **真机项**：需重点复测配对+登录三星账号态下设置页进出；MOD_INFO 3 条文案与表圈焦点；AI 洞察卡片回归；30 分钟刷新功耗仍为 R-7 既有观察项。
5. `OBS-MOD17-01`：真机主因若最终被证明另有其它路径，外层 catch 仍可避免崩溃，但需二轮定位补丁（本轮未伪造 logcat 证据）。
