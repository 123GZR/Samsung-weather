# 环境与工具链（阶段 0）

> 依据 DEVELOPMENT.md §0 / §10。记录云主机环境事实与工具链版本，保证可复现。

## 1. 执行环境（云主机）

| 项 | 值 |
| --- | --- |
| OS | Ubuntu 22.04（容器，内核 6.6.95.bck.4-rc6-amd64） |
| 架构 | x86_64 |
| CPU | 2 核 |
| 内存 | 约 3.9 GB（无 swap） |
| /dev/kvm | 无（无法硬件加速） |
| sudo | 免密可用 |
| 持久化盘 | /home/user（10TB 挂载，持久化） |
| 根分区 | /（overlay，约 9.7GB 可用，可能随容器重建丢失） |

## 2. 网络与账号

| 项 | 值 |
| --- | --- |
| 出网 | curl / wget 可用，GitHub SSH 已认证 |
| git 身份 | 123GZR <123GZR@users.noreply.github.com> |
| GitHub 远端 | git@github.com:123GZR/Samsung-weather.git（公开） |
| gh CLI | 已登录（账户 123GZR，SSH 协议，repo/workflow 权限） |

## 3. 凭据与数据源（§3）

| 项 | 值 |
| --- | --- |
| 本地凭据文件 | `local.properties`（chmod 600，已被 `.gitignore` 忽略；仅存 `qweather.api.key` / `qweather.api.host`） |
| CI 注入 | GitHub Actions Secrets：`QWEATHER_KEY`、`QWEATHER_HOST`（均已于 2026-12-04 注入） |
| 数据源接口 | 和风天气 QWeather：`/v7/weather/now`、`/v7/weather/24h`、`/v7/weather/7d`（location 佛山 101280800） |
| 联调现状 | 已用账号专属 Host 联调通过（三接口均 code 200）；旧公共域名 api/devapi.qweather.com 返回 403 invalid-host；详见 docs/data-source.md |

## 4. 工具链版本（构建线，2026-12-04 实测）

| 工具 | 版本 | 路径（仓库内） | 校验退出码 |
| --- | --- | --- | --- |
| JDK（java/javac） | Temurin 17.0.21.1+2 | `tools/jdk-17/bin/` | 0 |
| apktool | 2.12.1 | `tools/apktool/apktool` | 0 |
| jadx | 1.5.2 | `tools/jadx/bin/jadx` | 0 |
| adb（platform-tools） | 1.0.41 / 37.0.3 | `android-sdk/platform-tools/adb` | 0 |
| apksigner | 0.9 | `android-sdk/build-tools/36.1.0/apksigner` | 0 |
| aapt2 | 2.20-14042983 | `android-sdk/build-tools/36.1.0/aapt2` | 0 |
| zipalign | 上游无版本号 | `android-sdk/build-tools/36.1.0/zipalign` | 2（上游设计，见 toolchain.md §6.1） |

环境变量：`JAVA_HOME=tools/jdk-17`、`ANDROID_SDK_ROOT`/`ANDROID_HOME=android-sdk`，PATH 前置 JDK17/bin、platform-tools、build-tools/36.1.0、apktool、jadx/bin。复现：`bash scripts/setup-toolchain.sh install && source scripts/env-toolchain.sh && bash scripts/setup-toolchain.sh verify`。完整来源 URL 与归档 SHA-256 见 `docs/toolchain.md`。

## 5. 虚拟机（测试线判定，2026-12-04）

**结论：当前云主机沙箱内不可行**——无法用 Android/Wear OS 模拟器闭合阶段 0 验收标准（`adb devices` 看到虚拟机）。三条证据链：① 无 `/dev/kvm` 且 `CapEff=0`、CPU 未透出 `vmx/svm`，无法自行开通；② Emulator 37.3.10 对纯软件模拟（TCG/`-accel off`）标注 UNSUPPORTED，需未公开环境变量绕过，且外部基准显示 TCG 启动 API 36 镜像中位约 38 分钟、峰值内存 3.12GB，本机 2 核/3.9GB/无 swap 必然 OOM 或不可用；③ 低于官方最低规格（16GB RAM / 16GB 磁盘 + VT-x/AMD-V）。

推荐路径（优先级）：真机 Galaxy Watch 4 Classic（LTE）无线 ADB（★★★★★）> 带 KVM 的持久化云主机 + 官方 `system-images;android-36.1;android-wear-signed;x86_64`（★★★）。Genymotion Cloud、Waydroid 均无 Wear OS 6 镜像，不可用。完整证据链与外部来源见 `docs/vm-feasibility.md`。

影响：阶段 1–4（取件/逆向/设计/编译签名）可在当前云主机先行推进；阶段 5–6（部署/视觉验收）需等待可用测试环境。
