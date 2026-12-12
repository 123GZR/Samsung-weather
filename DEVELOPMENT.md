# 三星手表天气组件魔改 · 开发流程与规范

> 本文件是 Samsung-weather 项目的流程与规范基准。任何人或 AI Agent 开工前必须完整阅读；与本文件冲突的做法一律以本文件为准。需要变更流程时，先改本文件，再动手。

---

## 1. 项目定位

把三星 Galaxy 手表自带的天气组件（Weather，版本 **1.1.30.47**）从「依赖手机蓝牙转发数据」改造为「手表自行联网查询天气」，在保持原厂桌面卡片与详情页外观的前提下，实现脱离手机独立可用。

核心目标（缺一不可）：

- 断蓝牙、不与手机配对时，手表仍能独立刷新并显示天气
- 天气数据源为和风天气（QWeather）
- 组件可正常安装、开机自启，桌面卡片与详情页显示正常

非目标：不做与天气无关的功能扩展；不改动手表其他系统组件的行为。

---

## 2. 目标设备与系统基线

| 项目 | 取值 |
| --- | --- |
| 机型 | 三星 Galaxy Watch 4 Classic（4c）LTE 版 |
| 系统 | Wear OS 6 / One UI 8 Watch |
| 目标组件 | 三星天气组件 1.1.30.47 |
| 数据源 | 和风天气 QWeather |

**已确认（结论回写）**：三星已向 Galaxy Watch 4 Classic 官方推送 Wear OS 6 / One UI 8 Watch，此为官方版本线，非笔误、非移植版。测试基线确定为 Galaxy Watch 4 Classic（LTE）+ Wear OS 6 / One UI 8 Watch。

---

## 3. 数据源规范

- 供应商：和风天气 QWeather，使用实时天气、逐小时、多日预报接口，按组件原有展示项裁剪。
- 凭据管理（强制）：
  - API Key 与专属 API Host 一律不进入仓库
  - 本地放 `local.properties`（已在 `.gitignore`）
  - CI 通过 GitHub Secrets 注入
  - 代码经 BuildConfig 或配置文件读取，禁止硬编码
- 降级要求：无 Key、无网络、超时、Key 失效时，显示缓存数据并标记「数据已过期」，不得崩溃、白屏或显示 0℃ 占位。

---

## 4. 环境分工（强制）

- **云电脑**：承担全部运行环境，包括逆向工具链、编译环境、虚拟机测试环境与视觉识别校验。
- **本地 Windows 电脑**：只负责编译与保存代码文件，不作为运行与测试环境。
- 本地电脑关机或不可用时：立即切换到云电脑继续，直到任务完成，不得因本地不可用而中断。
- 切换环境后先确认三件事：仓库是否为最新 checkpoint、工具链是否齐全、虚拟机是否存活。不要假设两台机器的文件互通。
- 云主机的磁盘分层、缓存位置、环境管理与文档主副本规则见 `docs/cloud-host.md`；本文不重复。

---

## 5. 仓库与版本管理

- 托管：GitHub 开源，主分支 `main` 始终保持可编译、可回溯。
- 分支：`main`（稳定）/ `dev`（集成）/ `feat/*`、`fix/*`（单点改动）。
- **断点机制（核心）**：每完成一个可验证阶段，必须提交并推送到 GitHub，提交即断点。任何时刻中断，都能从最近断点完整恢复。
  - 断点提交前缀：`checkpoint:` + 阶段名，例如 `checkpoint: 阶段4 首次重编译通过`
  - 一个断点必须包含：代码与脚本改动、当次产出的文档或日志、可复现的命令
  - 禁止长时间只在本地累积改动不推送

### 5.1 已记录断点：阶段 4 mod.1 → mod.2 → mod.3（2026-12-05）

