# 虚拟机运行规范（Wear OS 3 模拟器 · TCG）

> 本文件是云电脑上测试虚拟机的**唯一权威操作规范**。任何 agent、任何人要启动、关机、装包、截屏、存快照，都以本文件为准；与旧文档冲突时以本文件为准。
> 生效日期：2026-12-06（UTC+8）｜对应 DEVELOPMENT.md §8 持久化硬性要求

---

## 0. 四条铁律

1. **只在云电脑跑**，本地电脑不装虚拟机、不装模拟器。本地只负责编译产物落地。
2. **只用本文三个脚本**操作虚拟机，不手敲 `emulator` / `qemu` 长命令。
3. **AVD 运行态必须在 `/tmp/user`**，绝不能放 `/home/user`（该文件系统不支持 QEMU 镜像锁，启动即失败）。
4. **重启必恢复、改前先快照**：容器重启后 `/tmp/user` 会被清空，必须先跑 `avd-restore.sh`；任何装包或改配置之前先存快照。

---

## 1. 定位与边界

| 用途 | 适合 | 不适合 |
| --- | --- | --- |
| 冒烟验证：改造包能否安装、能否拉起、能否联网取数 | ✅ | — |
| 视觉取证：截屏、逐项比对关键字段 | ✅（宿主侧抓帧 78 ms/张） | — |
| 回归：每次改动后跑固定检查项 | ✅ | — |
| 流畅度、动画、功耗、LTE / 蓝牙等硬件行为 | — | ❌ 纯软件模拟，无参考价值 |
| One UI 8 Watch 外观、系统预装组件替换 | — | ❌ 通用镜像无三星框架与系统签名 |

真机（Galaxy Watch 4 Classic LTE，无线 ADB）负责最终外观与系统级验收；模拟器只负责"能跑通"这一层。

---

## 2. 环境事实（已实测，不要重复排查）

| 项 | 实测值 |
| --- | --- |
| 虚拟化 | **无 KVM**：`/dev/kvm` 不存在，`/proc/cpuinfo` 无 `vmx/svm`，`CapEff=0`，环境内不可开通 |
| 运行模式 | QEMU **TCG 软件模拟**（Emulator 37.3.10，`-accel off` + `ANDROID_I_WANT_MY_TCG=yes`） |
| 规格 | 2 vCPU / 3.9GB RAM / 无 swap；AVD 分配 1536MB |
| 镜像 | `system-images;android-30;android-wear;x86`（Wear OS 3 / Android 11） |
| 设备形态 | `wear_round_400`，400×400 圆屏，320dpi（`hw.lcd.circular=yes`） |
| 冷启动耗时 | **约 195 秒**到 `sys.boot_completed=1` |
| 装包耗时 | 28MB APK 约 **3 分 16 秒** |
| 截屏耗时 | 宿主侧 `adb emu screenrecord screenshot` **78 ms/张**；旧 `exec-out screencap` 分钟级（详见 §5.5） |
| 资源占用 | QEMU 常驻 1.9–2.9GB，宿主约 1 核跑满 |

---

## 3. 路径规范

| 路径 | 角色 | 生命周期 |
| --- | --- | --- |
| `/home/user/devtools/android-sdk` | SDK、Emulator、platform-tools、系统镜像 | 持久 |
| `/home/user/vmdisk` | **快照仓库 + 脚本部署副本** | 持久 |
| `/tmp/user/avd/wearos3` | AVD 运行实例 | **容器重启即清空** |
| `/tmp/user/avd-home` | `ANDROID_AVD_HOME`（AVD 索引） | **容器重启即清空** |

脚本源码在仓库 `scripts/vm/`，部署副本在 `/home/user/vmdisk/`。改脚本必须两边同步，只改一处视为未生效。

---

## 4. 文件系统约束（关键坑，先读这段）

`/home/user` 挂的是 `hpvs_fs`（FUSE 类），QEMU 对 `userdata` 镜像取写锁会直接失败：

```text
qemu-system-x86_64-headless: Failed to get "write" lock
```

