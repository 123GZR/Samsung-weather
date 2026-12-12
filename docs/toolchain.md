# 工具链版本清单（构建线）

> 对应 DEVELOPMENT.md §7（逆向与重编译规范）、§11（幂等脚本与版本记录要求）。
> 本文件由构建线维护；环境总览由文档线汇总进 `docs/env.md`，本文件不替代该汇总。
> 记录时间：2026-12-04，环境：云主机 Ubuntu 22.04.5 容器（x86_64）。

## 1. 用途与覆盖阶段

- **阶段 1 / 2**：apktool 反编译出 smali，jadx 出伪代码。
- **阶段 4**：apktool 重编译，zipalign 对齐，apksigner 自签名；aapt2 参与资源打包。
- JDK 17 为上述 Java 工具与 apksigner 提供运行时（含 javac）。

## 2. 环境基线（实测）

| 项目 | 实测值 |
| --- | --- |
| 操作系统 | Ubuntu 22.04.5 LTS (Jammy)，容器 |
| 架构 | x86_64 |
| CPU / 内存 | 2 核 / 约 3.9 GiB，无 swap，无 `/dev/kvm` |
| 持久化盘 | `/home/user`（10 TB）；根分区 `/` 为 overlay，约 9.7 GB，可能随容器重建丢失 |
| 安装落点 | 全部位于仓库内 `tools/`、`android-sdk/`（已在 `.gitignore` 忽略），不写入根分区 |

## 3. 工具清单（实测）

| 工具 | 版本号 | `command -v` 实测路径 | 验证命令 | 退出码 | 备注 |
| --- | --- | --- | --- | --- | --- |
| JDK（java） | Temurin 17.0.21.1+2（Hotspot，x86_64，JAVA_VERSION 17.0.21.1） | `/home/user/samsung-weather/tools/jdk-17/bin/java` | `java -version` | 0 | Eclipse Adoptium Temurin |
| javac | 17.0.21.1 | `/home/user/samsung-weather/tools/jdk-17/bin/javac` | `javac -version` | 0 | 随 JDK 安装 |
| apktool | 2.12.1 | `/home/user/samsung-weather/tools/apktool/apktool` | `apktool -version` | 0 | jar + wrapper 脚本 |
| jadx | 1.5.2 | `/home/user/samsung-weather/tools/jadx/bin/jadx` | `jadx --version` | 0 | 预编译 release |
| adb（platform-tools） | 1.0.41（37.0.3-16887417） | `/home/user/samsung-weather/android-sdk/platform-tools/adb` | `adb version` | 0 | — |
| apksigner | 0.9 | `/home/user/samsung-weather/android-sdk/build-tools/36.1.0/apksigner` | `apksigner version` | 0 | 调用 PATH 中的 java |
| aapt2 | 2.20-14042983 | `/home/user/samsung-weather/android-sdk/build-tools/36.1.0/aapt2` | `aapt2 version` | 0 | ELF x86-64 |
| zipalign | 上游不提供版本号（无 `--version`） | `/home/user/samsung-weather/android-sdk/build-tools/36.1.0/zipalign` | `zipalign`（打印用法） | 2 | 退出码 2 为 AOSP 上游设计，详见 §6.1 |

## 4. 环境变量

安装脚本生成可 source 的环境文件：`scripts/env-toolchain.sh`（路径由脚本位置推导，仓库迁移后无需手工修改）。

| 变量 | 值 | 说明 |
| --- | --- | --- |
| `JAVA_HOME` | `/home/user/samsung-weather/tools/jdk-17` | JDK 17 根目录 |
| `ANDROID_SDK_ROOT` | `/home/user/samsung-weather/android-sdk` | Android SDK 根目录 |
| `ANDROID_HOME` | 同 `ANDROID_SDK_ROOT` | 兼容旧工具的同名变量 |

PATH 追加项（按顺序前置）：

1. `$JAVA_HOME/bin`
2. `$ANDROID_SDK_ROOT/platform-tools`
3. `$ANDROID_SDK_ROOT/build-tools/36.1.0`
4. `$PROJECT_ROOT/tools/apktool`
5. `$PROJECT_ROOT/tools/jadx/bin`

## 5. 目录布局

