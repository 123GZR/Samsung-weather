# 数据源主权（mod.11）· 谁在写天气库、我们怎么保证写的是和风数据

> 生效：2026-12-14 · 对应产物 `build/Weather-1.1.30.60-mod.11.apk`
> 目的：闭环 `docs/design.md` §6 风险 #2「官方自动刷新 / 手机下行覆盖我们的数据」

---

## 1. 结论

| 项 | 结论 |
| --- | --- |
| 天气库唯一读者 | 官方 Room `WeatherDao`（`WeatherEntity.forecastEntity` 承载 `updateTime` / `providerName` 等） |
| 我们的写入 | `ModUpdater.saveToRepository` → `ModBridge.handler.b`（`X2/s` SaveDeliveredWeatherData）→ `toWeather` → `ReplaceWeatherDirectly` |
| 手机下行写入 | `A6/g`（Wear 消息分发的合成 lambda）case 4 → `:pswitch_9` → `new-instance LB3/u` → 同上落库链。**mod.11 起在分支入口直接丢弃** |
| 官方自动刷新写入 | 官方 refresh use case（三星远端，需 `SecureLinkProvider` + 账号）；无账号时在鉴权失败，不写库 |
| 兜底 | 每轮写入后回读 `updateTime`，与本轮 QWeather `updateTime` 比对；漂移即用本轮数据重写一次 |

## 2. 证据（反编译位置）

| 环节 | 位置 |
| --- | --- |
| 手机下行分发 | `reverse/apk-mod/smali_classes2/A6/g.smali:35` `packed-switch v0, :pswitch_data_0`；`A6/g.smali:640-656` 表（首键 `0x0`，索引 4 → `:pswitch_9`） |
| 天气下行分支 | `A6/g.smali:324` `:pswitch_9`，日志 `"HandleWeatherData] invoke timeStamp: "`，`:379` `new-instance LB3/u;` |
| 落库链 | `B3/u.smali`（`invokeSuspend` 状态机）→ `B3/v` 字段 `b: LX2/s` = `SaveDeliveredWeatherData` |
| 品牌串展示 | `reverse/jadx/sources/com/samsung/android/watch/app/detail/DetailUiController.java:20-26`（中国区 `R.string.cma_logo`）；`.../ui/common/usecase/GetForecastSourceImpl.java:26`（`getChinaSource` → `cma_logo`） |
| 品牌串使用面 | `grep -rn cma_logo reverse/jadx/sources --include=*.java` 只命中上面两处 + 各包 `R`，改它不影响其它文案 |
| 单位/口径分支 | `api/unit/usecase/GetStorageUnits`、`GetAQICategory` 按 `providerName` 取 `"HUA"/"KOR"` 分支 → 故 `providerName` 保留 `"TWC"`（协议码，不是品牌） |

## 3. mod.11 的三处改动

1. **品牌串**（`scripts/mod/patch-brand.py`，幂等）
   `res/values/strings.xml` 的 `cma_logo`：`China Meteorological Administration` → `和风天气 QWeather`。
   详情页底部因此显示「来源：和风天气 QWeather」（zh）/「Source: 和风天气 QWeather」（en）。

2. **手机下行硬阻断**（`scripts/mod/patch-downlink-block.py`，幂等）
   `A6/g.smali` 的 `:pswitch_9` 标签后插入：

   ```smali
   # [MOD] mod.11 drop phone weather_data (standalone: QWeather owns the data)
   const-string v0, "HandelWeatherData"
   const-string v1, "[MOD] mod.11 dropped phone weather_data"
   invoke-static {v0, v1}, Landroid/util/Log;->d(Ljava/lang/String;Ljava/lang/String;)I
   sget-object p0, LI4/y;->a:LI4/y;
   return-object p0
   ```

   只影响 case 4（天气报文）；case 1/2/3/5 的其它消息（当前定位新增、通知、刷新请求）未改。
   **副作用（准确口径）**：这一短路跳过的是整个 `B3/u` 协程，因此手机下发的 settings（单位/自动刷新）、profile、units、`RestoreAutoRefresh` 与 `WEAR_DATA_RECEIVED` 同步也一并不再执行。standalone 定位下这些由手表本地维护（单位/自动刷新在 mod 设置页与官方详情页本地项），代价是**手机端改单位/设置不再同步到手表**。
   效果：即使手机在线并把 TWC 数据推下来，也不会覆盖和风数据；logcat 只留一条 `[MOD] mod.11 dropped phone weather_data`。

