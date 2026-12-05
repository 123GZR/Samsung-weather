# 虚拟机可行性判定（vm-feasibility）

> 所属阶段：阶段 0「环境准备」验收（`adb devices` 能看到虚拟机）；对照规范 DEVELOPMENT.md §8（虚拟机持久化硬性要求）、§9（视觉识别验收）。
> 判定日期：2026-12-04　判定线：测试线子 Agent
> 目标基线：Galaxy Watch 4 Classic（LTE）+ Wear OS 6 / One UI 8 Watch；天气组件 1.1.30.47；数据源和风天气 QWeather。
> 本轮边界：只做可行性判定与落文档；**未下载/安装任何模拟器镜像或 SDK 大包**；未改动 `docs/env.md`、`docs/toolchain.md`、`scripts/`；未创建或推送任何 Git 远端。

---

## 0. 结论（先行）

**在当前云主机沙箱内，无法通过 Android / Wear OS 模拟器闭合阶段 0 的验收标准（`adb devices` 看到虚拟机）。判定为「不可行」。**

三条独立证据链相互印证：

1. **无 KVM 且无法自行开通**：本机是容器化沙箱，`/dev/kvm` 不存在，CPU 未暴露 `vmx`/`svm` 虚拟化标志，进程 capability 为 0（`CapEff=0`），无法加载内核模块或创建设备节点；官方 Linux 加速路径唯一依赖 KVM。
2. **纯软件模拟（QEMU TCG）在当前 Emulator 版本已被标注为不支持**：本机已装 Emulator 37.3.10 的帮助原文明确「Hardware acceleration is required」，`-accel off` 默认报错；外部实测基准显示，即便在更强的 4 vCPU / 8GB 主机上，TCG 模式启动 API 36 镜像中位耗时 **2302 秒（约 38 分钟）**，3 次中有 1 次 40 分钟内未完成启动，峰值内存 **3.12 GB**；本机仅 2 vCPU / 3.9GB 内存 / 无 swap，条件更弱，必然 OOM 或长时间无法进入 `adb` 可见状态。
3. **资源规格低于官方最低要求**：Google 官方要求 Android Studio + 模拟器最低 **16GB RAM、16GB 磁盘**，CPU 必须支持 VT-x/AMD-V；本机 3.9GB 内存、2 核、无 swap，不满足最低线。

**推荐路径（按优先级）**：

- **首选（验收主通道）**：真机 Galaxy Watch 4 Classic（LTE）经无线 ADB 接入。与目标机型/系统完全一致，最能支撑 §9 视觉验收与「脱离手机独立刷新」判定；前置条件是云主机与手表网络可达（同 LAN 或隧道）。
- **次选（模拟器路线前提）**：向平台申请一台**开放嵌套虚拟化、`/dev/kvm` 可用**的持久化云主机（建议 ≥4 vCPU / ≥8GB，官方建议 16GB RAM / ≥32GB 持久盘），再跑官方 Wear OS 6.1 x86_64 镜像。
- **不可用**：Genymotion Cloud（无 Wear OS 镜像）、Waydroid（无 Wear OS 6 镜像，且本机内核不满足其 binder 前置）。

> 说明：逆向、重编译、签名（阶段 1–4）不依赖模拟器，可在当前云主机先行推进；部署与视觉验收（阶段 5–6）须等待可用测试环境。

---

## 0.5 2026-12-06 实测更正：TCG 可用，原「不可行」结论作废

本节为推翻上节结论的实测记录，操作手册见 `docs/vm.md`。**上文 §0–§3 保留原样，仅作历史留档，其结论不再成立。**

实测环境仍是同一台云主机（无 `/dev/kvm`、`CapEff=0`、2 vCPU / 3.9GB / 无 swap），但走通了 TCG 路线：

