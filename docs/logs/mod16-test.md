# mod.16 测试线记录：包体/签名/dex/资源/配置取证与真机部署取证清单

- 日期：2026-12-21（CST）
- 分支：`feat/mod9-detail-standalone`
- 基线 HEAD（构建线产物）：`04a000bb1d4478d941f6a45b875b26ca855f8592`（短 `04a000b`）
- 构建交接：`docs/logs/mod16-build.md`；逆向交接：`docs/logs/mod16-reverse.md`
- 被测产物：`build/Weather-1.1.30.60-mod.16.apk`（29026050 B）
- 测试性质：**只读静态取证 + 回归脚本 + 夹具安全断言**。未启动 QEMU/AVD/VM、未执行 `adb install`、未连接真机；运行期渲染/联网/真机日志留待用户侧按 §7 清单执行。
- 凭据：未读取/打印 `local.properties` 与 `config.properties` 中的 host/key；夹具扫描不含 32 位密钥。

## 0. 结论摘要

| 项 | 结果 |
| --- | --- |
| 分支/HEAD | 与构建线一致：`feat/mod9-detail-standalone` @ `04a000b`，取证时工作区干净 |
| 环境 | `adb devices -l` 列表为空（无真机/模拟器）；无 `qemu`/`kvm`/`libvirt`/`virtualbox`/`emulator`/`genymotion` 进程；`/dev/kvm` 不存在 |
| APK 完整性 | 字节数 `29026050`、SHA-256 `b92fa497…1b906a30` 与构建报告**完全一致** |
| 签名 | `apksigner verify` = `Verifies`；仅 v3 scheme=true；v1/v2/v3.1/v4=false；证书 `CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN`，SHA-256 `0ad7b890…aee4c79` |
| 版本/包名 | `com.samsung.android.watch.weather`；versionName `1.1.30.60`，versionCode `113060000`；minSdk 30 / targetSdk 36 |
| dex 对比（vs mod.15） | `classes3.dex` 逐字节相同；`classes.dex`/`classes2.dex`/`classes4.dex` 哈希变化。功能性差异：ModSettingsActivity/Click 移除（classes4 + classes.dex）、`GalaxyStoreManager.getAvailable()` 恒 false（classes2）、设置监听器回滚官方 `LC2/a`（classes.dex）；其余为 dex 重编译的类序号/混淆名重排 |
| classes4 注入 | 含 `insightContentDtos`/`insightContentList`/`insightType`/`showDetail`/`additionalInfoJson` 字面量；7 套中文洞察标题与模板文案在位；**不含** `ModSettingsActivity`/`ModSettingsClick` |
| 官方 dex 补丁 | ① `BottomButtonsViewHolder` 设置按钮监听恢复 `LC2/a(holder, I=1)`，无 mod.10 `ModSettingsClick`；② `GalaxyStoreManager.getAvailable()Z` 方法体仅 `const/4 v0,0; return v0`，无 `getPackageManager`/`getPackageInfo`/samsungapps 查询；③ `DetailInsightCardStateProvider.invoke` 在 `isChina()` 后 `const/4 v1,0x0`（跳过 China 门禁），`isEmpty()` 空数据门禁保留；④ `DetailFragment$observeSideEffect$1$1` 保留 mod.9 `Nav$Setting` 恒 standalone → `actionDetailToSettings()` |
| Manifest | 解码 XML 中**无** `ModSettingsActivity`/`ModSettingsClick` 声明 |
| 资源 | `weather_settings_preference.xml`：`PRIVACY` 之后插入 `MOD_INFO` Category，3 条 `CustomPreference`（刷新方式/版本/说明）；`values` 与 `values-zh-rCN` 均含 `mod_settings_version=1.1.30.60-mod.16`；中文「刷新方式」「每 30 分钟 · 手动」「版本」「说明」「独立联网版：不依赖手机与蓝牙。」在位，英文 fallback 在位；`res/layout/mod_settings.xml` **不存在** |
| 配置 | `assets/mod/config.properties`：`refresh.minutes=30`；共 3 行（host/key/refresh），key 未打印；`local.properties` `mod.refresh.minutes=30`，`inject-config.sh` `REFRESH=30`，三处口径一致 |
| 回归 | `selfcheck.py` 退出 0，`SELFCHECK PASSED`，0 FAIL（255 行 `PASS:` 前缀；构建报告口径 256 PASS/0 FAIL，差额为汇总行前缀差异）；`check-index-schema.py` 退出 0（14/28 index、alerts 9 键、insights 13 键）；`test-icon-map.sh` 59/59 ok；`check-keys.py` 0 missing / 0 extra |
| 夹具安全 | `work/out/wear-dto-jvm*.json` 与 `work/samples/wearmessage-from-qweather.json` 无 32 位十六进制密钥、无凭据字段；产物/夹具/`local.properties`/APK 均被 `.gitignore` 忽略 |
| 待真机验证 | R-1 `supportInsightCard` 二次拦截、R-2 家长同意远端、R-4 三星框架路径镜像内不可复现、R-7 30 分钟功耗、表圈焦点/布局、预警过期后文案回退（见 §8） |

