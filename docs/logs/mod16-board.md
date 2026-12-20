# mod.16 共享任务板（Organizer 维护）

目标（两项一并交付）：
1. 详情页「AI 洞察」Insight 卡片：WearDto.insightContentDtos 注入 insightType=28（title+content，showDetail=true），中文文案由和风 now/7d/air/alert 数据生成；排查并处理 DB/room 回读与 Region isChina 隐藏门禁。
2. 设置入口恢复官方 SettingsFragment（移除 mod.10 ModSettingsActivity 自定义页），原生设置页新增 3 条原厂风格说明项：刷新方式（每 30 分钟 · 手动）、版本（自动取当前 mod 版本）、说明（独立联网版：不依赖手机与蓝牙）；查清并修复 mod.9 真机原生设置闪退根因。

| 线 | 状态 | 交付物 | 备注 |
| --- | --- | --- | --- |
| 逆向线 | done | docs/logs/mod16-reverse.md | 分支 `feat/mod9-detail-standalone`；Insight schema/持久化/门禁 + 原生设置闪退根因与最小补丁方案；commit `checkpoint(reverse): mod.16 Insight 与原生设置契约`（HEAD 见 git log） |
| 构建线 | done | 代码/补丁/资源 + build/Weather-1.1.30.60-mod.16.apk + 门禁（256 PASS / 0 FAIL）；记录见 `docs/logs/mod16-build.md` | commit `checkpoint(build): mod.16 AI 洞察与原生设置页恢复` |
| 测试线 | done | docs/logs/mod16-test.md + docs/deploy.md mod.16 节 | 分支 `feat/mod9-detail-standalone` @ `04a000b`；APK 完整性/签名/dex/资源/配置取证一致，回归 0 FAIL；真机清单见 test 日志 §7–§8；测试提交 `checkpoint(test): mod.16 APK 校验与部署取证记录` |
| 验收线 | done | docs/verify.md §13 + docs/logs/mod16-verify.md | 分支 `feat/mod9-detail-standalone` @ `59a54d4`；离线/静态复核 PASS、无阻断 BUG（门禁 0 FAIL；洞察契约 + JVM 边界 35 项 0 失败；原生设置回滚/闸门/说明项/资源版本/刷新口径静态通过）；R-1/R-2/R-4 等真机项承接 test §7–§8；commit `checkpoint(verify): mod.16 独立验收与边界复核` |
| 文档线 | feat/mod9-detail-standalone | done（已提交；hash/远端见文末「文档线归档记录」，提交推送后回填） | docs/CHANGELOG.md；docs/design.md（§13 新增）；docs/parts/model.md（§3.8 校正 + §7.5）；docs/parts/standalone.md（§6 历史标注 + §7 新增）；README.md；本板 | 汇总 mod.16 逆向/构建/测试/验收证据与门禁取证；归档提交信息 `docs(mod.16): 归档 AI 洞察与原生设置恢复设计/变更日志`；仅改上述 6 个文档，未动代码/脚本/APK/build 产物/其他文档；未启 VM/adb |

约束：不打印/落盘密钥；真机/VM 未连接（用户侧按清单复核）。

## 文档线归档记录（2026-12-21 回填）

- 归档主提交：`d978a37da83ca994c96557af65275435be424741`（短 `d978a37`），信息 `docs(mod.16): 归档 AI 洞察与原生设置恢复设计/变更日志`；同分支 mod.16 提交链 `4270f26`（reverse）→ `04a000b`（build）→ `59a54d4`（test）→ `fb65b6a`（verify）一并推送。
- 推送：**成功**。`git push origin HEAD` 输出 `f6603da..d978a37  HEAD -> feat/mod9-detail-standalone`（fast-forward，未 force、未改 main）；远端分支 `origin/feat/mod9-detail-standalone`，远端 HEAD `d978a37`。
- 若后续回填本文件产生新提交，以 `git log -1` 为准；推送失败时保留本地提交并按任务要求重试（≤2 次），重试命令 `git push origin HEAD`。

## 最终交付摘要

- APK：`/home/user/samsung-weather/build/Weather-1.1.30.60-mod.16.apk`，29,026,050 B，SHA-256 `b92fa49711006e58bf89e3dd74ec9f757c2e7fcd78bc03648e4bbfd51b906a30`；versionName `1.1.30.60` / versionCode `113060000`；apksigner v3 `Verifies`。
- 验收结论：**PASS（离线/静态），无阻断 BUG**。selfcheck 255 PASS / 0 FAIL；schema 单城 14 / 双城 28 index、alerts 9 键、insights 13 键；图标 59/59；keys 0 missing / 0 extra；洞察契约独立断言通过；JVM 边界 harness 35 项 0 失败；原生设置回滚 / Galaxy Store 闸门补丁 / 说明项 / 资源版本 / 30 分钟刷新口径静态复核全部通过。观察项 OBS-MOD16-01/02/03 为非阻断文案观感问题。
- 真机待验项：R-1 `supportInsightCard` 规则位二次拦截；R-2 家长同意远端条件触发；R-4 Galaxy Store 闸门补丁真机效果（模拟器无三星框架不可复现）；R-7 30 分钟周期功耗；表圈焦点/布局/长文案换行；无预警城市走 UV/AQI/温差/大风/兜底分支的实际文案与空值回落。清单见 `docs/logs/mod16-test.md` §7–§8、`docs/deploy.md` mod.16 节、`docs/verify.md` §13。
- 提交链：`4270f26`（reverse）→ `04a000b`（build）→ `59a54d4`（test）→ `fb65b6a`（verify）→ 文档归档提交（见上）。
