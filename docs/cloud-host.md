# 云主机使用规范（磁盘 / 缓存 / 环境 / 安装）

> 适用范围：所有在云主机（Linux 容器，Ubuntu 22.04）上进行的开发、构建、下载与文档操作。
> 与其他文档的分工：本文只规定「云主机怎么用」。工具链版本见 `docs/env.md` §4，安装脚本细节见 `docs/toolchain.md` §7–§8，虚拟机操作见 `docs/vm.md`，总流程与断点规则见 `DEVELOPMENT.md`。本文不重复上述内容，只补充云主机特有的磁盘、缓存、会话与文档主副本规则。

---

## 1. 磁盘分层：先分清什么会丢

| 路径 | 介质 | 重启后 | 用途 |
| --- | --- | --- | --- |
| `/` | overlay，约 9.8 GB | **清空** | 系统与 apt 安装的软件，不放项目数据 |
| `/tmp` | overlay | **清空** | 临时文件 |
| `/tmp/user` | ext4 真实块设备，约 9.8 GB | **清空** | 构建缓存、临时解包、AVD 运行实例 |
| `/home/user` | hpvs_fs，10 TB | **保留** | 代码、文档、工具链、快照、APK 产物 |
| `/sandboxdata/*` | hpvs_fs | 保留 | 平台数据，项目不写入 |
| `/runtime/*` | overlay | **清空** | 平台运行时，不手工写入 |

三条硬结论：

1. **要留的东西只能放 `/home/user`**，其他位置重启即失。
2. **缓存、中间产物、日志只能放 `/tmp` 或 `/tmp/user`**，不得堆在 `/home/user`。
3. **AVD 运行实例只能放 `/tmp/user`**，放 `/home/user` 会因文件系统不支持 QEMU 镜像锁而启动失败（见 `docs/vm.md` §4）。

---

## 2. 缓存策略：三类资产分开处理

| 类别 | 判定 | 存放位置 | 例子 |
| --- | --- | --- | --- |
| 可弃缓存 | 丢了能自动重建 | `/tmp/user` | Gradle 依赖与构建缓存、pip / npm 缓存、解包中间件、临时日志 |
| 重建成本高的资产 | 丢了要重新下载或重做 | `/home/user` | 工具链二进制、`tools/.cache/` 下载归档、APK 产物、虚拟机快照、文档 |
| 运行态 | 运行中必须有，关机即弃 | `/tmp/user` | AVD 实例、QEMU 临时盘、adb 临时输出 |

环境变量基线（写入 `~/.bashrc`，登录即生效）：

```bash
export CLOUD_TMP=/tmp/user/tmp
export TMPDIR="$CLOUD_TMP"
export XDG_CACHE_HOME=/tmp/user/cache
export PIP_CACHE_DIR=/tmp/user/pip-cache
export npm_config_cache=/tmp/user/npm-cache
export GRADLE_USER_HOME=/tmp/user/gradle-home
mkdir -p "$TMPDIR" "$XDG_CACHE_HOME" "$PIP_CACHE_DIR" "$npm_config_cache" "$GRADLE_USER_HOME"
```

规则：

- 新建脚本若产生临时文件，一律用 `$TMPDIR`，不写死 `/tmp`，更不写 `$HOME`。
- `/tmp/user` 只有 9.8 GB，且与 AVD 共用。剩余空间低于 1 GB 时先清理再构建，清理顺序：`/tmp/user/tmp` → Gradle/pip/npm 缓存 → 旧解包目录。
- 禁止把 `build/`、`work/`、`reverse/` 迁到持久盘之外的临时盘后忘记回拷；需要留档的产物必须落到仓库 `build/`（该目录已 gitignore）。
- 历史遗留的 `~/.gradle`、`~/.cache` 不强制迁移；新任务按上表执行，空闲时再清理。

---

## 3. 开发环境管理

- **版本单一事实来源**：工具链版本只写在 `docs/env.md` §4；任何升级先改该表，再改脚本锁定值，最后跑校验。禁止在会话里临时换版本。
- **安装位置**：
  - 项目锁定工具链：仓库内 `tools/`、`android-sdk/`（均 gitignore），由 `scripts/setup-toolchain.sh` 幂等安装。
  - 通用环境：`/home/user/devtools/`（JDK17、Gradle、Flutter 等），供非本项目任务使用，两者互不覆盖。