- 改动：新增 `mod/`（mod Java 源码 + 协程桩）、`scripts/mod/` 全套脚本、`config/mod-config.example.properties`；官方 smali 仅两处 `sput-object` 打桩，manifest 仅 receiver + standalone。
- 产物：`mod.1`（基线改造包）、`mod.2`（删除 Service 改 goAsync 线程）、`mod.3`（**当前有效包**：`location.key=cityId:represent` 预置代表城市，绕过添加门禁）；SHA-256 见 `docs/artifact.md` §11/§12/§13；自检输出 `work/out/selfcheck-mod3.txt`、`work/out/check-keys.txt`、`work/out/verify-mod3.txt`。
- 从零复现命令（脚本幂等，可重复执行；`.py` 用 `python3` 调用）：

  ```bash
  bash scripts/mod/inject-config.sh \
   && python3 scripts/mod/patch-smali.py \
   && python3 scripts/mod/patch-manifest.py \
   && bash scripts/mod/build-mod-dex.sh \
   && bash scripts/mod/build-mod-apk.sh reverse/apk-mod build/Weather-1.1.30.60-mod.3.apk \
  && python3 scripts/mod/selfcheck.py
  ```

- 链路分析与真机自查：add-city 门禁链路 / 17-18 失败码见 `docs/parts/add-city.md`；替换成功判据、日志关键字、手动触发与卸载回滚见 `docs/verify-on-device.md`。
- **首次安装无法自动触发（阶段 6 手动验证用）**：`MY_PACKAGE_REPLACED` 只在覆盖升级时触发，`BOOT_COMPLETED` 要等手表重启；新装后首次拉取需手动发广播：

  ```bash
  adb shell am broadcast -a com.samsung.android.watch.weather.mod.ACTION_REFRESH \
    -p com.samsung.android.watch.weather
  ```

- 凭据：`local.properties` 不入库；`config.properties` 明文入包但不进 git；仓库内 grep 不到真实 key/host。
- 提交信息：`<type>(<scope>): <subject>`
  - type：feat / fix / refactor / build / docs / test / chore / checkpoint
  - scope：reverse / smali / ui / net / build / vm / test
- **自动审查**：所有改动走 PR 合入，启用 GitHub 自动审查（CI 构建 + 静态检查 + AI Review）。审查意见未处理不得合入 `main`。
- 禁止入库：APK、签名文件、密钥、虚拟机镜像、反编译产物等大文件，统一走 Release 或 `.gitignore`。

---

## 6. 标准工作流程（阶段 0–8）

| 阶段 | 主要动作 | 产出 | 完成标准 |
| --- | --- | --- | --- |
| 0 环境准备 | 云电脑装齐工具链；建虚拟机并做持久化；clone 仓库、建目录、落 `.gitignore` | `docs/env.md` | `adb devices` 能看到虚拟机，工具版本已记录 |
| 1 取件与基线 | 自行检索并下载天气组件 1.1.30.47；校验包名与版本 | `docs/artifact.md` | 原始 APK 可安装，来源与 SHA-256 已记录 |
| 2 逆向分析 | jadx 出伪码、apktool 出 smali；定位数据链路与蓝牙依赖点 | `docs/reverse-notes.md` | 能画出数据从哪来到哪去的链路，改造点有明确落点 |
| 3 改造设计 | 设计网络层、依赖剥离方案、异常降级 | `docs/design.md` | PR 描述即设计摘要，影响面与回滚方案明确 |
| 4 编译签名 | apktool 重编译、zipalign、apksigner 自签名 | `build/`、Release | `apksigner verify` 通过，版本号正确 |
| 5 虚拟机部署 | 备份并卸载原组件，安装改造包，断蓝牙断配对 | `docs/deploy.md` | 组件能拉起，logcat 无致命异常 |
| 6 视觉识别验收 | 截屏/录屏，视觉判读关键字段，与基线对比 | `docs/verify.md` | 通过 §9 全部检查项 |
| 7 断点归档 | 推送 checkpoint，更新 CHANGELOG，记录快照 | GitHub | 新环境按文档可复现到当前状态 |
| 8 迭代 | 一次只改一个变量，改完即验、即提交 | — | 失败先回滚上个断点再定位 |

各阶段要点：

- **阶段 1**：来源可以是设备 `adb pull`、固件提取或可信镜像站。无论哪种，必须记录来源 URL、文件大小、SHA-256；APK 本体不入库。
- **阶段 2**：重点找三类点——天气数据获取链路、手机端依赖（Data Layer / MessageClient / 手机侧 service）、桌面卡片与详情页的数据入口。先理解再改，禁止盲改 smali。
- **阶段 3**：优先复用原数据结构，只换数据来源，尽量不动 UI 逻辑，降低视觉回归风险。
- **阶段 4**：版本号规则 `1.1.30.47-mod.N`；产物命名 `Weather-1.1.30.47-mod.N.apk`。
- **阶段 8**：任何一次改动后若验证不通过，先 `git reset` 回断点复现，再小步定位，禁止在失败状态上叠加修改。

