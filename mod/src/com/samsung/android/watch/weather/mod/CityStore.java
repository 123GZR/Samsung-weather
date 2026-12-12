package com.samsung.android.watch.weather.mod;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 用户添加过的城市清单。
 *
 * 只存用户主动添加的城市，首次安装为空；APK 的 assets 配置不再包含任何
 * default.lat / default.lon / default.name / location.key。
 * 官方 UI 需要 weather_info 表中有行才能显示城市，所以“用户添加成功后”
 * 由 ModUpdater 负责落库，本类只保存城市元数据供后续刷新与删除。
 */
public final class CityStore {
    private static final String TAG = ModConfig.TAG;
    private static final String PREFS = "weather_mod_cities";
    private static final String KEY_CITIES = "cities";

    private CityStore() {
    }

    public static List<CityData> load(Context context) {
        List<CityData> out = new ArrayList<>();
        SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = p.getString(KEY_CITIES, "");
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                CityData city = CityData.fromJson(arr.optJSONObject(i));
                if (city != null && !contains(out, city.key)) {
                    out.add(city);
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "city store parse failed: " + t);
        }
        return out;
    }

    public static boolean save(Context context, List<CityData> cities) {
        JSONArray arr = new JSONArray();
        if (cities != null) {
            for (CityData city : cities) {
                if (city == null) {
                    continue;
                }
                try {
                    arr.put(city.toJson());
                } catch (Throwable t) {
                    Log.d(TAG, "city store encode failed: " + t);
                }
            }
        }
        SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean ok = p.edit().putString(KEY_CITIES, arr.toString()).commit();
        if (!ok) {
            Log.d(TAG, "city store commit failed");
        }
        return ok;
    }

    public static boolean add(Context context, CityData city) {
        if (city == null || city.key.isEmpty()) {
            return false;
        }
        List<CityData> cities = load(context);
        if (contains(cities, city.key)) {
            return false;
        }
        cities.add(0, city);
        return save(context, cities);
    }

    public static boolean remove(Context context, String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        List<CityData> cities = load(context);
        boolean removed = false;
        for (int i = cities.size() - 1; i >= 0; i--) {
            if (key.equals(cities.get(i).key)) {
                cities.remove(i);
                removed = true;
            }
        }
        return removed && save(context, cities);
    }

    public static boolean contains(Context context, String key) {
        return contains(load(context), key);
    }

    public static boolean contains(List<CityData> cities, String key) {
        if (cities == null || key == null) {
            return false;
        }
        for (CityData city : cities) {
            if (city != null && key.equals(city.key)) {
                return true;
            }
        }
        return false;
    }

    public static CityData find(List<CityData> cities, String key) {
        if (cities == null || key == null) {
            return null;
        }
        for (CityData city : cities) {
            if (city != null && key.equals(city.key)) {
                return city;
            }
        }
        return null;
    }

    public static boolean isEmpty(Context context) {
        return load(context).isEmpty();
    }
}