1. **强制 TCG 有效**：`ANDROID_I_WANT_MY_TCG=yes` + `-accel off` 可正常拉起 `qemu-system-x86_64-headless`，不再被壳层拦截。
2. **启动时间远低于外推值**：Wear OS 3（API 30）x86 镜像冷启动到 `sys.boot_completed` 实测 **195 秒**；配合 `-no-snapshot` 每次冷启一致。此前的 38 分钟来自 API 36 镜像的外部基准，与本机实测不同量级，外推不成立。
3. **真正的拦路虎不是 KVM，而是文件系统**：AVD 放在 `/home/user`（`hpvs_fs`）时报
   `qemu-system-x86_64-headless: Failed to get "write" lock`，挪到 `/tmp/user`（ext2/3）后一次成功。这也是最初「启动即退」的根因之一。
4. **可用性达标**：`adb install` 28MB 改造包耗时 3 分 16 秒；`com.samsung.android.watch.weather` 安装后可拉起 `WeatherActivity`，界面正常渲染，日志出现改造代码自己的 `[WEATHER-MOD]` 标记；截屏约 50–60 秒/张，足以做视觉取证。
5. **遗留限制**：镜像为通用 Wear OS 3，无三星 One UI Watch 框架与系统签名，只能验证「组件独立联网取数」这条主链路；外观一致性、系统预装替换仍以真机验收为准。

结论修正：**阶段 0 的 `adb devices` 验收已可在云电脑闭合，本地电脑无需安装虚拟机**；模拟器定位为「快速回归 + 截屏取证」，真机定位为「最终外观与系统级验收」。

---

## 1. 当前云主机环境实测（本机证据）

以下输出均在 2026-12-04 于当前云主机实测采集。

### 1.1 主机身份与系统

| 项 | 实测值 |
| --- | --- |
| 内核 | `Linux ... 6.6.95.bck.4-rc6-amd64 #rc6 SMP ... x86_64` |
| 主机名 | `vefaas-b3v6f687-...-sandbox`（含 sandbox / vefaas 字样，函数计算/容器沙箱） |
| 发行版 | Ubuntu 22.04.5 LTS |
| PID 1 | `dumb-init`（容器入口，非 systemd） |
| cgroup | `0::/` |
| 判定 | 容器/沙箱环境，非完整虚拟机 |

### 1.2 计算与内存

| 项 | 实测值 | 说明 |
| --- | --- | --- |
| CPU 核数 | 2（`nproc=2`） | 低于模拟器常规建议 |
| CPU 型号 | AMD EPYC 9Y24 96-Core Processor | 宿主机为 AMD，但容器未透出虚拟化扩展 |
| `vmx`/`svm` 标志 | 计数 **0**（`/proc/cpuinfo` 中无 `vmx`、无 `svm`） | 官方判定 KVM 可用性的首要指标 |
| 总内存 | 3.9Gi（已用约 543Mi，可用约 3.3Gi） | 无 swap |
| Swap | `0B`（`swapon --show` 为空） | 内存峰值无缓冲，易被 OOM Kill |

### 1.3 KVM 设备与权限

```text
$ ls -l /dev/kvm
ls: cannot access '/dev/kvm': No such file or directory

$ grep CapEff /proc/self/status
CapEff:	0000000000000000
```

- `/dev/kvm` 不存在；进程有效 capability 为 0，容器内**无法** `modprobe kvm`、无法挂载或创建设备节点；即便 `sudo` 免密，也不具备内核模块/设备管理权限。

### 1.4 磁盘

| 挂载点 | 类型 | 容量 | 可用 | 用途判断 |
| --- | --- | --- | --- | --- |
| `/` | overlay（根分区） | 9.8G | **9.7G** | 临时层，不适合放镜像/快照 |
| `/home/user` | 持久化盘（hpvs_fs） | 10T | 10T（已用约 12G） | 唯一持久化目录，符合 §8「磁盘与快照放持久化目录」的落点要求 |

> 注：现有 Android SDK（3.6G，含 Emulator 37.3.10、platform-tools adb 37.0.3、build-tools 35/36、platform android-36、NDK 28）已位于 `/home/user/devtools/android-sdk`；`system-images/` 目录为空，**尚未下载任何系统镜像**。

