#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
mod.11 数据来源品牌串（幂等）。

详情页底部「来源：%s」的文字取自 R.string.cma_logo（中国区 DetailUiController.toChinaUI
与 GetForecastSourceImpl.getChinaSource 都指向它）。数据实际来自和风天气，原串仍写
"China Meteorological Administration"，属品牌串未改。

本脚本只改这一条字符串，不动 drawable / 布局 / 其它地区文案：
  cma_logo: "China Meteorological Administration" -> "和风天气 QWeather"

证据：reverse/jadx/sources/com/samsung/android/watch/app/detail/DetailUiController.java:20-26
      reverse/jadx/sources/com/samsung/android/weather/ui/common/usecase/GetForecastSourceImpl.java:26
用法: python3 scripts/mod/patch-brand.py
"""
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
STRINGS = os.path.join(ROOT, "reverse/apk-mod/res/values/strings.xml")

KEY = "cma_logo"
OLD_VALUE = "China Meteorological Administration"
NEW_VALUE = "和风天气 QWeather"
MARKER = "# [MOD] mod.11 brand"


def main() -> int:
    if not os.path.exists(STRINGS):
        print("[ERROR] strings.xml not found: " + STRINGS, file=sys.stderr)
        return 1
    text = open(STRINGS, encoding="utf-8").read()

    pattern = re.compile(r'(\s*)<string name="%s">([^<]*)</string>' % KEY)
    m = pattern.search(text)
    if not m:
        print("[ERROR] string %s not found" % KEY, file=sys.stderr)
        return 1

    current = m.group(2)
    if current == NEW_VALUE:
        print("[SKIP] %s already %r" % (KEY, NEW_VALUE))
        return 0
    if current != OLD_VALUE:
        print("[WARN] %s unexpected value %r, overwriting with %r"
              % (KEY, current, NEW_VALUE), file=sys.stderr)

    replacement = '%s<!-- %s -->\n%s<string name="%s">%s</string>' % (
        m.group(1), MARKER, m.group(1), KEY, NEW_VALUE)
    text = text[:m.start()] + replacement + text[m.end():]
    open(STRINGS, "w", encoding="utf-8").write(text)
    print("[OK] %s: %r -> %r" % (KEY, current, NEW_VALUE))
    return 0


if __name__ == "__main__":
    sys.exit(main())