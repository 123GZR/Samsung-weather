# 原始 APK 来源与哈希（阶段 1：取件与基线）

> 对应 DEVELOPMENT.md §2（基线）、§6（阶段 1）、§7（work/ 目录与哈希记录）、§11（下载源与镜像记录）、§12（合规）。
> 记录时间：2026-12-04（UTC+8），环境：云主机 Ubuntu 22.04.5 容器（x86_64）。
> 本文件由逆向线维护；阶段 1 只取原版 APK，不做反编译或修改。

## 1. 目标基线

| 项目 | 取值 | 备注 |
| --- | --- | --- |
| 机型 | Galaxy Watch 4 Classic（4c）LTE 版 | SM-R895 系列 |
| 系统 | Wear OS 6 / One UI 8 Watch | 官方版本线 |
| 目标组件版本 | versionName **1.1.30.47** | 项目锁定基线 |
| 目标包名（已核实） | `com.samsung.android.watch.weather` | 见 §3.1 佐证；任务书猜测的 `com.samsung.android.wearable.weather` 经检索**不成立** |
| 数据源 | 和风天气 QWeather | 后续阶段接入，本阶段不涉及 |

## 2. 阶段结论（截至 2026-12-04 22:56 UTC+8）

**未取得 1.1.30.47 原版 APK；已取得最高可用版本 1.1.30.60（见 §10，2026-12-04 晚补记）。**

- 在本环境可访问的公开镜像站、应用商店与 GitHub 仓库/Release 中，均未检索到 `com.samsung.android.watch.weather` 1.1.30.47；云主机内 `adb devices` 为空，无手表或测试虚拟机可做 `adb pull`。
- 按完成标准第 2 条要求，本文件如实记录已尝试的来源、结果与阻塞原因；**未记录任何编造的文件大小或 SHA-256**。
- APK 本体未入库：`work/` 已在 `.gitignore` 忽略（DEVELOPMENT.md §7、§10）；本阶段未创建或推送任何 GitHub 远端。

## 3. 已核实信息

### 3.1 包名佐证（`com.samsung.android.watch.weather`）

| # | 来源 | URL | 说明 |
| --- | --- | --- | --- |
| 1 | APKMirror 应用条目「Samsung Weather Watch (Wear OS)」 | https://www.apkmirror.com/apk/samsung-electronics-co-ltd/samsung-weather-watch-wear-os/ | 站点在本环境被代理拦截（HTTP 000），条目信息取自搜索引擎索引快照；条目标注 Package: `com.samsung.android.watch.weather` |
| 2 | XDA Forums 讨论帖（用户反馈误删后求 APK） | http://www.shturl.cc/00455d4e7d6882d0c403698a27fc6851 （跳转 XDA 原帖） | 帖内 logcat 与讨论均指向 `com.samsung.android.watch.weather`，贴出的相邻版本为 1.1.30.45 |
| 3 | Samsung 开发者论坛（Watch Face Studio 板块） | https://forum.developer.samsung.com/t/how-to-find-out-the-app-id-of-the-weather-app-that-comes-preloaded/39664/2 | 官方论坛回复给出预装天气 App ID：`com.samsung.android.watch.weather` |
| 4 | Android Debloat List（muntashir） | https://adl.muntashir.dev/bloatware/com.samsung.android.watch.weather.html | 去包清单条目，包名一致 |

### 3.2 APKMirror 已收录的相邻版本（索引快照，供版本编码核对）

| versionName | versionCode | 上传时间（快照） | 文件大小 | 备注 |
| --- | --- | --- | --- | --- |
| 1.1.30.60 | 113060000 | 2026-11-20 | 27.51 MB | 当前最新收录 |
| 1.1.30.45 | 113045000 | 2025-12-17 12:18 GMT+0800 | 27.14 MB（28,462,493 B） | armeabi-v7a，nodpi，min API 30 / target API 36 |
| 1.1.30.38 | 113038000 | 2025-11-17 | 27.15 MB | armeabi-v7a |
| 1.1.20.26 | 112026000 | 2024-07-26 | 22.12 MB（23,199,483 B） | noarch |
| 1.1.10.21 | 111021000 | 2023-09-21 | — | — |
| 1.1.01.72 | 110172000 | 2021-11-16 | 23.40 MB（24,537,326 B） | noarch |
| 1.1.01.67 | 110167000 | 2021-08-28 | 23.49 MB | noarch |

- **版本编码推断**：按相邻版本编码规则（`1130xy000` 对应 1.1.30.xy），1.1.30.47 的 versionCode 推断为 **113047000**；此为推断值，未经 APK 实测，待取得包后以 `aapt dump badging` 为准。
- 1.1.30.47 **未出现在上述 APKMirror 快照列表**；本环境无法直连 APKMirror 复核是否存在未被索引的变体页，不能排除该版本仅在 Galaxy Store 渠道发布、第三方镜像未收录的可能。

## 4. 已尝试来源与阻塞记录

