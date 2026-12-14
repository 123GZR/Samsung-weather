# Wear 下行入口与 A6/g 分发只读盘点（2026-12-14）

> 范围：`/home/user/samsung-weather`，仅静态读取 `reverse/jadx/sources` 与 `reverse/apk-mod`。未修改仓库源码、未使用 adb、未构建。
> 重要快照事实：`reverse/apk-mod/smali_classes2/A6/g.smali` 在本次分析时已存在 `[MOD] mod.11 dropped phone weather_data` 提前返回（第 325–330 行），其后原 `WearDto → LB3/u` 代码成为不可达代码（第 331–395 行）。以下“官方链”指该提前返回之前的原始静态逻辑。

## 0. 结论摘要

1. 手机天气主数据走 **DataItem 路径** `/samsung_weather/data/weather_data`，由 `WeatherWearableListenerService.h(La2/d;)` 接收，取 `weather_dto` 字节数组、转 `WearDto` 后投入 `A3/d`（wearDataBus）。
2. `A6/g` 的 case 4（packed index `0x4` → `:pswitch_9`）是 `WearDto` 进入 `LB3/v` 协程并最终调用 `LB3/u` 的合并 lambda 分支；但它不是全 App 唯一 Room 写入点，也不是设置/单位/profile 的独立消息 case。
3. 设置、单位、profile、天气列表、预览、自动刷新恢复和同步都在同一个 `WearDto → LB3/u` 顺序流程中；在 `:pswitch_9` 开头直接返回会一并跳过这些动作。
4. case 3（`:pswitch_a`）只走 `LB3/k → LB3/j` 的刷新状态写入，不写天气实体；但 `LB3/k` 是另一个独立的 `A3/d` 收集者，阻断 `A3/d` 发射才会同时停掉它。
5. 若目标仅是“不写手机天气列表”，更精确的断点是 `B3/u.smali:163` 后跳过 `LX2/s.invoke`；若目标是“完全不处理手机 weather_data 包”，可在 `A3/a.invokeSuspend` 发射前返回，或在服务端 path 匹配后跳到下一个 DataItem。

---

## 1. Wear 接收入口、path 常量与总线分发

### 1.1 服务与回调入口

`com.samsung.android.watch.weather.service.WeatherWearableListenerService`：

- 类声明与接口：`reverse/apk-mod/smali/com/samsung/android/watch/weather/service/WeatherWearableListenerService.smali:1-8`
  - `super Landroid/app/Service;`
  - `implements La2/h;`
  - `implements La2/b;`
- Message 回调：`b(Lcom/google/android/gms/wearable/internal/zzgn;)V`，第 **133** 行。
- DataItem 回调：`h(La2/d;)V`，第 **509** 行。
- `onBind` 兼容 Wearable listener action：第 **906** 行起。
- 服务字段：
  - `q:LA3/d;` = wearDataBus，第 **61** 行；
  - `r:LA3/j;` = wearMessageBus，第 **63** 行。

### 1.2 path 常量定义

实际 Android 资源值在：

- `reverse/apk-mod/res/values/strings.xml:707-711`

```xml
707: <string name="weather_path_data">/samsung_weather/data/weather_data</string>
708: <string name="weather_path_message">/samsung_weather/message/weather_message</string>
709: <string name="weather_path_mobile_condition_message">/samsung_weather/message/weather_condition_message</string>
710: <string name="weather_path_noti_message">/samsung_weather/message/weather_noti_message</string>
711: <string name="weather_path_prefix">samsung_weather</string>
```

资源 ID 映射：

- `reverse/apk-mod/smali_classes2/com/samsung/android/weather/wear/service/R$string.smali:502-508`
  - `weather_path_data = 0x7f110316`（502）
  - `weather_path_message = 0x7f110317`（504）
  - `weather_path_noti_message = 0x7f110319`（508）

Kotlin 常量类只定义 DataMap key 和 message `dataType`，不定义上述 path 字符串：

