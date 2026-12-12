#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
mod.8 城市页资源/入口注入（幂等）。

1. 把 mod/res 下的新布局与新增字符串复制进 reverse/apk-mod；
2. 把地点页 footer 文案从“在手机上管理”改成“城市管理”；
3. 把 AddLocationFragment / LocationsButtonViewHolder 的点击入口改为
   ModEntry.openAddCity(context)，不再进入官方蓝牙/手机链路。

新页面资源全部复用官方 colors/styles/dimens/drawable，只在 mod/res 中
声明新布局与少量新字符串；由本脚本复制到反编译目录，不直接手改官方 XML。
"""
import os
import shutil
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
REVERSE = os.path.join(ROOT, "reverse/apk-mod")
MOD_RES = os.path.join(ROOT, "mod/res")

ADD_LOCATION = os.path.join(
    REVERSE, "smali/com/samsung/android/watch/app/addlocation/AddLocationFragment.smali")
LOCATIONS_BUTTON = os.path.join(
    REVERSE, "smali/com/samsung/android/watch/app/locations/adapter/button/LocationsButtonViewHolder.smali")
BUTTON_XML = os.path.join(REVERSE, "res/layout/locations_button_view_holder.xml")
BOTTOM_BUTTONS = os.path.join(
    REVERSE, "smali/com/samsung/android/watch/app/detail/adapter/viewholder/BottomButtonsViewHolder.smali")
LOCATIONS_FRAGMENT = os.path.join(
    REVERSE, "smali/com/samsung/android/watch/app/locations/fragment/LocationsFragment.smali")


def copy_tree() -> None:
    mappings = [
        (os.path.join(MOD_RES, "layout"), os.path.join(REVERSE, "res/layout")),
        (os.path.join(MOD_RES, "drawable"), os.path.join(REVERSE, "res/drawable")),
        (os.path.join(MOD_RES, "values/mod_strings.xml"),
         os.path.join(REVERSE, "res/values/mod_strings.xml")),
        (os.path.join(MOD_RES, "values-zh-rCN/mod_strings.xml"),
         os.path.join(REVERSE, "res/values-zh-rCN/mod_strings.xml")),
    ]
    for src, dst in mappings:
        if not os.path.exists(src):
            raise RuntimeError(f"missing mod resource: {src}")
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        if os.path.isdir(src):
            for name in os.listdir(src):
                if name.endswith(".xml"):
                    shutil.copy2(os.path.join(src, name), os.path.join(dst, name))
                    print(f"resource: {name}")
        else:
            shutil.copy2(src, dst)
            print(f"resource: {os.path.basename(dst)}")


def patch_text(path: str, old: str, new: str, marker: str) -> str:
    with open(path, encoding="utf-8") as f:
        text = f.read()
    if marker in text:
        return "skip (already patched)"
    if old not in text:
        raise RuntimeError(f"anchor not found: {path}")
    if text.count(old) != 1:
        raise RuntimeError(f"anchor not unique: {path}")
    with open(path, "w", encoding="utf-8") as f:
        f.write(text.replace(old, new, 1))
    return "patched"


def patch_entry_files() -> None:
    add_old = """    const-string p1, "this$0"

    invoke-static {p0, p1}, Lkotlin/jvm/internal/l;->e(Ljava/lang/Object;Ljava/lang/String;)V

    invoke-direct {p0}, Lcom/samsung/android/watch/app/addlocation/AddLocationFragment;->getViewModel()Lcom/samsung/android/watch/app/addlocation/AddLocationViewModel;

    move-result-object p0

    invoke-virtual {p0}, Lcom/samsung/android/watch/app/addlocation/AddLocationViewModel;->startCheckCondition()V
"""
    add_new = """    # [MOD] mod.8 open in-watch add city page (no Bluetooth)
    invoke-virtual {p1}, Landroid/view/View;->getContext()Landroid/content/Context;

    move-result-object p1

    invoke-static {p1}, Lcom/samsung/android/watch/weather/mod/ModEntry;->openAddCity(Landroid/content/Context;)V
