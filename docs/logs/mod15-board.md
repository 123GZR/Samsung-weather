# mod.15 共享任务板（Organizer 维护）

目标：真机详情页补全「生活指数 / 空气」卡片（indexList type 1/16/17/18/24/26/27/58/59，13/14/55/56/57 已实现）；评估并接入可用的空气/预警接口；同步设计、变更日志与验证记录。

| 线 | 分支 | 状态 | 交付物 | 备注 |
| --- | --- | --- | --- | --- |
| 逆向线 | feat/mod9-detail-standalone | done | docs/logs/mod15-reverse.md；docs/reverse-notes.md（新建并追加 mod.15） | 已核验 14 个 type（9 新增+5 已有）的分发/Get*字段/单位/持久化；旧 air/warning 403、新 airquality/weatheralert 200 实测；checkpoint 提交信息 `checkpoint(reverse): mod.15 index 契约与接口可用性`，commit hash 见 `git log -1` 与任务回报；详见报告 §9 风险 R1-R11 |
| 构建线 | feat/mod9-detail-standalone（任务板原写 feat/build，实际在当前分支提交） | done | mod/src 三文件 + scripts/mod 三脚本 + work/qweather-samples/{air,alert}.json（本地，gitignore）+ build/Weather-1.1.30.60-mod.15.apk；详见 docs/logs/mod15-build.md | 提交 `checkpoint(build): mod.15 详情页生活指数/空气/预警补全`；APK SHA-256 `a7a62dc1d47a462c45e6a0ee8747b3e9a8287f037b61e5f3ac2849074e946c0c`（29026123B，v3 签名）；gen-payload→check-index-schema→build-mod-apk→selfcheck 全 PASS（180/0）；复现：`source scripts/env-toolchain.sh; bash scripts/mod/gen-payload-jvm.sh; python3 scripts/mod/check-index-schema.py; bash scripts/mod/build-mod-apk.sh reverse/apk-mod build/Weather-1.1.30.60-mod.15.apk; python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.15.apk`；未启虚拟机/adb，真机渲染待测试线 |
| 测试线 | feat/mod9-detail-standalone（任务板原写 feat/test，实际在当前分支提交） | done | docs/logs/mod15-test.md；docs/deploy.md（新建 mod.15 部署小节） | 提交 `checkpoint(test): mod.15 APK 校验与部署取证记录`（hash 见 `git log -1`）；HEAD `67edb9e`；APK SHA-256 `a7a62dc1…e946c0c`、29026123B、v3 签名 Verifies；dex 取证：相对 mod.14 仅 classes4.dex 变化（classes/2/3 哈希一致），WearDtoBuilder/QWeatherClient/ModUpdater 新方法与 v1 路径齐备、旧 `/v7/air/now`、`/v7/warning/now` 为 0；回归 icon 59/59、schema 退出 0；air/alert 夹具无 key；无 adb 设备、无 qemu/emulator 进程，VM 空闲；未启 VM/未安装，真机部署与取证清单见 mod15-test.md §7（实际 logcat tag 为 `[WEATHER-MOD]`，非 `WeatherMod`）；已知未验证：16 方位中间码图标、issueTime 渲染、PM 等级边界 |
| 验收线 | feat/mod9-detail-standalone（实际验收分支；任务板原写 feat/verify） | done（离线/静态 PASS，带 3 个观察项） | docs/verify.md §12 + docs/logs/mod15-verify.md | HEAD `ad81f3e`；复跑 selfcheck/schema/icon 全 0，独立契约 1266 checks/0 failures，JVM 边界 79 checks/0 failures；提交信息 `checkpoint(verify): mod.15 独立验收与边界复核`（最终 hash 见 `git log -1`）。未启 VM/adb/真机；OBS-MOD15-01 空气失败内存直读假 0 风险、OBS-MOD15-02 CN 不展示 PM10、OBS-MOD15-03 float32 时间戳量化待真机/产品闭环 |
| 文档线 | feat/mod9-detail-standalone | done（已提交并推送；hash/远端见文末「文档线归档记录」） | docs/CHANGELOG.md；docs/design.md（§3 增补 + §12 新增）；docs/parts/model.md（§4.3.2/§4.7/§4.8/§7.1/§7.5/§7.6）；README.md；本板 | 汇总 mod.15 逆向/构建/测试/验收证据与复现命令；归档提交 `6af77b7`（信息 `docs(mod.15): 归档设计/变更日志与验证记录`）；仅改上述 5 个文档，未动代码/脚本/APK/build 产物/其他文档；未启 VM/adb |

虚拟机状态：空闲（未占用，无 adb 设备连接）。真机：未连接（用户侧复核项写入手册）。

## 文档线归档记录（2026-12-17 回填）

- 归档主提交：`6af77b75191e91d688889396cac9ff2c056747a3`（短 `6af77b7`），信息 `docs(mod.15): 归档设计/变更日志与验证记录`；同分支 mod.15 提交链 `e679f8d`（reverse）→ `67edb9e`（build）→ `ad81f3e`（test）→ `c5435e4`（verify）一并推送。
- 推送：**成功**。`git push origin HEAD` 输出 `8bf7d8f..6af77b7  HEAD -> feat/mod9-detail-standalone`（fast-forward，未 force、未改 main）；远端分支 `origin/feat/mod9-detail-standalone`，远端 HEAD `6af77b7`。
- 若后续回填本文件产生新提交，以 `git log -1` 为准；推送失败时保留本地提交并按任务要求重试（≤2 次），重试命令 `git push origin HEAD`。

## 最终交付摘要

- APK：`/home/user/samsung-weather/build/Weather-1.1.30.60-mod.15.apk`，29,026,123 B，SHA-256 `a7a62dc1d47a462c45e6a0ee8747b3e9a8287f037b61e5f3ac2849074e946c0c`（v3 签名）。
- 能力：详情页生活指数 6 项（UV/湿度/风/露点/气压/能见度）、空气 3 项（AQI/PM10/PM2.5；CN 策略仅渲染 AQI+PM2.5）、weatheralert 预警卡片；空气/预警为尽力拉取，失败省略/空数组。
- 验证边界：离线/静态 PASS（selfcheck、schema 1 城 14 条/2 城 28 条、图标 59/59、独立契约 1266 checks、JVM 边界 79 checks、dex 仅 classes4 变化）；**真机视觉/交互未验证**，按 `docs/deploy.md` mod.15 节与 `docs/logs/mod15-test.md` §7–§8 清单执行；观察项 OBS-MOD15-01/02/03 见 `docs/verify.md` §12。