### 1.5 本机 Emulator / adb 实测

```text
$ $SDK/emulator/emulator -accel-check
accel:
3
KVM requires a CPU that supports vmx or svm
accel
exit=3

$ $SDK/platform-tools/adb devices -l
List of devices attached
（空）
```

- `-accel-check` 返回退出码 **3**：检测不到可用的硬件加速；`adb devices` 当前无任何设备。

### 1.6 内核 binder / ashmem（Waydroid 前置核查）

```text
# CONFIG_ANDROID_BINDER_IPC is not set
/dev 下无 binder / hwbinder / vndbinder / ashmem 节点
```

---

## 2. `/dev/kvm` 缺失对 Android Emulator 硬件加速的影响

### 2.1 官方机制

- Android Emulator 在 Linux 上的 VM 加速**唯一依赖 KVM**；Windows 走 WHPX，macOS 走 HVF。官方硬件加速文档明确：Linux 系统通过 KVM 软件包提供 VM 加速，CPU 需支持 Intel VT-x 或 AMD-V；检查方式为 `egrep -c '(vmx|svm)' /proc/cpuinfo`，结果为 0 即表示 CPU 未暴露硬件虚拟化。
- 官方系统要求：CPU 必须开启虚拟化支持（VT-x / AMD-V）；Android Studio + 模拟器最低 **16GB RAM、16GB 磁盘**，推荐 32GB RAM / 32GB SSD。

### 2.2 本机为何无法绕过

- 沙箱容器未透出 `vmx`/`svm` 标志，`/dev/kvm` 缺失；`CapEff=0` 且 PID 1 为 `dumb-init`，不具备加载 KVM 内核模块、访问 `/dev/kvm` 的权限。
- 云厂商沙箱/函数计算实例通常在宿主机层面即关闭嵌套虚拟化；本环境内没有任何命令行手段可以自行开启 KVM。
- 结论：**Linux 下唯一受支持的加速路径在本机不可用，且不可修复（在本沙箱权限边界内）。**

---

## 3. 纯软件模拟（QEMU TCG）可行性评估

### 3.1 当前 Emulator 对 TCG 的官方态度（本机二进制实测）

对已装 Emulator 37.3.10 执行 `emulator -help-accel`，原文如下：

```text
Use '-accel <mode>' to control how CPU emulation can be accelerated
when launching the Android emulator. Hardware acceleration is required.
On Linux, it relies on KVM being installed. On Windows, it relies on
WHPX. On macOS, it relies on HVF.
Valid values for <mode> are:

   auto   The default, determines automatically if acceleration
          is supported, and uses it when possible.

   on     Force acceleration. If a hardware CPU accelerator is not
          installed or usable, the emulator will refuse to start and
          print an error message.

   off    UNSUPPORTED: software CPU emulation (TCG) is no longer
          supported, and '-accel off' returns an error unless
          ANDROID_I_WANT_MY_TCG=yes is set in the environment.
```

补充事实：

- 内置 QEMU 二进制虽编译进 `tcg` 后端（`Possible accelerators: kvm, xen, tcg`），但 Emulator 壳层默认拦截 `-accel off`；只有设置未公开环境变量 `ANDROID_I_WANT_MY_TCG=yes` 才允许强制走 TCG，且该路径被明确标注 **UNSUPPORTED（不支持）**。
- aarch64 QEMU 二进制内的报错原文：`Software CPU emulation (-accel off) is not supported. A hardware CPU accelerator is required (or set ANDROID_I_WANT_MY_TCG=yes to force TCG software emulation).`

### 3.2 Wear OS 6 系统镜像：架构与包名

- 版本对应：**Wear OS 6.0 = API 36.0，基于 Android 16（Baklava）**；Wear OS 6.1 = API 36.1（Android 16 QPR）。
- 本机 `sdkmanager --list` 实测可拉取的 Wear OS 镜像包名（`android-wear-signed` 通道）：

