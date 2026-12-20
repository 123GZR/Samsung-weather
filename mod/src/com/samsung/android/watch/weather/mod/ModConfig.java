package com.samsung.android.watch.weather.mod;

import android.content.Context;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * 读取 assets/mod/config.properties。
 *
 * [MOD] mod.8：配置只允许包含网络凭据与刷新间隔，不再包含任何城市信息。
 * 城市由用户在手表上添加后写入 CityStore；首次安装 CityStore 为空。
 */
public final class ModConfig {
    public static final String TAG = "[WEATHER-MOD]";

    public final String host;
    public final String key;
    public final long refreshMinutes;

    private ModConfig(String host, String key, long refreshMinutes) {
        this.host = host;
        this.key = key;
        this.refreshMinutes = refreshMinutes;
    }

    public static ModConfig load(Context context) {
        Properties p = new Properties();
        boolean loaded = false;
        try (InputStream raw = context.getAssets().open("mod/config.properties");
             Reader in = new InputStreamReader(raw, StandardCharsets.UTF_8)) {
            p.load(in);
            loaded = true;
        } catch (IOException e) {
            Log.d(TAG, "config not found, use built-in network defaults: " + e.getMessage());
        }

        String host = defaulted(p.getProperty("qweather.host"), "devapi.qweather.com", "qweather.host");
        String key = defaulted(p.getProperty("qweather.key"), "", "qweather.key");
        // [MOD] mod.16：默认刷新间隔 30 分钟（与设置页「每 30 分钟 · 手动」文案对齐）。
        long refresh = parsedLong(p.getProperty("refresh.minutes"), 30, "refresh.minutes");

        if (!loaded) {
            Log.d(TAG, "using defaults: host=" + host + " refresh=" + refresh + "min");
        }
        return new ModConfig(host, key, refresh);
    }

    private static String defaulted(String value, String dflt, String key) {
        if (value == null || value.trim().isEmpty()) {
            Log.d(TAG, "config " + key + " missing, fallback: " + dflt);
            return dflt;
        }
        return value.trim();
    }

    private static long parsedLong(String value, long dflt, String key) {
        if (value == null || value.trim().isEmpty()) {
            return dflt;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            Log.d(TAG, "config " + key + " invalid, fallback: " + dflt);
            return dflt;
        }
    }
}