> **环境限制备注**：本云主机无 KVM（`/dev/kvm` 不存在）、无 adb 设备、无运行中 VM；`/tmp/user` 为独立 `/dev/pmem2` ext4（DAX）挂载点，会话周期内会被清空，临时解包目录不跨命令持久保留，取证在单次命令内完成、结束后清理。

---

## 1. 环境取证（无设备 / VM 空闲）

命令（先加载工具链）：

```bash
cd /home/user/samsung-weather
source scripts/env-toolchain.sh
adb version
adb devices -l
ps -eo pid,comm,args | grep -Ei 'qemu|kvm|libvirt|virtualbox|emulator|vdex|genymotion' | grep -v grep
ls -l /dev/kvm
```

原始输出摘要：

- `adb version`：Android Debug Bridge 1.0.41（37.0.3-16887417），路径 `android-sdk/platform-tools/adb`。
- `adb devices -l`：daemon 启动成功，**List of devices attached 为空**，无真机/模拟器/无线调试设备。
- 进程扫描：无 `qemu-system`/`kvm`/`libvirtd`/`VirtualBox`/`emulator`/`genymotion` 命中（仅有浏览器 chrome 进程被关键词误匹配，已排除）。
- `/dev/kvm`：`No such file or directory`——主机不提供硬件虚拟化，本线无法在本机拉起带三星框架的镜像复测。

## 2. APK 校验（只读）

### 2.1 文件与哈希

```bash
ls -l build/Weather-1.1.30.60-mod.16.apk
sha256sum build/Weather-1.1.30.60-mod.16.apk
```

| 项 | 实测 | 构建报告 | 一致 |
| --- | --- | --- | --- |
| 字节数 | `29026050` | `29026050` | ✅ |
| SHA-256 | `b92fa49711006e58bf89e3dd74ec9f757c2e7fcd78bc03648e4bbfd51b906a30` | 同左 | ✅ |

### 2.2 签名

```bash
apksigner verify --print-certs -v build/Weather-1.1.30.60-mod.16.apk
```

- 结论：`Verifies`（exit 0）；`Number of signers: 1`。
- Scheme：v1=false、v2=false、**v3=true**、v3.1=false、v4=false；SourceStamp=false（与 mod.9~mod.15 历史构建一致的既有签名形态）。
- 证书 DN：`CN=Samsung Weather Mod, OU=dev, O=self, L=Foshan, ST=Guangdong, C=CN`；SHA-256 `0ad7b8903d9e85b184d15675a89419dd1ce5a964e677f0f516e172908aee4c79`；SHA-1 `9ed399b89f681cf4f62b419f31b2f9d737300cba`；RSA 2048。

### 2.3 badging

```bash
aapt dump badging build/Weather-1.1.30.60-mod.16.apk
```

- `package: name='com.samsung.android.watch.weather' versionCode='113060000' versionName='1.1.30.60'`
- `sdkVersion:'30'` / `targetSdkVersion:'36'`；`compileSdkVersion='36'`。
- 与构建报告「versionCode 113060000 / versionName 1.1.30.60 / 包名」一致 ✅。

## 3. dex 级取证

### 3.1 解包与哈希对比（mod.15 vs mod.16）

临时目录 `/tmp/user/mod16-wk/`，`unzip` 分别解包后逐 dex 计算 SHA-256：

