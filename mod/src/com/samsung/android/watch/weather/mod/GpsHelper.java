package com.samsung.android.watch.weather.mod;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * 手表本地 GPS 取点，不经过手机/蓝牙，也不使用官方 condition 链。
 *
 * - 已授权：先取 10 分钟内的 last-known，再 getCurrentLocation(GPS/网络)。
 * - 未授权：由 Activity 发起运行时权限；授权后继续。
 * - 20 秒超时，失败回调官方错误文案由 UI 处理。
 */
public final class GpsHelper {
    public interface Callback {
        void onLocation(double lat, double lon);

        void onError(String message);
    }

    public static final int REQUEST_CODE = 0x4D38;

    private final Activity activity;
    private final LocationManager manager;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private Callback pending;
    private CancellationSignal cancellation;
    private Runnable timeout;
    private boolean done;

    public GpsHelper(Activity activity) {
        this.activity = activity;
        this.manager = (LocationManager) activity.getSystemService(Activity.LOCATION_SERVICE);
    }

    public boolean hasPermission() {
        return activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    public void request(Callback callback) {
        pending = callback;
        done = false;
        if (hasPermission()) {
            requestNow();
        } else {
            activity.requestPermissions(
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQUEST_CODE);
        }
    }

    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        if (requestCode != REQUEST_CODE) {
            return;
        }
        if (hasPermission() && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            requestNow();
        } else {
            fail("permission denied");
        }
    }

    public void cancel() {
        done = true;
        pending = null;
        if (timeout != null) {
            handler.removeCallbacks(timeout);
            timeout = null;
        }
        if (cancellation != null) {
            cancellation.cancel();
            cancellation = null;
        }
    }

    private void requestNow() {
        if (manager == null || pending == null) {
            fail("location service unavailable");
            return;
        }

        String provider = null;
        try {
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                provider = LocationManager.GPS_PROVIDER;
            } else if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                provider = LocationManager.NETWORK_PROVIDER;
            }
        } catch (Throwable t) {
            Log.d(ModConfig.TAG, "location provider check failed: " + t);
        }

        if (provider == null) {
            fail("no location provider");
            return;
        }

        try {
            Location lastGps = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            Location lastNet = manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            Location best = newer(lastGps, lastNet);
            if (best != null && System.currentTimeMillis() - best.getTime() <= 10 * 60_000L) {
                succeed(best.getLatitude(), best.getLongitude());
                return;
            }
        } catch (Throwable t) {
            Log.d(ModConfig.TAG, "last known location failed: " + t);
        }

        final String useProvider = provider;
        cancellation = new CancellationSignal();
        timeout = () -> {
            if (!done && cancellation != null) {
                cancellation.cancel();
            }
            fail("location timeout");
        };
        handler.postDelayed(timeout, 20_000L);

        try {
            manager.getCurrentLocation(useProvider, cancellation, activity.getMainExecutor(),
                    location -> {
                        if (location == null) {
                            fail("location null");
                        } else {
                            succeed(location.getLatitude(), location.getLongitude());
                        }
                    });
        } catch (Throwable t) {
            Log.d(ModConfig.TAG, "getCurrentLocation failed: " + t);
            fail("location request failed");
        }
    }

    private static Location newer(Location a, Location b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.getTime() >= b.getTime() ? a : b;
    }

    private void succeed(double lat, double lon) {
        if (done) {
            return;
        }
        done = true;
        cleanup();
        Callback cb = pending;
        pending = null;
        if (cb != null) {
            cb.onLocation(lat, lon);
        }
    }

    private void fail(String reason) {
        if (done) {
            return;
        }
        done = true;
        cleanup();
        Callback cb = pending;
        pending = null;
        Log.d(ModConfig.TAG, "gps failed: " + reason);
        if (cb != null) {
            cb.onError(reason);
        }
    }

    private void cleanup() {
        if (timeout != null) {
            handler.removeCallbacks(timeout);
            timeout = null;
        }
        if (cancellation != null) {
            cancellation.cancel();
            cancellation = null;
        }
    }
}
