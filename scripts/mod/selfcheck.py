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
import json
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

DEFAULT_APK = os.path.join(ROOT, "build/Weather-1.1.30.60-mod.18.apk")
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
    "com/samsung/android/watch/weather/mod/ui/CityAdapter",
    "com/samsung/android/watch/weather/mod/ui/CityRow",
    "com/samsung/android/watch/weather/mod/ui/Ui",
    "com/samsung/android/watch/weather/mod/ModSettingsSupport",
]

EXPECTED_PACKAGE = "com.samsung.android.watch.weather"
EXPECTED_VERSION_CODE = "113060018"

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

    # [MOD] mod.16：mod.10 自建设置页已废止，manifest 不得再声明 ModSettingsActivity。
    check("com.samsung.android.watch.weather.mod.ui.ModSettingsActivity" not in text,
          "ModSettingsActivity removed from manifest",
          "ModSettingsActivity still declared in manifest")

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
    ]
    for rel, marker in checks:
        p = os.path.join(ROOT, rel)
        ok = os.path.exists(p) and marker in open(p, encoding="utf-8").read()
        check(ok, f"smali patch: {os.path.basename(rel)}", f"missing marker in {rel}")

    # [MOD] mod.16：mod.10 入口已回滚——底部设置按钮恢复官方 LC2/a 监听，
    # 不得再出现 ModSettingsClick 或 mod.10 marker。
    bbv = os.path.join(
        ROOT, "reverse/apk-mod/smali/com/samsung/android/watch/app/detail/adapter/"
              "viewholder/BottomButtonsViewHolder.smali")
    text = open(bbv, encoding="utf-8").read()
    block = ""
    if "btnSettingsLayout" in text:
        block = text.split("btnSettingsLayout")[1].split("setOnClickListener")[0]
    check("LC2/a" in block,
          "settings button restored to official LC2/a listener",
          "BottomButtonsViewHolder settings listener not restored to LC2/a")
    check("Lcom/samsung/android/watch/weather/mod/ui/ModSettingsClick;" not in block,
          "settings button no longer references ModSettingsClick",
          "BottomButtonsViewHolder still references ModSettingsClick")
    check("# [MOD] mod.10" not in text,
          "mod.10 marker removed from BottomButtonsViewHolder",
          "mod.10 marker still present in BottomButtonsViewHolder")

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