`/tmp/user` 是 ext2/3 真实块设备，同一份 AVD 原样搬过去即可正常启动。所以在本环境里"放持久盘更保险"的直觉**不成立**：**持久靠快照，运行靠 /tmp**。

---

## 5. 标准操作流程

### 5.1 冷启动（AVD 已在 /tmp/user 时）

```bash
setsid nohup /home/user/vmdisk/start-emu.sh > /tmp/user/emu.log 2>&1 &
# 等待约 3 分钟，判据见 §6
```

脚本已固定参数：`-no-window -no-audio -no-boot-anim -no-snapshot -accel off -gpu swiftshader_indirect -memory 1536 -cores 2`。

**不要调大 `-memory`**：宿主只有 3.9GB 且无 swap，超过 1536MB 会把宿主机拖进 OOM。

### 5.2 容器重启后恢复（每次重启后的第一条命令）

```bash
/home/user/vmdisk/avd-restore.sh
```

流程：解压 `wearos3-latest.tar.gz` → 重建 AVD 索引 → `fallocate -d` 打洞（否则 userdata 实占 6.5G）→ 自动调 `start-emu.sh`。

判断是否需要恢复：`ls /tmp/user/avd/wearos3` 不存在即已被清空。**2026-12-06 22:11 已实测：容器重启确实清空该目录，快照完好。**

### 5.3 关机与存快照（一轮改动结束时）

```bash
adb emu kill                                              # 优雅关机，1–2 分钟
while pgrep -x qemu-system-x86 >/dev/null; do sleep 5; done
/home/user/vmdisk/avd-save.sh "mod.4已验"                  # 生成 wearos3-<时间>-<标签>.tar.gz
```

- **必须关机后再存**：运行中保存 tar 会报 `file changed as we read it`，快照可能不一致。
- 单份约 359MB，`wearos3-latest.tar.gz` 自动指向最新一份。

### 5.4 回滚到指定快照

```bash
/home/user/vmdisk/avd-restore.sh /home/user/vmdisk/wearos3-20261206-0031-干净关机.tar.gz
```

恢复会先把现有运行目录挪成 `wearos3.bak`，成功后才删除；失败可手动改回。

### 5.5 装包与验收

```bash
export PATH=/home/user/devtools/android-sdk/platform-tools:$PATH
adb install -r -t build/Weather-1.1.30.60-mod.N.apk       # 约 3 分钟，务必加 timeout
adb shell am start -n com.samsung.android.watch.weather/.WeatherActivity
```

#### 截屏：优先宿主侧抓帧（2026-12-06 实测，取代 `adb exec-out screencap`）

```bash
mkdir -p /tmp/user/shots
adb emu screenrecord screenshot /tmp/user/shots/shot.png   # 宿主帧缓冲直出 PNG，实测 78 ms
```

| 方案 | 命令 | 实测耗时（TCG，400×400，-no-window + swiftshader） | 结论 |
| --- | --- | --- | --- |
| **A. 宿主侧抓帧** | `adb emu screenrecord screenshot <宿主路径>` | **78 ms** | **首选**，比旧方案快约 3 个数量级；`-no-window` 下可用，无报错 |
| B. guest 落盘 + pull | `adb shell screencap -p /sdcard/b.png`（3990 ms）+ `adb pull`（97 ms） | 约 4.1 s | 备选；落盘后可并行做别的 adb 操作，仅最后 pull |
| C. 旧 `exec-out` | `adb exec-out screencap -p > shot.png` | 分钟级（host 侧管道阻塞） | 弃用 |
| D. 录屏抽帧 | `adb emu screenrecord start --time-limit 3 /tmp/x.webm` | 仅需过程证据时用 | 非默认 |

注意：
- 路径是**宿主路径**（模拟器进程可写目录，如 `/tmp/user/shots`），不是 guest 的 `/sdcard`；目录要先 `mkdir -p`。
- 黑屏多为充电屏/息屏，先 `adb shell "dumpsys battery unplug; dumpsys battery set level 65"` + `input keyevent KEYCODE_WAKEUP` 再截。
- **数量控制**：全链路只截 3 张关键证据（空态、取数成功主页面、重启恢复），其余用 logcat / dumpsys 文本取证，不逐屏截。

