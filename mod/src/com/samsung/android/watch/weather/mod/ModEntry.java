package com.samsung.android.watch.weather.mod;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.samsung.android.watch.weather.mod.ui.AddCityActivity;

/** 官方 smali 入口统一跳转。 */
public final class ModEntry {
    private ModEntry() {
    }

    public static void openAddCity(Context context) {
        if (context == null) {
            return;
        }
        try {
            Intent intent = new Intent(context, AddCityActivity.class);
            if (!(context instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
        } catch (Throwable t) {
            Log.d(ModConfig.TAG, "open add city failed: " + t);
        }
    }

    /** 打开官方详情页；失败时由调用方留在城市页，不崩溃。 */
    public static void openDetail(Context context, String locationKey) {
        if (context == null || locationKey == null || locationKey.isEmpty()) {
            return;
        }
        try {
            Intent intent = new Intent("com.samsung.android.weather.intent.action.DETAIL");
            intent.setPackage(context.getPackageName());
            intent.putExtra("location_key", locationKey);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (!(context instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
        } catch (Throwable t) {
            Log.d(ModConfig.TAG, "open detail failed: " + t);
        }
    }
}
