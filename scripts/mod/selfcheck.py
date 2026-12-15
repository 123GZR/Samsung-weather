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

DEFAULT_APK = os.path.join(ROOT, "build/Weather-1.1.30.60-mod.8.apk")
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
    "com/samsung/android/watch/weather/mod/CityData",
    "com/samsung/android/watch/weather/mod/CityStore",
    "com/samsung/android/watch/weather/mod/GeoClient",
    "com/samsung/android/watch/weather/mod/GpsHelper",
    "com/samsung/android/watch/weather/mod/ModEntry",
    "com/samsung/android/watch/weather/mod/ui/AddCityActivity",
    "com/samsung/android/watch/weather/mod/ui/ModSettingsActivity",
    "com/samsung/android/watch/weather/mod/ui/ModSettingsClick",
    "com/samsung/android/watch/weather/mod/ui/CityAdapter",
    "com/samsung/android/watch/weather/mod/ui/CityRow",
    "com/samsung/android/watch/weather/mod/ui/Ui",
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

    check("com.samsung.android.watch.weather.mod.ui.AddCityActivity" in text,
          "AddCityActivity declared", "AddCityActivity missing in manifest")

    check("com.samsung.android.watch.weather.mod.ui.ModSettingsActivity" in text,
          "ModSettingsActivity declared", "ModSettingsActivity missing in manifest")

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
        # Intent 里若只写了 Simple.class（同包或 import），按 manifest 中同名类兜底。
        simple = fqn.rsplit(".", 1)[-1]
        covered = fqn in declared or any(
            d == simple or d.endswith("." + simple) for d in declared)
        check(covered, f"component declared in manifest: {fqn}",
              f"component referenced in code but missing in manifest: {fqn}")


def builder_checks() -> None:
    """mod.8：不预置城市；多城市 Builder；不请求热门城市。"""
    src = os.path.join(ROOT, "mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java")
    text = open(src, encoding="utf-8").read()
    check("DEFAULT_LOCATION_KEY" not in text,
          "builder has no preset city key",
          "builder still contains DEFAULT_LOCATION_KEY preset")
    check("class CityWeather" in text and "buildWearDtoJson(java.util.List" in text,
          "builder supports multi-city WearDto",
          "builder missing multi-city CityWeather entry")

    activity = os.path.join(
        ROOT, "mod/src/com/samsung/android/watch/weather/mod/ui/AddCityActivity.java")
    check(os.path.exists(activity), "AddCityActivity source exists",
          "AddCityActivity source missing")

    top_hits = []
    for dp, _, fns in os.walk(os.path.join(ROOT, "mod/src")):
        for fn in fns:
            if not fn.endswith(".java"):
                continue
            p = os.path.join(dp, fn)
            for line in open(p, encoding="utf-8").read().splitlines():
                code = line.split("//", 1)[0].strip()
                if code.startswith("*") or code.startswith("/*"):
                    continue
                if "city/top" in code:
                    top_hits.append(p)
                    break
    check(not top_hits, "no hot-city /geo/v2/city/top request",
          "hot-city endpoint referenced: " + ", ".join(top_hits))

    activity_text = open(activity, encoding="utf-8").read()
    check("dispatchGenericMotionEvent" in activity_text and "AXIS_SCROLL" in activity_text,
          "rotary scroll path present",
          "AddCityActivity missing rotary dispatch/AXIS_SCROLL")
    check("scrollByRotary" in activity_text, "rotary normalized step present",
          "AddCityActivity missing scrollByRotary")


