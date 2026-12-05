# 虚拟机（Wear OS 模拟器）说明与运维手册

> 对应 DEVELOPMENT.md §8（虚拟机测试环境规范）。本文件记录云电脑上实际在跑的测试机身份、连接方式、快照清单与恢复步骤。
> 最后更新：2026-12-06（UTC+8）

## 1. 结论摘要

云电脑**没有 KVM**（`/dev/kvm` 不存在、`/proc/cpuinfo` 无 `vmx/svm`），但 Android Emulator 仍可强制走 QEMU **TCG 软件模拟**：

- 实测冷启动到 `sys.boot_completed`：**195 秒（约 3 分 15 秒）**，远好于早前外部基准外推的「38 分钟」。
- 界面可渲染、可截屏、可装包、可抓 logcat，**改造包已在本机跑起来**（`com.samsung.android.watch.weather` 可拉起 `WeatherActivity`）。
- 代价是慢：`screencap` 单次约 **50–60 秒**，28MB APK `adb install` 约 **3 分 16 秒**，UI 交互偶发 ANR（已用 `settings put global hide_error_dialogs 1` 屏蔽弹窗）。

因此**本地电脑不需要再装虚拟机**，编译、安装、截屏验收全部在云电脑完成。

## 2. 测试机身份

| 项 | 值 |
| --- | --- |
| 类型 | Android Emulator 37.3.10（`qemu-system-x86_64-headless`，TCG 模式） |
| AVD 名称 | `wearos3` |
| 系统镜像 | `system-images;android-30;android-wear;x86`（Wear OS 3 / Android 11） |
| 设备定义 | `wear_round_400`，400×400 圆屏，320dpi（`hw.lcd.circular=yes`） |
| 规格 | 2 vCPU / 1536MB RAM（宿主 3.9GB，无 swap） |
| 启动参数 | `-accel off -gpu swiftshader_indirect -no-window -no-audio -no-boot-anim -no-snapshot` |
| 关键环境变量 | `ANDROID_I_WANT_MY_TCG=yes`（不设置则 Emulator 直接拒绝启动） |

## 3. 目录布局

| 路径 | 用途 | 是否持久 |
| --- | --- | --- |
| `/home/user/devtools/android-sdk` | SDK、Emulator、platform-tools、系统镜像 | 持久（10T 盘） |
| `/home/user/vmdisk/` | AVD 快照（tar.gz）、启停脚本 | 持久（10T 盘） |
| `/tmp/user/avd/wearos3` | 运行中的 AVD 实例 | **非持久**，容器重启可能清空 |
| `/tmp/user/avd-home` | `ANDROID_AVD_HOME`（AVD 索引） | **非持久** |

## 4. 为什么 AVD 不能放 `/home/user`

`/home/user` 挂的是 `hpvs_fs`（FUSE 类文件系统），QEMU 对 `userdata` 镜像取写锁会失败：

```text
qemu-system-x86_64-headless: Failed to get "write" lock
```

同一份 AVD 原样搬到 `/tmp/user`（ext2/3 真实块设备）后立刻启动成功。因此：**运行态必须在 `/tmp/user`，持久化靠快照回填**。

## 5. 启停、快照与恢复

```bash
# 启动（使用 /tmp/user 上的 AVD）
/home/user/avd/start-emu.sh

# 优雅关机（约 1–2 分钟）
adb emu kill

# 保存快照到持久盘（建议先关机再存，否则 tar 会提示 file changed）
/home/user/vmdisk/avd-save.sh "标签"

# 从最新快照恢复并启动（容器重启后执行这一条即可）
/home/user/vmdisk/avd-restore.sh
```

`avd-restore.sh` 的注意点：

- 会先把现有 `/tmp/user/avd/wearos3` 挪成 `wearos3.bak`，成功后删除；
- gzip 流会丢掉稀疏空洞，脚本末尾用 `fallocate -d` 给 `*.img` 重新打洞，否则 6.5G 的 `userdata-qemu.img` 会实占 6.5G（打洞后约 350–470M）；
- 恢复完自动执行 `start-emu.sh`。

## 6. 快照清单

| 文件 | 时间 | 状态说明 |
| --- | --- | --- |
| `wearos3-20261206-0025-原型-已装mod.3.tar.gz` | 2026-12-06 00:25 | 首次跑通：已装 mod.3，应用可拉起（运行时保存，仅作参考） |
| `wearos3-20261206-0031-干净关机.tar.gz` | 2026-12-06 00:31 | **当前基线**：干净关机后保存，含 mod.3 已安装状态，恢复后实测可启动 |

命名规则沿用 §8 的 `snap-YYYYMMDD-阶段` 精神，实际文件名为 `wearos3-<yyyymmdd-hhmm>-<标签>.tar.gz`，`wearos3-latest.tar.gz` 软链指向最新一份。

## 7. adb 连接

```bash
export PATH=/home/user/devtools/android-sdk/platform-tools:$PATH
adb devices          # 应看到 emulator-5554  device
adb shell getprop sys.boot_completed   # 1 表示启动完成
```

单次 `adb shell` 命令比真机慢一个数量级，脚本里务必加 `timeout`，避免把整条流水线拖死。

## 8. 已知限制与对策

| 限制 | 表现 | 对策 |
| --- | --- | --- |
| 无 KVM | 全部指令解释执行，CPU 单核跑满约 107% | 只做冒烟与截图取证，不做流畅度评估 |
| 内存 3.9GB 且无 swap | 启动期 QEMU 常驻约 1.9–2.9GB | 不给 AVD 超过 1536MB；同时只跑一个实例 |
| 首启 ANR | 「Process system isn't responding」 | `settings put global hide_error_dialogs 1`；`am force-stop` 掉 GMS 消息类应用 |
| 充电屏遮挡 | 前台被 `ChargingActivity` 占据 | `dumpsys battery unplug` + `dumpsys battery set level 65` |
| 镜像非三星 | Wear OS 3 通用镜像，没有 One UI Watch 框架 | 只能验证「组件能否独立跑通联网取数」，外观与三星主题一致性仍以真机为准 |