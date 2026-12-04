package com.samsung.android.watch.weather.mod;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * AlarmManager 周期刷新；间隔取配置 refresh.minutes（默认 60）。
 */
final class ModScheduler {
    private ModScheduler() {
    }

    static void ensure(Context context) {
        try {
            ModConfig cfg = ModConfig.load(context);
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;

            Intent intent = new Intent(context, ModReceiver.class);
            intent.setAction(ModReceiver.ACTION_REFRESH);
            PendingIntent pi = PendingIntent.getBroadcast(context, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            long interval = Math.max(1L, cfg.refreshMinutes) * 60_000L;
            // API 19+ setRepeating 本就不精确；显式用 setInexactRepeating 对齐系统批量唤醒策略
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + 1_000L, interval, pi);
        } catch (Throwable t) {
            Log.d(ModConfig.TAG, "schedule alarm failed: " + t);
        }
    }
}
