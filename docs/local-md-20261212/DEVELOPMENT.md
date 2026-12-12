# 三星手表天气组件魔改 · 开发流程与规范

> 本文件是 Samsung-weather 项目的流程与规范基准，开工前必须完整阅读。配套规范：`TESTING.md`（测试流程）、`AI-COLLABORATION.md`（协作与使用规则）、`CONTEXT-MANAGEMENT.md`（上下文管理）。冲突处理：流程与技术要求以本文件为准；测试流程、协作规则、上下文规则分别以其专属文档为准。需要变更流程时，先改本文件，再动手。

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

**待核实**：Wear OS 6 / One UI 8 与 Watch4 的官方版本线不完全对应。开工前须确认实际测试机型与系统组合（真机移植版或版本号笔误），确认结果回写到本节，再进入阶段 1。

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

---

## 5. 仓库与版本管理

- 托管：GitHub 开源，主分支 `main` 始终保持可编译、可回溯。
- 分支：`main`（稳定）/ `dev`（集成）/ `feat/*`、`fix/*`（单点改动）。
- **断点机制（核心）**：每完成一个可验证阶段，必须提交并推送到 GitHub，提交即断点。任何时刻中断，都能从最近断点完整恢复。
  - 断点提交信息：`checkpoint(<scope>): <阶段名与说明>`，例如 `checkpoint(build): 阶段4 首次重编译通过`
  - 一个断点必须包含：代码与脚本改动、当次产出的文档或日志、可复现的命令
  - 禁止长时间只在本地累积改动不推送
- 提交信息：`<type>(<scope>): <subject>`
  - type：feat / fix / refactor / build / docs / test / chore / checkpoint
  - scope：reverse / smali / ui / net / build / vm / test / docs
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
| 5 虚拟机部署 | 备份并卸载原组件，安装改造包，断蓝牙断配对 | `docs/deploy.md` | 组件能拉起，logcat 无致命异常（详见 `TESTING.md` §3） |
| 6 视觉识别验收 | 截屏/录屏，视觉判读关键字段，与基线对比 | `docs/verify.md` | 通过 `TESTING.md` §4 全部检查项 |
| 7 断点归档 | 推送 checkpoint，更新 CHANGELOG，记录快照 | GitHub | 新环境按文档可复现到当前状态 |
| 8 迭代 | 一次只改一个变量，改完即验、即提交 | — | 失败先回滚上个断点再定位 |

各阶段要点：

- **阶段 1**：来源可以是设备 `adb pull`、固件提取或可信镜像站。无论哪种，必须记录来源 URL、文件大小、SHA-256；APK 本体不入库。
- **阶段 2**：重点找三类点——天气数据获取链路、手机端依赖（Data Layer / MessageClient / 手机侧 service）、桌面卡片与详情页的数据入口。先理解再改，禁止盲改 smali。
- **阶段 3**：优先复用原数据结构，只换数据来源，尽量不动 UI 逻辑，降低视觉回归风险。
- **阶段 4**：版本号规则 `1.1.30.47-mod.N`；产物命名 `Weather-1.1.30.47-mod.N.apk`。
- **阶段 8**：验证与回滚规则见 `TESTING.md` §6；核心是失败先回断点复现，禁止在失败状态上叠加修改。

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

> 详细规范见 **[`TESTING.md`](./TESTING.md) §2 测试环境**，为测试流程唯一维护位置。

核心约束（硬性）：

- 虚拟机专用于本项目，磁盘与快照存持久化目录，关闭自动删除 / 自动回收
- 关键节点打快照（装原版后、首次改造成功、每次验收通过），命名 `snap-YYYYMMDD-阶段`，清单写入 `docs/vm.md`

---

## 9. 视觉识别验收规范

> 详细检查项与判定规则见 **[`TESTING.md`](./TESTING.md) §4 功能验收**。

核心约束（硬性）：以截屏 / 录屏为证据，与基线逐项比对；识别不清或存在歧义必须人工复核，不得默认通过；结论与截图存入 `docs/verify.md`。

---

## 10. 目录结构约定

```
Samsung-weather/
├─ DEVELOPMENT.md        本规范（流程与规范基准）
├─ TESTING.md            测试流程规范（部署/验收/异常/回归）
├─ AI-COLLABORATION.md   AI 协作使用规范
├─ CONTEXT-MANAGEMENT.md 上下文管理规范
├─ README.md             项目简介与快速开始
├─ docs/                 过程与设计文档
│   ├─ env.md            工具链版本与环境
│   ├─ artifact.md       原始 APK 来源与哈希
│   ├─ reverse-notes.md  逆向分析记录
│   ├─ design.md         改造设计
│   ├─ deploy.md         部署步骤
│   ├─ verify.md         视觉识别验收记录
│   ├─ vm.md             虚拟机与快照清单
│   ├─ pitfalls.md       踩坑复盘（现象→根因→规避）
│   ├─ CHANGELOG.md      阶段变更日志
│   ├─ logs/             长日志（各线子目录）
│   └─ screenshots/      验收截图（证据）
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

下载工具链、依赖、APK、SDK 时，先走官方源；官方源超时、限速、被墙或返回异常时，**必须立即改用国内镜像源重试，不得因下载失败而停下任务、也不得直接向用户报「下载不了」**。

推荐镜像（按类别）：

| 类别 | 官方源 | 国内镜像 |
| --- | --- | --- |
| apt / Ubuntu 包 | archive.ubuntu.com | 阿里云 `mirrors.aliyun.com`、清华 `mirrors.tuna.tsinghua.edu.cn`、中科大 `mirrors.ustc.edu.cn` |
| pip | pypi.org | 清华 `pypi.tuna.tsinghua.edu.cn/simple`、阿里云 `mirrors.aliyun.com/pypi/simple` |
| npm | registry.npmjs.org | `registry.npmmirror.com` |
| Maven | repo1.maven.org | 阿里云 `maven.aliyun.com/repository/public` |
| Gradle 发行包 | services.gradle.org | 腾讯 `mirrors.cloud.tencent.com/gradle`、阿里云 |
| Android SDK / build-tools | dl.google.com | 腾讯 `mirrors.cloud.tencent.com/AndroidSDK`、东软 `mirrors.neusoft.edu.cn` |
| GitHub Release（apktool、jadx 等） | github.com | `ghfast.top`、`gh-proxy.com`、`hub.fastgit` 类代理，或 `kkgithub.com` |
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

## 14. AI 协作规范

> 完整的 AI 协作使用规范已独立成文，见 **[`AI-COLLABORATION.md`](./AI-COLLABORATION.md)**。协作与使用规则以该文件为唯一维护位置，本节仅作入口提示。

核心约束（详细规则以 `AI-COLLABORATION.md` 为准）：

- **硬性**：全程必须启用智能体团队协作，任何开发任务不得退回单 Agent 模式；主 Agent 只拆解目标、验收与交付，不直接执行具体工序。
- 固定五条线（逆向/构建/测试/验收/文档）分工、虚拟机环境独占、分支与断点归属、交接与上下文治理等，均以 `AI-COLLABORATION.md` 为准。

---

## 15. 完成定义（DoD）

- [ ] 断蓝牙、无手机配对，手表可独立刷新天气
- [ ] 桌面卡片与详情页 UI 与原版一致，视觉识别全部通过
- [ ] 连续运行 24 小时无崩溃、无内存异常
- [ ] 手表重启后组件自动恢复
- [ ] 代码与文档已推送 GitHub，checkpoint 完整可恢复
- [ ] 虚拟机快照已保存并登记
- [ ] 全流程以智能体团队模式执行，任务板记录与断点可追溯