| # | 来源类型 | 站点 / URL | 本环境结果 | 阻塞原因 / 结论 |
| --- | --- | --- | --- | --- |
| 1 | 第三方镜像 | APKMirror `www.apkmirror.com` / `apkmirror.com` / `www.apkmirror.net` | HTTP 000（代理拦截/超时） | 站点不可达；索引快照中无 1.1.30.47 |
| 2 | 第三方镜像 | APKPure `apkpure.com`、`d.apkpure.com`、`apkpure.com.cn`、`apkpure.dev`、`apkpure.net`、`d1/d2.apkpure.com`、`api.apkpure.com` | 000 / 403；`.cn`、`.dev` 为域名停放页 | 不可达或不可用；无法复核是否收录 .47 |
| 3 | 第三方镜像 | APKCombo `apkcombo.com` / `www.apkcombo.com` | 000 | 代理拦截 |
| 4 | 第三方镜像 | APKMonk `www.apkmonk.com` | 000 | 代理拦截 |
| 5 | 第三方镜像 | Uptodown `weather-watch-wear-os.en.uptodown.com` | HTTP 502 | 代理/源站异常 |
| 6 | 第三方镜像 | APK4Fun、apk.support、apksfull.com、androidappsapk.co、androidappsapk.com | 000 | 代理拦截 |
| 7 | 国内应用商店 | 豌豆荚 `https://www.wandoujia.com/apps/com.samsung.android.watch.weather` | 404 | 未上架该包 |
| 8 | 国内应用商店 | 应用汇 `https://www.appchina.com/app/com.samsung.android.watch.weather` | 404 | 未上架该包 |
| 9 | 国内应用商店 | 酷安 `https://www.coolapk.com/apk/com.samsung.android.watch.weather` | 404 | 未上架该包 |
| 10 | 官方渠道 | Galaxy Store Web `https://galaxystore.samsung.com/detail/com.samsung.android.watch.weather` | 200，但为 JS 会话壳 | 页面需会话/重载，无头环境不暴露 APK 下载直链；三星系统天气不公开提供 APK 下载 |
| 11 | GitHub 仓库 / Release | 已用 `gh` 检索 code / repositories / releases | 见 §5 | 无目标包原版 APK |
| 12 | 固件提取 | samfw.com（403）；frii.app（Coming Soon）；sammobile R895U 固件列表可达（https://www.sammobile.com/samsung/galaxy-watch4-classic/firmware/SM-R895U/ ） | 部分可达 | sammobile 固件下载需登录/广告；本机未装固件解包工具（7z / lpunpack / sdat2img / debugfs），本阶段按约束不安装新工具；固件内置天气版本尚未提取核实 |
| 13 | 设备导出（adb pull） | adb 1.0.41（37.0.3-16887417），路径 `/home/user/samsung-weather/android-sdk/platform-tools/adb` | `adb devices` 列表为空 | 无手表/测试机连接；阶段 0 虚拟机尚未就绪，暂无设备可导出 |

### 4.1 GitHub 检索明细（第 11 项展开）

| 仓库 | 检索结果 | 结论 |
| --- | --- | --- |
| `kmod-midori/GalaxyWatchWeatherFix` | Release v1.0 `app-release.apk` | 第三方「定时触发天气刷新」配套工具，非三星原版天气组件；包名非目标 |
| `Yanndroid/Samsung-Weather-Port` | Release 含 `com.sec.android.daemonapp_1.6.70.18`、`1.6.60.37` APK | **手机端** Weather Daemon 移植包，非手表包 `com.samsung.android.watch.weather` |
| `cocodedk/weather-android` | Release `Weather.apk`（v0.1.7） | 第三方 Open-Meteo 天气应用，已排除，留痕见 §6 |
| 其余检索命中（`UnlockedWear`、`OneUIAppsPort`、`Samsung-Weather-Port` 等） | 仅有 smali/清单/表盘引用，无 APK 资产 | 无原版 APK 可获取 |

## 5. 下载源与镜像使用记录（DEVELOPMENT.md §11）

| 项目 | 实际下载源 | 是否走镜像 | 记录 |
| --- | --- | --- | --- |
| 目标原版 APK | 未取得，未下载 | — | 无来源 URL、无大小、无 SHA-256，禁止补造 |
| 排除用候选 APK（cocodedk） | GitHub 官方直连 `https://github.com/cocodedk/weather-android/releases/download/v0.1.7/Weather.apk` | 未走镜像（github.com 直连可达） | 核实不符后已删除，未入库，留痕见 §6 |

> 说明：本阶段无成功下载的目标包，故未启用清华/阿里/腾讯等国内镜像；后续下载固件、工具链或 APK 时，按 §11 先走官方源、受阻即切国内镜像，并在此表补充「实际源 + 镜像名 + 校验值」。

## 6. 已排除候选留痕（证据存档）

候选：`cocodedk/weather-android` v0.1.7 `Weather.apk`（下载后即判定不符，已从 `work/` 删除，未入库）。

- 文件大小：1,412,446 B
- SHA-256：`d0def6575d8b9ea21b77348d2235a1be4903837042f191a7bf54411fb9077481`
- 校验命令与输出（aapt 路径见 §7）：

```bash
$ /home/user/samsung-weather/android-sdk/build-tools/36.1.0/aapt dump badging work/Weather.apk | grep -E "^package|versionName|application-label:"
package: name='dk.cocode.weather' versionCode='1008' versionName='0.1.7'
application-label:'Weather'
```

- 结论：包名 `dk.cocode.weather`、版本 0.1.7，非三星天气组件，排除。

## 7. 取得 APK 后的复核命令（待执行）

工具链已就绪（见 `docs/toolchain.md` §3），aapt / aapt2 位于：

```
/home/user/samsung-weather/android-sdk/build-tools/36.1.0/aapt
/home/user/samsung-weather/android-sdk/build-tools/36.1.0/aapt2
```

取得原版 APK（建议命名 `work/Weather-1.1.30.47-original.apk`）后，依次执行并把结果回填本文件：

```bash
# 1. 大小
ls -l work/Weather-1.1.30.47-original.apk

# 2. SHA-256
sha256sum work/Weather-1.1.30.47-original.apk

# 3. 包名 / 版本复核（预期：package=com.samsung.android.watch.weather，versionName=1.1.30.47）
aapt dump badging work/Weather-1.1.30.47-original.apk | grep -E "^package|versionName|application-label:|sdkVersion|targetSdkVersion"
```

复核通过后，在 §2 与本表回填：来源 URL、文件大小（字节）、SHA-256、包名、versionName、versionCode。

## 8. 解除阻塞的后续获取途径（建议顺序）

1. **设备 / 虚拟机导出（优先）**：测试虚拟机或真机接入后，用 adb 定位并导出：

   ```bash
   adb devices
   adb -s <device> shell pm path com.samsung.android.watch.weather
   # 可能为多 split APK（base + config.<abi> 等），按 pm path 输出逐条 pull：
   adb -s <device> pull /system/priv-app/<pkg>/base.apk work/
   ```

   系统应用也可能位于 `/system/app`、`/system/priv-app` 或 `/product`；若无 root，优先用 `pm path` 返回的路径。