| dex | mod.15 大小 / SHA-256 前缀 | mod.16 大小 / SHA-256 前缀 | 结论 |
| --- | --- | --- | --- |
| `classes.dex` | 8726032 / `ed43fcb8…` | 8725956 / `02d31bcd…` | **变化**（设置监听器回滚，见 §3.4） |
| `classes2.dex` | 8199492 / `86319618…` | 8199380 / `c302abc3…` | **变化**（GalaxyStoreManager 恒 false，见 §3.4） |
| `classes3.dex` | 418872 / 同 | 418872 / 同 | **逐字节相同** |
| `classes4.dex` | 80348 / `3bf889cc…` | 80504 / `d70e0fc5…` | **变化**（ModSettings 移除 + 洞察注入，见 §3.2/§3.3） |

> 任务书预判「仅 classes4.dex 变化」与实测不符：`classes.dex`/`classes2.dex` 哈希亦变化。逐项核对后，功能性变更分别对应设置监听回滚与 GalaxyStore 闸门补丁；其余差异为 dex 重编译导致的类序号/混淆名重排（类描述符 diff 中 `LX;`/`LM;`/`Lq;`/`LQ;` 等单字母混淆类归属变化，无新增业务类）。

### 3.2 classes4.dex 类清单差异

mod.15 → mod.16 在 `classes4.dex` 中**移除**的类：

- `Lcom/samsung/android/watch/weather/mod/ui/ModSettingsActivity;`
- `Lcom/samsung/android/watch/weather/mod/ui/ModSettingsActivity$1;`
- `Lcom/samsung/android/watch/weather/mod/ui/ModSettingsActivity$2;`
- `Lcom/samsung/android/watch/weather/mod/ui/ModSettingsActivity$3;`
- `Lcom/samsung/android/watch/weather/mod/ui/ModSettingsClick;`
- 附带移除 `Landroid/widget/LinearLayout;` / `LinearLayout$LayoutParams;` 引用（被删自建设置页代码专用）。

其余 mod 类（`CityData/CityStore/GeoClient/GpsHelper/ModBridge/ModConfig/ModCont/ModEntry/ModReceiver/ModScheduler/ModUpdater/QWeatherClient/AddCityActivity/CityAdapter/CityRow/Ui/WearDtoBuilder` 等）在两版均保留。

**全 dex 扫描**：mod.16 任一 dex 中 `ModSettingsActivity`/`ModSettingsClick` 字符串计数为 0；mod.15 中两者同时存在于 `classes4.dex` 与 `classes.dex`（对照 `build/mod15-selfcheck.log`：`ModSettingsActivity declared` / `settings button bound to ModSettingsClick` PASS）。

### 3.3 classes4.dex 洞察字面量与中文模板

mod.16 `classes4.dex` 字符串计数（`grep -ao`）：

- `insightContentDtos` ×1、`insightContentList` ×1、`insightType` ×1、`showDetail` ×1、`additionalInfoJson` ×1。
- 中文标题各 ×1：「天气提醒」「出行留意」「紫外线强」「空气质量」「温差提醒」「风力提醒」「今日天气」。
- 中文模板片段各 ×1：「请留意天气变化」「出门记得带好雨具」「注意防晒」「注意增减衣物」「请注意防风」「体感」。
- 对照：mod.15 `classes4.dex` 中「天气提醒」计数为 0（无中文洞察文案）；`insightContentDtos` 字面量在 mod.15 已存在（schema 字段引用），mod.16 新增的是拼装方法与文案。

### 3.4 官方 dex 补丁复核（`dexdump -d` 反汇编）

#### 3.4.1 BottomButtonsViewHolder — 设置监听回滚官方 `LC2/a`

- 类：`…/detail/adapter/viewholder/BottomButtonsViewHolder;`（`classes.dex`）。
- 构造方法内 `btnSettingsLayout` 分支：`new-instance v4, LC2/a;` → `const/4 v0, #int 1` → `invoke-direct {v4, v2, v0}, LC2/a;-><init>(BottomButtonsViewHolder;I)V` → `setOnClickListener`。
- 官方内部类 `LC2/a`（`C2.a.<init>(BottomButtonsViewHolder, I)V`）在 dex 中存在；方法体内**无** `ModSettingsClick` 引用、无 mod.10 标记段（smali 工作副本 `BottomButtonsViewHolder.smali` 同为官方 3 行回滚，无 mod.10 注释）。

