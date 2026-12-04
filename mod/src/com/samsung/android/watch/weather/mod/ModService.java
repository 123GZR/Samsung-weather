package com.samsung.android.watch.weather.mod;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

/**
 * 普通 Service：内部起线程跑 ModUpdater，避免阻塞主线程。
 */
public final class ModService extends Service {

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Thread thread = new Thread(() -> {
            try {
                ModUpdater.run(getApplicationContext());
            } catch (Throwable t) {
                Log.d(ModConfig.TAG, "ModService run failed: " + t);
            } finally {
                ModScheduler.ensure(getApplicationContext());
                stopSelf(startId);
            }
        });
        thread.start();
        return START_STICKY;
    }
}
