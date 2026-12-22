#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
[MOD] mod.17 补丁（幂等，在 mod.16 工作副本上重复运行）：

真机反馈：mod.16 恢复官方设置页后点「设置」仍闪退回「添加城市」界面。
静态复核发现 mod.9/mod.16 共同根因：
  IsKidsMode.invoke() 在真机已登录三星账号（hasAccount=true）时进入
  SamsungAccountManager.getAccountCountryCode()/isChildAccount()，后者在远端
  getFamilyMembers() 路径没有 try/catch 兜底（isChildAccount 的 try 只包住
  getAccountInfo 分支），任何账号服务/网络/Error 异常都会沿
  SettingsViewModel$1(viewModelScope.launch) / SettingsStateProvider.getPrivacyPolicy
  向上传播成 FATAL。模拟器没有三星账号，hasAccount=false 直接短路，所以从未复现。
  mod.16 只把 GalaxyStoreManager.getAvailable() 置 false，且 SettingsViewModel
  getAppUpdateState 本来就有 flow.catch，因此无法阻止该崩溃。

本脚本同时修复用户点名的 MOD_INFO 问题：
  CustomPreference 的 title/summary 是 Kotlin 私有字段，XML android:title 只写入
  父类 mTitle，onBindViewHolder 读子类字段；mod.16 的 3 条说明项因未调用
  setTitle/setSummary 实际为空白，且没有 android:key（虽不会导致 androidx
  PreferenceGroup 抛异常，但无法被 findPreference 找到，也无法运行时填充）。

补丁清单：
  1. X2/j.smali（IsKidsMode）invoke 恒返回 Boolean.FALSE
     —— 断开真机三星账号/家庭/家长同意远端链，同时消除 R-2 条件路径。
  2. CustomPreference.setTitle/setSummary 空安全（null → ""）
     —— 阻断任何 eulaTextProvider.getEulaTitle() 等 null 返回值触发 Kotlin
        Intrinsics 参数校验 IllegalArgumentException。
  3. EulaTextProviderImpl.getEulaTitle() 异常/null 回退到 GetEulaDefaultText
     —— 设备 profile legal 表为空时不再把 null 交给 setTitle。
  4. SettingsStateProvider.getUnitName() 未知/空 unit 兜底为 metric 文案
     —— 避免 null/未知单位触发 NoWhenBranchMatchedException。
  5. SettingsPrefFragment.onCreateView$lambda$2 用 try/catch(Throwable) 包住
     renderer.invoke，并在之后调用 ModSettingsSupport.renderModInfo(fragment)
     —— 渲染任何单项异常不再 FATAL（页面保持打开）；运行时填充 3 条 MOD_INFO。
  6. weather_settings_preference.xml 的 MOD_INFO 三条 CustomPreference 加
     android:key=MOD_INFO_REFRESH / MOD_INFO_VERSION / MOD_INFO_ABOUT，
     供 ModSettingsSupport 反射 findPreference 并 setTitle/setSummary。
  7. 版本串沿用 mod/mod-version.txt 单一来源，由 patch-mod16.py 幂等刷新。
