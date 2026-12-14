#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
mod.11 数据源主权：阻断「手机下行 weather_data」落库（幂等）。

链路（证据）：
  reverse/apk-mod/smali_classes2/A6/g.smali:35   packed-switch v0, :pswitch_data_0
  reverse/apk-mod/smali_classes2/A6/g.smali:646  索引 4（首键 0x0）→ :pswitch_9
  reverse/apk-mod/smali_classes2/A6/g.smali:324  :pswitch_9 = WearDto 处理，日志
                                                 "HandleWeatherData] invoke timeStamp"
  reverse/apk-mod/smali_classes2/A6/g.smali:379  new-instance LB3/u; → B3/u 落库链
                                                 （X2/s SaveDeliveredWeatherData）

改法：在 :pswitch_9 标签后立刻返回 Unit，丢弃手机下行的天气报文，只保留一条日志。
不改 case 0..3 / 5..13（设置、单位、profile、刷新请求等其它消息不受影响）。

用法: python3 scripts/mod/patch-downlink-block.py
"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
SMALI = os.path.join(ROOT, "reverse/apk-mod/smali_classes2/A6/g.smali")

MARKER = "# [MOD] mod.11 drop phone weather_data"
ANCHOR = ":pswitch_9"

INJECT = """    :pswitch_9
    # [MOD] mod.11 drop phone weather_data (standalone: QWeather owns the data)
    const-string v0, "HandelWeatherData"
    const-string v1, "[MOD] mod.11 dropped phone weather_data"
    invoke-static {v0, v1}, Landroid/util/Log;->d(Ljava/lang/String;Ljava/lang/String;)I
    sget-object p0, LI4/y;->a:LI4/y;
    return-object p0
"""


def main() -> int:
    if not os.path.exists(SMALI):
        print("[ERROR] smali not found: " + SMALI, file=sys.stderr)
        return 1
    text = open(SMALI, encoding="utf-8").read()
    if MARKER in text:
        print("[SKIP] downlink block already applied")
        return 0

    # 只改标签定义处（packed-switch 表里那一行在文件末尾，且前面缩进相同，
    # 用「第一次出现」定位定义点）。
    lines = text.splitlines(keepends=True)
    idx = None
    for i, line in enumerate(lines):
        if line.strip() == ANCHOR and ".packed-switch" not in line:
            idx = i
            break
    if idx is None:
        print("[ERROR] %s label not found" % ANCHOR, file=sys.stderr)
        return 1

    # 标签行之后必须紧跟官方原逻辑（WearDto），否则说明落点不对。
    tail = "".join(lines[idx:idx + 4])
    if "WearDto" not in tail:
        print("[ERROR] %s does not look like the WearDto branch:\n%s"
              % (ANCHOR, tail), file=sys.stderr)
        return 1

    lines[idx] = INJECT
    open(SMALI, "w", encoding="utf-8").write("".join(lines))
    print("[OK] injected downlink block at %s" % ANCHOR)
    return 0


if __name__ == "__main__":
    sys.exit(main())