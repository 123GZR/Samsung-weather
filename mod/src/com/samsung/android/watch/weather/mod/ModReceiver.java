package com.samsung.android.watch.weather.mod;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 开机 / 包替换 / 网络恢复 / 周期闹钟入口（docs/design.md §2/§3）。
 *
 * 不使用 Service：targetSdk 36 下从后台广播拉起 Service 会被系统拒绝，且未声明
 * 的 Service 会抛 `Unable to start service`。这里用 `goAsync()` 拿到约 10s 预算，
 * 在子线程内完成取数/落库，`finally` 中 `PendingResult.finish()`。
 */
public final class ModReceiver extends BroadcastReceiver {
    public static final String ACTION_REFRESH =
            "com.samsung.android.watch.weather.mod.ACTION_REFRESH";

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context ctx = context.getApplicationContext();
        final PendingResult pending = goAsync();
        Thread thread = new Thread(() -> {
            try {
                ModScheduler.ensure(ctx);
                ModUpdater.run(ctx);
            } catch (Throwable t) {
                Log.d(ModConfig.TAG, "mod receiver run failed: " + t);
            } finally {
                pending.finish();
            }
        });
        thread.start();
    }
}
