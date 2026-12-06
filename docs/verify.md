# 视觉识别验收记录（虚拟机 + 真机）

> 依据 `DEVELOPMENT.md` §9 检查项 1–6。模拟器只能覆盖「能跑通 + 视觉字段」层，
> 桌面卡片/系统签名/流畅度类结论一律标「待真机」。
> 运行环境：云电脑 QEMU TCG（Wear OS 3 / Android 11，400×400），操作规范见 `docs/vm.md`。
> 基线 APK：`Weather-1.1.30.60`（versionCode 113060000）。

---

## 0. 验收矩阵（最新一轮）

| # | §9 检查项 | 结论 | 证据 |
| --- | --- | --- | --- |
| 1 | 桌面卡片：温度/图标/城市名与原版一致 | 待真机（模拟器无三星框架与 One UI 表盘卡片） | — |
| 2 | 详情页：实时/逐时/多日完整，无空白项 | 见第 3 节 | — |
| 3 | 独立联网：无手机、无蓝牙仍能刷新 | 见第 3 节 | — |
| 4 | 数据时效：更新时间随刷新变化 | 见第 3 节 | — |
| 5 | 异常态：断网显示缓存并提示过期，不崩溃 | 见第 3 节 | — |
| 6 | 重启恢复：重启后自动恢复显示 | 见第 3 节 | — |
| 7 | 中文界面（用户反馈项） | 见第 1 节 | `docs/evidence/wave1-empty-zhCN.png` |

---

## 1. 问题 V1：界面是英文（用户反馈）

**现象**：用户截图显示 `Weather / Add`，怀疑拿到的是英文版安装包。

**证据**：
- APK 资源含完整中文：`reverse/apk-mod/res/values-zh-rCN/strings.xml` 674 条（`weather=天气`、`add=添加`）。
- `aapt dump badging` 默认语言下 `application-label:'Weather'`，系统语言 zh-CN 时桌面名显示「天气」（logcat `ActivityLauncherApp{label=天气}`）。
- 模拟器原 `persist.sys.locale=en-US`，切换 `zh-CN` 后同一页面（未改一行代码）显示「天气 / 添加」（`docs/evidence/wave1-empty-zhCN.png`）。

**根因**：不是构建问题，界面语言跟随系统 locale；之前的英文截图来自 en-US 的模拟器。

**处置**：验收环境统一改为 zh-CN（`adb root; setprop persist.sys.locale zh-CN; setprop ctl.restart zygote`，框架重启约 1 分钟）。

---

## 2. 问题 V2：落库链全部 `InvocationTargetException`（mod.3）

**现象**（logcat `[WEATHER-MOD]`，证据 `docs/evidence/wave1-mod.log`）：

```
save weathers failed: java.lang.reflect.InvocationTargetException
restore auto refresh failed: java.lang.reflect.InvocationTargetException
data sync failed: java.lang.reflect.InvocationTargetException
diagnostics failed: java.lang.reflect.InvocationTargetException: null
injected key=cityId:represent weathers=1 representExist=unknown daoCount=unknown
complication requester unavailable: java.lang.NoSuchFieldException: INSTANCE
```

取数与 DTO 组装是成功的（`weathers=1`），失败点在「官方落库」的反射调用。主页面因此仍停在空态「添加」。

**根因定位**（smali 证据）：
1. `X2/s.invoke(List, M4/d)` 是 Kotlin 协程状态机，入口处 `new-instance LX2/q` 用传入的 continuation 作为 completion。
2. `LX2/q.<init>` → `LO4/c.<init>(M4/d)` → 对 completion 调 `getContext()`；`O4/c.getContext()` 内有 `checkNotNull(_context)`（`smali_classes2/O4/c.smali:56`）。
3. mod.3 的 `ModCont extends O4.c` 且 `super(null)` → `_context == null` → 构造 continuation 时立刻 NPE，被反射包成 `InvocationTargetException`。
4. 同类问题：`O4/a.resumeWith` 结尾还会对 `completion` 做非空校验，`super(null)` 也让 fire-and-forget 回调必然 NPE。

**修复（mod.4，最小改动）**：`ModCont` 不再继承 `O4.c`，改为直接实现 `M4.d`：
- `getContext()` 返回 `EmptyCoroutineContext`（`M4.j.a`，反射取）；
- `resumeWith()` 只记录结果并唤醒等待者，不参与状态机；
- 顺带把 `complication` 的 `INSTANCE` 改为 `Companion`（该类是 interface + Companion），并把反射异常日志改为剥开 cause 链输出。

产物：`build/Weather-1.1.30.60-mod.4.apk`（SHA-256 见 `docs/artifact.md`）。

---

## 3. 回归结果（mod.4）

（本轮回归后回填）