def mod15_checks() -> None:
    """mod.15 详情页生活指数/空气/预警：源码契约 + JVM payload 实跑断言。"""
    builder_path = os.path.join(
        ROOT, "mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java")
    client_path = os.path.join(
        ROOT, "mod/src/com/samsung/android/watch/weather/mod/QWeatherClient.java")
    updater_path = os.path.join(
        ROOT, "mod/src/com/samsung/android/watch/weather/mod/ModUpdater.java")
    builder = open(builder_path, encoding="utf-8").read()
    client = open(client_path, encoding="utf-8").read()
    updater = open(updater_path, encoding="utf-8").read()
    norm_b = re.sub(r"\s+", " ", builder)

    # ---- 源码：type 常量 ----
    for name, val in (("TYPE_UV", 1), ("TYPE_HUMIDITY", 27), ("TYPE_WIND", 18),
                      ("TYPE_DEW", 59), ("TYPE_PRESSURE", 58), ("TYPE_VISIBILITY", 24),
                      ("TYPE_AQI", 26), ("TYPE_PM10", 16), ("TYPE_PM25", 17)):
        check(("private static final int %s = %d;" % (name, val)) in builder,
              "WearDtoBuilder type constant %s=%d" % (name, val),
              "missing type constant %s" % name)

    # ---- 源码：新增方法 ----
    for method in ("lifeIndexList(", "airIndexList(", "alertList(", "compass16(",
                   "windDirTo8(", "hjLevel(", "severityCode(", "parseAqiLevel("):
        check(method in builder, "WearDtoBuilder method %s" % method,
              "WearDtoBuilder missing method %s" % method)

    # ---- 源码：CityWeather 4 参兼容 + 6 参 ----
    check("public CityWeather(CityData city, JSONObject now, JSONObject h24, JSONObject d7)"
          in norm_b,
          "CityWeather 4-arg compatibility constructor",
          "CityWeather 4-arg constructor missing")
    check("public CityWeather(CityData city, JSONObject now, JSONObject h24, JSONObject d7, "
          "JSONObject air, JSONObject alert)" in norm_b,
          "CityWeather 6-arg air/alert constructor",
          "CityWeather 6-arg constructor missing")

    # ---- 源码：buildWearDtoJson 8 参兼容 + 10 参重载 ----
    check("public static String buildWearDtoJson(JSONObject nowResp, JSONObject h24Resp, "
          "JSONObject d7Resp, double lat, double lon, String name, String tz, "
          "String locationKey)" in norm_b,
          "buildWearDtoJson 8-arg signature preserved",
          "buildWearDtoJson 8-arg signature changed")
    check("String locationKey, JSONObject air, JSONObject alert)" in norm_b,
          "buildWearDtoJson air/alert overload present",
          "buildWearDtoJson air/alert overload missing")

    # ---- 源码：air 失败/无 cn-mee 时省略，禁止 emptyAqi 零占位 ----
    m = re.search(r"private static JSONArray airIndexList\(.*?\n    \}", builder, re.S)
    air_body = m.group(0) if m else ""
    check("if (air == null)" in air_body and '"cn-mee"' in air_body,
          "airIndexList gates on null air and cn-mee index",
          "airIndexList missing null/cn-mee gate")
    check("emptyAqi" not in air_body,
          "airIndexList does not use zero placeholder emptyAqi()",
          "airIndexList still writes zero placeholder for 16/17/26")
    check('"µg/m3"' in builder, "PM unit string is µg/m3 (U+00B5 + digit 3)",
          "PM unit string wrong")

    # ---- 源码：预警 9 键映射与 severity/color 兜底 ----
    for key in ("detailKey", "eventDescription", "severityCode", "expireTime",
                "issueTime", "issueTimeZone", "linkURL", "phenomena", "significance"):
        check(('o.put("%s"' % key) in builder, "alert mapping writes %s" % key,
              "alert mapping missing key %s" % key)
    for sev in ('"unknown"', '"minor"', '"moderate"', '"severe"', '"extreme"'):
        check(sev in builder, "severity mapping handles %s" % sev,
              "severity mapping missing %s" % sev)
    for col in ('"blue"', '"yellow"', '"orange"', '"red"'):
        check(col in builder, "color fallback handles %s" % col,
              "color fallback missing %s" % col)
    check('o.put("issueTimeZone", "UTC")' in builder and 'o.put("linkURL", "")' in builder,
          "alert timezone=UTC and linkURL empty",
          "alert timezone/linkURL mapping wrong")
    check("eventCode + issuedTime" in builder,
          "detailKey fallback = eventType.code + issuedTime",
          "detailKey fallback missing")

    # ---- 源码：QWeather v1 路径；旧 v7 air/warning 禁止 ----
    check("fetchAir(" in client and "fetchAlert(" in client,
          "QWeatherClient.fetchAir/fetchAlert present",
          "QWeatherClient missing fetchAir/fetchAlert")
    check('"/airquality/v1/current/"' in client,
          "air v1 path /airquality/v1/current/{lat}/{lon}",
          "air v1 path missing")
    check('"/weatheralert/v1/current/"' in client,
          "alert v1 path /weatheralert/v1/current/{lat}/{lon}",
          "alert v1 path missing")
    check("indexes" in client and "airquality indexes empty" in client,
          "fetchAir rejects empty indexes",
          "fetchAir missing non-empty indexes check")

    old_hits = []
    mod_src = os.path.join(ROOT, "mod/src")
    for dp, _, fns in os.walk(mod_src):
        for fn in fns:
            if not fn.endswith(".java"):
                continue
            txt = open(os.path.join(dp, fn), encoding="utf-8").read()
            for bad in ("/v7/air/now", "/v7/warning/now"):
                if bad in txt:
                    old_hits.append("%s:%s" % (fn, bad))
    check(not old_hits, "no deprecated /v7/air/now or /v7/warning/now endpoint",
          "deprecated v7 air/warning referenced: %s" % old_hits)

    # ---- 源码：ModUpdater 尽力拉取 + 6 参组装；核心三接口语义保留 ----
    check('"air fetch failed city="' in updater and 'client.fetchAir(city)' in updater,
          "ModUpdater best-effort air fetch with exact log",
          "ModUpdater air fetch/log missing")
    check('"alert fetch failed city="' in updater and 'client.fetchAlert(city)' in updater,
          "ModUpdater best-effort alert fetch with exact log",
          "ModUpdater alert fetch/log missing")
    check("new WearDtoBuilder.CityWeather(city," in updater and "raw.get(\"7d\")" in updater,
          "ModUpdater assembles CityWeather with air/alert",
          "ModUpdater 6-arg CityWeather assembly missing")
    check("client.fetchAll(city)" in updater,
          "core fetchAll(now/24h/7d) failure semantics preserved",
          "fetchAll call missing")

    # ---- 实跑：必要时生成 JVM payload，再跑 schema 门禁 ----
    payload1 = os.path.join(ROOT, "work/out/wear-dto-jvm.json")
    payload2 = os.path.join(ROOT, "work/out/wear-dto-jvm-2c.json")
    if not (os.path.exists(payload1) and os.path.exists(payload2)):
        gen = os.path.join(ROOT, "scripts/mod/gen-payload-jvm.sh")
        r = subprocess.run(["bash", gen], capture_output=True, text=True)
        check(r.returncode == 0, "gen-payload-jvm.sh ran",
              "gen-payload-jvm failed: " + r.stderr[-500:])

    schema = os.path.join(ROOT, "scripts/mod/check-index-schema.py")
    r = subprocess.run([sys.executable, schema], capture_output=True, text=True)
    check(r.returncode == 0,
          "check-index-schema.py passes (14 types + alert 9 keys)",
          "index schema gate failed: " + (r.stdout[-800:] or r.stderr[-800:]))

    # ---- 读取 payload 断言关键值（与 work/qweather-samples 实测一致） ----
    air_sample = os.path.join(ROOT, "work/qweather-samples/air.json")
    alert_sample = os.path.join(ROOT, "work/qweather-samples/alert.json")
    if not (os.path.exists(payload1) and os.path.exists(payload2)):
        check(False, "payload value assertions skipped (payload missing)",
              "payload files missing after gen")
        return
    air_doc = json.load(open(air_sample, encoding="utf-8")) if os.path.exists(air_sample) else {}
    alert_doc = json.load(open(alert_sample, encoding="utf-8")) if os.path.exists(alert_sample) else {}
    expect_aqi = air_doc.get("indexes", [{}])[0].get("aqi")
    expect_pm25 = next((p for p in air_doc.get("pollutants", [])
                        if p.get("code") == "pm2p5"), {}).get("concentration", {}).get("value")
    expect_pm10 = next((p for p in air_doc.get("pollutants", [])
                         if p.get("code") == "pm10"), {}).get("concentration", {}).get("value")
    expect_alerts = alert_doc.get("alerts", [])

    required_types = {1, 13, 14, 16, 17, 18, 24, 26, 27, 55, 56, 57, 58, 59}
    for path in (payload1, payload2):
        doc = json.load(open(path, encoding="utf-8"))
        weathers = doc.get("weathers", [])
        check(len(weathers) >= 1, "%s has weather(s)" % os.path.basename(path),
              "%s empty weathers" % os.path.basename(path))
        for wi, w in enumerate(weathers):
            cur = (w.get("currentObservation") or {}).get("condition") or {}
            lst = cur.get("indexList") or []
            by = {x.get("type"): x for x in lst if isinstance(x, dict)}
            tag = "%s weather[%d]" % (os.path.basename(path), wi)
            check(required_types <= set(by),
                  "%s current indexList has all 14 types" % tag,
                  "%s missing types: %s" % (tag, sorted(required_types - set(by))))

            def val(t):
                return by.get(t, {}).get("value")

            check(by.get(26, {}).get("level") == 1
                  and by.get(26, {}).get("levelText") == "优"
                  and val(26) == expect_aqi,
                  "%s AQI type26 value/level/levelText" % tag,
                  "%s AQI mismatch: %r" % (tag, by.get(26)))
            check(by.get(16, {}).get("level") == 1
                  and by.get(16, {}).get("levelText") == "优"
                  and val(16) == expect_pm10
                  and by.get(16, {}).get("unit") == "µg/m3",
                  "%s PM10 type16 value/level/unit" % tag,
                  "%s PM10 mismatch: %r" % (tag, by.get(16)))
            check(by.get(17, {}).get("level") == 1
                  and by.get(17, {}).get("levelText") == "优"
                  and val(17) == expect_pm25,
                  "%s PM2.5 type17 value/level" % tag,
                  "%s PM2.5 mismatch: %r" % (tag, by.get(17)))
            check(val(1) == 4.0 and by.get(1, {}).get("level") == 0
                  and by.get(1, {}).get("levelText") == "中等",
                  "%s UV type1=4 levelText 中等" % tag,
                  "%s UV mismatch: %r" % (tag, by.get(1)))
            check(val(27) == 83.0 and val(24) == 21.0 and val(58) == 1013.0
                  and val(59) == 8.0,
                  "%s humidity/visibility/pressure/dew values" % tag,
                  "%s life values mismatch: 27=%r 24=%r 58=%r 59=%r"
                  % (tag, val(27), val(24), val(58), val(59)))
            check(val(18) == 11.0 and by.get(18, {}).get("levelText") == "SE"
                  and by.get(18, {}).get("description") == "东南风",
                  "%s wind type18 compass SE + Chinese description" % tag,
                  "%s wind mismatch: %r" % (tag, by.get(18)))

            alerts = w.get("alerts") or []
            check(len(alerts) == len(expect_alerts) and len(alerts) > 0,
                  "%s alerts count=%d" % (tag, len(alerts)),
                  "%s alerts count mismatch: %r" % (tag, alerts))
            for ai, a in enumerate(alerts):
                src_a = expect_alerts[ai] if ai < len(expect_alerts) else {}
                ok = (a.get("detailKey") == src_a.get("id")
                      and a.get("severityCode") == 1
                      and isinstance(a.get("expireTime"), int) and a["expireTime"] > 0
                      and a.get("issueTime") == src_a.get("issuedTime")
                      and a.get("issueTimeZone") == "UTC"
                      and a.get("linkURL") == ""
                      and a.get("phenomena") == (src_a.get("eventType") or {}).get("name")
                      and a.get("significance") == src_a.get("severity")
                      and isinstance(a.get("eventDescription"), str)
                      and a["eventDescription"])
                check(ok, "%s alert[%d] 9-key mapping" % (tag, ai),
                      "%s alert[%d] mapping mismatch: %r" % (tag, ai, a))