- `reverse/jadx/sources/com/samsung/android/weather/wear/service/WeatherWearConstant.java:19-39`：`weather_message_*` 类型常量。
- 同文件第 **77-84** 行：
  - `WEATHER_DATA_MAP_KEY = "weather_dto"`
  - `WEATHER_NOTIFICATION_MAP_KEY = "weather_noti_dto"`
- smali 字段：`reverse/apk-mod/smali_classes2/com/samsung/android/weather/wear/service/WeatherWearConstant$DataType.smali:60-92`。

**没有** `/weather_settings`、`/weather_profile`、`/weather_units` 这类独立 path。设置、profile、单位是 `WearDto` 内字段；`weather_message_settings` 是消息 `dataType`，不是 DataItem path。

### 1.3 DataItem 主链路：`/weather_data`

`WeatherWearableListenerService.h(La2/d;)`：

1. 遍历 DataItem：第 **518-535** 行。
2. 取 `weather_path_data` 资源：第 **549-551** 行。
3. 从 DataMap 取 `path` 并 `Uri.getPath()`：第 **583-595** 行。
4. path 不相等则跳回循环顶部 `:cond_0`：第 **599** 行；相等时第 **601** 行 `goto :goto_0` 继续处理。
5. 取 DataMap key `weather_dto`：第 **710-712** 行。
6. 非空时调用 `WearConverterKt.toWearDto([B)`：第 **771-775** 行。
7. 创建 `A3/a` 协程并投递：第 **877-879** 行。

`A3/a.invokeSuspend`：

- 日志 `"data on bus"`：`reverse/apk-mod/smali/A3/a.smali:99-105`。
- 取 `A3/d.a` 并 `emit(WearDto)`：第 **107-115** 行。

`A3/d` 是数据总线：

- 字段 `a:Lt6/Z;`：`reverse/apk-mod/smali/A3/d.smali:7`。
- 构造为 replay=0、buffer=7 的 SharedFlow：第 **11-28** 行。
- `a(LW4/b;LO4/c;)` 注册收集者：第 **33-108** 行；内部用 `A3/c` index 0 包装回调（第 **98-102** 行）。

### 1.4 Message 链路：`weather_message` 与通知路径

`WeatherWearableListenerService.b(zzgn)`：

- 取 `weather_path_message`：第 **144-146** 行。
- 解析 `WearMessageDto`：第 **174-192** 行。
- 创建 `A3/e`：第 **226-228** 行。
- `A3/e.invokeSuspend` 向 `A3/j.a` 发射：`reverse/apk-mod/smali/A3/e.smali:107-115`。

通知路径：

- 取 `weather_path_noti_message`：第 **244-246** 行。
- 解析 `WearNotiDto`：第 **256-274** 行。
- 创建 `A3/f`：第 **308-310** 行。
- `A3/f.invokeSuspend` 向 `A3/j.b` 发射：`reverse/apk-mod/smali/A3/f.smali:107-115`。

`A3/j`：

- `a:Lt6/Z;` 消息流、`b:Lt6/Z;` 通知流：`reverse/apk-mod/smali/A3/j.smali:7-9`。
- 构造两个 SharedFlow：第 **13-34** 行；第 36-37 行把自身登记到 `ModBridge.bus`。
- `a(String, W4/c, Continuation)`：第 **43-71** 行；创建 `A3/c` 与 `A3/h`，按 `dataType` 过滤。
- `b(LA6/g;LO4/c;)` 通知收集注册：第 **73-156** 行。

`A3/h` 的类型过滤：

- `check-cast WearMessageDto`：`reverse/apk-mod/smali/A3/h.smali:570`。
- `getDataType()`：第 **572** 行。
- 与注册 key 比较：第 **576-584** 行。
- 相等才向下游 `emit`：第 **588-592** 行。

已注册的六个入站 message dataType（均在 `s3/*.smali` 的 `invokeSuspend` 中，`A3/j.a` 调用在第 113 行）：