3. **停用官方周期刷新调度**（`scripts/mod/patch-refresh-scheduler.py`，幂等）
   `RefreshSchedulerImpl.reschedule(...)` 入口直接返回 `Unit`：

   ```smali
   # [MOD] mod.11 official periodic refresh disabled (QWeather mod owns scheduling)
   sget-object v0, LI4/y;->a:LI4/y;
   return-object v0
   ```

   依据：`RefreshSchedulerImpl.smali:347` 是 `AlarmManager.setInexactRepeating` 注册 `com.samsung.android.weather.intent.action.AUTOREFRESH` 的唯一入口，调用方只有 `B3/u`（手机下行恢复）与 `s3/y`（App 启动恢复）。短路后三星周期刷新不再注册，天气刷新完全由 `ModScheduler`（自有 `ACTION_REFRESH` 闹钟，默认 60 min）驱动。
   副作用：官方「自动刷新间隔」设置不再生效；官方下拉/手动刷新仍可触发一次 `ForegroundRefresh`，其结果由下一条的回读自愈兜住。

4. **落库回读自愈**（`mod/.../ModUpdater.java` + `WearDtoBuilder.updateTimeOf`）
   落库 1 s 后，对每个城市读 `WeatherDao.getByKey(key)` → `WeatherEntity.forecastEntity.updateTime`，
   与本轮 QWeather 响应 `updateTime` 比对：

   ```text
   D ModUpdater: guard: key=101280801 want=1765721  something dbUpdateTime=... provider=TWC -> OK
   ```

   若不一致（说明被其它写入方覆盖），立即用本轮数据 `saveToRepository` 重写一次并再校验。

## 4. 静态自检（`scripts/mod/selfcheck.py` §mod.11 datasource）

- `cma_logo` 以「和风天气」开头；
- `A6/g.smali` 有 `# [MOD] mod.11 drop phone weather_data` 标记，且 `:pswitch_9` 块内 `return-object` 出现在 `LB3/u;` 之前；
- `RefreshSchedulerImpl.smali` 有 `# [MOD] mod.11 official periodic refresh disabled` 标记；
- `ModUpdater` 含 `verifyWrite(` 与 `"getByKey"`；
- `WearDtoBuilder` 暴露 `public static long updateTimeOf(`。

## 5. 运行时验证方法（虚拟机 / 真机）

```bash
# 1) 主动触发一轮刷新后看回读结论
adb logcat -d -s ModUpdater | grep -E "guard:|saved key="
#   预期：guard: key=... want=<qweather updateTime> dbUpdateTime=<同值> provider=TWC -> OK

# 2) 手机下行阻断（真机，手机侧推一次天气后）
adb logcat -d | grep "mod.11 dropped phone weather_data"
#   预期：有该行；随后 WeatherDao 行的 updateTime 不变
```

## 6. 仍未闭环 / 边界

- 官方**手动**刷新（详情页下拉/前台刷新）成功时会用三星数据写库；回读自愈在下一轮覆盖回来，存在 ≤60 min 的窗口，可点设置页「立即刷新」立刻拉回。
- 阻断手机下行意味着**手机端改单位/设置不再同步到手表**（standalone 定位下的取舍，已在 `docs/CHANGELOG.md` 记录）。
- 中国区详情页的图标仍是官方 `detail_china` / `weather_detail_ic_cn_mtrl`（未换 logo 图），只换了来源文字。
- 官方周期刷新停用后，若用户把刷新间隔改大（或设备深度省电限制闹钟），数据时效会变差；`ModScheduler` 每轮结束 `ensure()` 会补排。

## 7. 相关逆向报告

- `docs/logs/reverse-autorefresh-20261214.md`：官方定时/后台刷新链、Room 写入面总览、补丁点对比（`X2/s` 不能用——那也是我们自己的落库入口）。
- `docs/logs/reverse-downlink-20261214.md`：Wear 下行入口与 case 语义盘点。