# mod.17 共享任务板（Organizer 维护）

目标：真机安装 mod.16 后「详情页 → 设置」仍闪退并退回「添加城市」界面。按 `DEVELOPMENT.md` §14 五线排查并交付 mod.17：静态定位崩溃点，修复原生设置页崩溃，修复 MOD_INFO 三条说明项，构建、自检、独立验收、归档并推送 GitHub；保留 mod.16 的 AI 洞察与三说明项需求。

| 线 | 状态 | 交付物 | 备注 |
| --- | --- | --- | --- |
| 逆向线 | done | docs/logs/mod17-reverse.md | 静态根因：IsKidsMode→SamsungAccountManager→getFamilyMembers 真机账号链；MOD_INFO 无 key/未 setTitle 导致空白 |
| 构建线 | done | ModSettingsSupport.java / patch-mod17.py / selfcheck.py / APK | `build/Weather-1.1.30.60-mod.17.apk`（门禁 271 PASS / 0 FAIL）；见 `docs/logs/mod17-build.md` |
| 测试线 | done | docs/logs/mod17-test.md + docs/deploy.md | APK/签名/dex/资源/门禁取证；真机清单 |
| 验收线 | done | docs/verify.md §14 + docs/logs/mod17-verify.md | 独立复核 |
| 文档线 | feat/mod9-detail-standalone | done（已提交；hash/远端见文末「文档线归档记录」，提交推送后回填） | docs/CHANGELOG.md；docs/design.md（§14 新增）；docs/parts/standalone.md（§8 新增）；docs/parts/model.md（备注一句）；README.md；本板 | 汇总 mod.17 逆向/构建/测试/验收证据与门禁取证；归档提交信息 `docs(mod.17): 归档原生设置页崩溃收敛与 MOD_INFO 修复`；仅改上述 6 个文档，未动代码/脚本/APK/build 产物/verify.md/deploy.md/其他日志；未启 VM/adb |

约束：不打印/落盘密钥；真机/VM 未连接（无 adb、无 KVM），无法复现真机三星框架运行期；真机复核项见 test/verify 清单。

## 文档线归档记录（2026-12-22 回填）

- 归档主提交：`cc19ef51c589f5f0ccd2e8da2b611b4527be6597`（短 `cc19ef5`），信息 `docs(mod.17): 归档原生设置页崩溃收敛与 MOD_INFO 修复`；同分支 mod.17 提交链 `62f8bff`（reverse）→ `774fa90`（build）→ `9db95d6`（test）→ `e1234a4`（verify）一并推送。
- 推送：**成功**。`git push origin HEAD` 输出 `fbfd033..cc19ef5  HEAD -> feat/mod9-detail-standalone`（fast-forward，未 force、未改 main）；远端分支 `origin/feat/mod9-detail-standalone`，远端 HEAD `cc19ef5`。
- 若后续回填本文件产生新提交，以 `git log -1` 为准；推送失败时保留本地提交并按任务要求重试（≤2 次），重试命令 `git push origin HEAD`。

## 最终交付摘要

- APK：`/home/user/samsung-weather/build/Weather-1.1.30.60-mod.17.apk`，29,026,050 B，SHA-256 `ba4e2584ea2d34d2ea3100ce8430f28ad1d44ca843416a3ad64fbbf917216d8a`；versionName `1.1.30.60` / versionCode `113060000`；apksigner v3 `Verifies`（v1/v2=false），证书 SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`。
- 验收结论：**PASS（离线/静态），无阻断 BUG；核心真机崩溃修复需真机带三星账号态复测确认**。selfcheck 271 PASS / 0 FAIL（mod.17 新增 16 项）；schema 单城 14 / 双城 28 index、alerts 9 键、insights 13 键；keys 0 missing / 0 extra；icon 59/59；JVM 双城市 payload 生成成功；dex 复核 IsKidsMode 恒 FALSE、空安全、EULA/unit 回退、渲染 catch + `renderModInfo`、classes4 新增 `ModSettingsSupport`。
- 真机待验项：配对+登录三星账号态详情页 → 设置进出 ≥3 次（含熄屏/亮屏）不闪退、不退回添加城市；MOD_INFO 3 条实际显示（刷新方式/每 30 分钟 · 手动；版本/1.1.30.60-mod.17；说明/独立联网版：不依赖手机与蓝牙。）；AI 洞察回归；表圈焦点/布局；30 分钟功耗（R-7 既有观察项）。OBS-MOD17-01：无真机 logcat，主因基于静态最强证据，兜底可避免崩溃但可能使个别条目空白。
- 提交链：`62f8bff`（reverse）→ `774fa90`（build）→ `9db95d6`（test）→ `e1234a4`（verify）→ 文档归档提交（见上）。