| 注册类 | dataType | 持有者/下游 | 证据 |
| --- | --- | --- | --- |
| `s3/j.smali` | `weather_message_standalone` | `LB3/q` → `LB3/p` | 第 95-113 行；`B3/p.java:88-146` |
| `s3/k.smali` | `weather_message_remote` | `LB3/m` → `LB3/l` | 第 95-113 行；`B3/l.java:63-95` |
| `s3/l.smali` | `weather_message_error` | `LB3/h` → `LB3/g` | 第 95-113 行 |
| `s3/m.smali` | `weather_message_request_watch_device_profile` | `LB3/o` → `LB3/n` | 第 95-113 行 |
| `s3/n.smali` | `weather_message_request_csc` | `LB3/c` → `LB3/b` | 第 95-113 行 |
| `s3/o.smali` | `weather_message_standby` | `LB3/t` → `LB3/s` | 第 95-113 行 |

通知总线的 `A6/g` case 2 注册在 `s3/s.smali:95-111`，持有者为 `LB3/i`；`A6/g` 内按 `WearNotiDto.getType()` 分派到 `G3/a`、`G3/c`、`G3/b`、`G3/d`（`A6/g.smali:483-529`）。

另有独立 MobileCondition 入口：

- `reverse/apk-mod/smali/I2/h.smali:34-87`：比较 `weather_path_mobile_condition_message`，解析 `MobileConditionDto`。它不是天气列表落库链路。

### 1.5 settings/profile/units 的实际载体

`WearDto` 字段：

- `profile:Lcom/.../WearProfileDto;`：`reverse/apk-mod/smali_classes2/com/samsung/android/weather/wear/service/model/WearDto.smali:69`。
- `settings:Lcom/.../WearSettingsDto;`：第 **71** 行。
- `timeStamp:J`：第 **73** 行。
- `weathers:List`：第 **75** 行。
- 构造赋值：第 **132-141** 行。

`WearSettingsDto.units`：

- 字段：`reverse/apk-mod/smali_classes2/com/samsung/android/weather/wear/service/model/WearSettingsDto.smali:115`。
- 构造赋值：第 **168** 行。

`weather_message_settings` 在本版本不是入站注册类型：

- 常量：`WeatherWearConstant.java:37`、`WeatherWearConstant$DataType.smali:88`。
- 全 smali 直接发送点为手表侧 `P2/c.smali:459-464`，即手表向手机发设置请求；未出现在 `s3/j..o` 的六个入站 `A3/j.a` 注册中。

---

## 2. `A6/g` case 0..13 与构造点

packed-switch 数据：`reverse/apk-mod/smali_classes2/A6/g.smali:646-662`，首键 `0x0`，顺序为：

```text
0 -> :pswitch_d
1 -> :pswitch_c
2 -> :pswitch_b
3 -> :pswitch_a
4 -> :pswitch_9
5 -> :pswitch_8
6 -> :pswitch_7
7 -> :pswitch_6
8 -> :pswitch_5
9 -> :pswitch_4
10 -> :pswitch_3
11 -> :pswitch_2
12 -> :pswitch_1
13 -> :pswitch_0
```