---

## 6. 状态判据（什么算"起来了"）

| 阶段 | 判据 | 正常值 |
| --- | --- | --- |
| QEMU 已起 | `pgrep -x qemu-system-x86` | 1 个进程 |
| adb 可见 | `adb devices` | `emulator-5554  device`（`offline` 表示仍在启动） |
| 系统就绪 | `adb shell getprop sys.boot_completed` | `1`（约 195 秒） |
| 应用已装 | `adb shell pm list packages \| grep watch.weather` | 有输出 |
| 应用在前台 | `adb shell dumpsys window \| grep mCurrentFocus` | 含 `watch.weather` |

`adb devices` 为空但 QEMU 还在：多为启动中，等 2–3 分钟再判；QEMU 进程已退：看 `/tmp/user/emu.log` 或 `/home/user/vmdisk/restore-after-reboot.log` 末 30 行。

---

## 7. adb 使用纪律

1. **一条命令一个 `timeout`**：`timeout 60 adb shell ...`，禁止裸跑，TCG 下单条命令可能挂几分钟。
2. **串行使用**：同一时刻只允许一个 agent 持有虚拟机（对齐 DEVELOPMENT.md §8），装包、截屏、重启不得并发。
3. **先解充电锁再取前台**：模拟器默认停在充电屏，执行
   `adb shell "dumpsys battery unplug; dumpsys battery set level 65"`。
4. **屏蔽 ANR 弹窗**：首启常见"Process system isn't responding"，执行
   `adb shell settings put global hide_error_dialogs 1`，并把 GMS 消息类应用 `am force-stop`。
5. **截屏用宿主侧抓帧**：`adb emu screenrecord screenshot <宿主路径>`，78 ms/张；仅当该命令不可用时回退 guest `screencap` 落盘 + `adb pull`（约 4 s）。
6. **触发改造逻辑**：`ModReceiver` 是 `exported=false`，普通 `adb shell am broadcast` 会被拒（`Permission Denial: ... is not exported`）。改 `adb root` 后再广播，或用 `adb install -r` 触发 `MY_PACKAGE_REPLACED`。
7. **权限边界**：授予定位权限后，官方 WorkManager 前台任务会在通用镜像上报 `Invalid notification (no valid small icon)` 崩溃（缺三星框架通知图标）；模拟器验收请拒绝定位权限，结论标「待真机」。

---

## 8. 快照规范与清单

命名：`wearos3-<yyyymmdd-hhmm>-<标签>.tar.gz`，标签用中文短语（`原版已装`、`mod.3已验`、`干净关机`）。

必打节点：① 装完原版组件后；② 首次改造包跑通后；③ 每次验收通过后。

| 快照文件 | 时间 | 内容 |
| --- | --- | --- |
| `wearos3-20261206-0025-原型-已装mod.3.tar.gz` | 2026-12-06 00:25 | 首次跑通，运行中保存，仅作参考 |
| `wearos3-20261206-0031-干净关机.tar.gz` | 2026-12-06 00:31 | 干净关机快照，含 mod.3 已安装，恢复后实测可启动 |
| `wearos3-20261207-0020-mod.5已验.tar.gz` | 2026-12-07 00:20 | mod.5 已装并全链路验收通过（zh-CN、佛山 25°、逐时/断网/重启均验证），干净关机 |
| `wearos3-20261211-0035-mod.7已验.tar.gz` | 2026-12-11 00:35 | mod.7 已装（mod.6 去蓝牙门禁 + mod.7 修前台空通知崩溃），主页面/添加流程/落库链已验，数据已恢复，干净关机 |
| `wearos3-20261213-0010-mod.9已验.tar.gz` | 2026-12-13 00:10 | mod.9 已装（详情页「设置」去蓝牙门禁），主页/详情/设置/返回/重启已验 |
| `wearos3-20261213-0042-mod.9已验-探针后.tar.gz` | 2026-12-13 00:42 | **当前基线**：对照探针实验后重装发布包 mod.9，机上为发布包，干净关机 |

保留最近 5 份，删除时用 `rm` 指明具体文件名，禁止通配批量删。

---

## 9. 故障速查

