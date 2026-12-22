package com.samsung.android.watch.weather.mod;

import android.content.Context;
import android.content.res.Resources;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * [MOD] mod.17：原生设置页兜底与 MOD_INFO 三行说明项运行时填充。
 *
 * 背景：CustomPreference 自己的 title/summary 是 Kotlin 字段，XML 的 android:title/summary
 * 只写进父类 Preference.mTitle，onBindViewHolder 读取的是子类字段；因此 mod.16 仅插入 XML
 * 不会显示文字，必须通过 setTitle/setSummary 注入。这里全部走反射，避免 compile-time
 * 依赖官方 settings/view 类；任何异常只记日志，绝不向设置页抛回。
 */
public final class ModSettingsSupport {
    private static final String TAG = "ModSettings";

    public static void renderModInfo(Object fragment) {
        if (fragment == null) {
            return;
        }
        try {
            Context ctx = (Context) invoke(fragment, "getContext", new Class<?>[0]);
            if (ctx == null) {
                return;
            }
            Resources res = ctx.getResources();
            String pkg = ctx.getPackageName();
            apply(fragment, res, pkg, "MOD_INFO_REFRESH",
                    "mod_info_refresh_title", "mod_info_refresh_summary");
            apply(fragment, res, pkg, "MOD_INFO_VERSION",
                    "mod_info_version_title", "mod_settings_version");
            apply(fragment, res, pkg, "MOD_INFO_ABOUT",
                    "mod_info_about_title", "mod_info_about_summary");
        } catch (Throwable t) {
            logRenderError(t);
        }
    }

    private static void apply(Object fragment, Resources res, String pkg, String key,
                              String titleRes, String summaryRes) {
        try {
            Object pref = invoke(fragment, "findPreference", new Class<?>[]{CharSequence.class}, key);
            if (pref == null) {
                return;
            }
            String title = str(res, pkg, titleRes);
            String summary = str(res, pkg, summaryRes);
            invoke(pref, "setVisible", new Class<?>[]{boolean.class}, Boolean.TRUE);
            invoke(pref, "setTitle", new Class<?>[]{String.class}, title);
            invoke(pref, "setSummary", new Class<?>[]{String.class}, summary);
        } catch (Throwable t) {
            Log.w(TAG, "renderModInfo item failed: " + key, t);
        }
    }

    private static String str(Resources res, String pkg, String name) {
        int id = res.getIdentifier(name, "string", pkg);
        if (id == 0) {
            Log.w(TAG, "renderModInfo missing string: " + name);
            return "";
        }
        return res.getString(id);
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = target.getClass().getMethod(name, types);
        try {
            m.setAccessible(true);
        } catch (Throwable ignored) {
            // public method on a framework class: accessibility is best-effort
        }
        return m.invoke(target, args);
    }

    public static void logRenderError(Throwable t) {
        try {
            Log.w(TAG, "native settings render failed; keep page alive", t);
        } catch (Throwable ignored) {
            // never let logging crash the settings page
        }
    }

    private ModSettingsSupport() {
    }
}