| 包名（sdkmanager path） | 显示名 | 架构 |
| --- | --- | --- |
| `system-images;android-36.1;android-wear-signed;x86_64` | Wear OS 6.1 Intel x86_64 Atom System Image (signed) | x86_64 |
| `system-images;android-36.1;android-wear-signed;arm64-v8a` | Wear OS 6.1 ARM 64 v8a System Image (signed) | arm64-v8a |
| `system-images;android-36;android-wear-signed;x86_64` | Wear OS 6.0 x86_64 (signed) | x86_64 |
| `system-images;android-36;android-wear-signed;arm64-v8a` | Wear OS 6.0 arm64-v8a (signed) | arm64-v8a |
| （另有 `android-37.0`、`android-37.2` 同名包） | 后续预览版 | x86_64 / arm64-v8a |

- 架构选择含义：宿主为 x86_64。KVM 加速下应选 **x86_64** 镜像（客户机 x86 指令原生执行，无需指令翻译）；选 arm64-v8a 镜像在 x86 宿主上还需叠加 ARM 指令翻译，开销更大。
- **签名限制（重要）**：Wear OS 6 起模拟器镜像为 **signed 构建，无法获取 root**（官方原文：`the emulator that runs Wear OS 6 uses a signed build. This means that you can't get root access to the emulator image.`）。这会影响阶段 5「备份并卸载原组件、替换改造包」一类系统级操作在非 root 模拟器上的可行性，需在后续阶段重点评估。

### 3.3 镜像体积与磁盘预算

- 本轮按约束**未下载镜像**，未取得本机实测 zip 体积；以下为预算口径，精确数值待 KVM 环境首次拉取后补记（见 §7 未决事项）。
- 官方磁盘口径：Android Studio + 模拟器预留 **16GB 可用空间**，推荐 32GB SSD。
- 参照现代 Android 系统镜像规模：单个 Wear OS 签名镜像 zip 通常约 **0.7–1.2GB**，AVD 落地（system.img / userdata-qemu.img.qcow2 / 快照）约 **2–3.5GB**（估算，非实测）。
- 落点约束：根分区 overlay 仅 9.7G，放不下工具链 + 镜像 + 快照；按 §8 必须把 AVD 磁盘与快照放到 `/home/user` 持久化盘。
- **下载源策略（对应 DEVELOPMENT.md §11，强制）**：本轮未下载任何 SDK / 镜像。后续在可用测试环境拉取时，先走官方源 `dl.google.com`（Android SDK、build-tools、system-images）；官方源失败立即切国内镜像：`mirrors.cloud.tencent.com/AndroidSDK`、`mirrors.neusoft.edu.cn`；GitHub 类资源走 `ghfast.top`、`gh-proxy.com`、`kkgithub.com`。拉取后须在 `docs/env.md` / `docs/vm.md` 记录实际源、镜像包名与版本。

### 3.4 TCG 下的启动时间与内存占用（外部基准 + 本机条件外推）

第三方基准（simee-emu，2026-11-26，4 vCPU Xeon VM / 8GiB 内存、无 `/dev/kvm`、无 GPU，API 36 x86_64 镜像）实测对照：

| 指标 | 自研 emu（TCG） | **SDK Emulator `-accel off`（TCG）** |
| --- | --- | --- |
| 暖启动到 `sys.boot_completed`（3 次以上中位） | 168 s | **2302 s（约 38 分钟）**；3 次中 1 次 40 分钟内未完成 |
| 空闲后主机 CPU | 0.75 核 | 1.09 核 |
| 峰值内存（QEMU 侧） | 3.29 GB | **3.12 GB** |
| 点击 / 截图 | 60.8 ms / 36.9 ms | 无显示套接字；框架反复重启 |

> 该基准来自第三方项目文档，非 Google 官方数据；但量级可作为「TCG 不可用于现代 Android 镜像」的旁证。

**外推到本机**：