#### 3.4.2 GalaxyStoreManager.getAvailable — 恒 false

- 类：`…/interworking/store/galaxy/GalaxyStoreManager;`（`classes2.dex`）。
- mod.16 `getAvailable()Z`：`.locals 1`（寄存器 1，指令 2 单元）——`const/4 v0, #int 0`；`return v0`。方法体内**无** `getPackageManager`/`getPackageInfo`/`com.sec.android.app.samsungapps` 查询调用（samsungapps 包名字符串仍在字符串池，但不被本方法引用）。
- 对照 mod.15：`getAvailable()Z` `.locals 4`（寄存器 5，34 指令单元），含 `getPackageManager()` → `getPackageInfo("com.sec.android.app.samsungapps", 0x80)` 原链。
- smali 工作副本 marker：`# [MOD] mod.16 force Galaxy Store unavailable: skip update-check remote/deviceidservice chain on real device`（`GalaxyStoreManager.smali:122`）。

#### 3.4.3 DetailInsightCardStateProvider.invoke — 跳过 China 门禁

- 类：`…/detail/state/provider/DetailInsightCardStateProvider;`（`classes.dex`）。
- `invoke(Weather)DetailInsightCardState;` 方法体：`getInsightContent().isEmpty()` → `move-result v1` → `if-nez v1, :cond_visible`（空列表门禁保留）；随后 `invoke-virtual {v1}, WeatherRegionProvider;->isChina()Z`，紧跟 **`const/4 v1, #int 0`**（无 `move-result v1`），再 `if-nez v1, :cond_visible`。即 China 判定结果被恒置 0，CN profile 下卡片不再整体 Gone；无洞察数据时仍隐藏空卡片。
- smali 工作副本 marker：`# [MOD] mod.16 force insight card visible regardless of region (skip isChina gate)`（`DetailInsightCardStateProvider.smali:2751`）。
- 旁证：`DetailItemStateProvider` 内另一处 `isChina()` 调用仍为原始 `move-result v1`（仅用于卡片清单选择，未被补丁改动）。

#### 3.4.4 DetailFragment$observeSideEffect$1$1 — 保留 mod.9 直达设置

- 类：`…/detail/fragment/DetailFragment$observeSideEffect$1$1;`（`classes.dex`）。
- `Nav$Setting` 分支：`getDetailViewModel().getDeviceProfile()` → **`const/4 v5, #int 1`** → `if-eqz v5, :cond_phone`；standalone 分支经 `access$getNavController$p` → `DetailFragmentDirections$Companion.actionDetailToSettings()` 直达官方 `SettingsFragment`。mod.9 补丁保留未回滚。
- smali 工作副本 marker：`# [MOD] mod.9 open in-watch Settings in standalone: skip isStandAlone()/phone message`（`DetailFragment$observeSideEffect$1$1.smali:564`）。

#### 3.4.5 Manifest 无 ModSettings 活动

`apktool d -f -s` 解码后的 `AndroidManifest.xml` 中 `ModSettings` 计数为 0；smali 工作副本 `reverse/apk-mod/AndroidManifest.xml` 同样无 `ModSettingsActivity` 声明。

## 4. 资源与配置取证

### 4.1 设置偏好 XML

`res/xml/weather_settings_preference.xml`（apktool 解码，顺序即渲染顺序）：

| 行 | 节点 | 说明 |
| --- | --- | --- |
| 4 | `CustomPreference` `key=WATCH_APP_TITLE` | 原厂标题项 |
| 5–9 | `PreferenceCategory key=GENERAL` | 单位 / 当前位置 / 自动刷新 |
| 10–14 | `PreferenceCategory key=PRIVACY` | 隐私政策 / 权限 / 关于 |
| **15–19** | **`PreferenceCategory key=MOD_INFO`** | **mod.16 新增，位于 `PRIVACY` 之后、末尾空 Category 之前** |
| 16 | `CustomPreference` `title=@string/mod_info_refresh_title` `summary=@string/mod_info_refresh_summary` | 刷新方式 |
| 17 | `CustomPreference` `title=@string/mod_info_version_title` `summary=@string/mod_settings_version` | 版本 |
| 18 | `CustomPreference` `title=@string/mod_info_about_title` `summary=@string/mod_info_about_summary` | 说明 |

