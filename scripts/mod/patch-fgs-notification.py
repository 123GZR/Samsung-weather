#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
修复官方 WorkManager 前台服务通知无小图标导致的崩溃（docs/parts/add-city.md §7，mod.7）。

背景：`ForegroundInfoKt.getRefreshForegroundInfo` 直接 `new Notification()`，
既不设 channel 也不设 smallIcon。mod.6 打通 standalone 刷新/添加链后，
`BackgroundRefreshWorker` 会被提升为前台任务，走 `SystemForegroundService` →
`startForeground(4, 空通知)` → 系统抛

    java.lang.IllegalArgumentException: Invalid notification (no valid small icon)

进程被强杀，天气界面无法停留。

改动：仅给该空通知补一个合法 smallIcon（framework `stat_notify_sync`），
不动通知 id / foregroundServiceType / channel，其余行为与原包一致。

幂等：已插过则跳过。
"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))

TARGETS = [
    {
        "path": ("reverse/apk-mod/smali_classes2/com/samsung/android/weather/"
                 "sync/worker/utils/ForegroundInfoKt.smali"),
        "old": (
            "    new-instance v0, Landroid/app/Notification;\n"
            "\n"
            "    invoke-direct {v0}, Landroid/app/Notification;-><init>()V\n"
        ),
        "new": (
            "    new-instance v0, Landroid/app/Notification;\n"
            "\n"
            "    invoke-direct {v0}, Landroid/app/Notification;-><init>()V\n"
            "\n"
            "    # [MOD] FGS 通知必须有 smallIcon，否则 startForeground 抛 Invalid notification 崩溃\n"
            "    sget v1, Landroid/R$drawable;->stat_notify_sync:I\n"
            "\n"
            "    invoke-virtual {v0, v1}, Landroid/app/Notification;->setSmallIcon(I)V\n"
        ),
        "marker": "# [MOD] FGS 通知必须有 smallIcon",
    },
]


def patch(path: str, old: str, new: str, marker: str) -> str:
    with open(path, encoding="utf-8") as f:
        text = f.read()

    if marker in text:
        return "skip (already patched)"

    if old not in text:
        raise RuntimeError(f"patch anchor not found in {path}")

    if text.count(old) != 1:
        raise RuntimeError(f"patch anchor not unique in {path}")

    text = text.replace(old, new, 1)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    return "patched"


def main() -> int:
    for t in TARGETS:
        path = os.path.join(ROOT, t["path"])
        if not os.path.exists(path):
            print(f"[ERROR] missing: {path}", file=sys.stderr)
            return 1
        result = patch(path, t["old"], t["new"], t["marker"])
        print(f"{t['path']}: {result}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