def ui_patch_checks() -> None:
    checks = [
        ("reverse/apk-mod/smali/com/samsung/android/watch/app/detail/adapter/viewholder/"
         "BottomButtonsViewHolder.smali", "# [MOD] mod.8 always show manage locations"),
        ("reverse/apk-mod/smali/com/samsung/android/watch/app/locations/fragment/"
         "LocationsFragment.smali", "# [MOD] mod.8 always add manage-cities footer"),
        ("reverse/apk-mod/smali/com/samsung/android/watch/app/addlocation/"
         "AddLocationFragment.smali", "# [MOD] mod.8 open in-watch add city page"),
        ("reverse/apk-mod/smali/com/samsung/android/watch/app/locations/adapter/button/"
         "LocationsButtonViewHolder.smali", "# [MOD] mod.8 open in-watch add city page"),
        ("reverse/apk-mod/smali/com/samsung/android/watch/app/detail/fragment/"
         "DetailFragment$observeSideEffect$1$1.smali",
         "# [MOD] mod.9 open in-watch Settings in standalone"),
        ("reverse/apk-mod/smali/com/samsung/android/watch/app/detail/adapter/viewholder/"
         "BottomButtonsViewHolder.smali", "# [MOD] mod.10 open mod-owned settings page"),
    ]
    for rel, marker in checks:
        p = os.path.join(ROOT, rel)
        ok = os.path.exists(p) and marker in open(p, encoding="utf-8").read()
        check(ok, f"smali patch: {os.path.basename(rel)}", f"missing marker in {rel}")

    # mod.10：底部设置按钮必须绑到 ModSettingsClick，不能再是官方 LC2/a 监听
    bbv = os.path.join(ROOT, checks[-1][0])
    text = open(bbv, encoding="utf-8").read()
    block = ""
    if "btnSettingsLayout" in text:
        block = text.split("btnSettingsLayout")[1].split("setOnClickListener")[0]
    check("Lcom/samsung/android/watch/weather/mod/ui/ModSettingsClick;" in block,
          "settings button bound to ModSettingsClick",
          "BottomButtonsViewHolder settings listener not rebound")
    check("LC2/a" not in block,
          "settings button no longer builds official LC2/a listener",
          "BottomButtonsViewHolder still builds LC2/a for settings button")

    # mod.9：详情页 Nav$Setting 分支不得再引用 isStandAlone()
    p = os.path.join(ROOT, "reverse/apk-mod/smali/com/samsung/android/watch/app/detail/"
                     "fragment/DetailFragment$observeSideEffect$1$1.smali")
    text = open(p, encoding="utf-8").read()
    check("DeviceProfile;->isStandAlone()Z" not in text.split("Nav$Setting")[-1]
          .split("# [MOD] mod.9")[0],
          "detail settings nav no longer calls isStandAlone()",
          "DetailFragment side effect still calls isStandAlone() before the mod.9 anchor")

    layout = os.path.join(ROOT, "mod/res/layout/mod_add_city.xml")
    text = open(layout, encoding="utf-8").read()
    check("mod_search_background" in text, "search bar uses native-style rounded shape",
          "mod_add_city.xml missing mod_search_background")


def mod11_checks() -> None:
    """mod.11 数据源主权：品牌串 + 手机下行阻断 + 落库回读校验。"""
    strings = os.path.join(ROOT, "reverse/apk-mod/res/values/strings.xml")
    text = open(strings, encoding="utf-8").read()
    m = re.search(r'<string name="cma_logo">([^<]*)</string>', text)
    check(m is not None and m.group(1).startswith("和风天气"),
          "detail source brand string is 和风天气",
          "cma_logo still official brand: " + (m.group(1) if m else "missing"))

    smali = os.path.join(ROOT, "reverse/apk-mod/smali_classes2/A6/g.smali")
    text = open(smali, encoding="utf-8").read()
    check("# [MOD] mod.11 drop phone weather_data" in text,
          "phone downlink block marker present",
          "A6/g.smali missing mod.11 downlink block")
    block = ""
    if ":pswitch_9" in text:
        block = text.split(":pswitch_9", 1)[1].split(":pswitch_a", 1)[0]
    check("return-object p0" in block and "LB3/u;" in block,
          "phone downlink returns before B3/u save",
          "phone downlink block does not short-circuit before B3/u")

    updater = os.path.join(
        ROOT, "mod/src/com/samsung/android/watch/weather/mod/ModUpdater.java")
    text = open(updater, encoding="utf-8").read()
    check("verifyWrite(" in text and "\"getByKey\"" in text,
          "updater verifies written row (getByKey/updateTime)",
          "updater missing mod.11 write verification")

    sched = os.path.join(
        ROOT,
        "reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/util/"
        "RefreshSchedulerImpl.smali")
    text = open(sched, encoding="utf-8").read()
    check("# [MOD] mod.11 official periodic refresh disabled" in text,
          "official periodic refresh scheduler disabled",
          "RefreshSchedulerImpl.reschedule not short-circuited")
    body = text.split(".method public reschedule(LM4/d;)Ljava/lang/Object;", 1)[-1]
    check("return-object" in body.split(".end method", 1)[0].split("setInexactRepeating")[0],
          "reschedule returns before registering alarm",
          "reschedule still reaches alarm registration")
    builder = os.path.join(
        ROOT, "mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java")
    text = open(builder, encoding="utf-8").read()
    check("public static long updateTimeOf(" in text,
          "builder exposes updateTimeOf fingerprint",
          "builder missing updateTimeOf()")