3 条均 `android:persistent="false"`、`app:seslwIsResizeEnabled="true"`；无业务 `android:key`、未加 `selectable=false`（与逆向 §3.4.2/§3.4.3 设计一致）。

### 4.2 字符串资源

`res/values-zh-rCN/strings.xml`：

- `mod_info_refresh_title` =「刷新方式」
- `mod_info_refresh_summary` =「每 30 分钟 · 手动」
- `mod_info_version_title` =「版本」
- `mod_info_about_title` =「说明」
- `mod_info_about_summary` =「独立联网版：不依赖手机与蓝牙。」
- `mod_settings_version` = `1.1.30.60-mod.16`

`res/values/strings.xml`（英文 fallback）：

- `Refresh` / `Every 30 minutes · Manual` / `Version` / `About` / `Standalone online mode: no phone or Bluetooth required.`
- `mod_settings_version` = `1.1.30.60-mod.16`（中英同值）。

### 4.3 残留布局清理

`find res -name 'mod_settings.xml'` 无结果；`res/layout/` 内 mod 布局仅剩 `mod_add_city.xml`、`mod_city_item.xml`、`mod_section_header.xml`；mod.10 自建设置页布局 `mod_settings.xml` 已移除 ✅。

### 4.4 注入配置

`assets/mod/config.properties`（3 行，仅核对 refresh 行，host/key 值不打印）：

- `refresh.minutes=30` ✅
- 另含 `qweather.host`、`qweather.key` 两行（值隐藏，未读取/落盘）。

口径对齐：`local.properties` `mod.refresh.minutes=30`；`scripts/mod/inject-config.sh` `REFRESH=30`；`ModConfig` 默认 30（构建交接 §2）。文案「每 30 分钟 · 手动」与行为口径一致。

## 5. 回归脚本与样例夹具

### 5.1 门禁脚本（只读运行）

| 脚本 | 退出码 | 输出摘要 |
| --- | --- | --- |
| `python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.16.apk` | 0 | `SELFCHECK PASSED`；`PASS:` 前缀 255 行、`FAIL:` 0 行；覆盖 APK/dex、Manifest、Badging、Builder、UI patch、mod.11~15 既有门禁、mod.16 洞察 + 原生设置、Config、JSON key set |
| `python3 scripts/mod/check-index-schema.py` | 0 | `wear-dto-jvm.json`: 1 weathers / 14 index；`wear-dto-jvm-2c.json`: 2 weathers / 28 index；`index schema ok (11 fields non-null, 14 current types, alerts 9 keys, insights 13 keys)` |
| `bash scripts/mod/test-icon-map.sh` | 0 | `icon map: 59/59 cases ok` |
| `python3 scripts/mod/check-keys.py` | 0 | `sample keys: 656, generated keys: 689`；`key set matches sample: 0 missing, 0 extra` |

### 5.2 洞察样例（JVM 生成 payload）

`work/out/wear-dto-jvm.json`（单城市）与 `work/out/wear-dto-jvm-2c.json`（双城市）每城市各 1 条洞察：

- 13 键齐全：`insightType, order, showNotification, showWidget, showDetail, showDefault, title, content, shortContent, defaultContent, url, timeDescription, additionalInfoJson`。
- 样例命中预警分支（分支 1）：`title=天气提醒`；`content=当前有 2 条预警，请留意天气变化。`；`insightType=28`、`order=0`、`showDetail=true`、`additionalInfoJson=""`。
- title/content 非空、中文、无换行/制表（schema 门禁已断言）。

### 5.3 夹具密钥安全

- 扫描 `work/samples/wearmessage-from-qweather.json`、`work/out/wear-dto-jvm.json`、`work/out/wear-dto-jvm-2c.json`：无 32 位十六进制密钥串；顶层键为 `msgType/dataType/value`（样例信封）或 `timeStamp/settings/weathers/profile`（生成包），无 `appid/secret/token/apiKey` 字段。
- `git check-ignore` 确认：`work/out/wear-dto-jvm.json`、`work/samples/wearmessage-from-qweather.json`、`local.properties`、`build/Weather-1.1.30.60-mod.16.apk` 均被忽略，不进 git。

## 6. 取证产物与清理

