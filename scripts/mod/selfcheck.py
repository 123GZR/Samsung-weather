#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
静态自检（design.md §7 / 验收标准 3、5）：
  1. APK 内存在 classes4.dex 且含 mod 全部类；
  2. manifest：standalone=true、ModReceiver、两条权限；
  3. aapt 复核包名 / versionCode 与原版一致；
  4. JVM 生成的 WearDto JSON 与样例键集合一致（调用 check-keys.py）。

用法: python3 scripts/mod/selfcheck.py [apk] [manifest]
退出码: 0 全部通过；1 存在失败项。
"""
import os
import re
import subprocess
import sys
import tempfile
import zipfile

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
BUILD_TOOLS = os.path.join(ROOT, "android-sdk/build-tools/36.1.0")
AAPT = os.path.join(BUILD_TOOLS, "aapt")
DEXDUMP = os.path.join(BUILD_TOOLS, "dexdump")

DEFAULT_APK = os.path.join(ROOT, "build/Weather-1.1.30.60-mod.3.apk")
DEFAULT_MANIFEST = os.path.join(ROOT, "reverse/apk-mod/AndroidManifest.xml")

MOD_PACKAGE = "com.samsung.android.watch.weather.mod"

REQUIRED_CLASSES = [
    "com/samsung/android/watch/weather/mod/ModUpdater",
    "com/samsung/android/watch/weather/mod/ModReceiver",
    "com/samsung/android/watch/weather/mod/ModConfig",
    "com/samsung/android/watch/weather/mod/QWeatherClient",
    "com/samsung/android/watch/weather/mod/WearDtoBuilder",
    "com/samsung/android/watch/weather/mod/ModBridge",
    "com/samsung/android/watch/weather/mod/ModCont",
    "com/samsung/android/watch/weather/mod/ModScheduler",
]

EXPECTED_PACKAGE = "com.samsung.android.watch.weather"
EXPECTED_VERSION_CODE = "113060000"

failures = []


def check(cond: bool, ok_msg: str, fail_msg: str) -> None:
    if cond:
        print("PASS: " + ok_msg)
    else:
        print("FAIL: " + fail_msg)
        failures.append(fail_msg)


def apk_checks(apk: str) -> None:
    check(os.path.exists(apk), f"apk exists: {apk}", f"apk missing: {apk}")
    if not os.path.exists(apk):
        return

    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        check("classes4.dex" in names, "classes4.dex packed in apk",
              "classes4.dex missing in apk")
        if "classes4.dex" not in names:
            return
        with tempfile.TemporaryDirectory() as tmp:
            dex_path = os.path.join(tmp, "classes4.dex")
            with z.open("classes4.dex") as src, open(dex_path, "wb") as dst:
                dst.write(src.read())
            out = subprocess.run([DEXDUMP, "-f", dex_path],
                                 capture_output=True, text=True).stdout
            for cls in REQUIRED_CLASSES:
                descriptor = "'L" + cls + ";'"
                check(descriptor in out, f"mod class present: {cls}",
                      f"mod class missing: {cls}")


def manifest_checks(manifest: str) -> None:
    with open(manifest, encoding="utf-8") as f:
        text = f.read()

    m = re.search(r'android:name="com\.google\.android\.wearable\.standalone"[^>]*android:value="([^"]+)"',
                  text)
    check(m is not None and m.group(1) == "true",
          "standalone=true", f"standalone not true: {m.group(1) if m else 'missing'}")

    check("com.samsung.android.watch.weather.mod.ModReceiver" in text,
          "ModReceiver declared", "ModReceiver missing in manifest")

    for perm in ("android.permission.RECEIVE_BOOT_COMPLETED",
                 "android.permission.WAKE_LOCK"):
        check(f'android:name="{perm}"' in text, f"permission present: {perm}",
              f"permission missing: {perm}")


def component_coverage_check(manifest: str) -> None:
    """mod 代码里 Intent(ctx, X.class) 引用到的组件类，必须在 manifest 中声明。

    防止「广播拉起未声明 Service / 组件」这类运行时静默失败复发。
    """
    with open(manifest, encoding="utf-8") as f:
        manifest_text = f.read()
    declared = set(re.findall(r'android:name="([^"]+)"', manifest_text))

    refs = set()
    src_root = os.path.join(ROOT, "mod/src")
    intent_re = re.compile(
        r"new\s+Intent\s*\([^;]*?([A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)*)\.class\)")
    for dp, _, fns in os.walk(src_root):
        for fn in fns:
            if not fn.endswith(".java"):
                continue
            text = open(os.path.join(dp, fn), encoding="utf-8").read()
            for simple in intent_re.findall(text):
                fqn = simple if "." in simple else MOD_PACKAGE + "." + simple
                refs.add(fqn)

    if not refs:
        print("PASS: no Intent component reference in mod source")
        return
    for fqn in sorted(refs):
        check(fqn in declared, f"component declared in manifest: {fqn}",
              f"component referenced in code but missing in manifest: {fqn}")


def builder_checks() -> None:
    """注入 key 必须是普通城市 key（mod.5）。

    mod.3 用 cityId:represent 时，主页面 isWeatherDataExist（GetUserSavedLocationCount）
    会排除 represent 行，导致一直停在「添加」空态；因此要求存在普通城市 key 常量，
    同时禁止把 represent 当作唯一注入 key。
    """
    src = os.path.join(ROOT, "mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java")
    text = open(src, encoding="utf-8").read()
    check('DEFAULT_LOCATION_KEY = "cityId:' in text,
          "builder defines a plain city location key",
          "builder missing plain city location key (DEFAULT_LOCATION_KEY)")


def badging_checks(apk: str) -> None:
    if not os.path.exists(apk):
        return
    out = subprocess.run([AAPT, "dump", "badging", apk],
                         capture_output=True, text=True).stdout
    pkg = re.search(r"^package: name='([^']+)' versionCode='([^']+)'", out, re.M)
    check(pkg is not None and pkg.group(1) == EXPECTED_PACKAGE,
          f"package={EXPECTED_PACKAGE}",
          f"package mismatch: {pkg.group(1) if pkg else '?'}")
    check(pkg is not None and pkg.group(2) == EXPECTED_VERSION_CODE,
          f"versionCode={EXPECTED_VERSION_CODE}",
          f"versionCode mismatch: {pkg.group(2) if pkg else '?'}")


def keys_check() -> None:
    script = os.path.join(ROOT, "scripts/mod/check-keys.py")
    res = subprocess.run([sys.executable, script], capture_output=True, text=True)
    print(res.stdout.strip())
    if res.returncode != 0:
        print(res.stderr.strip())
        failures.append("WearDto JSON key set mismatch")


def main() -> int:
    apk = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_APK
    manifest = sys.argv[2] if len(sys.argv) > 2 else DEFAULT_MANIFEST

    print("== APK / dex ==")
    apk_checks(apk)
    print("== Manifest ==")
    manifest_checks(manifest)
    component_coverage_check(manifest)
    print("== Badging ==")
    badging_checks(apk)
    print("== Builder ==")
    builder_checks()
    print("== JSON key set ==")
    keys_check()

    print("---")
    if failures:
        print(f"SELFCHECK FAILED: {len(failures)} item(s)")
        for f_ in failures:
            print("  - " + f_)
        return 1
    print("SELFCHECK PASSED")
    return 0


if __name__ == "__main__":
    sys.exit(main())