| index | 分支/行号 | 分支语义（按 smali 指令） | `new-instance LA6/g;` 构造点 |
|---:|---|---|---|
| 0 | `:pswitch_d`，`A6/g.smali:587-642`；check `LC6/a;`（588），构造 Polymorphic descriptor（594-638） | Kotlinx 多态序列化 descriptor 构造；`this$0` 为 `LA6/h;`，取 `d5/d.k()`（606-612） | `smali_classes2/A6/f.smali:459`；`const/4 v1,0x0` 在第 **35** 行，`invoke-direct` 在 **463**；方法 `invoke()` 起于第 30 行 |
| 1 | `:pswitch_c`，`A6/g.smali:536-585`；日志 `HandelCurrentLocationAddition`（555），`new LB3/d`（573-577） | 当前位置添加协程，持有者 `LB3/e` | `smali/s3/r.smali:103`；N=1 在 **105**；invoke 在 **107**；`invokeSuspend` 起于第 64 行 |
| 2 | `:pswitch_b`，`A6/g.smali:450-532`；check `WearNotiDto`（450 后），按 `getType()` 分派 `G3/a/c/b/d`（483-529） | 通知消息处理，持有者 `LB3/i` | `smali/s3/s.smali:103`；N=2 在 **105**；invoke 在 **107**；`invokeSuspend` 起于第 64 行 |
| 3 | `:pswitch_a`，`A6/g.smali:399-446`；日志 `HandelRefreshForecast`（418），`new LB3/j`（440） | 刷新预报状态协程，持有者 `LB3/k` | `smali/s3/q.smali:103`；N=3 在 **105**；invoke 在 **107**；`invokeSuspend` 起于第 64 行 |
| 4 | `:pswitch_9`，原始代码 `A6/g.smali:324-395`；`check-cast WearDto` 在 **331**，`new LB3/u` 在 **389**。当前工作树第 325-330 行已提前 `return-object` | 手机 `WearDto` 落库/同步协程，持有者 `LB3/v` | `smali/s3/p.smali:103`；N=4 在 **105**；invoke 在 **107**；`invokeSuspend` 起于第 64 行 |
| 5 | `:pswitch_8`，`A6/g.smali:311-322`；check `IndicatorViewHolder` 与 `View`，调用 `IndicatorViewHolder.b`（318） | 指示器/条目点击回调 | `smali/com/samsung/android/watch/app/detail/adapter/viewholder/IndicatorViewHolder.smali:83`；N=5 在 **85**；invoke 在 **87**；构造方法起于第 52 行 |
| 6 | `:pswitch_7`，`A6/g.smali:270-309`；check `LC6/h;`（283），拼接字段名与 descriptor（285-303） | `C6/h` 序列化字段描述/字符串构造 | `smali_classes2/C6/h.smali:537`；N=6 在 **539**；invoke 在 **541**；`toString()` 起于第 514 行 |
| 7 | `:pswitch_6`，`A6/g.smali:253-268`；check `LE6/U;`（262） | `E6/U` 序列化 descriptor 构造 | `smali_classes2/A6/f.smali:423`；N=7 在 **427**；invoke 在 **429**；`invoke()` 起于第 30 行 |
| 8 | `:pswitch_5`，`A6/g.smali:212-251`；check `LE6/X;`（225），取枚举名与 `h(I)` descriptor（227-245） | `E6/X` 枚举 `toString`/字段展示 | `smali_classes2/E6/X.smali:513`；N=8 在 **515**；invoke 在 **517**；`toString()` 起于第 494 行 |
| 9 | `:pswitch_4`，`A6/g.smali:167-210`；check `LE6/j0;`（176），构造 `first/second/third` descriptor（178-206） | `E6/j0` 三字段 class descriptor | `smali_classes2/E6/j0.smali:35`；N=9 在 **37**；invoke 在 **39**；构造方法起于第 20 行 |
| 10 | `:pswitch_3`，`A6/g.smali:143-165`；check `LL2/K;`（148），调用 `u.dismiss()`（151） | 弹窗 `LL2/K` 关闭回调 | `smali/L2/F.smali:54`；N=10 在 **56**；invoke 在 **58**；`showEulaUi(...)` 起于第 11 行 |
| 11 | `:pswitch_2`，`A6/g.smali:119-141`；check `LL2/j;`（124），调用 `u.dismiss()`（127） | 弹窗 `LL2/j` 关闭回调 | `smali/L2/F.smali:106`；N=11 在 **108**；invoke 在 **110**；`showLocationAuthorityUi(...)` 起于第 67 行 |
| 12 | `:pswitch_1`，`A6/g.smali:106-117`；check `DevOptsIntentImpl`（109）与 `V6/a`（111），调用 `DevOptsIntentImpl.a`（113） | 开发者选项 reduce 状态更新 | `smali_classes2/com/samsung/android/weather/devopts/ui/state/DevOptsIntentImpl.smali:577`；N=12 在 **579**；invoke 在 **581**；`reduce(...)` 起于第 563 行 |
| 13 | `:pswitch_0`，`A6/g.smali:93-104`；check `WidgetRoomDao_Impl`（96）与 `LQ/g;`（98），调用 `WidgetRoomDao_Impl.b`（100） | Widget 组件关系查询的协程续体 | `smali_classes2/com/samsung/android/weather/persistence/database/dao/WidgetRoomDao_Impl.smali:186`；N=13 在 **188**；invoke 在 **190**；私有查询方法起于第 148 行 |

