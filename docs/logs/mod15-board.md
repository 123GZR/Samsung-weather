# mod.15 共享任务板（Organizer 维护）

目标：真机详情页补全「生活指数 / 空气」卡片（indexList type 1/16/17/18/24/26/27/58/59，13/14/55/56/57 已实现）；评估并接入可用的空气/预警接口；同步设计、变更日志与验证记录。

| 线 | 分支 | 状态 | 交付物 | 备注 |
| --- | --- | --- | --- | --- |
| 逆向线 | feat/mod9-detail-standalone | done | docs/logs/mod15-reverse.md；docs/reverse-notes.md（新建并追加 mod.15） | 已核验 14 个 type（9 新增+5 已有）的分发/Get*字段/单位/持久化；旧 air/warning 403、新 airquality/weatheralert 200 实测；checkpoint 提交信息 `checkpoint(reverse): mod.15 index 契约与接口可用性`，commit hash 见 `git log -1` 与任务回报；详见报告 §9 风险 R1-R11 |
| 构建线 | feat/build | pending | mod/src 改动 + build/Weather-1.1.30.60-mod.15.apk + scripts/mod 门禁 | 依赖逆向交接 |
| 测试线 | feat/test | pending | docs/logs/mod15-test.md + APK 校验/部署记录 | 无真机连接，记录真机部署/取证步骤 |
| 验收线 | feat/verify | pending | docs/verify.md §mod.15 + docs/logs/mod15-verify.md | 独立复核 payload/门禁/能力边界 |
| 文档线 | docs/spec | pending | CHANGELOG/design/model/reverse-notes/README | 汇总证据与复现命令 |

虚拟机状态：空闲（未占用，无 adb 设备连接）。真机：未连接（用户侧复核项写入手册）。
