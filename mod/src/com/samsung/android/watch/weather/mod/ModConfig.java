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
 * 缺项回退合理默认并在日志标明；凭据只从配置文件读，不硬编码。
 */
public final class ModConfig {
    public static final String TAG = "[WEATHER-MOD]";

    public final String host;
    public final String key;
    public final double lat;
    public final double lon;
    public final String name;
    public final String tz;
    public final long refreshMinutes;
    /** 注入地点的唯一 key（普通城市 key，形如 cityId:101280805）。 */
    public final String locationKey;

    private ModConfig(String host, String key, double lat, double lon,
                      String name, String tz, long refreshMinutes, String locationKey) {
        this.host = host;
        this.key = key;
        this.lat = lat;
        this.lon = lon;
        this.name = name;
        this.tz = tz;
        this.refreshMinutes = refreshMinutes;
        this.locationKey = locationKey;
    }

    public static ModConfig load(Context context) {
        Properties p = new Properties();
        boolean loaded = false;
        try (InputStream raw = context.getAssets().open("mod/config.properties");
             Reader in = new InputStreamReader(raw, StandardCharsets.UTF_8)) {
            // [MOD] mod.5：Properties.load(InputStream) 按 ISO-8859-1 解码，中文城市名会变脏（佛山 → ä½å±±）；
            // 改为 UTF-8 Reader 读取。
            p.load(in);
            loaded = true;
        } catch (IOException e) {
            Log.d(TAG, "config not found, use built-in defaults: " + e.getMessage());
        }

        String host = defaulted(p.getProperty("qweather.host"), "devapi.qweather.com", "qweather.host");
        String key = defaulted(p.getProperty("qweather.key"), "", "qweather.key");
        double lat = parsedDouble(p.getProperty("default.lat"), 23.02, "default.lat");
        double lon = parsedDouble(p.getProperty("default.lon"), 113.12, "default.lon");
        String name = defaulted(p.getProperty("default.name"), "佛山", "default.name");
        String tz = defaulted(p.getProperty("default.tz"), "Asia/Shanghai", "default.tz");
        long refresh = parsedLong(p.getProperty("refresh.minutes"), 60, "refresh.minutes");
        String locationKey = defaulted(p.getProperty("location.key"),
                WearDtoBuilder.DEFAULT_LOCATION_KEY, "location.key");

        if (!loaded) {
            Log.d(TAG, "using defaults: host=" + host + " lat=" + lat + " lon=" + lon
                    + " name=" + name + " tz=" + tz + " refresh=" + refresh + "min"
                    + " locationKey=" + locationKey);
        }
        return new ModConfig(host, key, lat, lon, name, tz, refresh, locationKey);
    }

    private static String defaulted(String value, String dflt, String key) {
        if (value == null || value.trim().isEmpty()) {
            Log.d(TAG, "config " + key + " missing, fallback: " + dflt);
            return dflt;
        }
        return value.trim();
    }

    private static double parsedDouble(String value, double dflt, String key) {
        if (value == null || value.trim().isEmpty()) {
            return dflt;
        }
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException e) {
            Log.d(TAG, "config " + key + " invalid, fallback: " + dflt);
            return dflt;
        }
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