补充：还有一个 packed-switch 之外的默认 lambda 索引 14：

- 构造点：`smali/com/samsung/android/watch/tile/setting/ComponentEditorFragment.smali:450`，N=`0xe`（14）在第 **452** 行，invoke 在 **454**；`onCreateView(...)` 起于第 387 行。
- `A6/g` 默认分支位于 packed-switch 之前（约第 37-91 行），处理 `ComponentEditorFragment` 的 View 点击/绑定。它不属于题目要求的 0..13。

---

## 3. case 4、case 3 与 Room 写入唯一性

### 3.1 case 4 的原始落库顺序

`A6/g` case 4 原始代码在 `:pswitch_9` 中：

- `check-cast p1, WearDto`：`A6/g.smali:331`。
- `check-cast p0, LB3/v`：第 **333-335** 行。
- 协程调度后 `new LB3/u`：第 **389** 行。

`LB3/u.invokeSuspend` 的顺序（`reverse/apk-mod/smali/B3/u.smali`）：

1. 第 **136-142** 行：`DeviceProfile.isStandAlone()`；为 true 时跳到 `:cond_6`（第 270 行）。
2. settings：
   - `WearDto.getSettings()`：第 **144** 行；
   - `LX2/n.invoke(WearSettingsDto, continuation)`：第 **152-154** 行。
3. weather：
   - `LX2/s.invoke(List, continuation)`：第 **164-174** 行；
   - 入参为 `WearDto.getWeathers()`（第 166 行）。
4. profile：
   - `LX2/l.a(WearDto, continuation)`：第 **184-190** 行。
5. units/settings 补充：
   - 再次取 `getSettings()`：第 **200-204** 行；
   - `LX2/p.a(WearSettingsDto, continuation)`：第 **220-222** 行。
6. 默认 Tile：`LX2/u.invoke(continuation)`：第 **240-246** 行。
7. 预览数据：`SaveWeatherPreviewData.invoke(continuation)`：第 **256-262** 行。
8. `:cond_6` 后恢复自动刷新：`RestoreAutoRefresh.invoke`：第 **270-278** 行。
9. 数据同步：`DataSyncManager.sync(WEAR_DATA_RECEIVED, null, continuation)`：第 **288-298** 行。

天气列表的下游：

- `LX2/s` 持有 `ReplaceWeatherDirectly`：`reverse/apk-mod/smali/X2/s.smali:12,27`。
- `X2/s` 调用 `ReplaceWeatherDirectly.invoke(List, continuation)`：第 **466-468** 行。
- `ReplaceWeatherDirectly` 内部转换并调用 `WeatherDao.replace(List, continuation)`：
  - `reverse/apk-mod/smali_classes2/com/samsung/android/weather/persistence/usecase/ReplaceWeatherDirectly.smali:669`。

### 3.2 “唯一入口”的准确边界

在**手机 DataItem → `WearDto` → `A3/d` → `LB3/v` → `X2/s`** 这条下行链路内，`B3/u.smali:174` 是 `X2/s.invoke` 的外部业务调用点；`X2/q` 只是 `X2/s` 内部协程续体（`X2/s.smali:344-346`）。

但不能表述为“全 App 唯一 Room 天气写入入口”：

- `WeatherPersistenceDataSourceImpl` 仍有多处 `WeatherDao.replace/insert/insertAll`：
  - `reverse/apk-mod/smali_classes2/com/samsung/android/weather/data/source/local/weather/WeatherPersistenceDataSourceImpl.smali:2505,2652,2871,2944,3271,3418,4109,4182,4509,4656`。