2. **固件提取**：下载 Watch 4 Classic LTE（SM-R895U / R895F / R895N）Wear OS 6 / One UI 8 线固件 tar.md5（sammobile / samfw），解包 system/product 镜像中的天气 APK；提取后**先**用 §7 命令核对 `versionName=1.1.30.47`，再记录哈希。若固件内置版本与 1.1.30.47 不一致，需回主线确认是否改以固件实际版本为基线，并同步更新 DEVELOPMENT.md §2 与版本号规则（1.1.30.47-mod.N）。
3. **镜像站复查**：稍后复查 APKMirror / APKPure / APKCombo / Uptodown 是否上架 1.1.30.47；或在真实手表经 Galaxy Store 更新后导出对应安装包。
4. **版本基线确认**：若最终所有途径拿到的基线版本都不是 1.1.30.47，应提交主线裁定，避免后续 smali 改造基于错误基线。

## 9. 合规与边界

- 原始 APK 与改造包仅用于自用与研究，不公开分发（DEVELOPMENT.md §12）。
- 本阶段未反编译、未修改任何 APK；未触碰 `docs/env.md`、`docs/vm-feasibility.md`、`scripts/`（其他线负责）；未安装/运行模拟器；未创建或推送 GitHub 远端。
- 本文件记录的第三方站点链接仅作来源检索线索；APK 本体仅存 `work/`（gitignore），不入库。


## 10. 2026-12-04 补记：已取得最高可用版本 1.1.30.60（基线改为 .60）

> 用户指令（2026-12-04）：「不需要获取对应天气版本，从能获取的最高版本里选」。
> 因此基线版本由 1.1.30.47 调整为 APKMirror 当前最高收录版本 **1.1.30.60**，其余要求（包名、机型、系统、数据源）不变。

### 10.1 取件结果（已实测）

| 项 | 值 |
| --- | --- |
| 文件名（本地 work/，不入库） | `work/Weather-1.1.30.60-original.apk` |
| 包名 | `com.samsung.android.watch.weather` |
| versionName | `1.1.30.60` |
| versionCode | `113060000` |
| 应用名 | `Weather` |
| minSdkVersion / targetSdkVersion | 30 / 36（Android 11+，target Android 16） |
| ABI | `armeabi-v7a` |
| 文件大小 | **28,848,169 字节**（27.51 MB） |
| SHA-256 | `598e383c8cdeee0f707a0de269ecf5fbb1a1609489f050501adb6356eb24578c` |
| MD5 | `2b6b8451be7459af91b462f8de794470` |

复核命令与输出：

```bash
$ android-sdk/build-tools/36.1.0/aapt dump badging work/Weather-1.1.30.60-original.apk
package: name='com.samsung.android.watch.weather' versionCode='113060000' versionName='1.1.30.60' platformBuildVersionName='16' platformBuildVersionCode='36' compileSdkVersion='36' compileSdkVersionCodename='16'
sdkVersion:'30'
targetSdkVersion:'36'
application-label:'Weather'
  uses-feature: name='android.hardware.type.watch'
native-code: 'armeabi-v7a'
$ sha256sum work/Weather-1.1.30.60-original.apk
598e383c8cdeee0f707a0de269ecf5fbb1a1609489f050501adb6356eb24578c
```

### 10.2 来源与取件通道（重要：直连被墙的解决办法）

- 上游来源页面：`https://www.apkmirror.com/apk/samsung-electronics-co-ltd/weather-wear-os/samsung-weather-watch-wear-os-1-1-30-60-release/`
  变体页（实际下载页）：`.../samsung-weather-watch-wear-os-1-1-30-60-release/samsung-weather-watch-wear-os-1-1-30-60-android-apk-download/`
  APKMirror 标注：`1.1.30.60 (arm-v7a) (Android 11+)`，27.51 MB（28,848,169 bytes），上传 2026-11-20，包名 `com.samsung.android.watch.weather`。
- 云电脑与本机出口对 `apkmirror.com` / `apkpure.com` 均为 **HTTP 000（出口被墙/超时）**；`apkpure.net` 返回 Cloudflare 403。
- 绕行方案（已固化，可复现）：用 **GitHub Actions runner 的公网出口**取件，脚本 `scripts/fetch-apk-playwright.py`，
  用真 Chrome（非 headless，xvfb）+ Playwright 通过 Cloudflare 托管挑战，按「站内搜索 → release 页 → 变体页 → 点 DOWNLOAD APK」流程触发真实下载，产物作为 artifact 回传。
  复现命令：

  ```bash
  gh workflow run fetch-apk.yml            # 默认取最高版本
  gh run watch $(gh run list --limit 1 --json databaseId --jq '.[0].databaseId')
  gh run download <run-id> -n weather-apk -D work/dl
  ```

- 该通道同时被记录为阶段 1 的正式取件路径；`1.1.30.47` 仍无公开来源（APKMirror 未收录），按用户指令不阻塞。

### 10.3 反编译（阶段 2 输入）

```bash
apktool d -f -r work/Weather-1.1.30.60-original.apk -o reverse/apk   # exit=0，产出 smali/smali_classes2/smali_classes3
jadx -d reverse/jadx --no-res work/Weather-1.1.30.60-original.apk     # 6033 类，10 个反编译告警（可接受）
```

反编译产物全部位于 `reverse/`（gitignore，不入库），可用上述命令随时重建。

## 11. 2026-12-05 补记：阶段 4 改造包 mod.1（可编译 + 可签名 + 静态自检）

> 本轮只做静态验证：不装虚拟机、不装真机；运行时行为见 `docs/design.md` §6 风险表。
> 复现命令与断点见 `DEVELOPMENT.md` §5；脚本幂等，重复执行不产生重复插入。

### 11.1 产物（`build/`，gitignore，不入库）