- 临时解包/反汇编目录：`/tmp/user/mod16-wk/`（m15、m16 解包、apktool 解码、`dexdump` 文本）。
- 取证结束后清理：`rm -rf /tmp/user/mod16-wk`（注：`/tmp/user` 为 pmem2 DAX 挂载点，宿主侧周期会清空，目录本身不可删除）。
- 仓库内未新增/修改任何代码、脚本、资源、APK；本线仅落盘 §7 对应测试日志与部署记录。

## 7. 真机（Galaxy Watch 4 Classic LTE，CN 固件 / 已配对手机场景）部署与取证清单

> 目标设备：Galaxy Watch 4 Classic LTE，Wear OS 6 / One UI 8。以下步骤在真机或带三星框架的镜像上执行；本云主机无设备/无 KVM，未代跑。

### 7.1 无线 ADB 连接

1. 手表：设置 → 系统 → 开发者选项 → 无线调试 → 打开 → 使用配对码配对设备。
2. 电脑侧：`adb pair <手表IP>:<配对端口>`（配对码见手表），再 `adb connect <手表IP>:<调试端口>`；`adb devices -l` 应见到设备 `device` 状态。

### 7.2 安装

```bash
# APK 在执行 adb 的电脑上（云电脑产物先取到本地，或 push 到手表后安装）
adb install -r -t build/Weather-1.1.30.60-mod.16.apk
```

- 同签名、同 versionCode，`-r` 覆盖安装，本地城市配置保留；正常无需卸载/清数据。
- 若提示签名与已安装版本不一致（非本 mod 线证书），需先卸载再安装（会清除本地城市数据）；尽量沿用既有 mod 安装方式覆盖升级。
- 安装成功判据：`Success`。

### 7.3 设置入口与原生设置页（mod.9 闪退修复回归）

路径：主表盘 → 天气 → 进入城市详情页 → 底部「设置」。

预期：

- 点击**不闪退**，直达官方 `SettingsFragment`（单位 / 使用当前位置 / 自动刷新 / 隐私 / 权限 / 关于等原厂项）。
- 滚动到底部 `MOD_INFO` 区，可见 3 条原厂样式说明项：
  1. 刷新方式 — 每 30 分钟 · 手动
  2. 版本 — 1.1.30.60-mod.16
  3. 说明 — 独立联网版：不依赖手机与蓝牙
- 旋转表圈可在条目间正常滚动/聚焦，无焦点卡死、布局溢出或异常高亮；点击 3 条说明项无跳转、无副作用（未知 key，`onPreferenceClick` 返回 false）。
- 对比 mod.9 闪退修复：重启手表后多次进出设置页（≥3 次），观察是否复现 FATAL。

logcat 过滤（设置页打开前后各抓一段）：

```bash
adb logcat -v threadtime | grep -E 'AndroidRuntime|FATAL EXCEPTION|SettingsFragment|GalaxyStoreManager'
```

- 预期：无 `FATAL EXCEPTION`、无 `AndroidRuntime` 崩溃栈；`GalaxyStoreManager.getAvailable()` 路径不再进入 `fetch()` / `GetOAId` / deviceidservice 链。
- 刷新后导出全量缓冲备查：`adb logcat -d > mod16-settings.log`。

### 7.4 AI 洞察卡片（详情页）

前提：样例预警分支已离线构造；真机按实际天气/预警数据走对应分支。

1. 下拉刷新或前台刷新后进入详情页，向下滚动；预期出现独立「AI 洞察」卡片（region 门禁已绕过，CN profile 下不再隐藏）。
2. 卡片 title/content 为中文，随实际天气/预警变化：
   - 有预警 →「天气提醒」/「当前有 N 条预警，请留意天气变化。」
   - 雨/雪/雷 →「出行留意」分支；UV ≥6 →「紫外线强」；AQI 差 →「空气质量」；温差 ≥10℃ →「温差提醒」；大风 →「风力提醒」；兜底 →「今日天气」。
   - 无预警城市（如佛山预警过期）应回退 UV / 空气质量 / 温差 / 大风 / 兜底分支，文案非空、无占位符、无换行。
3. 多城市时，每城市 payload 只含本城洞察（按 `locationKey` 隔离，不串城市）。

### 7.5 截屏取证