def mod16_checks(apk: str) -> None:
    """mod.16 AI 洞察 + 原生设置恢复/说明项：源码、补丁、payload、APK 四层断言。"""
    builder_path = os.path.join(
        ROOT, "mod/src/com/samsung/android/watch/weather/mod/WearDtoBuilder.java")
    builder = open(builder_path, encoding="utf-8").read()

    # ---- 源码：洞察生成 ----
    check("insightContentList(" in builder,
          "builder has insightContentList()", "builder missing insightContentList()")
    check('o.put("insightType", INSIGHT_TYPE_AI)' in builder
          and "INSIGHT_TYPE_AI = 28" in builder,
          "insightType=28 constant and write", "insightType=28 missing in builder")
    insight_keys = ("insightType", "order", "showNotification", "showWidget", "showDetail",
                    "showDefault", "title", "content", "shortContent", "defaultContent",
                    "url", "timeDescription", "additionalInfoJson")
    for key in insight_keys:
        check(('o.put("%s"' % key) in builder,
              "insight writes key %s" % key, "insight missing key %s" % key)
    check('o.put("showDetail", true)' in builder,
          "insight showDetail=true", "insight showDetail not true")
    check('o.put("additionalInfoJson", "")' in builder,
          "insight additionalInfoJson=\"\"", "insight additionalInfoJson not empty")

    # ---- 版本单一来源 ----
    version_txt = os.path.join(ROOT, "mod/mod-version.txt")
    mod_num = open(version_txt, encoding="utf-8").read().strip() if os.path.exists(version_txt) else ""
    version_ok = mod_num.isdigit() and int(mod_num) >= 16
    check(version_ok, "mod/mod-version.txt=%s" % mod_num,
          "mod/mod-version.txt missing or invalid: %r" % mod_num)
    expected_version = "1.1.30.60-mod." + mod_num

    # ---- 30 分钟刷新口径 ----
    mod_config = open(os.path.join(ROOT, "mod/src/com/samsung/android/watch/weather/mod/ModConfig.java"),
                      encoding="utf-8").read()
    check("refresh.minutes\"), 30," in mod_config,
          "ModConfig default refresh=30 min", "ModConfig default refresh not 30")
    inject = open(os.path.join(ROOT, "scripts/mod/inject-config.sh"), encoding="utf-8").read()
    check("REFRESH=30" in inject, "inject-config REFRESH=30", "inject-config REFRESH not 30")
    cfg = os.path.join(ROOT, "reverse/apk-mod/assets/mod/config.properties")
    if os.path.exists(cfg):
        check("refresh.minutes=30" in open(cfg, encoding="utf-8").read(),
              "packaged config refresh.minutes=30", "packaged config refresh.minutes != 30")

    # ---- mod.10 自建设置页源码/布局已删除 ----
    for rel in ("mod/src/com/samsung/android/watch/weather/mod/ui/ModSettingsActivity.java",
                "mod/src/com/samsung/android/watch/weather/mod/ui/ModSettingsClick.java",
                "mod/res/layout/mod_settings.xml"):
        check(not os.path.exists(os.path.join(ROOT, rel)),
              "removed: %s" % os.path.basename(rel), "leftover file: " + rel)
    stale_layout = os.path.join(ROOT, "reverse/apk-mod/res/layout/mod_settings.xml")
    check(not os.path.exists(stale_layout),
          "stale mod_settings.xml removed from apk-mod working copy",
          "leftover stale layout: reverse/apk-mod/res/layout/mod_settings.xml")
    mod_entry = open(os.path.join(ROOT, "mod/src/com/samsung/android/watch/weather/mod/ModEntry.java"),
                     encoding="utf-8").read()
    check("openSettings" not in mod_entry and "ModSettingsActivity" not in mod_entry,
          "ModEntry no openSettings/ModSettingsActivity reference",
          "ModEntry still references openSettings")

    # ---- 补丁：GalaxyStoreManager 恒 false ----
    galaxy = os.path.join(
        ROOT, "reverse/apk-mod/smali_classes2/com/samsung/android/weather/interworking/"
              "store/galaxy/GalaxyStoreManager.smali")
    gtext = open(galaxy, encoding="utf-8").read()
    check("# [MOD] mod.16 force Galaxy Store unavailable" in gtext,
          "GalaxyStoreManager mod.16 marker present",
          "GalaxyStoreManager missing mod.16 marker")
    gbody = gtext.split(".method public getAvailable()Z", 1)[-1].split(".end method", 1)[0]
    check("getPackageInfo" not in gbody,
          "getAvailable() body no PackageManager lookup",
          "getAvailable() still calls getPackageInfo")
    check("const/4 v0, 0x0" in gbody and "return v0" in gbody,
          "getAvailable() returns false", "getAvailable() body not forced false")

    # ---- 补丁：Insight provider 跳过 China 门禁 ----
    provider = os.path.join(
        ROOT, "reverse/apk-mod/smali/com/samsung/android/watch/app/detail/state/provider/"
              "DetailInsightCardStateProvider.smali")
    ptext = open(provider, encoding="utf-8").read()
    check("# [MOD] mod.16 force insight card visible regardless of region" in ptext,
          "Insight provider mod.16 marker present",
          "Insight provider missing mod.16 marker")
    check("const/4 v1, 0x0" in ptext,
          "isChina() result overwritten to false",
          "provider did not overwrite isChina() result")
    check("Ljava/util/Collection;->isEmpty()Z" in ptext,
          "provider keeps isEmpty() empty-data gate",
          "provider isEmpty() gate removed")

    # ---- 补丁：原生设置页 MOD_INFO 说明项 ----
    settings_xml = os.path.join(ROOT, "reverse/apk-mod/res/xml/weather_settings_preference.xml")
    xtext = open(settings_xml, encoding="utf-8").read()
    check('android:key="MOD_INFO"' in xtext, "settings XML has MOD_INFO category",
          "settings XML missing MOD_INFO category")
    check(xtext.count("CustomPreference") >= 3,
          "MOD_INFO carries 3 CustomPreference rows",
          "MOD_INFO CustomPreference count < 3")
    for ref in ("mod_info_refresh_title", "mod_info_version_title", "mod_info_about_title"):
        check("@string/%s" % ref in xtext, "settings XML references %s" % ref,
              "settings XML missing @string/%s" % ref)
    for ref in ("mod_info_refresh_summary", "mod_settings_version", "mod_info_about_summary"):
        check("@string/%s" % ref in xtext, "settings XML summary %s" % ref,
              "settings XML missing summary @string/%s" % ref)

    # ---- 资源：版本串 + 说明串（中英） ----
    for locale in ("values", "values-zh-rCN"):
        sp = os.path.join(ROOT, "reverse/apk-mod/res", locale, "mod_strings.xml")
        stext = open(sp, encoding="utf-8").read()
        check('mod_settings_version">%s<' % expected_version in stext,
              "%s mod_settings_version=%s" % (locale, expected_version),
              "%s mod_settings_version wrong" % locale)
        check("mod_info_about_summary" in stext, "%s about summary present" % locale,
              "%s missing about summary" % locale)
    zh = open(os.path.join(ROOT, "reverse/apk-mod/res/values-zh-rCN/mod_strings.xml"),
              encoding="utf-8").read()
    check("独立联网版：不依赖手机与蓝牙。" in zh,
          "zh about summary full-width colon text", "zh about summary text mismatch")
    check("每 30 分钟 · 手动" in zh, "zh refresh summary text", "zh refresh summary mismatch")

    # ---- payload 实跑：双城各 1 条洞察 ----
    for path in (os.path.join(ROOT, "work/out/wear-dto-jvm.json"),
                 os.path.join(ROOT, "work/out/wear-dto-jvm-2c.json")):
        if not os.path.exists(path):
            check(False, "payload exists: %s" % os.path.basename(path),
                  "payload missing: " + path)
            continue
        doc = json.load(open(path, encoding="utf-8"))
        for wi, w in enumerate(doc.get("weathers", [])):
            tag = "%s weather[%d]" % (os.path.basename(path), wi)
            insights = w.get("insightContentDtos")
            check(isinstance(insights, list) and len(insights) == 1,
                  "%s insight count=1" % tag, "%s insight count=%r" % (tag, insights))
            if not insights:
                continue
            ins = insights[0]
            missing = [k for k in insight_keys if k not in ins]
            check(not missing, "%s 13 keys present" % tag,
                  "%s missing insight keys: %s" % (tag, missing))
            check(ins.get("insightType") == 28 and ins.get("order") == 0,
                  "%s insightType=28 order=0" % tag, "%s type/order wrong: %r" % (tag, ins))
            check(ins.get("showDetail") is True and ins.get("showNotification") is False
                  and ins.get("showWidget") is False and ins.get("showDefault") is False,
                  "%s insight booleans correct" % tag, "%s booleans wrong: %r" % (tag, ins))
            check(ins.get("additionalInfoJson") == "", "%s additionalInfoJson empty" % tag,
                  "%s additionalInfoJson wrong" % tag)
            for name in ("title", "content"):
                v = ins.get(name)
                check(isinstance(v, str) and v.strip() and re.search(r"[一-鿿]", v),
                      "%s %s non-empty Chinese" % (tag, name),
                      "%s %s invalid: %r" % (tag, name, v))
                check(isinstance(v, str) and "\n" not in v and "\t" not in v,
                      "%s %s no newline/tab" % (tag, name),
                      "%s %s has whitespace" % (tag, name))

    # ---- APK 资源 / dex 取证 ----
    if not os.path.exists(apk):
        print("SKIP: apk not built yet: %s" % apk)
        return
    res = subprocess.run([AAPT, "dump", "--values", "resources", apk],
                         capture_output=True, text=True).stdout
    check("mod_settings_version" in res and expected_version in res,
          "APK resources contain mod_settings_version=%s" % expected_version,
          "APK resources missing mod_settings_version/value")
    check("mod_info_about_summary" in res, "APK resources contain about summary",
          "APK resources missing mod_info_about_summary")
    with zipfile.ZipFile(apk) as z:
        if "classes4.dex" in z.namelist():
            dex_bytes = z.read("classes4.dex")
            check(b"insightContentDtos" in dex_bytes,
                  "classes4.dex carries insightContentDtos literal",
                  "classes4.dex missing insightContentDtos literal")
            check(b"insightContentList" in dex_bytes,
                  "classes4.dex carries insightContentList method",
                  "classes4.dex missing insightContentList method")
            check(b"ModSettingsActivity" not in dex_bytes and b"ModSettingsClick" not in dex_bytes,
                  "classes4.dex has no mod.10 settings classes",
                  "classes4.dex still contains ModSettings classes")