---

## 7. 逆向与重编译规范

- 目录：`work/`（原始件）、`reverse/`（反编译输出）、`build/`（重编译产物），三者全部 gitignore。
- 改动前后生成 diff 存档到 `patches/*.patch`，保证改动可审计、可回滚。
- smali 改动必须加注释：`# [MOD] 原因`。
- 资源改动优先在 `res/values` 覆盖，不直接改二进制资源。
- 每次重编译记录：apktool 版本、build-tools 版本、签名指纹。
- 不引入与目标无关的第三方 SDK；新增依赖必须说明体积与权限影响，并写入 `docs/design.md`。

---

## 8. 虚拟机测试环境规范

- 在云电脑安装 Android / Wear OS 虚拟机，专用于本项目，不与其他任务混用。
- 持久化要求（硬性）：
  - 虚拟机磁盘与快照存放在持久化目录，不随宿主重启丢失
  - 关闭自动删除、自动回收策略；宿主重启后可手动恢复
  - 关键节点打快照：装原版后、首次改造成功、每次验收通过
  - 快照命名 `snap-YYYYMMDD-阶段`，清单写入 `docs/vm.md`
- 重装或回滚前先导出快照备份，避免测试环境一次性丢失。
- `docs/vm.md` 需写明：虚拟机名、系统版本、adb 连接方式、快照清单、恢复步骤。

---

## 9. 视觉识别验收规范

以截屏 / 录屏为证据，用视觉识别判读界面，再与基线截图逐项比对。检查项：

1. **桌面卡片**：温度、天气图标、城市名与原版一致
2. **详情页**：实时 / 逐时 / 多日数据完整，无空白项
3. **独立联网**：关闭蓝牙、不与手机配对，仍能刷新成功
4. **数据时效**：更新时间随刷新变化，不是旧缓存
5. **异常态**：断网时显示缓存并提示过期，不崩溃
6. **重启恢复**：手表重启后组件自动恢复显示

判定规则：与基线或预期值一致的记通过；识别不清或存在歧义的必须人工复核，不得默认通过。每次验收的截图与结论存入 `docs/verify.md`。

---

## 10. 目录结构约定

```
Samsung-weather/
├─ DEVELOPMENT.md        本规范（流程与规范基准）
├─ README.md             项目简介与快速开始
├─ docs/                 过程与设计文档
│   ├─ env.md            工具链版本与环境
│   ├─ artifact.md       原始 APK 来源与哈希
│   ├─ reverse-notes.md  逆向分析记录
│   ├─ design.md         改造设计
│   ├─ deploy.md         部署步骤
│   ├─ verify.md         视觉识别验收记录
│   ├─ vm.md             虚拟机与快照清单
│   └─ CHANGELOG.md      阶段变更日志
├─ patches/              smali / 资源改动补丁
├─ scripts/              构建、签名、部署、截图脚本
├─ work/                 原始 APK 与中间件（gitignore）
├─ reverse/              反编译输出（gitignore）
└─ build/                重编译产物（gitignore）
```

---

## 11. 编码与文档规范

- 脚本必须可重复执行（幂等），路径用相对路径或环境变量，不写死个人目录。
- 文档统一中文书写，技术术语保留英文原名。
- 每阶段结束更新 `docs/CHANGELOG.md`：日期 / 阶段 / 改动 / 验证结果 / 断点 commit。
- 结论必须有证据（日志、截图、哈希），不写「应该可以」「理论上没问题」。

### 下载与镜像源（强制）

下载工具链、依赖、APK、SDK 时，**默认先走国内镜像源**；国内源超时、限速、被墙或返回异常时，按镜像链逐级切换，全部国内源不可用才回退官方源；不得因下载失败而停下任务、也不得直接向用户报「下载不了」。云主机上的具体镜像配置见 `docs/cloud-host.md` §4。

推荐镜像（按类别）：