def icon_map_checks() -> None:
    """mod.12 图标映射（设备校准）：真机 bug 的三个关键码 + 旧错误映射不得回归。"""
    builder = os.path.join(
        ROOT, "mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java")
    text = open(builder, encoding="utf-8").read()
    check("mod.12" in text and "已设备校准" in text,
          "icon map marked calibrated (mod.12)",
          "WearDtoBuilder missing mod.12 calibrated map marker")
    body = text.split("public static int mapInternal(int qwIcon)", 1)[-1].split("default:", 1)[0]
    check("case 305: case 306: case 309: case 399: return 4;" in body,
          "305/306/309/399 -> internal 4 (rain)",
          "rain icons not mapped to internalCode 4")
    check("case 104: return 25;" in body,
          "104 (overcast) -> internal 25 (mostly_cloudy)",
          "104 not mapped to internalCode 25")
    check("case 300: case 301: return 5;" in body and "case 302: case 303: return 8;" in body,
          "shower/thunder split correctly",
          "300/301 or 302/303 mapping wrong")
    check("return 10;" in body and "case 400: case 407: case 408" in body,
          "snow (400/407/408) still -> 10",
          "light snow mapping wrong")

    # mod.12 日月 indexList：详情页日光/月亮卡片只认这 5 条
    check("solarIndexList(day0, tz)" in text and "index(13," in text,
          "current condition carries sun/moon indexList",
          "current condition indexList missing sun/moon entries")
    for t, name in ((13, "sunrise"), (14, "sunset"), (55, "moonrise"), (56, "moonset")):
        check(("index(%d," % t) in text, "indexList type %d (%s) present" % (t, name),
              "indexList type %d missing" % t)
    check('index(57,' in text and 'phase.put("level", moonLevel)' in text,
          "indexList type 57 (moon phase level 1-8)",
          "indexList type 57 missing")
    check('phase.put("value", -1.0f)' in text,
          "moon phase value=-1 (unknown illumination)",
          "moon phase value must be -1")


def config_checks() -> None:
    cfg = os.path.join(ROOT, "reverse/apk-mod/assets/mod/config.properties")
    check(os.path.exists(cfg), "config.properties exists", "config.properties missing")
    if not os.path.exists(cfg):
        return
    text = open(cfg, encoding="utf-8").read()
    forbidden = [line for line in text.splitlines()
                 if line.startswith("default.") or line.startswith("location.key=")]
    check(not forbidden, "config has no preset city fields",
          "config contains preset city fields: " + ", ".join(forbidden))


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