def mod17_checks(apk: str) -> None:
    """mod.17 真机设置页崩溃静态收敛补丁：IsKidsMode/渲染兜底/空安全/说明项。"""
    kids = os.path.join(ROOT, "reverse/apk-mod/smali/X2/j.smali")
    ktext = open(kids, encoding="utf-8").read()
    check("# [MOD] mod.17 force non-kids mode" in ktext,
          "IsKidsMode mod.17 marker present", "IsKidsMode missing mod.17 marker")
    kbody = ktext.split(".method public final invoke(LM4/d;)Ljava/lang/Object;", 1)[-1]
    check("Ljava/lang/Boolean;->FALSE" in kbody
          and "getAccountCountryCode" not in kbody
          and "isChildAccount" not in kbody and "getFamilyMembers" not in kbody,
          "IsKidsMode.invoke returns false without account/family calls",
          "IsKidsMode still reaches Samsung account/family path")

    cp = os.path.join(ROOT, "reverse/apk-mod/smali/com/samsung/android/watch/app/view/CustomPreference.smali")
    ctext = open(cp, encoding="utf-8").read()
    check(ctext.count("# [MOD] mod.17 null-safe") == 2,
          "CustomPreference setTitle/setSummary null-safe",
          "CustomPreference null-safe patch missing")
    for mname in ("setTitle", "setSummary"):
        mb = ctext.split(".method public final %s(Ljava/lang/String;)V" % mname, 1)[-1].split(".end method", 1)[0]
        check("if-eqz p1" in mb and 'const-string p1, ""' in mb,
              "CustomPreference.%s handles null" % mname,
              "CustomPreference.%s still rejects null" % mname)

    eula = os.path.join(ROOT, "reverse/apk-mod/smali_classes2/com/samsung/android/weather/data/resource/"
                               "eula/EulaTextProviderImpl.smali")
    etext = open(eula, encoding="utf-8").read()
    check("# [MOD] mod.17 EulaTextProvider safe fallback" in etext
          and "getEulaDefaultText" in etext and ".catch Ljava/lang/Throwable;" in etext,
          "EulaTextProviderImpl.getEulaTitle fallback present",
          "EulaTextProviderImpl.getEulaTitle fallback missing")

    unit = os.path.join(ROOT, "reverse/apk-mod/smali/com/samsung/android/watch/app/setting/settings/state/"
                               "SettingsStateProvider.smali")
    utext = open(unit, encoding="utf-8").read()
    check("# [MOD] mod.17 unknown unit fallback" in utext
          and "settings_units_metric_c_mm_kmh" in utext,
          "SettingsStateProvider.getUnitName fallback present",
          "SettingsStateProvider.getUnitName fallback missing")

    frag = os.path.join(ROOT, "reverse/apk-mod/smali/com/samsung/android/watch/app/setting/settings/"
                               "fragment/SettingsPrefFragment.smali")
    ftext = open(frag, encoding="utf-8").read()
    check("# [MOD] mod.17 keep settings render alive + runtime MOD_INFO" in ftext
          and "ModSettingsSupport;->renderModInfo(Ljava/lang/Object;)V" in ftext
          and "ModSettingsSupport;->logRenderError(Ljava/lang/Throwable;)V" in ftext
          and ".catch Ljava/lang/Throwable;" in ftext,
          "SettingsPrefFragment render lambda guarded and renders MOD_INFO",
          "SettingsPrefFragment render guard / MOD_INFO render missing")

    xml = os.path.join(ROOT, "reverse/apk-mod/res/xml/weather_settings_preference.xml")
    xtext = open(xml, encoding="utf-8").read()
    for key in ("MOD_INFO_REFRESH", "MOD_INFO_VERSION", "MOD_INFO_ABOUT"):
        check('android:key="%s"' % key in xtext,
              "settings XML key %s present" % key,
              "settings XML key %s missing" % key)

    support = os.path.join(ROOT, "mod/src/com/samsung/android/watch/weather/mod/ModSettingsSupport.java")
    check(os.path.exists(support), "ModSettingsSupport.java present", "ModSettingsSupport.java missing")
    if os.path.exists(support):
        st = open(support, encoding="utf-8").read()
        check("renderModInfo(Object fragment)" in st and "logRenderError(Throwable" in st,
              "ModSettingsSupport methods present", "ModSettingsSupport methods missing")

    if os.path.exists(apk):
        with zipfile.ZipFile(apk) as z:
            if "classes4.dex" in z.namelist():
                dex_bytes = z.read("classes4.dex")
                check(b"Lcom/samsung/android/watch/weather/mod/ModSettingsSupport;" in dex_bytes,
                      "classes4.dex contains ModSettingsSupport",
                      "classes4.dex missing ModSettingsSupport")
                check(b"renderModInfo" in dex_bytes and b"logRenderError" in dex_bytes,
                      "classes4.dex contains ModSettingsSupport methods",
                      "classes4.dex missing ModSettingsSupport methods")


