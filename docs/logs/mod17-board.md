# mod.17 共享任务板（Organizer 维护）

目标：真机安装 mod.16 后「详情页 → 设置」仍闪退并退回「添加城市」界面。按 `DEVELOPMENT.md` §14 五线排查并交付 mod.17：静态定位崩溃点，修复原生设置页崩溃，修复 MOD_INFO 三条说明项，构建、自检、独立验收、归档并推送 GitHub；保留 mod.16 的 AI 洞察与三说明项需求。

| 线 | 状态 | 交付物 | 备注 |
| --- | --- | --- | --- |
| 逆向线 | done | docs/logs/mod17-reverse.md | 静态根因：IsKidsMode→SamsungAccountManager→getFamilyMembers 真机账号链；MOD_INFO 无 key/未 setTitle 导致空白 |
| 构建线 | done | ModSettingsSupport.java / patch-mod17.py / selfcheck.py / APK | `build/Weather-1.1.30.60-mod.17.apk`（门禁 271 PASS / 0 FAIL）；见 `docs/logs/mod17-build.md` |
| 测试线 | pending | docs/logs/mod17-test.md + docs/deploy.md | APK/签名/dex/资源/门禁取证；真机清单 |
| 验收线 | pending | docs/verify.md §14 + docs/logs/mod17-verify.md | 独立复核 |
| 文档线 | pending | docs/CHANGELOG.md / design.md / parts / README / 本板 | 归档并回填 commit/push |

约束：不打印/落盘密钥；真机/VM 未连接（无 adb、无 KVM），无法复现真机三星框架运行期；真机复核项见 test/verify 清单。