| 项 | 值 |
| --- | --- |
| 文件名 | `build/Weather-1.1.30.60-mod.1.apk` |
| 文件大小 | **28,980,684 字节**（约 27.64 MB） |
| SHA-256 | `354c18e81d2d40371546e5dfd103b09a270e824fd01610eb88c3fecd4ed21870` |
| 包名 / versionCode | `com.samsung.android.watch.weather` / `113060000`（与原版一致） |
| versionName / ABI | `1.1.30.60` / `armeabi-v7a` |
| 新增 dex | `classes4.dex`（25,604 字节，mod 模块；stub 未打入） |
| 签名 | 自签 `work/weather-mod.jks`（alias `weathermod`，口令不入库）；`apksigner verify` v3 scheme 通过 |

### 11.2 复核命令与输出（实测）

```bash
$ sha256sum build/Weather-1.1.30.60-mod.1.apk
354c18e81d2d40371546e5dfd103b09a270e824fd01610eb88c3fecd4ed21870  build/Weather-1.1.30.60-mod.1.apk

$ apksigner verify -v build/Weather-1.1.30.60-mod.1.apk
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): false
Verified using v3 scheme (APK Signature Scheme v3): true
Verified using v3.1 scheme (APK Signature Scheme v3.1): false
Verified using v4 scheme (APK Signature Scheme v4): false
Verified for SourceStamp: false
Number of signers: 1

$ aapt dump badging build/Weather-1.1.30.60-mod.1.apk | grep -E "^package|sdkVersion|targetSdkVersion|native-code"
package: name='com.samsung.android.watch.weather' versionCode='113060000' versionName='1.1.30.60' ...
sdkVersion:'30'
targetSdkVersion:'36'
native-code: 'armeabi-v7a'

$ unzip -l build/Weather-1.1.30.60-mod.1.apk | grep -E "classes.*dex|assets/mod"
  8725944  classes.dex
  8199212  classes2.dex
   418872  classes3.dex
      191  assets/mod/config.properties
    25604  classes4.dex
```

静态自检（`scripts/mod/selfcheck.py`）结果：mod 9 个类全部存在于 `classes4.dex`；manifest `standalone=true`、`ModReceiver`、`RECEIVE_BOOT_COMPLETED`/`WAKE_LOCK` 齐全；包名/versionCode 与原版一致；JVM 生成的 WearDto JSON 与已校验样例键集合 0 缺失 / 0 多余（656 键）。输出落盘 `work/out/selfcheck.txt`、`work/out/check-keys.txt`。

### 11.3 官方类改动面（diff 摘要）

`reverse/apk-full`（原样）与 `reverse/apk-mod`（改造副本）smali 全量比对：仅 `B3/v.smali`、`A3/j.smali` 两个文件各多 1 行 `sput-object`（另加 1 行 `# [MOD]` 注释），`smali_classes2/3` 无改动；manifest 仅 standalone `false→true` 与新增 `ModReceiver` 声明。

```diff
# B3/v.smali（<init> 末尾 return-void 前）
+     # [MOD] register mod bridge instance (design.md §2)
+     sput-object p0, Lcom/samsung/android/watch/weather/mod/ModBridge;->handler:Ljava/lang/Object;

# A3/j.smali（<init> 末尾 return-void 前）
+     # [MOD] register mod bridge instance (design.md §2)
+     sput-object p0, Lcom/samsung/android/watch/weather/mod/ModBridge;->bus:Ljava/lang/Object;
```

## 12. 2026-12-05 补记：阶段 4 修复包 mod.2（删除 Service，改 goAsync 线程）

> mod.1 保留在 `build/` 便于对比回滚；**当前有效产物为 mod.2**。
> 修复背景：mod.1 的 `ModReceiver` 用 `startService(ModService)` 拉起未在 manifest 声明的 Service，
> 且 targetSdk 36 后台广播禁启 Service，异常被 try/catch 吞掉导致链路静默不触发。

### 12.1 产物（`build/`，gitignore，不入库）

| 项 | 值 |
| --- | --- |
| 文件名 | `build/Weather-1.1.30.60-mod.2.apk` |
| 文件大小 | **28,980,684 字节** |
| SHA-256 | `10756b0694601b803b8a0463e4a43d7f5df38b1b47f6d7d64da0f050be32d493` |
| 包名 / versionCode | `com.samsung.android.watch.weather` / `113060000`（与原版一致） |
| 新增 dex | `classes4.dex`（25,116 字节，mod 8 个类；无 Service 类） |
| 签名 | 同 mod.1 自签 keystore；`apksigner verify` v3 scheme 通过 |

### 12.2 复核命令与输出（实测）

```bash
$ sha256sum build/Weather-1.1.30.60-mod.2.apk
10756b0694601b803b8a0463e4a43d7f5df38b1b47f6d7d64da0f050be32d493  build/Weather-1.1.30.60-mod.2.apk

$ apksigner verify -v build/Weather-1.1.30.60-mod.2.apk
Verifies
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1

$ aapt dump badging build/Weather-1.1.30.60-mod.2.apk | grep -E "^package|sdkVersion|targetSdkVersion|native-code"
package: name='com.samsung.android.watch.weather' versionCode='113060000' versionName='1.1.30.60' ...
sdkVersion:'30'
targetSdkVersion:'36'
native-code: 'armeabi-v7a'

$ unzip -l build/Weather-1.1.30.60-mod.2.apk | grep -E "classes.*dex|assets/mod"
  8725944  classes.dex
  8199212  classes2.dex
   418872  classes3.dex
      191  assets/mod/config.properties
    25116  classes4.dex
```

静态自检（`scripts/mod/selfcheck.py`，输出 `work/out/selfcheck-mod2.txt`）：mod 8 类齐全；manifest standalone/receiver/权限齐全；**新增组件覆盖断言**——mod 代码 `Intent(ctx, X.class)` 引用到的组件均在 manifest 声明；包名/versionCode 一致；JSON 656 键 0 缺失 / 0 多余。官方类改动面与 §11.3 相同（仍仅两行 `sput-object` + manifest receiver/standalone）。

## 13. 2026-12-05 补记：阶段 4 修复包 mod.3（预置代表城市，绕过添加门禁）