def mod18_checks(apk: str) -> None:
    """mod.18 导航重定向修复 + versionCode 可辨识：源码/smali/资源/APK 字节码断言。"""
    version_txt = os.path.join(ROOT, "mod/mod-version.txt")
    mod_num = open(version_txt, encoding="utf-8").read().strip()
    check(mod_num == "18", "mod/mod-version.txt=18", "mod/mod-version.txt != 18: %r" % mod_num)
    expected_version = "1.1.30.60-mod.18"

    nav = os.path.join(ROOT, "reverse/apk-mod/smali/com/samsung/android/watch/app/setting/"
                               "settings/fragment/SettingsPrefNavigation.smali")
    ntext = open(nav, encoding="utf-8").read()
    check("# [MOD] mod.18 disable Nav.AddLocation redirect" in ntext,
          "SettingsPrefNavigation mod.18 marker present",
          "SettingsPrefNavigation missing mod.18 marker")
    mbody = ntext.split(".method public navToAddLocation()V", 1)[-1].split(".end method", 1)[0]
    check("return-void" in mbody
          and "invoke-virtual" not in mbody and "invoke-static" not in mbody
          and "action_global_to_add_location" not in mbody
          and "NavController" not in mbody and "nav_graph" not in mbody,
          "navToAddLocation() is pure no-op (no NavController/addlocation redirect)",
          "navToAddLocation() still invokes NavController/action_global_to_add_location")
    # 其余导航不能被误伤
    for keep in ("navToEula", "navToPrivacy", "navToAbout", "navToUnit"):
        kb = ntext.split(".method public %s()V" % keep, 1)[-1].split(".end method", 1)[0]
        check("invoke-virtual" in kb and "return-void" in kb,
              "SettingsPrefNavigation.%s still navigates" % keep,
              "SettingsPrefNavigation.%s was broken by mod.18" % keep)
    # 调用点核对：仅 SettingsPrefFragment side-effect 分发 + 接口/Intent 声明，不存在其它必需入口
    frag = os.path.join(ROOT, "reverse/apk-mod/smali/com/samsung/android/watch/app/setting/settings/"
                               "fragment/SettingsPrefFragment$observeSideEffect$2.smali")
    ftext = open(frag, encoding="utf-8").read()
    check("SettingsPrefNavigation;->navToAddLocation()V" in ftext,
          "side-effect caller still routes Nav.AddLocation to navToAddLocation",
          "side-effect caller no longer references navToAddLocation")

    apktool = os.path.join(ROOT, "reverse/apk-mod/apktool.yml")
    atext = open(apktool, encoding="utf-8").read()
    vm = re.search(r"versionInfo:\s*\n\s*versionCode:\s*(\d+)\s*\n\s*versionName:\s*([^\s]+)", atext)
    check(vm is not None and vm.group(1) == "113060018" and vm.group(2) == "1.1.30.60",
          "apktool.yml versionCode=113060018 versionName=1.1.30.60",
          "apktool.yml version mismatch: %r" % (vm.groups() if vm else None,))

    # 中英文 mod_settings_version 同步到 mod.18
    for locale in ("values", "values-zh-rCN"):
        sp = os.path.join(ROOT, "reverse/apk-mod/res/%s/mod_strings.xml" % locale)
        st = open(sp, encoding="utf-8").read()
        check(('>%s<' % expected_version) in st,
              "%s mod_settings_version=%s" % (locale, expected_version),
              "%s mod_settings_version not %s" % (locale, expected_version))

    # APK 字节码：classes.dex 中 navToAddLocation 仅 return-void；badging versionCode 已由 badging_checks 检查
    if os.path.exists(apk):
        with zipfile.ZipFile(apk) as z:
            if "classes.dex" in z.namelist():
                with tempfile.TemporaryDirectory() as tmp:
                    dex_path = os.path.join(tmp, "classes.dex")
                    with z.open("classes.dex") as src, open(dex_path, "wb") as dst:
                        dst.write(src.read())
                    out = subprocess.run([DEXDUMP, "-d", dex_path],
                                         capture_output=True, text=True, errors="replace").stdout
                mm = re.search(
                    r"\|\[[0-9a-f]+\] com\.samsung\.android\.watch\.app\.setting\.settings\.fragment\."
                    r"SettingsPrefNavigation\.navToAddLocation:\(\)V\n(.*?)\n\s*catches",
                    out, re.S)
                if mm is None:
                    check(False, "", "dexdump: navToAddLocation method not found in APK classes.dex")
                else:
                    dbody = mm.group(1)
                    n_ins = len(re.findall(r"\|\d{4}: ", dbody))
                    check(n_ins == 1 and "return-void" in dbody
                          and "action_global_to_add_location" not in dbody
                          and "invoke-virtual" not in dbody,
                          "dexdump: navToAddLocation is single return-void instruction",
                          "dexdump: navToAddLocation body unexpected:\n" + dbody[:400])
            else:
                check(False, "", "APK missing classes.dex")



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
    print("== mod.15 life/air/alert ==")
    mod15_checks()
    print("== mod.16 insight + native settings ==")
    mod16_checks(apk)
    print("== mod.17 native settings crash hardening ==")
    mod17_checks(apk)
    print("== mod.18 nav redirect no-op + versionCode ==")
    mod18_checks(apk)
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
