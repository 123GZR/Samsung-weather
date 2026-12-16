# mod.15 共享任务板（Organizer 维护）

目标：真机详情页补全「生活指数 / 空气」卡片（indexList type 1/16/17/18/24/26/27/58/59，13/14/55/56/57 已实现）；评估并接入可用的空气/预警接口；同步设计、变更日志与验证记录。

| 线 | 分支 | 状态 | 交付物 | 备注 |
| --- | --- | --- | --- | --- |
| 逆向线 | feat/mod9-detail-standalone | done | docs/logs/mod15-reverse.md；docs/reverse-notes.md（新建并追加 mod.15） | 已核验 14 个 type（9 新增+5 已有）的分发/Get*字段/单位/持久化；旧 air/warning 403、新 airquality/weatheralert 200 实测；checkpoint 提交信息 `checkpoint(reverse): mod.15 index 契约与接口可用性`，commit hash 见 `git log -1` 与任务回报；详见报告 §9 风险 R1-R11 |
| 构建线 | feat/mod9-detail-standalone（任务板原写 feat/build，实际在当前分支提交） | done | mod/src 三文件 + scripts/mod 三脚本 + work/qweather-samples/{air,alert}.json（本地，gitignore）+ build/Weather-1.1.30.60-mod.15.apk；详见 docs/logs/mod15-build.md | 提交 `checkpoint(build): mod.15 详情页生活指数/空气/预警补全`；APK SHA-256 `a7a62dc1d47a462c45e6a0ee8747b3e9a8287f037b61e5f3ac2849074e946c0c`（29026123B，v3 签名）；gen-payload→check-index-schema→build-mod-apk→selfcheck 全 PASS（180/0）；复现：`source scripts/env-toolchain.sh; bash scripts/mod/gen-payload-jvm.sh; python3 scripts/mod/check-index-schema.py; bash scripts/mod/build-mod-apk.sh reverse/apk-mod build/Weather-1.1.30.60-mod.15.apk; python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.15.apk`；未启虚拟机/adb，真机渲染待测试线 |
| 测试线 | feat/test | pending | docs/logs/mod15-test.md + APK 校验/部署记录 | 无真机连接，记录真机部署/取证步骤 |
| 验收线 | feat/verify | pending | docs/verify.md §mod.15 + docs/logs/mod15-verify.md | 独立复核 payload/门禁/能力边界 |
| 文档线 | docs/spec | pending | CHANGELOG/design/model/reverse-notes/README | 汇总证据与复现命令 |

虚拟机状态：空闲（未占用，无 adb 设备连接）。真机：未连接（用户侧复核项写入手册）。
