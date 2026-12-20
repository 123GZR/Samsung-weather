#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
AndroidManifest 改造（docs/design.md §2），幂等：
  1. 追加 ModReceiver 声明（BOOT_COMPLETED / MY_PACKAGE_REPLACED /
     CONNECTIVITY_CHANGE / 自定义 ACTION_REFRESH）；
  2. 补齐 RECEIVE_BOOT_COMPLETED / WAKE_LOCK 权限（已存在则跳过）；
  3. com.google.android.wearable.standalone 由 false 改 true。
不改动 <uses-feature> 及其它官方组件。
"""
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
MANIFEST = os.path.join(ROOT, "reverse/apk-mod/AndroidManifest.xml")

RECEIVER_CLASS = "com.samsung.android.watch.weather.mod.ModReceiver"
ACTIVITY_CLASS = "com.samsung.android.watch.weather.mod.ui.AddCityActivity"
# [MOD] mod.16：mod.10 自建设置页已废止；旧版注入的 ModSettingsActivity 声明需幂等移除。
SETTINGS_ACTIVITY_CLASS = "com.samsung.android.watch.weather.mod.ui.ModSettingsActivity"
ACTION_REFRESH = "com.samsung.android.watch.weather.mod.ACTION_REFRESH"

RECEIVER_XML = """        <receiver android:name="%s" android:exported="false">
            <intent-filter>
                <action android:name="android.intent.action.BOOT_COMPLETED"/>
                <action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>
                <action android:name="android.net.conn.CONNECTIVITY_CHANGE"/>
                <action android:name="%s"/>
            </intent-filter>
        </receiver>
""" % (RECEIVER_CLASS, ACTION_REFRESH)

ACTIVITY_XML = """        <activity android:name="%s" android:exported="false" android:theme="@style/Theme.Weather" android:windowSoftInputMode="adjustResize"/>
""" % ACTIVITY_CLASS

SETTINGS_ACTIVITY_RE = re.compile(
    r'\s*<activity android:name="' + re.escape(SETTINGS_ACTIVITY_CLASS) + r'"[^>]*/>\n')

PERMISSIONS = [
    "android.permission.RECEIVE_BOOT_COMPLETED",
    "android.permission.WAKE_LOCK",
]


def add_permission(manifest: str, perm: str) -> str:
    needle = f'android:name="{perm}"'
    if needle in manifest:
        return manifest
    line = f'    <uses-permission android:name="{perm}"/>\n'
    return re.sub(r"(<uses-permission[^>]*/>\n)", line + r"\1", manifest, count=1)


def main() -> int:
    with open(MANIFEST, encoding="utf-8") as f:
        manifest = f.read()

    for perm in PERMISSIONS:
        manifest = add_permission(manifest, perm)

    # standalone: 用 name + value 组合精确定位，避免误伤其它 meta-data
    standalone_re = re.compile(
        r'(<meta-data android:name="com\.google\.android\.wearable\.standalone" '
        r'android:value=")false("/>)')
    if standalone_re.search(manifest):
        manifest = standalone_re.sub(r"\1true\2", manifest)
    elif 'android:name="com.google.android.wearable.standalone"' not in manifest:
        print("[ERROR] standalone meta-data not found", file=sys.stderr)
        return 1

    # [MOD] mod.16：幂等移除 mod.10 遗留的 ModSettingsActivity 声明（自建设置页已废止）。
    manifest, removed = SETTINGS_ACTIVITY_RE.subn("", manifest)

    if RECEIVER_CLASS not in manifest:
        manifest = manifest.replace("</application>", RECEIVER_XML + "    </application>")

    if ACTIVITY_CLASS not in manifest:
        manifest = manifest.replace("</application>", ACTIVITY_XML + "    </application>")

    with open(MANIFEST, "w", encoding="utf-8") as f:
        f.write(manifest)

    print("manifest patched: receiver + permissions + standalone=true + AddCityActivity"
          + ("; ModSettingsActivity removed" if removed else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
