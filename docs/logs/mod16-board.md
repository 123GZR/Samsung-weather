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
| 文档线 | pending | CHANGELOG/design/model/standalone/README/board | 汇总推送 |

约束：不打印/落盘密钥；真机/VM 未连接（用户侧按清单复核）。