| 症状 | 原因 | 处理 |
| --- | --- | --- |
| 启动立即退出，日志 `Failed to get "write"/"resize" lock` | AVD 放在了 `/home/user` | 放回 `/tmp/user`，用 `avd-restore.sh` |
| 报 `Software CPU emulation (-accel off) is not supported` | 缺 `ANDROID_I_WANT_MY_TCG=yes` | 用 `start-emu.sh`，不要手敲命令 |
| 卡在 `ChargingActivity` 充电屏 | 电池状态为充电中 | `dumpsys battery unplug` + 设电量 |
| 反复弹 "Process system isn't responding" | TCG 太慢触发 ANR | `settings put global hide_error_dialogs 1`，等 dexopt 跑完 |
| `/tmp/user` 只剩几十 M、AVD 消失 | 容器重启清空 | `avd-restore.sh` |
| 恢复后剩余空间骤降约 6G | gzip 丢稀疏，userdata 实占 | `fallocate -d /tmp/user/avd/wearos3/*.img` |
| `adb devices` 为空 | adb server 未起或仍在启动 | `adb start-server`；等 2–3 分钟 |
| `sdkmanager` 报 JDK 版本低 | 默认 java 是 11 | `export JAVA_HOME=/home/user/devtools/jdk17` |

---

## 10. 脚本清单

| 脚本 | 作用 | 参数 |
| --- | --- | --- |
| `scripts/vm/start-emu.sh` | 启动（校验 AVD 存在、强制 TCG） | 无 |
| `scripts/vm/avd-save.sh` | 快照到持久盘 | `[标签] [输出目录]` |
| `scripts/vm/avd-restore.sh` | 从快照恢复并启动 | `[快照文件]`，默认 latest |

---

## 11. 变更记录

| 日期 | 变更 |
| --- | --- |
| 2026-12-11 | 新增基线快照 `mod.7已验`；补充两条实战坑：官方 WorkManager 前台服务空通知 → `Invalid notification (no valid small icon)` 杀进程（mod.7 已修）；TCG 偶发 `hanging thread 'QEMU2 CPU1 thread'` 看门狗中止，直接用 `start-emu.sh` 重启即可（AVD 数据保留） |
| 2026-12-13 | 新增 `mod.9已验`、`mod.9已验-探针后` 两个快照；新增实战坑：`adb root` 会重启 adbd 并连带 QEMU 退出（数据完好，用 `start-emu.sh` 重启即可，不要用 `adb root` 取 DataStore）；通用镜像 `isDetachMode()` 恒 true，`isStandAlone()` 运行时恒 true，remote 分支需用对照探针复现 |
| 2026-12-06 | 首版规范：确立 TCG 运行方式、`/tmp/user` 运行 + 快照回填的持久化方案、四条铁律、判据与故障速查；实测容器重启清空 `/tmp/user`，恢复流程已验证 |
## 9. 容器重启节律与单窗口工作法（2026-12-14 实测）

- 现象：本容器约每 **8–10 分钟**重启一次，`/tmp` 全失（AVD 运行目录在 `/tmp/user/avd`，重启即丢）；QEMU 1.5 GB + apktool 构建并发时更早重启（有一次 4 分钟即断）。
- 单窗口预算：恢复 AVD ≈ 4 min、冷启动 ≈ 4.5 min、`adb install -r` ≈ 1–3 min、交互/截屏 ≈ 1 min。
- 因此**一个窗口只做一件重活**：
  1. 构建窗口：只跑 `build-mod-apk.sh`，不起模拟器；
  2. 恢复+启动窗口：只 `avd-restore.sh`；
  3. 安装+验收窗口：先确认 `sys.boot_completed=1`，再 install → 截屏 → `dumpsys alarm` 取证。
- 长脚本（`/home/user/vmdisk/mod11-verify.sh`）用 setsid+nohup 后台跑，日志写 `/home/user/vm11`（持久盘），中断后可读日志续做。
- 已知坑：apktool `reverse/apk-mod/build/resources.zip` 被中断后残留会导致 `aapt2: I/O error`；处理：`rm -rf reverse/apk-mod/build` 后再构建。