```bash
# 设置页
adb exec-out screencap -p > mod16-native-settings.png
# 详情页 AI 洞察卡片
adb exec-out screencap -p > mod16-detail-insight.png

# 备选：设备端落盘后 pull
adb shell screencap -p /sdcard/mod16-native-settings.png && adb pull /sdcard/mod16-native-settings.png ./
adb shell screencap -p /sdcard/mod16-detail-insight.png && adb pull /sdcard/mod16-detail-insight.png ./
```

### 7.6 异常判定

- 设置页闪退：抓 `FATAL EXCEPTION` 堆栈，对照逆向 §3.1 链（`GetAppUpdateState` / `GetOAId` / deviceidservice）；若家长同意远端抛非白名单异常，按 R-2 记录堆栈后再补兜底。
- 洞察卡片不出现：先核 R-1（profile 规则位 `supportInsightCard` 是否二次拦截）；检查 logcat 中 `insightContent` 空/被过滤路径。
- 文案异常：空串、占位符 `%1$s`、换行/制表、串城市内容均记为缺陷。

## 8. 已知未验证项（本线静态/JVM 无法覆盖，需真机确认）

| 编号 | 未验证项 | 现状证据 | 真机观察点 |
| --- | --- | --- | --- |
| R-1 | `supportInsightCard` 二次拦截：China 门禁补丁只改 `DetailInsightCardStateProvider.invoke` 调用点，未核 `WearProfileDto` 规则位是否在其他路径二次隐藏 Insight | 静态反编译未见 provider 再读 profile 规则卡 Insight（逆向 §2.3） | 真机装包后先看卡片是否出现；仍隐藏则补查 profile 规则位消费链 |
| R-2 | 家长同意远端 `getRemoteParentConsentState`：条件触发（Waiting 态），重签名环境理论上可能抛非白名单异常 | 初始态多为 Idle/Success，非设置页打开必触发（逆向 §3.1.3） | 设置页多次进出、重启后复测；若崩按堆栈定位再加家长同意链兜底 |
| R-4 | 模拟器/本云主机无三星框架，`getAvailable()` 路径镜像内天然 false，Galaxy Store 闸门补丁效果只能真机/带框架镜像复测 | `/dev/kvm` 不存在；无 VM 进程 | 真机设置页打开不崩、不进 deviceidservice 链即视为通过 |
| R-7 | 30 分钟刷新间隔功耗：AlarmManager 周期在 WLAN 常驻场景下的耗电未实测 | 配置三处已统一为 30（构建交接 §2） | 长待机观察电量与刷新频率；如回调 60 分钟需同步改文案与三处配置 |
| — | 表圈焦点/布局：3 条说明项保持可聚焦以兼容表圈导航，焦点移动、选中高亮、长文案换行是否正常未真机核验 | 资源未加 `selectable=false`（逆向 §3.4.2） | 表圈逐项滚动聚焦；无误触高亮、无布局溢出 |
| — | 预警过期后文案回退：无预警城市走 UV/AQI/温差/大风/兜底分支的实际文案与空值安全回落未真机核验 | 离线模板 7 分支确定性生成（逆向 §2.4.3） | 无预警城市刷新后逐分支对照 title/content |
| — | 28 型洞察不随时间过期（`isExpired` 仅覆盖 ShortTermPrecipitation）；文案时效口径见逆向 R-3 | 28 型 `isExpired` 恒 false | 记录在案，本版不处理 |

## 9. 复现命令与清理

```bash
cd /home/user/samsung-weather
source scripts/env-toolchain.sh

# 环境
adb devices -l
ps -eo pid,comm,args | grep -Ei 'qemu|kvm|libvirt|virtualbox|emulator|genymotion' | grep -v grep

# 完整性 / 签名 / badging
sha256sum build/Weather-1.1.30.60-mod.16.apk
apksigner verify --print-certs -v build/Weather-1.1.30.60-mod.16.apk
aapt dump badging build/Weather-1.1.30.60-mod.16.apk

# 回归
python3 scripts/mod/selfcheck.py build/Weather-1.1.30.60-mod.16.apk
python3 scripts/mod/check-index-schema.py
bash scripts/mod/test-icon-map.sh
python3 scripts/mod/check-keys.py

# 资源解码（临时目录）
apktool d -f -s build/Weather-1.1.30.60-mod.16.apk -o /tmp/user/mod16-wk/m16-res

# 清理
rm -rf /tmp/user/mod16-wk
```