| 类别 | 官方源 | 国内镜像 |
| --- | --- | --- |
| apt / Ubuntu 包 | archive.ubuntu.com | 阿里云 `mirrors.aliyun.com`、清华 `mirrors.tuna.tsinghua.edu.cn`、中科大 `mirrors.ustc.edu.cn` |
| pip | pypi.org | 清华 `pypi.tuna.tsinghua.edu.cn/simple`、阿里云 `mirrors.aliyun.com/pypi/simple` |
| npm | registry.npmjs.org | `registry.npmmirror.com` |
| Maven | repo1.maven.org | 阿里云 `maven.aliyun.com/repository/public` |
| Gradle 发行包 | services.gradle.org | 腾讯 `mirrors.cloud.tencent.com/gradle`、阿里云 |
| Android SDK / build-tools | dl.google.com | 腾讯 `mirrors.cloud.tencent.com/AndroidSDK`、东软 `mirrors.neusoft.edu.cn` |
| GitHub Release（apktool、jadx 等） | github.com | `ghfast.top`、`gh-proxy.com`、`kkgithub.com` 等代理 |
| JDK | Adoptium / Oracle | 清华 mirrors、华为 `repo.huaweicloud.com` |

执行要求：

- 镜像切换要写进脚本（`scripts/`）并参数化（如 `MIRROR=aliyun scripts/install-toolchain.sh`），保证别人能一键复现，禁止只在命令行临时手改。
- 每个工具下载完成后仍须校验来源与哈希，并在 `docs/env.md` 记录「实际使用的源 + 版本 + 校验值」；走镜像的要在备注里标注镜像名称。
- 镜像不可用时可逐级回退（清华 → 阿里 → 中科大 → 官方），全部失败才允许上报阻塞，并附完整错误日志与已尝试的源清单。
- 镜像只解决「拿得到」，不降低正确性要求：版本必须与规范锁定的一致，不得因镜像提供的是新版就改版本。

---

## 12. 安全与合规

- 密钥、签名库、账号凭证不入库；一旦泄露立即吊销更换。
- 原始 APK 与改造包仅用于自用与研究，不公开分发。
- 不改动与天气无关的系统组件，不申请多余权限。
- 涉及系统签名校验的改动，先评估风险并在文档记录结论。

---

## 13. 断点恢复 SOP

1. `git clone` 或 `git pull` 到最新 checkpoint
2. 按 `docs/env.md` 复原工具链版本
3. 按 `docs/artifact.md` 重新获取原始 1.1.30.47 并校验 SHA-256
4. 按 `docs/vm.md` 恢复虚拟机快照
5. 执行 `scripts/build.sh` 重编译，与最近产物对比
6. 从 `docs/CHANGELOG.md` 最后一条记录继续推进

---

## 14. 多 agent 协作规范

**强制要求（硬性）**：本项目全程必须启用智能体团队协作，任何开发任务都不得退回单 agent 模式。所有工作经共享任务板立项、按线分派、由 Organizer 汇总后交付；主 Agent 只负责拆解目标、验收结果与最终交付，不直接执行具体工序。

**协作结构**：

- 主 Agent：对外唯一入口，负责拆解目标、验收结果、最终交付
- Organizer：统筹单个大目标，维护共享任务板，分派与回收子任务
- 子 Agent：按线执行，只在自己的分支与工作区内产出

**分工边界（本项目固定五条线）**：

| 线 | 职责 | 可写范围 | 交付物 |
| --- | --- | --- | --- |
| 逆向线 | 反编译、定位蓝牙依赖、设计改造点 | `patches/`、`docs/reverse-notes.md` | 补丁 + 分析记录 |
| 构建线 | 重编译、签名、产物校验 | `scripts/`、`build/` | 可安装 APK + 构建脚本 |
| 测试线 | 虚拟机维护、adb 部署、截屏取证 | `docs/deploy.md` | 部署记录 + 原始截图 |
| 验收线 | 视觉识别比对、异常态、稳定性 | `docs/verify.md` | 验收结论 + 证据 |
| 文档线 | CHANGELOG、断点归档、README | `docs/`、`README.md` | 可复现的文档 |

**环境独占（硬性）**：

- 同一时刻只允许一个 agent 持有虚拟机：谁在装包、重启、截屏，其他 agent 禁止执行 adb 操作
- 锁按阶段申请、用完即释放，并在任务板写明「虚拟机空闲」
- 快照只能由持锁 agent 创建或回滚
- 禁止多个 agent 同时向 `main` 推送，`main` 只由主 Agent 或 Organizer 合并

**分支与断点归属**：