def mod13_checks() -> None:
    """mod.13 前台手动刷新：StartForegroundRefreshImpl 注入 + requestRefresh 实现。"""
    smali = os.path.join(
        ROOT,
        "reverse/apk-mod/smali_classes2/com/samsung/android/weather/sync/usecase/"
        "StartForegroundRefreshImpl.smali")
    text = open(smali, encoding="utf-8").read()
    check("# [MOD] mod.13 foreground refresh -> QWeather" in text,
          "foreground refresh hook marker present",
          "StartForegroundRefreshImpl missing mod.13 hook")
    body = text.split(".method public invoke(", 1)[-1].split(".end method", 1)[0]
    check("Lcom/samsung/android/watch/weather/mod/ModUpdater;->requestRefresh(" in body,
          "invoke() calls ModUpdater.requestRefresh",
          "invoke() does not call ModUpdater.requestRefresh")
    check("ForegroundRefreshWorker" in body and "foreground_refresh" in body,
          "official foreground worker flow preserved",
          "official foreground worker enqueue missing after hook")
    check(body.index("requestRefresh(") < body.index("new-instance v0, Landroidx/room/r;"),
          "hook runs before official enqueue path",
          "hook placed after official enqueue path")

    updater = os.path.join(
        ROOT, "mod/src/com/samsung/android/watch/weather/mod/ModUpdater.java")
    src = open(updater, encoding="utf-8").read()
    check("public static void requestRefresh(Context context, String source)" in src,
          "ModUpdater.requestRefresh(Context,String) implemented",
          "ModUpdater.requestRefresh(Context,String) missing")
    check("AtomicBoolean" in src and "REFRESH_MIN_GAP_MS" in src,
          "requestRefresh has reentry guard and throttle",
          "requestRefresh missing AtomicBoolean throttle")
    check("\"mod refresh: source=\"" in src,
          "requestRefresh logs mod refresh: source=",
          "requestRefresh log line missing")
    check("new Thread(" in src and "setDaemon(true)" in src,
          "requestRefresh runs on background thread",
          "requestRefresh not offloaded to a thread")


def mod14_checks() -> None:
    """mod.14 Index 非空字段：index() 禁止 JSONObject.NULL + payload schema 门禁。"""
    path = os.path.join(
        ROOT, "mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java")
    src = open(path, encoding="utf-8").read()
    marker = "private static JSONObject index("
    check(marker in src, "index() present", "index() missing in WearDtoBuilder")
    if marker in src:
        body = src.split(marker, 1)[1].split("return o;", 1)[0]
        check("JSONObject.NULL" not in body,
              "index() writes no JSONObject.NULL (indexList fields non-null)",
              "index() still puts JSONObject.NULL -> Moshi throws 'unit/description cannot be null'")
        for name in ("type", "category", "level", "levelText", "value", "priority",
                     "webUrl", "unit", "unitType", "extra", "description"):
            check('o.put("%s"' % name in body,
                  'index() writes field %s' % name,
                  'index() missing field %s' % name)
        check('o.put("unit", "")' in body and 'o.put("description", "")' in body,
              'index() uses "" for unit/description',
              'index() unit/description not empty string')

    # 其它 JSONObject.NULL 只允许出现在可空的 settings/profile
    nulls = [l.strip() for l in src.splitlines()
             if "JSONObject.NULL" in l and ".put(" in l]
    bad = [l for l in nulls if 'wearDto.put("settings"' not in l and 'wearDto.put("profile"' not in l]
    check(not bad, "only settings/profile use JSONObject.NULL (nullable per schema)",
          "unexpected JSONObject.NULL writes: %s" % bad[:3])

    schema = os.path.join(ROOT, "scripts/mod/check-index-schema.py")
    check(os.path.exists(schema), "index schema gate script exists",
          "scripts/mod/check-index-schema.py missing")
    if os.path.exists(schema):
        p = subprocess.run([sys.executable, schema], capture_output=True, text=True)
        ok = p.returncode == 0
        check(ok, "indexList payload schema ok (11 fields non-null, 1+2 city)",
              "index schema gate failed: " + (p.stdout.strip().splitlines()[-1] if p.stdout else ""))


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
    print("== UI patch ==")
    ui_patch_checks()
    print("== mod.11 datasource ==")
    mod11_checks()
    print("== mod.12 icon map ==")
    icon_map_checks()
    print("== mod.13 foreground refresh ==")
    mod13_checks()
    print("== mod.14 index non-null ==")
    mod14_checks()
    print("== Config ==")
    config_checks()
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