- 领域用例 `SaveWeather`、`ReplaceLocations` 也会经 `WeatherRepo` 写天气：
  - `reverse/jadx/sources/com/samsung/android/weather/domain/usecase/SaveWeather.java:310`；
  - `reverse/jadx/sources/com/samsung/android/weather/domain/usecase/ReplaceLocations.java:267`。

因此准确结论是：**它是手机下行 `WearDto.weathers` 经官方 `X2/s → ReplaceWeatherDirectly → WeatherDao.replace` 落库的唯一已追踪入口；不是手表本地刷新、城市增删、QWeather 自更新等其它写入路径的唯一入口。**

### 3.3 case 3 会不会间接写天气库

case 3 分支：

- `A6/g.smali:399-446`；
- 日志 `"HandelRefreshForecast"`：第 **418** 行；
- `new LB3/j`：第 **440** 行。

`B3/j` 只访问状态仓：

- `StatusRepo.getStatus("refresh")`：`reverse/apk-mod/smali/B3/j.smali:110-112`。
- `StatusRepo.setStatus(...)`：第 **148-156** 行。
- 该类中未发现 `X2/s`、`WeatherDao`、`ReplaceWeatherDirectly` 调用。

`StatusRepoImpl.setStatus` 的实现是写 `StatusEntity`：

- `reverse/jadx/sources/com/samsung/android/weather/data/repo/StatusRepoImpl.java:237-240`
  - `this.statusDao.update(new StatusEntity(str, i3, i6), dVar)`。

所以 case 3 会更新刷新状态（可能触发 UI 刷新状态变化），但**不会直接写天气实体表**。

另外，`LB3/k` 是独立的 `A3/d` 收集者：

- `s3/q.smali:95-97` 取 `LB3/k`；
- 第 **103-107** 行构造 A6/g case 3；
- 第 **109-111** 行调用 `LB3/k.b:LA3/d` 注册收集。

因此只在 `A6/g` case 4 提前返回，不会取消 `s3/q` 的 case 3；只有在 `A3/a` 发射前阻断整个数据总线，case 3 才不会收到该包。

---

## 4. 在 `:pswitch_9` 开头直接返回的影响

当前工作树已经加入等价粗粒度拦截：

```smali
# A6/g.smali:324-330
:pswitch_9
# [MOD] mod.11 drop phone weather_data (standalone: QWeather owns the data)
const-string v0, "HandelWeatherData"
const-string v1, "[MOD] mod.11 dropped phone weather_data"
invoke-static {v0, v1}, Landroid/util/Log;->d(...)
sget-object p0, LI4/y;->a:LI4/y;
return-object p0
```

### 4.1 会跳过的官方动作

由于返回发生在 `new LB3/u`（原始第 389 行）之前，以下全部不会执行：

- 手机设置写入 `X2/n`：`B3/u.smali:144-154`。
- 手机天气列表写入 `X2/s`：第 **164-174** 行。
- profile 写入 `X2/l`：第 **184-190** 行。
- units/设置补充写入 `X2/p`：第 **200-222** 行。
- 默认 Tile 设置 `X2/u`：第 **240-246** 行。
- 天气预览写入 `SaveWeatherPreviewData`：第 **256-262** 行。
- 自动刷新恢复 `RestoreAutoRefresh`：第 **272-278** 行。
- `WEAR_DATA_RECEIVED` 数据同步：第 **288-298** 行。

注意：`B3/u` 自身还有 `isStandAlone()` 门禁（第 136-142 行）。若 `isStandAlone()==true`，官方原逻辑本来就跳过 settings/weather/profile/units/tile/preview，但仍执行 restore 与 sync；在 `A6/g` 开头直接 return 会比官方 standalone 分支多跳过 restore/sync。

### 4.2 设置、单位、profile 是否走独立 case

**不是独立的 A6/g case。** 它们与天气列表同属一个 `WearDto` 包和同一个 case 4，只是在 `B3/u` 内顺序调用不同 use case。