- 本机仅 **2 vCPU / 3.9GB 内存 / 无 swap**，弱于上述基准主机（4 vCPU / 8GB）。基准中 TCG 峰值内存已达 3.12GB，本机可用内存约 3.3GB 且无 swap 兜底，启动过程极可能直接 OOM Kill；即便不 OOM，启动到 `adb` 可见状态的时间也会以数十分钟计，无法满足阶段 0 的可操作要求。
- 若选 arm64-v8a 镜像，还要额外承担 ARM 指令翻译开销，进一步恶化。

### 3.5 小结

纯软件模拟在本机**不可行**：既被 Emulator 官方路径拒绝（unsupported，需环境变量绕过），资源条件也不支撑，外部基准证明其无法在可接受时间内进入可用状态。

---

## 4. 替代路径与 Wear OS 6 匹配度评估

| 方案 | 做法概述 | 与本项目目标（Wear OS 6 / One UI 8 Watch）匹配度 | 优势 | 限制 / 前置条件 |
| --- | --- | --- | --- | --- |
| **A. 真机 Galaxy Watch 4 Classic（LTE）无线 ADB** | 手表开启开发者选项 → ADB 调试 + 无线调试 → `adb pair <ip>:<pairing-port>` 输入配对码 → `adb connect <ip>:<connect-port>` → `adb devices` 验证 | **★★★★★ 最高**：机型、系统、系统签名上下文与目标完全一致 | 最能真实复现 §9 桌面卡片/详情页/独立联网/异常态/重启恢复等验收项；LTE 版可脱离手机独立联网，契合项目核心目标 | 云主机与手表必须网络可达：同一路由 LAN，或经隧道（内网穿透）互通；手表需先升级到 Wear OS 6 / One UI 8 Watch；无线调试配对码/端口每次重连可能变化 |
| **B. 带 KVM 的持久化云主机 + 官方模拟器** | 申请开放嵌套虚拟化的实例，确认 `/dev/kvm` 存在、当前用户在 `kvm` 组、`emulator -accel-check` 通过；拉取 `system-images;android-36.1;android-wear-signed;x86_64` 建 AVD，磁盘/快照落持久目录 | **★★★☆☆ 中**：可跑官方 Wear OS 6.1 镜像，但非三星 One UI 8 Watch 原生环境 | 可重复快照/回滚，适合阶段 5–6 的部署与截屏取证；x86_64 镜像在 KVM 下原生执行 | 需平台侧开通嵌套虚拟化；规格建议 ≥4 vCPU / ≥8GB（官方建议 16GB RAM）/ ≥32GB 持久盘；镜像为 signed 无 root，系统应用替换可能受限；仍需确认实例不被自动回收、重启后可手动恢复（§8） |
| **C. Genymotion Cloud SaaS / PaaS** | 在 Genymotion 云端实例安装镜像并 ADB 连接 | **★☆☆☆☆ 不匹配** | 云端托管、ADB 隧道成熟 | 公开镜像矩阵仅覆盖 Android 手机 / 平板 / TV / Automotive，**无 Wear OS 系统镜像**；SaaS 现仅提供 arm64，x86 镜像已弃用维护；无法复现三星天气组件基线 |
| **D. Waydroid** | 在 Linux 宿主上以 LXC 容器跑 Android 镜像 | **★☆☆☆☆ 不可行** | 性能接近原生、开源 | 自带镜像为 LineageOS 派生的 **Android 13**，**无 Wear OS 6 镜像**；前置要求宿主内核启用 `binder`/`ashmem`（`CONFIG_ANDROID_BINDER_IPC`）、systemd、Wayland 会话；本机内核该配置未开启、`CapEff=0`、容器内无法加载模块，双重不满足 |
| **E. 其他（Android-x86 / 裸机 QEMU 虚拟机）** | 自行组装 Android 虚拟机 | **★☆☆☆☆ 不可行** | — | 同样依赖 KVM 或嵌套虚拟化；在本沙箱无 `/dev/kvm`、无模块权限的前提下无法启动 |

