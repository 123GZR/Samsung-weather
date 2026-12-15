#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
mod.13 前台手动刷新：详情页「已更新 HH:mm ⟳」按钮接和风取数（幂等）。

用户链路（已核对代码）：
  IndicatorViewHolder._init_$lambda$0
    → DetailIntent.refreshWeather(true, 0)
    → DetailSideEffect.RefreshWeather
    → DetailFragment.startRefreshScenario(reason)      // 526 行
    → startForegroundRefresh.invoke(new RefreshParam(0, reason, 0, 0, 12, null))
    → com.samsung.android.weather.sync.usecase.StartForegroundRefreshImpl.invoke(RefreshParam)
    → 只 enqueue ForegroundRefreshWorker → ForegroundRefresh/RefreshWeather/FetchWeather（三星远端）

官方实现全程不碰 ModUpdater，故手动刷新对和风数据无效（只有 ACTION_REFRESH 闹钟、
开机/包替换、addCity 会拉新数据）。本补丁在 invoke 入口插入
`ModUpdater.requestRefresh(application, "foreground")`，其余流程原样保留，
这样 StatusRepo 的 REFRESH 状态（1/2/3/4）仍能正常走完、详情页 spinner 能结束。

注入点：方法体第一条指令 `new-instance v0, Landroidx/room/r;` 之前，
      此时 v0/v1 尚未被占用，可安全用作临时寄存器。

用法: python3 scripts/mod/patch-foreground-refresh.py
"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
SMALI = os.path.join(
    ROOT,
    "reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/usecase/"
    "StartForegroundRefreshImpl.smali",
)

MARKER = "# [MOD] mod.13 foreground refresh -> QWeather"
SIGNATURE = ".method public invoke(Lcom/samsung/android/weather/domain/type/RefreshParam;)V"
ANCHOR = "    new-instance v0, Landroidx/room/r;"

INJECT = """    # [MOD] mod.13 foreground refresh -> QWeather (official worker flow untouched)
    invoke-virtual {p0}, Lcom/samsung/android/weather/sync/usecase/StartForegroundRefreshImpl;->getApplication()Landroid/app/Application;
    move-result-object v0

    const-string v1, "foreground"

    invoke-static {v0, v1}, Lcom/samsung/android/watch/weather/mod/ModUpdater;->requestRefresh(Landroid/content/Context;Ljava/lang/String;)V

"""


def main() -> int:
    if not os.path.exists(SMALI):
        print("[ERROR] smali not found: " + SMALI, file=sys.stderr)
        return 1
    text = open(SMALI, encoding="utf-8").read()
    if MARKER in text:
        print("[SKIP] foreground refresh already patched")
        return 0

    lines = text.splitlines(keepends=True)
    idx = next((i for i, l in enumerate(lines) if l.strip() == SIGNATURE.strip()), None)
    if idx is None:
        print("[ERROR] StartForegroundRefreshImpl.invoke() not found", file=sys.stderr)
        return 1

    # 跳过注解块，找到方法体第一条指令
    j = idx + 1
    while j < len(lines) and not lines[j].strip().startswith(".end annotation"):
        j += 1
    if j >= len(lines):
        print("[ERROR] .end annotation not found in invoke()", file=sys.stderr)
        return 1
    body = next((k for k in range(j + 1, len(lines)) if lines[k].strip() == ANCHOR.strip()), None)
    if body is None:
        print("[ERROR] anchor instruction not found in invoke()", file=sys.stderr)
        return 1

    lines.insert(body, INJECT)
    open(SMALI, "w", encoding="utf-8").write("".join(lines))
    print("[OK] StartForegroundRefreshImpl.invoke() hooked at line %d" % (body + 1))
    return 0


if __name__ == "__main__":
    sys.exit(main())