消息通道中的 `weather_message_settings` 也不是入站设置落库分支：

- 已注册入站 dataType 只有 standalone/remote/error/request profile/request csc/standby（见 §1.4）。
- `weather_message_settings` 的直接发送点是手表侧 `P2/c.smali:461`，用于手表向手机请求设置；手机响应仍可能通过 `weather_data` 的 `WearDto.settings` 回到 `B3/u`。

因此，若目标是“只阻止手机天气列表，保留手机设置/单位/profile 同步”，不应在 `:pswitch_9` 开头整体返回，应在 `B3/u` 的天气写入调用前跳过 `X2/s`（见 §5.3）。

### 4.3 官方详情页与 complication

静态扫描未发现详情页包直接引用 `WearDto`、`A3/d`、`LB3/v` 或 `X2/s`：

- 在 `reverse/apk-mod/smali/com/samsung/android/watch/app/detail` 下搜索 `WearDto|LA3/d;|LB3/v;|LX2/s;` 无命中。

详情 ViewModel 依赖的是领域用例和仓库：

- `DetailViewModel.smali:46-52`：`GetWeather`、`ObserveWeatherChange`、`ObserveRefreshStatus`、`SettingsRepo`、`DeviceProfile`。
- 即详情页通过天气查询/观察流读库，而不是直接接收 WearDto。

Complication 同样以天气实体为输入：

- `reverse/jadx/sources/com/samsung/android/watch/weather/complication/WeatherComplicationService.java:39`：`b(Weather, int, ComplicationType, Continuation)`。
- 未发现其直接引用 `WearDto` 或 `A3/d`。

因此静态结论是：

- 不会因为 `:pswitch_9` 返回而直接造成详情页/complication 空指针或崩溃；
- 但手机下行的新天气、预览、默认 Tile 同步不会更新，详情页与 complication 会继续显示旧 Room/预览数据，或在无缓存时显示空态；
- 若手表自有 QWeather 链路成功写库并刷新 provider/complication，则这些读取侧仍可获得新数据。

### 4.4 自有设置页

自有设置页 `ModSettingsActivity` 不订阅 `A3/d`，也不直接处理 `WearDto`：

- 城市列表来自 `CityStore.load`：`reverse/mod/src/com/samsung/android/watch/weather/mod/ui/ModSettingsActivity.java:59`。
- 手动刷新通过 `ModUpdater.refreshIntent()` 发广播：第 **85-95** 行。
- 页面文案与入口在第 **70-82** 行。

QWeather 落库由 `ModUpdater` 反射直接调用 `LB3/v` 字段：

- `ModBridge.handler` 即 `LB3/v`：`reverse/apk-mod/smali/B3/v.smali:91`；`ModBridge.java:7-9`。
- `ModUpdater.saveToRepository` 直接取字段 `b`（`X2/s`）并调用 `invoke`：`reverse/mod/src/com/samsung/android/watch/weather/mod/ModUpdater.java:237-249`。
- 还直接调用 `d`（profile）、`f`（restore）和 dataSync：第 **254-275** 行。

所以 `A6/g` case 4 的手机下行拦截不会阻断 `ModUpdater` 自己的 QWeather 写入；但如果采用 `X2/s` 全局拦截，则会同时影响 `ModUpdater`，不建议。

---

## 5. 更稳的阻断点与最小改法（仅建议，未应用）

### 5.1 方案 A：在数据总线发射前丢弃整个 WearDto（最粗、最靠近接收入口）

位置：`reverse/apk-mod/smali/A3/a.smali:99-115`。

在第 105 行日志之后、第 107 行 `iget-object p1, p0, LA3/a;->f:LA3/d;` 之前插入：

```smali
sget-object p0, LI4/y;->a:LI4/y;
return-object p0
```

效果：

- 所有经 `weather_data` 解析出的 `WearDto` 都不进入 `A3/d`。
- 同时停掉 case 1（当前位置添加）、case 3（刷新状态）、case 4（天气/设置/profile/units）等所有 `A3/d` 收集者。
- 不影响 `A3/j` 消息总线、通知总线和 `I2/h` mobile condition。
- 不影响 `ModUpdater` 直接反射调用 `X2/s`。

