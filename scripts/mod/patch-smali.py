#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
smali 单点打桩（docs/design.md §2）：把官方 DI 实例登记到 ModBridge。
幂等：已插过则跳过；重复执行不产生重复语句。

两处允许改动：
  - smali/B3/v.smali  <init>  -> ModBridge.handler
  - smali/A3/j.smali  <init>  -> ModBridge.bus
其它官方类一律不改。
"""
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))

TARGETS = [
    {
        "smali": "reverse/apk-mod/smali/B3/v.smali",
        "field": "handler",
        "sput": ("sput-object p0, "
                 "Lcom/samsung/android/watch/weather/mod/ModBridge;->handler:Ljava/lang/Object;"),
    },
    {
        "smali": "reverse/apk-mod/smali/A3/j.smali",
        "field": "bus",
        "sput": ("sput-object p0, "
                 "Lcom/samsung/android/watch/weather/mod/ModBridge;->bus:Ljava/lang/Object;"),
    },
]

INIT_RE = re.compile(r"\.method public constructor <init>\(")


def patch(path: str, sput: str) -> str:
    with open(path, encoding="utf-8") as f:
        lines = f.readlines()

    if any(sput in line for line in lines):
        return "skip (already patched)"

    # 定位 <init> 构造方法块
    start = None
    for idx, line in enumerate(lines):
        if INIT_RE.search(line):
            start = idx
            break
    if start is None:
        raise RuntimeError(f"constructor <init> not found: {path}")

    end = None
    for idx in range(start + 1, len(lines)):
        if lines[idx].strip() == ".end method":
            end = idx
            break
    if end is None:
        raise RuntimeError(f"constructor end not found: {path}")

    # 在构造方法末尾的 return-void 前插入打桩
    insert_at = None
    for idx in range(end - 1, start, -1):
        if lines[idx].strip() == "return-void":
            insert_at = idx
            break
    if insert_at is None:
        raise RuntimeError(f"return-void not found in constructor: {path}")

    comment = "    # [MOD] register mod bridge instance (design.md §2)\n"
    stmt = "    " + sput + "\n"
    lines.insert(insert_at, comment)
    lines.insert(insert_at + 1, stmt)

    with open(path, "w", encoding="utf-8") as f:
        f.writelines(lines)
    return "patched"


def main() -> int:
    for t in TARGETS:
        path = os.path.join(ROOT, t["smali"])
        if not os.path.exists(path):
            print(f"[ERROR] missing: {path}", file=sys.stderr)
            return 1
        result = patch(path, t["sput"])
        print(f"{t['smali']}: {result}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