### 4.1 真机 ADB 接入要点（方案 A 落地步骤预研）

手表端（Samsung 官方指南）：

1. `Settings → About watch → Software`，连续点击 `Software version` 5 次，开启开发者模式。
2. 进入 `Developer options`，打开 `ADB debugging` 与 `Wireless debugging`；在弹出的网络授权中选择「始终允许此网络」。
3. `Wireless debugging → Pair new device`，记下配对 IP、配对端口与 6 位配对码；另在主页面记录连接 IP 与连接端口（配对与连接端口不同）。

主机端：

```bash
# 配对（输入手表上的 6 位配对码）
adb pair <watch-ip>:<pairing-port>
# 连接
adb connect <watch-ip>:<connect-port>
# 验证
adb devices
```

网络可达性补充：LTE 版手表可独立走蜂窝网络；若云主机无公网入站地址，需评估隧道方案（现有 `devtools` 目录已含 cloudflared，可作为隧道复用候选），保证手表与云主机之间 ADB 端口互通。

---

## 5. 对照 DEVELOPMENT.md §8 的持久化合规性核对

§8 硬性要求：虚拟机专用、磁盘与快照存持久化目录、关闭自动删除/回收、宿主重启后可手动恢复、关键节点打快照并登记 `docs/vm.md`。

- **持久盘落点**：`/home/user` 为 10TB 持久化盘，可作为 AVD 磁盘与快照目录；根分区 overlay 仅 9.7G，不得用于此用途。
- **实例生命周期风险（待向平台确认）**：当前实例为 `vefaas-...-sandbox` 容器，PID 1 为 `dumb-init`；沙箱是否会被平台自动回收、重启后能否手动恢复、快照是否随实例保留，**在本环境内无法证实**。即便后续开通 KVM，也必须先与平台确认实例保留策略满足 §8，再进入阶段 0 收尾。
- **快照策略预留**：一旦测试环境可用，按 §8 在「装原版后 / 首次改造成功 / 每次验收通过」三个节点打 `snap-YYYYMMDD-阶段` 快照并登记清单。

---

## 6. 推荐行动建议

1. **阶段 0 暂不能闭合**：当前沙箱不具备运行 Wear OS 模拟器的条件，`adb devices` 无法看到虚拟机；不要在本环境尝试下载镜像或强制 TCG 启动（浪费磁盘且必然失败）。
2. **并行推进不依赖模拟器的工序**：阶段 1（取件与基线）、阶段 2（逆向分析）、阶段 3（改造设计）、阶段 4（编译签名）可在当前云主机继续；阶段 5（部署）、阶段 6（视觉验收）等待测试环境。
3. **测试环境二选一申请**：
   - 优先落实**真机**：一台已升级 Wear OS 6 / One UI 8 Watch 的 Galaxy Watch 4 Classic（LTE），打通云主机到手表的 ADB 通道；
   - 若需模拟器回归环境，申请**带 KVM / 嵌套虚拟化的持久化云主机**，规格 ≥4 vCPU / ≥8GB RAM（建议 16GB）/ ≥32GB 持久盘，镜像选 `system-images;android-36.1;android-wear-signed;x86_64`。
4. **风险登记**：官方 Wear OS 6 模拟器为 signed 无 root 镜像；系统预装天气组件的替换/禁用在非 root 环境可能受限，最终系统级改造与独立联网验收应以真机为准。

---

## 7. 未决事项

| 项 | 状态 | 补记条件 |
| --- | --- | --- |
| Wear OS 6.1 x86_64 / arm64 镜像 zip 精确体积、AVD 落地体积 | 未实测（本轮约束不下载镜像） | 在 KVM 环境首次 `sdkmanager` 拉取后记录 zip 大小、`du -sh` 落地体积、实际下载源与镜像包名（§11） |
| 真机 ADB 通道延迟与稳定性 | 未实测 | 手表就位后记录 `adb pair/connect` 耗时、重连成功率、截屏时延 |
| 沙箱实例回收/恢复策略 | 未确认 | 向云平台核实：实例是否自动回收、重启后 `/home/user` 数据与快照是否保留、能否手动恢复 |
| signed 镜像对系统应用替换的限制程度 | 待评估 | 阶段 5 前在可用环境验证 `pm install -r` / 禁用系统组件的可行边界 |