### 5.2 方案 B：在服务端 path 匹配处跳过该 DataItem

位置：`WeatherWearableListenerService.smali:595-601`。

当前逻辑：

```smali
595: invoke-static {v5, v4}, Lkotlin/jvm/internal/l;->a(...)Z
597: move-result v4
599: if-eqz v4, :cond_0
601: goto :goto_0
```

`:cond_0` 是循环顶部 `hasNext`（第 518-519 行）。若确认只跳过匹配到的 `weather_data` DataItem，可把第 601 行：

```smali
goto :goto_0
```

改为：

```smali
goto :cond_0
```

效果：

- 不执行 `weather_dto` 读取、GZIP/JSON 解析和 `A3/a` 发射。
- 仍保留其它 DataItem 与消息通道。
- 这是接收入口级过滤，但改动位于 GMS DataItem 迭代器和分支标签中，建议构建前用 smali 校验/真机日志确认循环继续。

### 5.3 方案 C：只跳过手机天气列表写入，保留设置/profile/units（推荐用于“只阻断天气落库”）

位置：`reverse/apk-mod/smali/B3/u.smali:162-184`。

当前：

```smali
162: :cond_0
163: :goto_0
164: iget-object p1, v4, LB3/v;->b:LX2/s;
166: invoke-virtual {v3}, ...WearDto;->getWeathers()...
174: invoke-virtual {p1, v1, p0}, LX2/s;->invoke(...)
...
182: :cond_1
183: :goto_1
184: iget-object p1, v4, LB3/v;->d:LX2/l;
```

可在第 163 行 `:goto_0` 后插入一条跳转：

```smali
goto :goto_1
```

效果：

- 跳过 `X2/s.invoke`，即跳过手机 `weathers` 列表经 `ReplaceWeatherDirectly → WeatherDao.replace` 的写入。
- 保留前面的 settings（`X2/n`）和后面的 profile（`X2/l`）、units（`X2/p`）、Tile、preview、restore、sync。
- 不影响 `ModUpdater`：它直接调用 `LB3/v.b`（`X2/s`），不经过 `B3/u` 的这段顺序分支。
- 风险：跳过天气协程后，`B3/u` 状态机不再把 `a` 置为 `0x2`；但后续 profile 调用前会在第 186-188 行重新置为 `0x3`，静态看可继续；仍需构建和运行时验证协程恢复。

### 5.4 不建议的点

- 不建议在 `X2/s.invoke` 或 `WeatherDao.replace` 全局拦截：会同时阻断 `ModUpdater`、本地刷新、城市替换等非手机下行写入。
- 不建议继续在 `A6/g.smali:324` 的 `:pswitch_9` 开头整体返回，除非目标就是“所有手机 WearDto 副作用都不执行”。当前 mod.11 正是这个粗粒度行为，且会跳过 restore/sync。
- 不建议把 `weather_message_settings` 当作设置同步 path 过滤：它是手表→手机请求的 `dataType`，不是手机设置落库路径；手机设置载荷仍在 `WearDto.settings`。

---

## 6. 未闭合/需运行时验证项

1. 本次为纯静态分析，未验证 `isStandAlone()` 在 Galaxy Watch 4C LTE / Wear OS 6 / One UI 8 真机上的实际返回值；`R2/m.isStandAlone()` 来自设备模式判断（`reverse/jadx/sources/R2/m.java:91-94`）。
2. 未运行构建、安装、adb 或日志抓取；smali 跳转方案的寄存器与协程状态机正确性需经 apktool 构建和真机/模拟器验证。
3. 未发现详情页/complication 直接订阅 `WearDto`，但它们的刷新触发可能依赖 `DataSyncManager`、`SaveWeatherPreviewData` 或 ContentProvider 通知；若跳过 `B3/u` 尾部 sync/preview，UI 刷新时机可能变化，需以日志和截图复核。