```
samsung-weather/
├─ scripts/
│  ├─ setup-toolchain.sh      # 幂等安装脚本（可重复执行）
│  └─ env-toolchain.sh        # 环境变量文件（脚本生成，source 导入）
├─ tools/                      # gitignore：本地工具链，不入库
│  ├─ jdk-17/                  # Temurin JDK 17
│  ├─ apktool/                 # apktool.jar + wrapper
│  ├─ jadx/                    # jadx 预编译包（bin/、lib/）
│  └─ .cache/                  # 下载归档缓存（幂等复跑时跳过下载）
└─ android-sdk/                # gitignore：Android SDK，不入库
   ├─ platform-tools/          # adb 等
   └─ build-tools/36.1.0/      # zipalign / apksigner / aapt2
```

build-tools 选 36.1.0，与目标系统 Wear OS 6（API 36）基线对齐。

## 6. 已知问题与备注

### 6.1 zipalign 退出码说明（如实记录）

- zipalign 上游 AOSP 实现**没有** `--version` / 版本参数；不带参数（含 `-h`、`--help`、`-c` 无参）打印 usage 时固定退出码 **2**，这是上游设计行为，不是安装失败。
- 实测：命令可解析、帮助信息正常输出；真正的对齐与校验命令（`zipalign <align> infile.zip outfile.zip`、`zipalign -c <align> infile.zip`）在后续阶段按 DEVELOPMENT.md §4 使用。
- 因此校验判定：zipalign 能解析到命令并输出帮助即视为就绪；退出码 2 已在上表如实标注，未谎报为 0。

### 6.2 系统预装 Java 11 共存

- 容器原已预装 OpenJDK 11 JRE（`/usr/bin/java`，无 javac），未卸载；工具链 PATH 前置 JDK 17/bin，`java -version` 实测解析到 17.0.21.1。
- 不要把系统 java 11 当作构建运行时；脚本内优先使用 `$JAVA_HOME/bin/java`。

### 6.3 边界说明

- 未通过 apt 安装任何包；JDK 以解压归档方式落在 `/home/user` 持久化盘。
- 未创建或推送任何 GitHub 远端。
- 未触碰 `docs/env.md`（文档线汇总）与测试线负责的虚拟机可行性文档。

## 7. 复现步骤（新容器 / 断点恢复）

```bash
# 1. 进入仓库
cd /home/user/samsung-weather

# 2. 幂等安装（已就绪组件自动跳过；可反复执行）
bash scripts/setup-toolchain.sh install

# 2b. 可选：指定镜像偏好（默认 auto：官方优先，失败逐级回退）
#     MIRROR=tuna bash scripts/setup-toolchain.sh install

# 3. 导入环境变量到当前 shell
source scripts/env-toolchain.sh

# 4. 单独复跑校验
bash scripts/setup-toolchain.sh verify
```

## 8. 安装来源、镜像链与归档校验

### 8.1 实际使用源记录（本机实测）

| 组件 | 锁定版本 | 实际使用源 | 是否走镜像（镜像名） | 来源 URL | SHA-256 |
| --- | --- | --- | --- | --- | --- |
| Temurin JDK | 17.0.21.1+2 | official（GitHub Adoptium Release） | 否 | https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_x64_linux_hotspot_17.0.21.1_2.tar.gz | `0b0ac5eab6db6abaec68c9913bcddb31321e5da411c45073d520d9c125e6f7b4` |
| apktool | 2.12.1 | official（GitHub Release） | 否 | https://github.com/iBotPeaches/Apktool/releases/download/v2.12.1/apktool_2.12.1.jar | `66cf4524a4a45a7f56567d08b2c9b6ec237bcdd78cee69fd4a59c8a0243aeafa` |
| jadx | 1.5.2 | official（GitHub Release） | 否 | https://github.com/skylot/jadx/releases/download/v1.5.2/jadx-1.5.2.zip | `5a8b480839c9c61527895d81d5572182279d973abe112047417f237df958a3aa` |
| platform-tools | 37.0.3（adb 1.0.41） | official（dl.google.com） | 否 | https://dl.google.com/android/repository/platform-tools-latest-linux.zip | `214548146cadb2ca3508143d8a1d4be4c59de5bb837253e3ede89ed74cf450d1` |
| build-tools | 36.1.0 | official（dl.google.com） | 否 | https://dl.google.com/android/repository/build-tools_r36.1_linux.zip | `a7b5889e4a79fcf3b0976bef40d401f4240fb1eed891d9d91169da1111e11d78` |