- **环境变量注入**：一律 `source scripts/env-toolchain.sh`，不在命令行手动 `export` 一堆路径；每个 agent 用独立 shell，不假设别的会话已经 export。
- **禁止污染系统环境**：不用 `sudo pip install` 装 Python 包（用 venv 或 `pip install --user`）；不改系统默认 `java`（用 `JAVA_HOME` 切换）；不在 `/` 或 `/opt` 下建项目目录。
- **升级与回滚**：升级 = 改 `docs/env.md` + 脚本版本号 + 重跑 `verify` + 在 `docs/CHANGELOG.md` 记一条；回滚 = 恢复锁定版本后重跑 `verify`，不手工删改已安装文件。
- **新增依赖**：先确认是否真的需要；能用系统自带或仓库内已有工具就不装。装完记录来源、版本、SHA-256 到 `docs/toolchain.md`。

---

## 4. 安装与镜像：默认国内源

总策略见 `DEVELOPMENT.md` §11（含各类别镜像对照表与回退顺序）。本节只规定云主机上的落地配置。

**默认顺序：国内镜像优先 → 官方源兜底。** 国内源超时、限速、返回异常时自动切下一个国内源，全部不可用才回官方源；版本锁定与 SHA-256 校验不因换源而放松。

### 4.1 一次性配置（镜像重建后需重做）

```bash
# apt：阿里云（也可换清华 / 中科大）
sudo sed -i 's|http://archive.ubuntu.com/ubuntu/|https://mirrors.aliyun.com/ubuntu/|g; \
             s|http://security.ubuntu.com/ubuntu/|https://mirrors.aliyun.com/ubuntu/|g' /etc/apt/sources.list
sudo apt-get update

# pip：清华
python3 -m pip config set global.index-url https://pypi.tuna.tsinghua.edu.cn/simple
python3 -m pip config set global.trusted-host pypi.tuna.tsinghua.edu.cn

# Maven / Gradle：阿里云（init 脚本跟随 GRADLE_USER_HOME）
mkdir -p "$GRADLE_USER_HOME/init.d"
cat > "$GRADLE_USER_HOME/init.d/aliyun.gradle" <<'EOF'
allprojects {
  repositories {
    maven { url 'https://maven.aliyun.com/repository/public' }
    maven { url 'https://maven.aliyun.com/repository/google' }
    google()
    mavenCentral()
  }
}
EOF

# Go：goproxy.cn（当前环境已预设，重装后补）
go env -w GOPROXY=https://goproxy.cn,direct
```

npm 已默认 `registry.npmmirror.com`，用 `npm config get registry` 确认即可，不重复配置。

### 4.2 代理与镜像的关系

云主机注入了 `HTTP(S)_PROXY`，而 `NO_PROXY` 已包含 github、pypi、npm 等，但**没有包含国内镜像域名**。国内镜像走代理反而更慢，建议追加：

```bash
export NO_PROXY="$NO_PROXY,mirrors.aliyun.com,mirrors.tuna.tsinghua.edu.cn,mirrors.ustc.edu.cn,mirrors.cloud.tencent.com,repo.huaweicloud.com,maven.aliyun.com"
export no_proxy="$NO_PROXY"
```

### 4.3 安装纪律

- 任何下载都必须校验 SHA-256；哈希不符丢弃重下，不将就使用。
- 镜像只解决「拿得到」，不降低版本要求：镜像给的是新版也不得改锁定版本。
- 禁止 `curl ... | bash` 这类未校验安装；先下载、校验、再执行。
- 全部源都失败才允许上报阻塞，并附已尝试的源清单与错误日志（写入 `/tmp/user/logs/`，需要留档再转 `docs/`）。

---

## 5. 资源约束与并发纪律

实测规格：2 vCPU / 3.9 GB 内存 / 无 swap / 根分区与 `/tmp/user` 各约 9.8 GB。