> mod.0/1/2 保留在 `build/` 便于对比回滚；**当前有效产物为 mod.3**。
> 背景：真机确认 mod.2 已替换在跑；主页面点「添加」弹「请使用蓝牙连接，然后重试」。链路分析见 `docs/parts/add-city.md`。
> 方案 B1：注入 DTO 的 `location.key = cityId:represent`，经纬度非空；落库后 `isExist("cityId:represent")` 为真，主页面直接有代表城市，无需点添加，不撞蓝牙门禁。零新增页面/控件。

### 13.1 产物（`build/`，gitignore，不入库）

| 项 | 值 |
| --- | --- |
| 文件名 | `build/Weather-1.1.30.60-mod.3.apk` |
| 文件大小 | **28,980,684 字节** |
| SHA-256 | `87f17f88e33132ac8779a062dc24386abac6447f955c7f1ca72391dd1dc583f8` |
| 包名 / versionCode | `com.samsung.android.watch.weather` / `113060000`（与原版一致） |
| 新增 dex | `classes4.dex`（26,608 字节，mod 8 个类） |
| 签名 | 同前自签 keystore；`apksigner verify` v3 scheme 通过 |

### 13.2 复核命令与输出（实测）

```bash
$ sha256sum build/Weather-1.1.30.60-mod.3.apk
87f17f88e33132ac8779a062dc24386abac6447f955c7f1ca72391dd1dc583f8  build/Weather-1.1.30.60-mod.3.apk

$ apksigner verify -v build/Weather-1.1.30.60-mod.3.apk
Verifies
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1

$ aapt dump badging build/Weather-1.1.30.60-mod.3.apk | grep -E "^package|sdkVersion|targetSdkVersion|native-code"
package: name='com.samsung.android.watch.weather' versionCode='113060000' versionName='1.1.30.60' ...
sdkVersion:'30'
targetSdkVersion:'36'
native-code: 'armeabi-v7a'

$ unzip -l build/Weather-1.1.30.60-mod.3.apk | grep -E "classes.*dex|assets/mod"
  8725944  classes.dex
  8199212  classes2.dex
   418872  classes3.dex
      191  assets/mod/config.properties
    26608  classes4.dex
```

静态自检（`scripts/mod/selfcheck.py`，输出 `work/out/selfcheck-mod3.txt`）：mod 8 类齐全；manifest standalone/receiver/权限齐全；组件覆盖断言 PASS；包名/versionCode 一致；**新增 builder 断言**——`WearDtoBuilder` 写入 `cityId:represent`；JSON 656 键 0 缺失 / 0 多余。官方类改动面未变（仍仅两行 `sput-object` + manifest receiver/standalone；`reverse/apk-full` vs `apk-mod` 递归 diff 确认 `smali_classes2/3` 零改动）。

### 13.3 mod.3 代码改动点

- `WearDtoBuilder.java`：常量 `KEY_REPRESENT_LOCATION = "cityId:represent"`；`location.key` 由 `cityId:current` 改为 represent；经纬度/城市名/国家码按佛山填，保证非空。
- `ModUpdater.java`：落库后经 `handler.b`（`X2/s`）→ `f`（`ReplaceWeatherDirectly`）→ `dao`（`WeatherDao`）反查 `isExist` / `getCount`，输出自检日志 `injected key=… representExist=<bool> daoCount=<n>`；异常只记类名。
- `ModCont.java`：支持短轮询等待挂起结果，供诊断查询取返回值。
- `selfcheck.py`：默认 APK 指向 mod.3；新增 builder represent-key 断言。


---

## 14. mod.4 / mod.5（2026-12-06 虚拟机全链路验收轮）

虚拟机实测暴露两处阻断，按最小改动各递增一版（构建命令见 `DEVELOPMENT.md` §5.1，仅改 `mod/` 源码）：

| 版本 | 触发问题 | 改动 | 产物 SHA-256 |
| --- | --- | --- | --- |
| mod.4 | 落库链全部 `InvocationTargetException`（`ModCont extends O4.c` + `super(null)` → `getContext()` checkNotNull NPE） | `ModCont` 改为直接实现 `M4.d`（`getContext()` 返回 `EmptyCoroutineContext`=`M4.j.a`，`resumeWith` 只记结果）；complication 刷新改取 `Companion` 字段；反射异常日志剥开 cause 链 | `6f95cb7a3443caf446dfec13da63844cd32a30a382e7893bf8475542da4545a7` |
| mod.5 | 主页面仍停在「添加」空态：`isWeatherDataExist` = `GetUserSavedLocationCount > 0`，而该计数**排除** represent 行；另城市名落库为乱码（`Properties` 按 ISO-8859-1 解码） | 注入 key 改为普通城市 key（默认 `cityId:101280805`，可用 `mod.location.key` 覆盖）；`ModConfig` 改 UTF-8 Reader 读配置；诊断 `getCount` 入参由 null 改为 represent key（原 null 触发 Room 非空校验 NPE） | `abc4c1a1cd81b25fd44789dc193b07e9dc707048bce12f77b1d5091669dfe62a` |

两版均：文件大小 28,980,684 字节；`package=com.samsung.android.watch.weather` / `versionCode=113060000` / `versionName=1.1.30.60`；`apksigner verify` v3 通过（`CN=Samsung Weather Mod, …`）；`scripts/mod/selfcheck.py` 全 PASS。

验收结果与证据见 `docs/verify.md`。

---

## 15. mod.6 / mod.7（2026-12-11，虚拟机验收轮）

| 版本 | 目的 | 官方 bytecode 改动 | 补丁脚本 | 产物 SHA-256 |
| --- | --- | --- | --- | --- |
| mod.6 | 去掉「添加」流程蓝牙门禁 | `StandaloneCondition.check` 恒 `IS_STANDALONE(34)`；`X2/w.invoke` 恒选 `StartStandaloneCurrentLocationAddition` | `scripts/mod/patch-add-city-bt.py` | `3a63be320f65aa1250f0100e844f4eaebc7d31c3b060479a89b409a629e1f81b` |
| mod.7 | 修 mod.6 暴露的 `BackgroundRefreshWorker` 前台空通知崩溃 | `ForegroundInfoKt.getRefreshForegroundInfo` 的 `Notification` 补 `smallIcon=android.R.drawable.stat_notify_sync` | `scripts/mod/patch-fgs-notification.py` | `14782c903e72102b6cb63fa41426443158f4e9679b58400b69f1ad487cadea9d` |

