#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
详情页底部「设置」改指向 Mod 自有设置页（mod.10，docs/parts/standalone.md §6）。

背景：mod.9 把该入口强制为官方 standalone 分支（actionDetailToSettings），
真机（已配对手机、remote）点开官方 SettingsFragment 立即闪退；模拟器因
isDetachMode() 恒 true（isStandAlone 恒 true）无法复现。为避免再进入会崩溃的
官方设置组件，mod.10 在点击监听处替换为 ModSettingsClick → ModEntry.openSettings
→ ModSettingsActivity（我们自己的页面，零官方 settings 依赖）。

只改 BottomButtonsViewHolder 里 btnSettingsLayout 的监听对象：
  new-instance LC2/a(bottomViewHolder, 1)  ->  new ModSettingsClick()
其余按钮（管理位置等）保持不动。

幂等：已插过则跳过。
"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))

TARGET_PATH = ("reverse/apk-mod/smali/com/samsung/android/watch/app/detail/adapter/"
               "viewholder/BottomButtonsViewHolder.smali")

OLD = (
    "    iget-object p1, p2, "
    "Lcom/samsung/android/watch/app/databinding/"
    "DetailBottomButtonsViewHolderBinding;->btnSettingsLayout:Landroid/widget/LinearLayout;\n"
    "\n"
    "    new-instance p2, LC2/a;\n"
    "\n"
    "    const/4 v0, 0x1\n"
    "\n"
    "    invoke-direct {p2, p0, v0}, LC2/a;-><init>("
    "Lcom/samsung/android/watch/app/detail/adapter/viewholder/"
    "BottomButtonsViewHolder;I)V\n"
    "\n"
    "    invoke-virtual {p1, p2}, Landroid/view/View;->"
    "setOnClickListener(Landroid/view/View$OnClickListener;)V\n"
)

NEW = (
    "    iget-object p1, p2, "
    "Lcom/samsung/android/watch/app/databinding/"
    "DetailBottomButtonsViewHolderBinding;->btnSettingsLayout:Landroid/widget/LinearLayout;\n"
    "\n"
    "    # [MOD] mod.10 open mod-owned settings page "
    "(official SettingsFragment crashes on real device)\n"
    "    new-instance p2, Lcom/samsung/android/watch/weather/mod/ui/ModSettingsClick;\n"
    "\n"
    "    invoke-direct {p2}, Lcom/samsung/android/watch/weather/mod/ui/"
    "ModSettingsClick;-><init>()V\n"
    "\n"
    "    invoke-virtual {p1, p2}, Landroid/view/View;->"
    "setOnClickListener(Landroid/view/View$OnClickListener;)V\n"
)

MARKER = "# [MOD] mod.10 open mod-owned settings page"


def main() -> int:
    path = os.path.join(ROOT, TARGET_PATH)
    if not os.path.exists(path):
        print(f"[ERROR] missing: {path}", file=sys.stderr)
        return 1
    text = open(path, encoding="utf-8").read()
    if MARKER in text:
        print(f"{TARGET_PATH}: skip (already patched)")
        return 0
    if text.count(OLD) != 1:
        print(f"[ERROR] anchor count={text.count(OLD)} in {path}", file=sys.stderr)
        return 1
    open(path, "w", encoding="utf-8").write(text.replace(OLD, NEW, 1))
    print(f"{TARGET_PATH}: patched")
    return 0


if __name__ == "__main__":
    sys.exit(main())
