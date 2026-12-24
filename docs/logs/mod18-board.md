# mod.18 五线协作任务板

| 线 | 状态 | 负责人 | 产物 |
|---|---|---|---|
| 逆向线 | done | 逆向线 | `docs/logs/mod18-reverse.md`、`scripts/mod/patch-mod18.py` |
| 构建线 | done | 构建线 | `build/Weather-1.1.30.60-mod.18.apk`（29,026,050 B / SHA-256 `18ca56ef51d2c023da3f05ed71bef86db4a235b53b297c4ffe95f6a2b75b0845`，versionCode=113060018）；`docs/logs/mod18-build.md` |
| 测试线 | done | 测试线 | QEMU Wear OS 运行期复现 mod.17 + 验证 mod.18；`docs/logs/mod18-test.md`、`docs/evidence/mod18/`（35 个文件） |
| 验收线 | done | 验收线 | `docs/logs/mod18-verify.md`、`docs/verify.md` §15、`docs/logs/mod18-dexdump-nav.txt` |
| 文档线 | in_progress | 文档线 | CHANGELOG/design/standalone §9/deploy/README + 提交推送 |

## 最终交付摘要

- 根因：`privacyPolicyAgreement != 1` → `SettingsIntent.reducePpAgreement` 发出 `Nav.AddLocation` → `SettingsPrefNavigation.navToAddLocation()` 跳官方 `addlocation`（`popUpTo=nav_graph inclusive`）。
- 修复：`navToAddLocation()` 改纯 `return-void`（no-op），保留 mod.17 全部补丁；versionCode 113060000→113060018 可辨识。
- 运行期：mod.17 复现重定向（无崩溃）；mod.18 同 `privacy_policy_agreement=0` 下设置连续进出 ≥3 次停留、表圈/MOD_INFO/单位子页/返回正常；测试环境 CA+城市 prefs 联网刷新后 AI 洞察卡片与详情其余卡片正常。
- 门禁：selfcheck 283 PASS / 0 FAIL；schema、keys、icon map 全 PASS；签名 v3 Verifies。
- 真机待测：真实三星账号/家庭态、表圈手感、30 分钟后台功耗；旧版同 versionCode 问题已消除。
- commit 链：feat 提交（见 git log `mod.18`）→ docs 提交（本文件回填见 `git log -1`）。