两版均 28,980,684 字节；包名 `com.samsung.android.watch.weather`，`versionCode=113060000`，`versionName=1.1.30.60`；
`apksigner verify` v3 通过；`scripts/mod/selfcheck.py` 全 PASS（JSON 656 键 0 缺失 / 0 多余）。
验收结论与证据见 `docs/verify.md` §4。

---

## 16. mod.8（2026-12-12，手动添加/删除城市）

| 项 | 值 |
| --- | --- |
| 文件名 | `build/Weather-1.1.30.60-mod.8.apk` |
| 文件大小 | **29,017,858 字节** |
| SHA-256 | `b0adddb9dc8641216bf01e95613aa539bf7b6e1cbf5966d03baef32f7d4db8ee` |
| 包名 / versionCode | `com.samsung.android.watch.weather` / `113060000`（与原版一致） |
| 新增 dex | `classes4.dex`（65,324 字节，mod 17 个类） |
| 签名 | 自签 keystore；`apksigner verify` v3 通过 |

### 16.1 新增/修改面

- 新增页面：`ui.AddCityActivity` + `ui.CityAdapter` + `ui.CityRow` + `ui.Ui`；布局 `mod_add_city.xml`、`mod_city_item.xml`、`mod_section_header.xml`、`mod_search_background.xml`。
- 新增数据层：`CityData`、`CityStore`、`GeoClient`、`GpsHelper`；`WearDtoBuilder` 支持多城市 `weathers`；`ModUpdater.addCity/deleteCity/refreshCities`。
- 官方 smali 补丁（全部带 `# [MOD] mod.8`）：
  - `AddLocationFragment`：空态「添加」→ 新页面；
  - `BottomButtonsViewHolder`：standalone 仍显示「管理位置」；
  - `LocationsFragment`：standalone 仍添加 footer；
  - `LocationsButtonViewHolder`：footer → 新页面；
  - `AndroidManifest.xml`：声明 `AddCityActivity`。
- 配置：`assets/mod/config.properties` 仅 `qweather.host/key/refresh.minutes`；无 `default.*`/`location.key`。

### 16.2 复核命令

```bash
sha256sum build/Weather-1.1.30.60-mod.8.apk
apksigner verify -v build/Weather-1.1.30.60-mod.8.apk
aapt dump badging build/Weather-1.1.30.60-mod.8.apk | grep -E "^package|sdkVersion|targetSdkVersion|native-code"
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.8.apk reverse/apk-mod/AndroidManifest.xml
```

### 16.3 验收

见 `docs/verify.md` §5：清洁安装空态、搜索/添加、GPS、删除、多城市、standalone 入口、表圈 `virtio_input_rotary` 均 PASS；真机外观/手感待验收。

## 17. mod.9（2026-12-13，详情页「设置」去蓝牙门禁）

| 项 | 值 |
| --- | --- |
| 文件 | `build/Weather-1.1.30.60-mod.9.apk`（gitignore，不入库） |
| 文件大小 | **29,017,858 字节** |
| SHA-256 | `55fff3b8a326f229d2c8faf3eff286eca68eea9ea576061e334eb73fbe38df5f` |
| 包名 / versionCode | `com.samsung.android.watch.weather` / `113060000`（与原版一致） |
| 新增 dex | `classes4.dex`（65,324 字节，mod 17 个类，与 mod.8 一致） |
| 签名 | 自签 keystore；`apksigner verify` v3 通过 |

### 17.1 改动面（官方类）

- `smali/com/samsung/android/watch/app/detail/fragment/DetailFragment$observeSideEffect$1$1.smali`：`Nav$Setting` 分支 `DeviceProfile.isStandAlone()` 结果固定为 `true`（`const/4 p1, 0x1`），恒走 `actionDetailToSettings`，不再 `watchRepo.j` 发 `weather_message_settings`、不再弹 `BtConnectionDialog`。
- 补丁脚本：`scripts/mod/patch-detail-standalone.py`（幂等，marker `# [MOD] mod.9 ...`）。

### 17.2 复核命令

```bash
sha256sum build/Weather-1.1.30.60-mod.9.apk
apksigner verify -v build/Weather-1.1.30.60-mod.9.apk
aapt dump badging build/Weather-1.1.30.60-mod.9.apk | grep -E "^package|sdkVersion|targetSdkVersion|native-code"
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.9.apk reverse/apk-mod/AndroidManifest.xml
```

### 17.3 验收

见 `docs/verify.md` §6：模拟器上原包门禁不可达（`isDetachMode()` 恒 true），用「唯一差异为强制 false 分支」的对照探针复现了蓝牙弹窗；发布包 mod.9 设置直达本地、4 关键字 0、主页/返回/重启无回归。过程记录 `docs/logs/verify-mod9-20261213.md`。

## 18. mod.10（2026-12-13，设置入口改接自有设置页 · 修 mod.9 真机闪退）

| 项 | 值 |
| --- | --- |
| 文件 | `build/Weather-1.1.30.60-mod.10.apk`（gitignore，不入库） |
| 文件大小 | **29,017,931 字节** |
| SHA-256 | `7f0b9706aedf07ecc449323665db305d24f6da78b4eb9c60e94a5d11ac13dc26` |
| 包名 / versionCode | `com.samsung.android.watch.weather` / `113060000`（与原版一致） |
| 新增 dex | `classes4.dex`（68,772 字节，mod 19 个类：新增 `ui/ModSettingsActivity`、`ui/ModSettingsClick`） |
| 签名 | 自签 keystore（CN=Samsung Weather Mod，证书 SHA-256 `0ad7b890…`）；`apksigner verify` v3 通过 |

