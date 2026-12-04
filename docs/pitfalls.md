# 踩坑记录（pitfalls）

> 依据 DEVELOPMENT.md §14「上下文治理（强制）」第 8 条：每次踩坑记录「现象 → 根因 → 规避方式」。开同类任务前先读本文件，避免同一错误在不同 Agent 上重复发生。
> 维护线：文档线。更新时间：2026-12-04。

## 模板

```markdown
### 标题（一句话）

- 现象：……
- 根因：……
- 规避方式：……
- 关联文件/证据：……
```

## 已记录

### zipalign 无 `--version`，无参退出码为 2（非安装失败）

- 现象：`zipalign` 不带参数打印 usage 时退出码 2，校验脚本若按「退出码 0 才算通过」会误判。
- 根因：AOSP 上游 zipalign 没有 `--version`/版本参数，usage 输出固定返回 2，属上游设计。
- 规避方式：判定 zipalign 就绪只看「能解析到命令且帮助正常输出」；真正的对齐/校验用 `zipalign <align> infile outfile`、`zipalign -c <align> infile`。详见 `docs/toolchain.md` §6.1。

### 三星手表天气组件包名是 `com.samsung.android.watch.weather`

- 现象：按「手表天气」直觉猜测的 `com.samsung.android.wearable.weather` 不成立，检索会跑偏。
- 根因：三星 Galaxy Watch 天气组件的真实包名为 `com.samsung.android.watch.weather`（APKMirror 条目 "Samsung Weather Watch (Wear OS)"）。
- 规避方式：逆向/取件统一以 `com.samsung.android.watch.weather` 为准。详见 `docs/artifact.md` §3.1。

### 当前云主机沙箱无 KVM，Android/Wear OS 模拟器不可用

- 现象：`emulator -accel-check` 退出码 3；`/dev/kvm` 不存在；`CapEff=0`；纯软件模拟（TCG）被 Emulator 官方标注 UNSUPPORTED 且资源不足。
- 根因：本机为容器/函数计算沙箱，未透出 CPU 虚拟化标志，且 2 核 / 3.9GB / 无 swap 低于官方最低规格。
- 规避方式：阶段 1–4 不依赖模拟器，可继续；阶段 5–6 部署/验收改走「真机无线 ADB」或「带 KVM 的持久化云主机」。详见 `docs/vm-feasibility.md`。

### 公开镜像站普遍没有 1.1.30.47 版本

- 现象：APKMirror 等公开站只有相邻版本 1.1.30.60/.45/.38 等，无 1.1.30.47；部分站被代理拦截 000/502/403。
- 根因：该特定版本未在公开镜像收录；镜像站网络在容器内不稳定。
- 规避方式：首选真机/模拟器 `adb pull`，次选 Wear OS 6 固件提取后 `aapt` 核对 versionName；若最终基线版本非 1.1.30.47，需主线裁定是否改基线。详见 `docs/artifact.md`。