"""
    print("AddLocationFragment: " + patch_text(
        ADD_LOCATION, add_old, add_new, "# [MOD] mod.8 open in-watch add city page"))

    button_old = """    const-string p1, "$onClickManageOnPhone"

    invoke-static {p0, p1}, Lkotlin/jvm/internal/l;->e(Ljava/lang/Object;Ljava/lang/String;)V

    invoke-interface {p0}, LW4/a;->invoke()Ljava/lang/Object;
"""
    button_new = """    # [MOD] mod.8 open in-watch add city page (no Bluetooth)
    invoke-virtual {p1}, Landroid/view/View;->getContext()Landroid/content/Context;

    move-result-object p1

    invoke-static {p1}, Lcom/samsung/android/watch/weather/mod/ModEntry;->openAddCity(Landroid/content/Context;)V
"""
    print("LocationsButtonViewHolder: " + patch_text(
        LOCATIONS_BUTTON, button_old, button_new,
        "# [MOD] mod.8 open in-watch add city page"))

    with open(BUTTON_XML, encoding="utf-8") as f:
        xml = f.read()
    if "@string/mod_manage_cities" in xml:
        print("locations_button_view_holder.xml: skip (already patched)")
    else:
        old = 'android:text="@string/manage_on_phone"'
        if xml.count(old) != 1:
            raise RuntimeError("footer button text anchor not unique")
        xml = xml.replace(old, 'android:text="@string/mod_manage_cities"', 1)
        with open(BUTTON_XML, "w", encoding="utf-8") as f:
            f.write(xml)
        print("locations_button_view_holder.xml: patched")


def patch_bottom_button() -> None:
    """standalone 下官方会隐藏“管理地点”按钮；mod.8 必须保留入口。

    详情页底部按钮 -> 官方 LocationsFragment -> 底部“城市管理” -> AddCityActivity。
    """
    with open(BOTTOM_BUTTONS, encoding="utf-8") as f:
        text = f.read()
    marker = "# [MOD] mod.8 always show manage locations"
    if marker in text:
        print("BottomButtonsViewHolder: skip (already patched)")
        return
    old = "    if-eqz v0, :cond_1\n"
    if text.count(old) != 1:
        raise RuntimeError("BottomButtonsViewHolder standalone branch anchor not unique")
    text = text.replace(old, "    " + marker + "\n\n    goto :cond_1\n", 1)
    with open(BOTTOM_BUTTONS, "w", encoding="utf-8") as f:
        f.write(text)
    print("BottomButtonsViewHolder: manage locations always visible")


def patch_locations_footer() -> None:
    """standalone 下官方不显示“在手机上管理”footer；mod.8 需要它打开城市页。"""
    with open(LOCATIONS_FRAGMENT, encoding="utf-8") as f:
        text = f.read()
    marker = "# [MOD] mod.8 always add manage-cities footer"
    if marker in text:
        print("LocationsFragment: skip (already patched)")
        return
    old = """    invoke-virtual {p1}, Lcom/samsung/android/watch/app/locations/model/LocationsState;->isLaunchOnPhoneButtonVisible()Z

    move-result v0

    if-eqz v0, :cond_2

    invoke-direct {p0}, Lcom/samsung/android/watch/app/locations/fragment/LocationsFragment;->addButtonAdapter()V

    :cond_2
"""
    new = """    # [MOD] mod.8 always add manage-cities footer (standalone)
    invoke-direct {p0}, Lcom/samsung/android/watch/app/locations/fragment/LocationsFragment;->addButtonAdapter()V
"""
    if text.count(old) != 1:
        raise RuntimeError("LocationsFragment footer anchor not unique")
    text = text.replace(old, new, 1)
    with open(LOCATIONS_FRAGMENT, "w", encoding="utf-8") as f:
        f.write(text)
    print("LocationsFragment: manage-cities footer always present")


def main() -> int:
    if not os.path.isdir(REVERSE):
        print(f"[ERROR] missing reverse dir: {REVERSE}", file=sys.stderr)
        return 1
    copy_tree()
    patch_entry_files()
    patch_bottom_button()
    patch_locations_footer()
    print("mod.8 UI patch done")
    return 0


if __name__ == "__main__":
    sys.exit(main())