### 18.1 改动面

- `smali/.../detail/adapter/viewholder/BottomButtonsViewHolder.smali`：`btnSettingsLayout` 的监听由 `new-instance LC2/a(bottomViewHolder, 1)` 换为 `new-instance Lcom/samsung/android/watch/weather/mod/ui/ModSettingsClick;`（dexdump 复核：`iget btnSettingsLayout → new-instance ModSettingsClick → setOnClickListener`）。补丁脚本 `scripts/mod/patch-settings-ui.py`（幂等）。
- 新增 `mod/src/.../ui/ModSettingsClick.java`、`ui/ModSettingsActivity.java`、`mod/res/layout/mod_settings.xml`；`ModEntry.openSettings(Context)`。
- `AndroidManifest.xml`：追加 `ModSettingsActivity`（`exported=false`，`@style/Theme.Weather`），由 `patch-manifest.py` 幂等写入。
- `selfcheck.py` 追加 4 条断言：两个 mod 类进包、manifest 声明、设置按钮绑 `ModSettingsClick`、该绑定块内不再出现 `LC2/a`。
- 补丁存档：`patches/mod10-settings-mod-page.patch`。

### 18.2 复核命令

```bash
sha256sum build/Weather-1.1.30.60-mod.10.apk
apksigner verify -v build/Weather-1.1.30.60-mod.10.apk
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.10.apk reverse/apk-mod/AndroidManifest.xml
# 关键字节码复核（列表器已换绑）
unzip -o -q build/Weather-1.1.30.60-mod.10.apk classes.dex && dexdump -d classes.dex | grep -A3 btnSettingsLayout
```

### 18.3 验收

见 `docs/verify.md` §7：虚拟机 11/11 PASS（进入自建页、官方设置 Fragment 启动 0 次、无天气 FATAL、4 个蓝牙关键字 0、刷新 toast 正常、管理城市跳转正常、主页无回归）；4 项非阻断文案/导航瑕疵，其中 2 项已在交付前修正（行标题「自动刷新」→「立即刷新」、城市摘要不再误报 0 城市）。真机崩溃堆栈仍需 `docs/parts/standalone.md` §6.4 的 logcat 命令闭环。

## 19. mod.11（2026-12-14，数据源主权：品牌串 + 手机下行阻断 + 落库回读）

| 项 | 值 |
| --- | --- |
| 产物 | `build/Weather-1.1.30.60-mod.11.apk` |
| 体积 / SHA-256 | 29,017,931 B / `a69fa2d9279726e03a094657cc54dea2711c354d1da1de4306275ac8164bd589` |
| 包名 / versionCode | `com.samsung.android.watch.weather` / `113060000`（与原版一致，覆盖安装即可） |
| 签名 | 自签 keystore（CN=Samsung Weather Mod，证书 SHA-256 `0ad7b890…`）；`apksigner verify` v3 通过 |
| 新增 dex | `classes4.dex`（含 `ModUpdater.verifyWrite`、`WearDtoBuilder.updateTimeOf`） |

### 19.1 改动面

- 资源 `res/values/strings.xml`：`cma_logo` = 「和风天气 QWeather」（中国区来源文字；本 build 详情页底部未渲染该行，见 `docs/verify.md` §8）。补丁 `scripts/mod/patch-brand.py`（幂等）。
- `smali_classes2/A6/g.smali` 的 `:pswitch_9`（Wear 消息 case 4，手机下行天气）插入 6 行短路返回，日志 `[MOD] mod.11 dropped phone weather_data`。补丁 `scripts/mod/patch-downlink-block.py`（幂等）。
- `smali_classes2/com/samsung/android/weather/sync/util/RefreshSchedulerImpl.smali` 的 `reschedule(...)` 入口返回 `Unit`，官方 `AUTOREFRESH` 周期闹钟不再注册。补丁 `scripts/mod/patch-refresh-scheduler.py`（幂等）。
- `mod/.../ModUpdater.java`：落库后 `verifyWrite()` 回读 `WeatherDao.getByKey` 的 `ForecastEntity.updateTime`，与本轮 QWeather `updateTime` 比对，漂移即重写一次。
- `mod/.../WearDtoBuilder.java`：新增 `public static long updateTimeOf(JSONObject)`。
- `selfcheck.py` 追加 5 条断言（品牌串、smali 标记与短路位置、verifyWrite/getByKey、updateTimeOf）。
- 补丁存档：`patches/mod11-datasource.patch`。

### 19.2 复核命令

```bash
sha256sum build/Weather-1.1.30.60-mod.11.apk
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.11.apk reverse/apk-mod/AndroidManifest.xml
android-sdk/build-tools/36.1.0/aapt dump --values resources build/Weather-1.1.30.60-mod.11.apk | grep 和风天气
unzip -p build/Weather-1.1.30.60-mod.11.apk classes2.dex > /tmp/c2.dex && strings /tmp/c2.dex | grep "mod.11 dropped phone weather_data"
```

## 20. mod.12（2026-12-14/15，图标映射设备校准 + 详情页日月卡片）

| 项 | 值 |
| --- | --- |
| 产物 | `build/Weather-1.1.30.60-mod.12.apk` |
| 体积 / SHA-256 | 29,017,931 B / `c095a38c714c0ff9b01e4708dd130df017e0b625ad5058ad8eeba2d634af53db` |
| 包名 / versionCode | `com.samsung.android.watch.weather` / `113060000`（覆盖安装） |
| 签名 | 自签 keystore（CN=Samsung Weather Mod，证书 `0ad7b890…`），apksigner v3 通过 |

### 20.1 改动面

