package com.samsung.android.watch.weather.mod.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.View;
import android.widget.Toast;

/** 通过资源名取官方/新增资源，避免把 R 常量写死在 mod dex 中。 */
public final class Ui {
    private Ui() {
    }

    public static int id(Context c, String name) {
        return c.getResources().getIdentifier(name, "id", c.getPackageName());
    }

    public static int layout(Context c, String name) {
        return c.getResources().getIdentifier(name, "layout", c.getPackageName());
    }

    public static int string(Context c, String name) {
        return c.getResources().getIdentifier(name, "string", c.getPackageName());
    }

    public static int drawable(Context c, String name) {
        return c.getResources().getIdentifier(name, "drawable", c.getPackageName());
    }

    public static int color(Context c, String name) {
        return c.getResources().getIdentifier(name, "color", c.getPackageName());
    }

    public static int dimen(Context c, String name) {
        return c.getResources().getIdentifier(name, "dimen", c.getPackageName());
    }

    public static String text(Context c, String name, String fallback) {
        int id = string(c, name);
        return id == 0 ? fallback : c.getString(id);
    }

    public static String text(Context c, String name, String fallback, Object... args) {
        int id = string(c, name);
        if (id == 0) {
            return fallback;
        }
        try {
            return c.getString(id, args);
        } catch (Throwable t) {
            return fallback;
        }
    }

    public static int dp(Context c, float value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                c.getResources().getDisplayMetrics());
    }

    public static void toast(Context c, CharSequence text) {
        if (text == null || text.length() == 0) {
            return;
        }
        Toast.makeText(c, text, Toast.LENGTH_SHORT).show();
    }

    public static void visible(View v, boolean visible) {
        if (v != null) {
            v.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }
}
