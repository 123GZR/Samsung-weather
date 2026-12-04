package com.samsung.android.watch.weather.mod;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 开机 / 包替换 / 网络恢复 / 周期闹钟入口（docs/design.md §2）。
 */
public final class ModReceiver extends BroadcastReceiver {
    public static final String ACTION_REFRESH =
            "com.samsung.android.watch.weather.mod.ACTION_REFRESH";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        ModScheduler.ensure(context.getApplicationContext());
        Intent svc = new Intent(context, ModService.class);
        try {
            context.startService(svc);
        } catch (Throwable t) {
            Log.d(ModConfig.TAG, "start ModService failed: " + t);
        }
    }
}