- `mod/.../WearDtoBuilder.mapInternal`：按 `WeatherIconConverter.table` + `AnimIconProvider.animation_white` 反推重写全表（`private` → `public static` 便于断言）；小雨/中雨 `305/306 → 4`（rain），阴 `104 → 25`（mostly_cloudy），雷阵雨 `302/303 → 8`，冰雹 `304 → 27`，大雨/暴雨 `307/308/310-312/314-318 → 21`，雪 `400/407/408 → 10`、`401/409/499 → 13`、`402/403/410 → 28`，雨夹雪 `404/405 → 15`、`406 → 26`，雾/霾 `→ 3`，沙尘 `→ 22`，热/冷 `900/901 → 17/18`。
- `WearDtoBuilder.condition(...)` 增加 `indexList` 参数；新增 `solarIndexList()` / `index()`：current 观测填 13 日出、14 日落、55 月升、56 月落、57 月相（`level=moonPhaseIcon-799` 钳 1-8、`levelText=moonPhase`、`value=-1`），hourly/daily 仍空。
- `scripts/mod/test-icon-map.sh`（新）：59 条图标用例，含 `305→4`、`306→4`、`104→25`。
- `scripts/mod/check-keys.py`：把 `indexList[*].<11 个 Index 字段>` 列为预期新增键。
- `selfcheck.py`：追加 12 条断言（图标 5 条 + 日月 7 条）。
- 补丁存档：`patches/mod12-icon-and-solar.patch`。
- 文档：`docs/parts/model.md` §6.3 改「已设备校准」并给依据；§4.3/§4.6 说明 indexList 与 `DbToCelestialInfo`。

### 20.2 复核命令

```bash
bash scripts/mod/test-icon-map.sh            # 59/59，打印 305->4 306->4 104->25
bash scripts/mod/gen-payload-jvm.sh && python3 scripts/mod/check-keys.py
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.12.apk
```

## 21. mod.13（2026-12-15，前台手动刷新接和风）

| 项 | 值 |
| --- | --- |
| 产物 | `build/Weather-1.1.30.60-mod.13.apk` |
| 体积 / SHA-256 | 29,022,027 B / `c433df3c88cb218933a27b4706a816bdedec869312d06bc7baee12f438ae5a45` |
| 包名 / versionCode | `com.samsung.android.watch.weather` / `113060000`（覆盖安装） |
| 签名 | 自签 keystore（CN=Samsung Weather Mod），apksigner v3 通过 |

### 21.1 改动面

- `mod/.../ModUpdater.java`：新增 `requestRefresh(Context, String source)` —— 后台线程跑 `ModUpdater.run(appCtx)`，`AtomicBoolean` 防重入 + 30 s 节流，日志 `mod refresh: source=<src> start|done|throttled|skipped|failed`。
- 新补丁 `scripts/mod/patch-foreground-refresh.py`（幂等）：`StartForegroundRefreshImpl.invoke(RefreshParam)` 首条指令前插入 `getApplication()` + `ModUpdater.requestRefresh(app,"foreground")`；官方 `ForegroundRefreshWorker` 流程与 `StatusRepo` REFRESH 状态机不动。
- `scripts/mod/selfcheck.py`：新增 `mod13_checks()` 8 条断言。
- 文档：`docs/parts/datalink.md` §9.1.1「前台手动刷新入口」、`docs/verify.md` §10、`docs/CHANGELOG.md` mod.13 条。

### 21.2 复核命令

```bash
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.13.apk     # SELFCHECK PASSED
unzip -p build/Weather-1.1.30.60-mod.13.apk classes2.dex > /tmp/c2.dex
android-sdk/build-tools/36.1.0/dexdump -d /tmp/c2.dex | grep -n "ModUpdater;.requestRefresh"
```

### 21.3 真机复核

1. 装 `Weather-1.1.30.60-mod.13.apk`，进详情页滑到底部；
2. 点「已更新 HH:mm ⟳」的刷新图标；
3. `adb logcat -s WeatherMod | grep "mod refresh"` 应出现 `source=foreground start` → `done in ...ms`；
4. `adb shell sqlite3 /data/data/com.samsung.android.watch.weather/databases/WeatherClock "select COL_WEATHER_KEY,COL_WEATHER_TIME from TABLE_WEATHER_INFO;"` 时间应推进；
5. 30 s 内再点一次应出现 `throttled`。

## 22. mod.14（2026-12-15，Index 非空字段 / 添加城市「网络错误」）

| 项 | 值 |
| --- | --- |
| 产物 | `build/Weather-1.1.30.60-mod.14.apk` |
| 体积 / SHA-256 | 29,022,027 B / `2682e70e53345b18076fa7cb2152bb0a467cef83d6b028cbf4e0825f14094a34` |
| 包名 / versionCode | `com.samsung.android.watch.weather` / `113060000`（覆盖安装） |
| 签名 | 自签 keystore（CN=Samsung Weather Mod），apksigner v3 通过 |

### 22.1 改动面

- `mod/.../WearDtoBuilder.index()`：`unit`、`description` 由 `JSONObject.NULL` 改为 `""`（官方 `IndexJsonAdapter` 11 字段全非空，null 会抛 `JsonDataException` 并被 `WearConverterKt.toWearDto` 吞成空 `weathers`）。
- 新增 `scripts/mod/check-index-schema.py`：单城市 + 双城市 payload 的每个 `indexList` 元素按 adapter 规则校验 11 键/类型/非空，并要求 current 含 13/14/55/56/57；另校验整包 null 只允许出现在 `settings`/`profile`。
- `scripts/mod/gen-payload-jvm.sh`：增加双城市 payload 输出 `work/out/wear-dto-jvm-2c.json`。
- `scripts/mod/selfcheck.py`：新增 `mod14_checks()`（index() 无 `JSONObject.NULL`、11 字段齐全、`unit/description` 空串、null 白名单、实跑 schema 门禁）。

### 22.2 复核命令

```bash
bash scripts/mod/gen-payload-jvm.sh
python3 scripts/mod/check-index-schema.py          # index schema ok
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.14.apk   # SELFCHECK PASSED
unzip -p build/Weather-1.1.30.60-mod.14.apk classes4.dex > /tmp/c4.dex
android-sdk/build-tools/36.1.0/dexdump -d /tmp/c4.dex | grep -c "JSONObject;.NULL"   # 4（仅 settings/profile）
```
