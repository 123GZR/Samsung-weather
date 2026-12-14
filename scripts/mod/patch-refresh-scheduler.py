#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
mod.11 数据源主权：停用官方周期自动刷新调度（幂等）。

证据：
  reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/util/RefreshSchedulerImpl.smali:347
      .method public reschedule(LM4/d;)Ljava/lang/Object;   ← 注册 AlarmManager 周期闹钟
  reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/util/RefreshSchedulerImpl.smali:712（setInexactRepeating 调用）
  reverse/apk-mod/smali/B3/u.smali:278、reverse/apk-mod/smali/s3/y.smali:99（两个调用方：手机下行恢复 + App 启动恢复）

副作用（已在 docs/parts/datasource.md §3 记录）：
  官方"自动刷新间隔"不再注册，天气更新完全由 mod 的 ModScheduler（自有 ACTION_REFRESH 闹钟）驱动；
  官方下拉/手动刷新、Widget 数据仍可走各自的 use case，但会被 ModUpdater 的落库回读+重写兜住。

用法: python3 scripts/mod/patch-refresh-scheduler.py
"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
SMALI = os.path.join(
    ROOT,
    "reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/util/"
    "RefreshSchedulerImpl.smali",
)

MARKER = "# [MOD] mod.11 official periodic refresh disabled"
SIGNATURE = ".method public reschedule(LM4/d;)Ljava/lang/Object;"

INJECT = """    # [MOD] mod.11 official periodic refresh disabled (QWeather mod owns scheduling)
    sget-object v0, LI4/y;->a:LI4/y;
    return-object v0
"""


def main() -> int:
    if not os.path.exists(SMALI):
        print("[ERROR] smali not found: " + SMALI, file=sys.stderr)
        return 1
    text = open(SMALI, encoding="utf-8").read()
    if MARKER in text:
        print("[SKIP] refresh scheduler already patched")
        return 0

    lines = text.splitlines(keepends=True)
    idx = next((i for i, l in enumerate(lines) if l.strip() == SIGNATURE.strip()), None)
    if idx is None:
        print("[ERROR] reschedule() not found", file=sys.stderr)
        return 1

    # 注解块必须紧跟方法声明，故插到注解结束后的第一条指令前
    j = idx + 1
    while j < len(lines) and not lines[j].strip().startswith(".end annotation"):
        j += 1
    if j >= len(lines):
        print("[ERROR] .end annotation not found in reschedule()", file=sys.stderr)
        return 1
    while j + 1 < len(lines) and not lines[j + 1].strip():
        j += 1

    lines.insert(j + 1, INJECT)
    open(SMALI, "w", encoding="utf-8").write("".join(lines))
    print("[OK] reschedule() short-circuited at line %d" % (j + 2))
    return 0


if __name__ == "__main__":
    sys.exit(main())