---

## 8. 证据来源

### 8.1 本机实测输出（2026-12-04）

- 环境身份：`uname -a`、`hostname`、`/etc/os-release` → Ubuntu 22.04.5 LTS，内核 6.6.95.bck.4-rc6-amd64，主机名含 `sandbox`。
- CPU/内存：`nproc=2`；`/proc/cpuinfo` 无 `vmx`/`svm`；`free -h` 总 3.9Gi、无 swap；`swapon --show` 为空。
- KVM/权限：`ls /dev/kvm` 不存在；`CapEff: 0000000000000000`；PID 1 = `dumb-init`；cgroup `0::/`。
- 磁盘：`df -h / /home/user` → 根 overlay 9.7G 可用；`/home/user` 10T 持久盘。
- 工具版本：Emulator `Pkg.Revision=37.3.10`；adb `1.0.41`（platform-tools 37.0.3）。
- 加速检测：`emulator -accel-check` → 退出码 3，`KVM requires a CPU that supports vmx or svm`。
- 设备列表：`adb devices -l` → 空列表。
- 内核配置：`# CONFIG_ANDROID_BINDER_IPC is not set`；无 binder/ashmem 设备节点。
- 镜像包名：本机 `sdkmanager --list` 输出（见 §3.2 表格）。

### 8.2 外部来源链接

**官方文档**

- Configure hardware acceleration for the Android Emulator（Linux KVM 要求、vmx/svm 检查）：
  https://developer.android.google.cn/studio/run/emulator-acceleration.html
- Install Android Studio · Linux 系统要求（16GB RAM / 16GB 磁盘、CPU 虚拟化必需）：
  https://developer.android.com/studio/install.html
- Prepare for Wear OS 6（API 36.0 / Android 16 Baklava；signed 镜像无 root；模拟器设置）：
  https://developer.android.com/training/wearables/versions/6/setup
- Connect Galaxy Watch with Android Studio（无线 ADB：`adb pair` / `adb connect`）：
  https://developer.samsung.com/health/sensor/guide/connect-watch.html
- Connect Galaxy Watch to Android Studio over Wi-Fi（Samsung 官方博客，2024-04-30）：
  https://developer.samsung.com/sdp/blog/en/2024/04/30/connect-galaxy-watch-to-android-studio-over-wi-fi
- Debug Wear OS over Wi-Fi（Android 官方）：
  https://developer.android.google.cn/training/wearables/get-started/debug-wifi

**第三方基准 / 资料**

- simee-emu 0.1.0 文档 · Android on Linux without KVM（TCG 启动时间/内存基准，2026-11-26，4 vCPU Xeon / 8GiB，API 36 x86_64）：
  https://docs.rs/crate/simee-emu/0.1.0
- Genymotion · Which Android images are available（云侧镜像矩阵：手机/平板/TV/车载，无 Wear OS）：
  https://support.genymotion.com/hc/en-us/articles/9511224511901-Which-Android-images-are-available
- Waydroid 官网（LineageOS Android 13 容器镜像、binder 接口依赖）：
  https://waydro.id/
- Waydroid 安装前置（binder/ashmem 内核模块、systemd、Wayland）：
  https://shattered.io/waydroid-setup-guide/

---

## 9. 后台进程状态（2026-12-04 收尾记录）

- `adb fork-server server`（PID 2246，`-L tcp:5037`）在运行；当前无已连接设备（`adb devices` 为空）。按收尾要求保留，未强杀。
- 无 `emulator` / `qemu-system-*` 进程。
- 虚拟机锁：无（未创建/未持有虚拟机），任务板状态「虚拟机空闲」。
