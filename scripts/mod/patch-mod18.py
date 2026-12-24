#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
[MOD] mod.18 补丁（幂等，在 mod.17 工作副本上重复运行）：

真机安装 mod.17 后仍反馈「详情页 → 设置」瞬间回到「添加城市」空态页。
运行期/静态链路确认这不是闪退，而是官方隐私同意门禁触发的导航重定向：
  SettingsViewModel.init 收集 userPolicyConsentRepo.observeUclAgreement()
    -> WeatherUserPolicyConsentDataSource.observeUclAgreement()
    -> settingsDao.observePrivacyPolicyAgreement()
    -> Room settings 表 COL_SETTING_SHOW_USE_LOCATION_POPUP
  combine 家长同意态后 SettingsIntent.reducePpAgreement(isAgree, isWaiting)。
  当 privacy_policy_agreement != 1（独立改造包从未走过官方同意流程，真机大概率 0；
  VM 快照曾点过同意可能为 1，因此模拟器此前难以复现）时，
  reducePpAgreement 在 isAgree=false 分支发出 SettingsSideEffect.Nav.AddLocation；
  SettingsPrefFragment.observeSideEffect 收到后调用
  SettingsPrefNavigation.navToAddLocation() -> NavController.navigate(
  action_global_to_add_location) -> popUpTo(nav_graph, inclusive=true) -> addlocation。
  即用户看到的现象。且 settings 表任意变化会让 Flow 重新发射，重复重定向。

补丁清单：
  1. SettingsPrefNavigation.smali 的 navToAddLocation()V 改为直接 return-void
     —— 仅切断该错误重定向；navToUnit/navToAbout/navToEula/navToPrivacy 等其余导航
        保持不变，「添加城市」入口仍走 ModEntry.openAddCity / LocationsFragment。
  2. apktool.yml versionInfo.versionCode 由 113060000 递增为 113060000 + mod 版本号
     （mod.18 -> 113060018），versionName 仍为 1.1.30.60。
     —— 让 adb/系统/用户可辨识是否真正覆盖安装成功；App 内部更新检查读取设备
        versionCode 与（已禁用的）Galaxy Store 远端信息比较，本地 versionCode 升高
        不会触发任何强制更新/提示，详见 docs/logs/mod18-reverse.md。
  3. 版本串 mod_settings_version 仍由 mod/mod-version.txt 单一来源，由
     patch-mod16.py 按 18 刷新为 1.1.30.60-mod.18。
"""
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
REVERSE = os.path.join(ROOT, "reverse/apk-mod")
NAV = os.path.join(REVERSE, "smali/com/samsung/android/watch/app/setting/settings/fragment/"
                             "SettingsPrefNavigation.smali")
APKTOOL = os.path.join(REVERSE, "apktool.yml")
MANIFEST = os.path.join(REVERSE, "AndroidManifest.xml")
VERSION_TXT = os.path.join(ROOT, "mod/mod-version.txt")

M_NAV = "# [MOD] mod.18 disable Nav.AddLocation redirect"
BASE_VERSION_CODE = 113060000
EXPECTED_VERSION_NAME = "1.1.30.60"


def read_mod_num() -> int:
    raw = open(VERSION_TXT, encoding="utf-8").read().strip()
    if not raw.isdigit():
        raise RuntimeError("invalid mod/mod-version.txt: %r" % raw)
    return int(raw)


def patch_nav() -> str:
    text = open(NAV, encoding="utf-8").read()
    if M_NAV in text:
        return "skip (SettingsPrefNavigation.navToAddLocation already no-op)"
    pat = re.compile(r"\.method public navToAddLocation\(\)V.*?\.end method", re.S)
    if not pat.search(text):
        raise RuntimeError("navToAddLocation()V not found in %s" % NAV)
    body = (
        ".method public navToAddLocation()V\n"
        "    .locals 0\n\n"
        "    " + M_NAV + ": privacyPolicyAgreement!=1 must not kick user back to addlocation\n"
        "    return-void\n"
        ".end method"
    )
    merged = pat.sub(lambda _m: body, text, count=1)
    open(NAV, "w", encoding="utf-8").write(merged)
    return "patched: SettingsPrefNavigation.navToAddLocation() -> no-op"


def patch_version_code() -> str:
    mod_num = read_mod_num()
    expected = BASE_VERSION_CODE + mod_num
    text = open(APKTOOL, encoding="utf-8").read()
    m = re.search(r"(versionInfo:\s*\n\s*versionCode:\s*)(\d+)", text)
    if not m:
        raise RuntimeError("versionInfo.versionCode not found in %s" % APKTOOL)
    cur = int(m.group(2))
    if cur == expected:
        return "skip (apktool.yml versionCode already %d)" % expected
    merged = re.sub(r"(versionInfo:\s*\n\s*versionCode:\s*)\d+",
                    lambda mm: mm.group(1) + str(expected), text, count=1)
    open(APKTOOL, "w", encoding="utf-8").write(merged)
    return "patched: apktool.yml versionCode %d -> %d" % (cur, expected)


def patch_manifest_version_code() -> str:
    """apktool 当前 manifest 无显式 versionCode（由 apktool.yml 注入）。
    若以后 apk-mod 采用显式属性，则同步递增；没有则不需要改。"""
    mod_num = read_mod_num()
    expected = BASE_VERSION_CODE + mod_num
    text = open(MANIFEST, encoding="utf-8").read()
    m = re.search(r'android:versionCode="(\d+)"', text)
    if not m:
        return "skip (AndroidManifest.xml has no explicit android:versionCode; apktool.yml authoritative)"
    cur = int(m.group(1))
    if cur == expected:
        return "skip (AndroidManifest.xml versionCode already %d)" % expected
    merged = text.replace(m.group(0), 'android:versionCode="%d"' % expected, 1)
    open(MANIFEST, "w", encoding="utf-8").write(merged)
    return "patched: AndroidManifest.xml versionCode %d -> %d" % (cur, expected)


def main() -> int:
    mod_num = read_mod_num()
    if mod_num < 18:
        raise SystemExit("mod/mod-version.txt must be >= 18 before applying patch-mod18")
    print("[1/3] " + patch_nav())
    print("[2/3] " + patch_version_code())
    print("[3/3] " + patch_manifest_version_code())
    return 0


if __name__ == "__main__":
    sys.exit(main())