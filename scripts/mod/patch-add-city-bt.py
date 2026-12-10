#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
添加流程蓝牙门禁去除（docs/parts/add-city.md §6，mod.6）。

在官方 smali 上做两处「强制 standalone」最小改动，把「添加」流程从
remote（BT_PROVIDER/BT_CONNECTION/MOBILE_STATUS → 蓝牙对话框）切到
standalone（本地 GPS / AddCurrentLocationWorker）：

  1. StandaloneCondition.check 不再读 DataStore mode，恒走 IS_STANDALONE(34)
     → K2/e 启动 standalone 子场景（C6.k(5)），跳过蓝牙条件链；
  2. X2/w.invoke（StartCurrentLocationAddition 选择器）恒选
     StartStandaloneCurrentLocationAddition（本地 GPS 添加）。

幂等：已插过则跳过；重复执行不产生重复语句。
"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))

TARGETS = [
    {
        "path": ("reverse/apk-mod/smali_classes2/com/samsung/android/weather/"
                 "condition/conditions/StandaloneCondition.smali"),
        "old": (
            "    iget-object p2, p0, "
            "Lcom/samsung/android/weather/condition/conditions/StandaloneCondition;"
            "->deviceProfile:Lcom/samsung/android/weather/domain/entity/device/DeviceProfile;\n"
            "\n"
            "    invoke-interface {p2}, "
            "Lcom/samsung/android/weather/domain/entity/device/DeviceProfile;"
            "->isStandAlone()Z\n"
            "\n"
            "    move-result p2\n"
        ),
        "new": (
            "    # [MOD] force standalone branch: skip isStandAlone() DataStore check\n"
            "    const/4 p2, 0x1\n"
        ),
        "marker": "# [MOD] force standalone branch: skip isStandAlone() DataStore check",
    },
    {
        "path": "reverse/apk-mod/smali/X2/w.smali",
        "old": (
            "    invoke-interface {v0}, "
            "Lcom/samsung/android/weather/domain/entity/device/DeviceProfile;"
            "->isStandAlone()Z\n"
            "\n"
            "    move-result v0\n"
            "\n"
            "    if-eqz v0, :cond_0\n"
        ),
        "new": (
            "    # [MOD] force standalone add: skip isStandAlone() check\n"
            "    const/4 v0, 0x1\n"
            "\n"
            "    if-eqz v0, :cond_0\n"
        ),
        "marker": "# [MOD] force standalone add: skip isStandAlone() check",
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