- **重任务串行**：Gradle 全量构建、apktool 批量重编译、QEMU 虚拟机运行，三者同一时刻只跑一个。
- **虚拟机运行期间不做全量构建**：QEMU 常驻 1.9–2.9 GB，叠加构建极易 OOM（无 swap，直接被杀）。
- 构建前先看水位：`free -h`、`df -h /tmp/user`；不足时先降并行（`--max-workers=2`）或清理缓存。
- 大日志、大中间件写 `/tmp/user`，并在任务结束时删除；证据类日志才转存仓库。
- 2 核环境下不要用 `make -j`、`gradle --parallel` 的默认全核并行。

---

## 6. 会话、重启与长任务

重启后 `/`、`/tmp`、`/tmp/user`、`/runtime` 全部清空，`/home/user` 保留。每次重启按顺序做：

1. `cd /home/user/samsung-weather && git status`：确认没有未提交改动，有则先提交或记录。
2. 重建缓存目录（§2 的 `mkdir -p`）。
3. `source scripts/env-toolchain.sh && bash scripts/setup-toolchain.sh verify`：确认工具链仍可用。
4. 需要测试时按 `docs/vm.md` §5.2 恢复 AVD（`/tmp/user` 已清空，必须从快照恢复）。
5. 读 `docs/CHANGELOG.md` 最后一条与 `git log -3`，确认从哪个断点继续。

长任务：

- 用 `nohup ... > /tmp/user/logs/<任务>.log 2>&1 &` 放后台，日志落临时盘；需要作为证据的日志结束后转存 `docs/evidence/`。
- 长任务期间不要切换环境或重启容器；中断后先查日志尾部再决定重跑，不盲目重来。

---

## 7. 文档主副本与同步（硬性）

**主副本在云主机**：`/home/user/samsung-weather`。GitHub 是异地持久备份，本地 `D:\Samsung-weather` 只是镜像备份。

- **读**：先读云主机文档；云主机不可用时才读本地镜像，且恢复后以云主机为准。
- **写**：只在云主机修改；改完提交并推送 GitHub（断点），再同步到本地。禁止只改本地不回写。
- **同步通道**：
  - 主通道：GitHub（`git pull` / `git push`），跨机器、可追溯。
  - 备用通道：打包 `tar.gz` + 文件传输链接，传输前后核对 SHA-256，清单落 `docs/`。
- **冲突处理**：以云主机 + 最新 commit 为准；本地与云主机不一致时，本地直接覆盖，不做反向合并。
- **历史版本**：本地旧规范不覆盖主文档，统一归档到 `docs/local-md-YYYYMMDD/`，附来源、时间、SHA-256 与「与主文档关系」说明。
- **本地目录**：保持与仓库同构（`DEVELOPMENT.md`、`README.md`、`docs/`），便于整目录比对，不建平行命名。

---

## 8. 禁止事项

- 把代码、文档、工具链、快照放在 `/tmp`、`/tmp/user` 或 `/runtime`。
- 把 AVD 实例放 `/home/user`（QEMU 锁失败）。
- 在持久盘堆积缓存、临时解包、重复日志。
- 用系统 Python 装包、改系统默认 JDK、在 `/` 下建目录。
- 在本机（Windows）跑虚拟机、模拟器或测试；本机只做备份与编译产物落地。
- 手工改云主机文档后不提交、不推送。
- 未校验哈希就安装下载物，或因镜像版本不同擅自改锁定版本。

---

## 9. 快速检查清单

开工前：

- [ ] `df -h /tmp/user` 剩余 ≥ 1 GB
- [ ] `free -h` 可用内存 ≥ 1 GB（要跑虚拟机则 ≥ 3 GB）
- [ ] `source scripts/env-toolchain.sh` 已执行
- [ ] `git status` 干净或改动已知

收尾时：

- [ ] 产物在 `build/`，日志证据在 `docs/evidence/`，临时文件已清理
- [ ] `docs/CHANGELOG.md` 已记录本轮改动与验证结果
- [ ] 已 commit + push（checkpoint）
- [ ] 云主机 → 本地镜像已同步，哈希一致
