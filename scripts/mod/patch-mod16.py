#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
[MOD] mod.16 补丁（幂等，可在已有 mod.1~15 补丁的 apk-mod 工作副本上重复运行）：

  1. GalaxyStoreManager.getAvailable()Z 恒返回 false
     —— 官方更新检查闸门恒走 NotSupport 白名单捕获路径，避免真机进 fetch()/
        GetOAId/deviceidservice 链抛非白名单 Throwable 导致 SettingsFragment FATAL
        （docs/logs/mod16-reverse.md §3.2）。
  2. DetailInsightCardStateProvider 调用点跳过 isChina() 门禁
     —— CN profile 下不再整体隐藏 Insight 卡片；保留 isEmpty() 空数据门禁（§2.3.1）。
  3. 原生设置页插入 MOD_INFO Category（3 条 CustomPreference：刷新方式 / 版本 / 说明）。
  4. 按 mod/mod-version.txt 单一来源生成 mod_settings_version 字符串（中英同值）。

顺序约束：本脚本必须在 patch-add-city-ui.py（拷贝 mod/res 字符串）之后运行。
"""
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
REVERSE = os.path.join(ROOT, "reverse/apk-mod")

GALAXY = os.path.join(
    REVERSE, "smali_classes2/com/samsung/android/weather/interworking/store/galaxy/"
             "GalaxyStoreManager.smali")
PROVIDER = os.path.join(
    REVERSE, "smali/com/samsung/android/watch/app/detail/state/provider/"
             "DetailInsightCardStateProvider.smali")
SETTINGS_XML = os.path.join(REVERSE, "res/xml/weather_settings_preference.xml")
VERSION_TXT = os.path.join(ROOT, "mod/mod-version.txt")
STRINGS_FILES = [
    os.path.join(REVERSE, "res/values/mod_strings.xml"),
    os.path.join(REVERSE, "res/values-zh-rCN/mod_strings.xml"),
]

GALAXY_MARKER = "# [MOD] mod.16 force Galaxy Store unavailable"
PROVIDER_MARKER = "# [MOD] mod.16 force insight card visible regardless of region"
XML_MARKER = "<!-- [MOD] mod.16 mod info category -->"


def patch_galaxy() -> str:
    text = open(GALAXY, encoding="utf-8").read()
    if GALAXY_MARKER in text:
        return "skip (GalaxyStoreManager already forced unavailable)"

    method_re = re.compile(
        r"\.method public getAvailable\(\)Z.*?\.end method", re.S)
    m = method_re.search(text)
    if not m:
        raise RuntimeError("getAvailable()Z method not found in GalaxyStoreManager.smali")

    new_method = (
        ".method public getAvailable()Z\n"
        "    .locals 1\n"
        "\n"
        "    " + GALAXY_MARKER + ": skip update-check remote/deviceidservice chain on real device\n"
        "    const/4 v0, 0x0\n"
        "\n"
        "    return v0\n"
        ".end method\n"
    )
    text = text[:m.start()] + new_method + text[m.end():]
    open(GALAXY, "w", encoding="utf-8").write(text)
    return "patched: GalaxyStoreManager.getAvailable() -> false"


def patch_provider() -> str:
    text = open(PROVIDER, encoding="utf-8").read()
    if PROVIDER_MARKER in text:
        return "skip (Insight provider already skips isChina gate)"

    anchor = (
        "    invoke-virtual {v1}, Lcom/samsung/android/weather/domain/WeatherRegionProvider;"
        "->isChina()Z\n"
        "\n"
        "    move-result v1\n"
        "\n"
        "    if-nez v1, :cond_0\n"
    )
    replacement = (
        "    invoke-virtual {v1}, Lcom/samsung/android/weather/domain/WeatherRegionProvider;"
        "->isChina()Z\n"
        "\n"
        "    " + PROVIDER_MARKER + " (skip isChina gate)\n"
        "    const/4 v1, 0x0\n"
        "\n"
        "    if-nez v1, :cond_0\n"
    )
    if text.count(anchor) != 1:
        raise RuntimeError("isChina gate anchor count=%d in provider" % text.count(anchor))
    text = text.replace(anchor, replacement, 1)
    open(PROVIDER, "w", encoding="utf-8").write(text)
    return "patched: Insight provider isChina() result forced false"


def patch_settings_xml() -> str:
    text = open(SETTINGS_XML, encoding="utf-8").read()
    if XML_MARKER in text:
        return "skip (MOD_INFO category already inserted)"

    block = (
        "    " + XML_MARKER + "\n"
        '    <PreferenceCategory android:key="MOD_INFO">\n'
        '        <com.samsung.android.watch.app.view.CustomPreference\n'
        '            android:persistent="false"\n'
        '            android:title="@string/mod_info_refresh_title"\n'
        '            android:summary="@string/mod_info_refresh_summary"\n'
        '            app:seslwIsResizeEnabled="true" />\n'
        '        <com.samsung.android.watch.app.view.CustomPreference\n'
        '            android:persistent="false"\n'
        '            android:title="@string/mod_info_version_title"\n'
        '            android:summary="@string/mod_settings_version"\n'
        '            app:seslwIsResizeEnabled="true" />\n'
        '        <com.samsung.android.watch.app.view.CustomPreference\n'
        '            android:persistent="false"\n'
        '            android:title="@string/mod_info_about_title"\n'
        '            android:summary="@string/mod_info_about_summary"\n'
        '            app:seslwIsResizeEnabled="true" />\n'
        '    </PreferenceCategory>\n'
    )
    empty_cat = '<androidx.preference.PreferenceCategory android:title="" />'
    if empty_cat not in text:
        raise RuntimeError("empty PreferenceCategory anchor not found in settings XML")
    text = text.replace(empty_cat, block + "    " + empty_cat, 1)
    open(SETTINGS_XML, "w", encoding="utf-8").write(text)
    return "patched: MOD_INFO category inserted into settings XML"


def remove_stale_mod_settings_layout() -> str:
    """mod.10 自建设置页布局已废止；删除 apk-mod 工作副本里残留的 mod_settings.xml。"""
    stale = os.path.join(REVERSE, "res/layout/mod_settings.xml")
    if not os.path.exists(stale):
        return "skip (stale mod_settings.xml already removed)"
    os.remove(stale)
    return "removed stale mod.10 layout: res/layout/mod_settings.xml"


def patch_version_strings() -> str:
    raw = open(VERSION_TXT, encoding="utf-8").read().strip()
    try:
        n = int(raw)
    except ValueError:
        raise RuntimeError("mod/mod-version.txt must be an integer, got %r" % raw)
    version = "1.1.30.60-mod.%d" % n
    pat = re.compile(r'<string name="mod_settings_version">[^<]*</string>')
    line = '<string name="mod_settings_version">%s</string>' % version
    for path in STRINGS_FILES:
        if not os.path.exists(path):
            raise RuntimeError("missing strings file: " + path)
        text = open(path, encoding="utf-8").read()
        if pat.search(text):
            text = pat.sub(line, text)
        else:
            text = text.replace("</resources>", "    " + line + "\n</resources>")
        open(path, "w", encoding="utf-8").write(text)
    return "patched: mod_settings_version=%s (both locales)" % version


def main() -> int:
    print(patch_galaxy())
    print(patch_provider())
    print(patch_settings_xml())
    print(remove_stale_mod_settings_layout())
    print(patch_version_strings())
    return 0


if __name__ == "__main__":
    sys.exit(main())