- 每条线独立分支：`feat/reverse`、`feat/build`、`feat/test`、`feat/verify`、`docs/spec`
- 断点由该线 agent 自己提交，信息带线名：`checkpoint(reverse): 依赖点清单完成`
- 合并顺序固定：逆向 → 构建 → 测试 → 验收；上游未合并，下游只能在自己分支预演

**交接要求**：

- 交接必须包含：分支名、commit、产物路径、复现命令、已知问题
- 只给结论不给证据的交接视为未完成
- 下游发现问题退回上游线修，不在下游就地打补丁，避免责任漂移

**成本纪律**：

- 单个子任务不超过一个阶段，阶段完成即回收 agent
- 同一问题不重复开同类 agent，优先给原 agent 追加消息
- 任务再小也走团队框架：由所属线的 agent 直接执行并在任务板留痕，但不为此新增 agent
- 团队成员不齐时（如某线未起 agent），先补建对应线再开工，不得由主 Agent 代做

**冲突处理**：

- 结论冲突以可复现证据为准，由 Organizer 裁定并记入 `docs/CHANGELOG.md`
- 环境状态不一致时，先按 §13 断点恢复 SOP 对齐，再继续

**上下文治理（强制）**：

长链路任务最常见的错误来源不是技术难度，而是上下文污染与遗忘——整篇日志、整个文件、整段对话反复塞进上下文，导致关键约束被淹没、旧结论覆盖新结论、同一事实出现多个版本。主 Agent 与所有子 Agent 一律按下列规则管理上下文，防止错误频出。

1. **文件即记忆**：任何结论、参数、哈希、路径、命令，先落盘再引用（`docs/`、`patches/`、`scripts/`、任务板）。禁止仅凭对话记忆断言「上次已经……」，需要历史信息时用 Grep 定位文件再 Read，不凭印象复述。
2. **只读需要的部分**：查文档用 Grep 定位小节 + Read 指定 `offset/limit`；查日志先 `tail` / `grep` 关键行，禁止把 MB 级日志整段读入上下文。长输出写入 `docs/logs/` 或 `build/`，上下文只保留路径与结论。
3. **用结论替换过程**：阶段产出写成简短结构化文档（环境表、依赖点清单、改造点表、命令清单），下游只读这些文档，不重放执行过程。
4. **交接靠文档**：Agent 间交接必须给「分支 + commit + 产物路径 + 复现命令 + 已知问题」，不接受纯对话交接；下游按路径自取，不要求上游粘贴全文。
5. **临近上限先存档再换人**：上下文变长时，把当前状态写入 `docs/`、任务板并推 checkpoint，再新开 Agent 从文档冷启动；禁止在超长上下文里硬撑硬猜。
6. **能力优先用现成载体**：领域知识与重复流程沉淀为 skill 文件（`.skills/*/SKILL.md`，用 `skill-creator-for-work` 新建或更新），而不是在提示里反复堆砌；对接外部系统用插件连接器（`tool_search` 发现后按 schema 调用）；需要在本机或浏览器上操作时用豆包电脑版能力（桌面控制 `computer_use`、浏览器 `browser_use`），让工具返回结构化结果，而不是把原始界面文本灌进上下文。
7. **单一事实来源**：同一信息只在一处维护（版本号只在 `docs/env.md`，改造点只在 `docs/reverse-notes.md`，虚拟机快照只在 `docs/vm.md`），其他位置引用路径；发现冲突以文件与证据为准，不以记忆为准。
8. **错误复盘入档**：每次踩坑记录「现象 → 根因 → 规避方式」到 `docs/pitfalls.md`（或 `docs/CHANGELOG.md`），开同类任务前先读，避免同一错误在不同 Agent 上重复发生。
9. **接活先确认边界**：Agent 启动时先读任务板上自己的范围与交付物，只加载该范围所需文档，不盲目通读全仓；超出范围的需求退回 Organizer，不自行扩张。

---

## 15. 完成定义（DoD）

- [ ] 断蓝牙、无手机配对，手表可独立刷新天气
- [ ] 桌面卡片与详情页 UI 与原版一致，视觉识别全部通过
- [ ] 连续运行 24 小时无崩溃、无内存异常
- [ ] 手表重启后组件自动恢复
- [ ] 代码与文档已推送 GitHub，checkpoint 完整可恢复
- [ ] 虚拟机快照已保存并登记
- [ ] 全流程以智能体团队模式执行，任务板记录与断点可追溯