"""
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
REVERSE = os.path.join(ROOT, "reverse/apk-mod")

KIDS = os.path.join(REVERSE, "smali/X2/j.smali")
CUSTOM_PREF = os.path.join(REVERSE, "smali/com/samsung/android/watch/app/view/CustomPreference.smali")
EULA = os.path.join(REVERSE, "smali_classes2/com/samsung/android/weather/data/resource/eula/"
                              "EulaTextProviderImpl.smali")
SETTINGS_FRAG = os.path.join(REVERSE, "smali/com/samsung/android/watch/app/setting/settings/fragment/"
                                      "SettingsPrefFragment.smali")
STATE_PROVIDER = os.path.join(REVERSE, "smali/com/samsung/android/watch/app/setting/settings/state/"
                                       "SettingsStateProvider.smali")
SETTINGS_XML = os.path.join(REVERSE, "res/xml/weather_settings_preference.xml")

M_KIDS = "# [MOD] mod.17 force non-kids mode"
M_PREF = "# [MOD] mod.17 null-safe"
M_EULA = "# [MOD] mod.17 EulaTextProvider safe fallback"
M_FRAG = "# [MOD] mod.17 keep settings render alive + runtime MOD_INFO"
M_UNIT = "# [MOD] mod.17 unknown unit fallback"


def replace_method(text: str, header_re: str, new_body: str, marker: str, label: str):
    if marker in text:
        return None
    pat = re.compile(header_re + r".*?\.end method", re.S)
    m = pat.search(text)
    if not m:
        raise RuntimeError("method not found for %s: %s" % (label, header_re))
    return pat.sub(lambda _m: new_body, text, count=1)


def patch_kids() -> str:
    text = open(KIDS, encoding="utf-8").read()
    body = (
        ".method public final invoke(LM4/d;)Ljava/lang/Object;\n"
        "    .locals 1\n\n"
        "    " + M_KIDS + ": never touch Samsung Account/family remote path on paired watch\n"
        "    sget-object v0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;\n\n"
        "    return-object v0\n"
        ".end method"
    )
    new = replace_method(text, r"\.method public final invoke\(LM4/d;\)Ljava/lang/Object;", body, M_KIDS, "IsKidsMode")
    if new is None:
        return "skip (IsKidsMode already patched)"
    open(KIDS, "w", encoding="utf-8").write(new)
    return "patched: IsKidsMode.invoke() -> false"


def patch_custom_pref() -> str:
    text = open(CUSTOM_PREF, encoding="utf-8").read()
    if M_PREF in text:
        return "skip (CustomPreference already null-safe)"
    title_body = (
        ".method public final setTitle(Ljava/lang/String;)V\n"
        "    .locals 1\n\n"
        "    " + M_PREF + " setTitle: null -> empty\n"
        "    if-eqz p1, :mod17_empty\n\n"
        "    goto :mod17_store\n\n"
        "    :mod17_empty\n"
        "    const-string p1, \"\"\n\n"
        "    :mod17_store\n"
        "    iput-object p1, p0, Lcom/samsung/android/watch/app/view/CustomPreference;->title:Ljava/lang/String;\n\n"
        "    invoke-virtual {p0}, Landroidx/preference/Preference;->notifyChanged()V\n\n"
        "    return-void\n"
        ".end method"
    )
    summary_body = title_body.replace("setTitle", "setSummary").replace("->title:", "->summary:")
    # 修正方法头：setSummary 保持不变，字段替换已生效
    pat_t = re.compile(r"\.method public final setTitle\(Ljava/lang/String;\)V.*?\.end method", re.S)
    pat_s = re.compile(r"\.method public final setSummary\(Ljava/lang/String;\)V.*?\.end method", re.S)
    if not pat_t.search(text) or not pat_s.search(text):
        raise RuntimeError("CustomPreference setTitle/setSummary not found")
    text = pat_t.sub(lambda _m: title_body, text, count=1)
    text = pat_s.sub(lambda _m: summary_body, text, count=1)
    open(CUSTOM_PREF, "w", encoding="utf-8").write(text)
    return "patched: CustomPreference.setTitle/setSummary null-safe"


def patch_eula() -> str:
    text = open(EULA, encoding="utf-8").read()
    body = (
        ".method public getEulaTitle()Ljava/lang/String;\n"
        "    .locals 3\n\n"
        "    " + M_EULA + "\n"
        "    :try_start_0\n"
        "    new-instance v0, Lcom/samsung/android/weather/data/resource/eula/EulaTextProviderImpl$getEulaTitle$1;\n\n"
        "    const/4 v1, 0x0\n\n"
        "    invoke-direct {v0, p0, v1}, Lcom/samsung/android/weather/data/resource/eula/EulaTextProviderImpl$getEulaTitle$1;-><init>(Lcom/samsung/android/weather/data/resource/eula/EulaTextProviderImpl;LM4/d;)V\n\n"
        "    sget-object v2, LM4/j;->a:LM4/j;\n\n"
        "    invoke-static {v2, v0}, Lq6/x;->v(LM4/i;LW4/c;)Ljava/lang/Object;\n\n"
        "    move-result-object v0\n\n"
        "    check-cast v0, Ljava/lang/String;\n\n"
        "    if-eqz v0, :mod17_fallback\n\n"
        "    return-object v0\n"
        "    :try_end_0\n"
        "    .catch Ljava/lang/Throwable; {:try_start_0 .. :try_end_0} :mod17_catch\n\n"
        "    :mod17_catch\n"
        "    move-exception v0\n\n"
        "    :mod17_fallback\n"
        "    iget-object v0, p0, Lcom/samsung/android/weather/data/resource/eula/EulaTextProviderImpl;->getEulaDefaultText:Lcom/samsung/android/weather/data/usecase/GetEulaDefaultText;\n\n"
        "    invoke-virtual {v0}, Lcom/samsung/android/weather/data/usecase/GetEulaDefaultText;->invoke()Lcom/samsung/android/weather/domain/resource/EulaTextProvider;\n\n"
        "    move-result-object v0\n\n"
        "    invoke-interface {v0}, Lcom/samsung/android/weather/domain/resource/EulaTextProvider;->getEulaTitle()Ljava/lang/String;\n\n"
        "    move-result-object v0\n\n"
        "    return-object v0\n"
        ".end method"
    )
    new = replace_method(text, r"\.method public getEulaTitle\(\)Ljava/lang/String;", body, M_EULA, "EulaTextProviderImpl")
    if new is None:
        return "skip (EulaTextProviderImpl already patched)"
    open(EULA, "w", encoding="utf-8").write(new)
    return "patched: EulaTextProviderImpl.getEulaTitle null/throw fallback"


def patch_settings_fragment() -> str:
    text = open(SETTINGS_FRAG, encoding="utf-8").read()
    body = (
        ".method private static final onCreateView$lambda$2(Lcom/samsung/android/watch/app/setting/settings/fragment/SettingsPrefFragment;Lcom/samsung/android/watch/app/setting/settings/state/SettingsState;)LI4/y;\n"
        "    .locals 2\n\n"
        "    const-string v0, \"this$0\"\n\n"
        "    invoke-static {p0, v0}, Lkotlin/jvm/internal/l;->e(Ljava/lang/Object;Ljava/lang/String;)V\n\n"
        "    " + M_FRAG + "\n"
        "    :try_start_0\n"
        "    invoke-direct {p0}, Lcom/samsung/android/watch/app/setting/settings/fragment/SettingsPrefFragment;->getRenderer()Lcom/samsung/android/watch/app/setting/settings/fragment/SettingsPrefRenderer;\n\n"
        "    move-result-object v0\n\n"
        "    invoke-static {p1}, Lkotlin/jvm/internal/l;->b(Ljava/lang/Object;)V\n\n"
        "    invoke-virtual {v0, p1}, Lcom/samsung/android/watch/app/setting/settings/fragment/SettingsPrefRenderer;->invoke(Lcom/samsung/android/watch/app/setting/settings/state/SettingsState;)V\n"
        "    :try_end_0\n"
        "    .catch Ljava/lang/Throwable; {:try_start_0 .. :try_end_0} :mod17_catch\n\n"
        "    goto :mod17_after\n\n"
        "    :mod17_catch\n"
        "    move-exception v0\n\n"
        "    invoke-static {v0}, Lcom/samsung/android/watch/weather/mod/ModSettingsSupport;->logRenderError(Ljava/lang/Throwable;)V\n\n"
        "    :mod17_after\n"
        "    invoke-static {p0}, Lcom/samsung/android/watch/weather/mod/ModSettingsSupport;->renderModInfo(Ljava/lang/Object;)V\n\n"
        "    sget-object p0, LI4/y;->a:LI4/y;\n\n"
        "    return-object p0\n"
        ".end method"
    )
    new = replace_method(
        text,
        r"\.method private static final onCreateView\$lambda\$2\(Lcom/samsung/android/watch/app/setting/settings/fragment/SettingsPrefFragment;Lcom/samsung/android/watch/app/setting/settings/state/SettingsState;\)LI4/y;",
        body, M_FRAG, "SettingsPrefFragment.onCreateView$lambda$2")
    if new is None:
        return "skip (SettingsPrefFragment render lambda already patched)"
    open(SETTINGS_FRAG, "w", encoding="utf-8").write(new)
    return "patched: SettingsPrefFragment render lambda guarded + MOD_INFO runtime render"


def patch_unit_fallback() -> str:
    text = open(STATE_PROVIDER, encoding="utf-8").read()
    if M_UNIT in text:
        return "skip (getUnitName fallback already patched)"
    pat = re.compile(r"\.method private final getUnitName\(Lcom/samsung/android/weather/api/unit/StandardUnitType;Ljava/lang/String;\)Ljava/lang/String;.*?\.end method", re.S)
    m = pat.search(text)
    if not m:
        raise RuntimeError("getUnitName method not found")
    method = m.group(0)
    old = (
        "    :cond_5\n"
        "    new-instance p0, LG1/a;\n\n"
        "    invoke-direct {p0}, Ljava/lang/RuntimeException;-><init>()V\n\n"
        "    throw p0\n"
        ".end method"
    )
    new = (
        "    :cond_5\n"
        "    " + M_UNIT + "\n"
        "    iget-object p0, p0, Lcom/samsung/android/watch/app/setting/settings/state/SettingsStateProvider;->application:Landroid/app/Application;\n\n"
        "    sget p1, Lcom/samsung/android/watch/app/R$string;->settings_units_metric_c_mm_kmh:I\n\n"
        "    invoke-virtual {p0, p1}, Landroid/content/Context;->getString(I)Ljava/lang/String;\n\n"
        "    move-result-object p0\n\n"
        "    invoke-static {p0}, Lkotlin/jvm/internal/l;->b(Ljava/lang/Object;)V\n\n"
        "    return-object p0\n"
        ".end method"
    )
    if old not in method:
        raise RuntimeError("getUnitName :cond_5 anchor not found")
    text = text[:m.start()] + method.replace(old, new, 1) + text[m.end():]
    open(STATE_PROVIDER, "w", encoding="utf-8").write(text)
    return "patched: SettingsStateProvider.getUnitName unknown/null unit fallback"


def patch_xml_keys() -> str:
    text = open(SETTINGS_XML, encoding="utf-8").read()
    items = (
        ("MOD_INFO_REFRESH", "mod_info_refresh_title"),
        ("MOD_INFO_VERSION", "mod_info_version_title"),
        ("MOD_INFO_ABOUT", "mod_info_about_title"),
    )
    changed = 0
    for key, title_ref in items:
        if 'android:key="%s"' % key in text:
            continue
        old = (
            "        <com.samsung.android.watch.app.view.CustomPreference\n"
            "            android:persistent=\"false\"\n"
            "            android:title=\"@string/%s\"" % title_ref
        )
        new = (
            "        <com.samsung.android.watch.app.view.CustomPreference\n"
            "            android:key=\"%s\"\n"
            "            android:persistent=\"false\"\n"
            "            android:title=\"@string/%s\"" % (key, title_ref)
        )
        if old not in text:
            raise RuntimeError("MOD_INFO XML anchor not found for %s" % key)
        text = text.replace(old, new, 1)
        changed += 1
    if changed == 0:
        return "skip (MOD_INFO keys already present)"
    open(SETTINGS_XML, "w", encoding="utf-8").write(text)
    return "patched: MOD_INFO CustomPreference keys added (%d)" % changed


def main() -> int:
    print(patch_kids())
    print(patch_custom_pref())
    print(patch_eula())
    print(patch_unit_fallback())
    print(patch_settings_fragment())
    print(patch_xml_keys())
    return 0


if __name__ == "__main__":
    sys.exit(main())