> 来源记录同时落盘在 `tools/.cache/.source-record.tsv`（组件 / 源标签 / URL / 哈希 / 日期），由脚本在下载或补档时写入。

### 8.2 镜像回退链（脚本内置，§11「下载与镜像源（强制）」）

国内镜像优先；国内镜像超时、限速、被墙或返回异常时，按下列类别链逐级切换；全部国内镜像不可用才回退官方源，仍失败才退出阻塞并附已尝试源清单。下载后一律校验 SHA-256，哈希不一致的文件丢弃并换下一个源。

| 类别 | 官方源（兜底） | 国内镜像优先顺序 |
| --- | --- | --- |
| GitHub Release（apktool、jadx） | github.com | ghfast.top → gh-proxy.com → kkgithub.com |
| JDK（Temurin） | github.com/adoptium | 清华 tuna → 华为 huawei |
| Android SDK / build-tools | dl.google.com | 腾讯 tencent → 东软 neusoft |

### 8.3 MIRROR 参数取值

- `MIRROR=cn`（默认）：国内镜像优先，官方源兜底。
- `MIRROR=auto`：官方优先，其后按上表默认镜像顺序回退（兼容旧行为）。
- `MIRROR=official`：仅用官方源，不回退镜像。
- `MIRROR=tuna | aliyun | ustc | tencent | huawei`：官方优先，指定镜像在该类别镜像链中前置；该类别无适用镜像时退回默认顺序。
- 示例：`MIRROR=tuna bash scripts/setup-toolchain.sh install`、`MIRROR=cn bash scripts/setup-toolchain.sh install`
- 非法取值脚本直接报错退出，并列出可选值。

### 8.4 镜像可达性与字节一致性（本机实测，2026-12-04）

| 镜像 | 类别 | 本机可达性 | 字节一致性核验 |
| --- | --- | --- | --- |
| ghfast.top | GitHub 代理 | 可达 | apktool jar 下载后 SHA-256 与锁定值一致 ✓ |
| gh-proxy.com | GitHub 代理 | 可达 | 链中备选，未单独下载核验 |
| kkgithub.com | GitHub 代理 | 不可达（连接超时） | 保留在链中，失败后自动跳过 |
| 清华 `mirrors.tuna.tsinghua.edu.cn` | JDK | 可达 | 文件大小与官方归档一致（193,630,735 字节） |
| 华为 `mirrors.huaweicloud.com` | JDK | 可达 | 链中备选 |
| 腾讯 `mirrors.cloud.tencent.com` | Android SDK | 可达 | platform-tools zip 下载后 SHA-256 与锁定值一致 ✓ |
| 东软 `mirrors.neusoft.edu.cn` | Android SDK | 不可达（连接超时） | 保留在链中，失败后自动跳过 |

### 8.5 版本锁定说明

镜像只解决「拿得到」，不降低正确性要求：JDK 17.0.21.1+2、apktool 2.12.1、jadx 1.5.2、platform-tools 37.0.3、build-tools 36.1.0 为锁定版本；镜像若提供其他版本，脚本仍只接受上表哈希对应的归档，不跟随新版。

## 9. 验证记录

- 2026-12-04：工具链安装完成；`install` / `verify` 多轮复跑，均跳过下载、校验通过、退出码 0；脚本幂等性已确认。
- 退出码 0 的命令：`java -version`、`javac -version`、`apktool -version`、`jadx --version`、`adb version`、`apksigner version`、`aapt2 version`。
- `zipalign`：帮助信息正常输出，退出码 2（原因见 §6.1）。
- 镜像链：脚本内置「官方优先 → 逐级回退 → SHA-256 校验」；已实测 ghfast.top（apktool）与腾讯镜像（platform-tools）下载字节与锁定哈希一致。
- 安装占用：`tools/` 约 957 MiB，`android-sdk/` 约 172 MiB，均位于 `/home/user` 持久化盘。
