#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
[MOD] mod.16：回滚 mod.10 设置入口，恢复官方 LC2/a 监听器。

背景：mod.10 曾把详情页底部「设置」按钮的监听替换为 ModSettingsClick →
ModEntry.openSettings → ModSettingsActivity（自建页），绕过当时疑似闪退的官方
SettingsFragment。mod.16 已在 patch-mod16.py 中把 GalaxyStoreManager.getAvailable()
恒置 false，让官方更新检查走 NotSupport 白名单捕获路径，不再真机闪退；因此入口
恢复官方监听器，点击经 mod.9 的 Nav$Setting standalone 直达官方 SettingsFragment。

本脚本幂等：
  - 检测到 mod.10 marker（ModSettingsClick 监听）→ 整段换回官方 LC2/a(p0,1)；
  - 已是官方监听器 → skip；
  - 其余情况报错退出。

mod.9 的 Nav$Setting force-standalone 补丁（DetailFragment$observeSideEffect$1$1）
保留不动。
"""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))

TARGET_PATH = ("reverse/apk-mod/smali/com/samsung/android/watch/app/detail/adapter/"
               "viewholder/BottomButtonsViewHolder.smali")

BINDING = ("Lcom/samsung/android/watch/app/databinding/"
           "DetailBottomButtonsViewHolderBinding;->btnSettingsLayout:Landroid/widget/LinearLayout;")

OFFICIAL = (
    "    iget-object p1, p2, " + BINDING + "\n"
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

MOD10 = (
    "    iget-object p1, p2, " + BINDING + "\n"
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

    if MARKER not in text and "LC2/a" in text:
        print(f"{TARGET_PATH}: skip (official LC2/a listener restored)")
        return 0

    if MARKER not in text:
        print(f"[ERROR] neither mod.10 marker nor official LC2/a anchor found in {path}",
              file=sys.stderr)
        return 1

    if text.count(MOD10) != 1:
        print(f"[ERROR] mod.10 listener block count={text.count(MOD10)} in {path}",
              file=sys.stderr)
        return 1
    open(path, "w", encoding="utf-8").write(text.replace(MOD10, OFFICIAL, 1))
    print(f"{TARGET_PATH}: rolled back mod.10 -> official LC2/a listener")
    return 0


if __name__ == "__main__":
    sys.exit(main())
