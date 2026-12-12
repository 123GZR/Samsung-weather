package com.samsung.android.watch.weather.mod;

import org.json.JSONObject;

/**
 * 一个用户城市。对应官方 weather_info 的一行（location.key 唯一）。
 *
 * [MOD] mod.8：城市不再来自 APK 预置配置，而是由用户在手表上搜索 / GPS
 * 反查后写入 CityStore；CityStore 只保存用户明确添加过的城市。
 */
public final class CityData {
    public final String key;
    public final String id;
    public final String name;
    public final double lat;
    public final double lon;
    public final String tz;
    public final String adm1;
    public final String adm2;

    public CityData(String key, String id, String name, double lat, double lon,
                    String tz, String adm1, String adm2) {
        this.key = key == null ? "" : key;
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.lat = lat;
        this.lon = lon;
        this.tz = (tz == null || tz.isEmpty()) ? "Asia/Shanghai" : tz;
        this.adm1 = adm1 == null ? "" : adm1;
        this.adm2 = adm2 == null ? "" : adm2;
    }

    public static CityData fromGeo(String id, String name, double lat, double lon,
                                   String tz, String adm1, String adm2) {
        String key = id == null || id.isEmpty() ? "" : "cityId:" + id;
        return new CityData(key, id, name, lat, lon, tz, adm1, adm2);
    }

    /** GPS 反查失败时的兜底城市；key 用坐标生成，天气按经纬度取数。 */
    public static CityData current(double lat, double lon, String tz, String displayName) {
        String key = "cityId:gps-" + String.format(java.util.Locale.US, "%.4f-%.4f", lat, lon);
        return new CityData(key, "", displayName, lat, lon, tz, "", "");
    }

    /** 天气接口的 location 参数：优先和风 LocationID，兜底经纬度（经度在前）。 */
    public String weatherLocation() {
        if (id != null && !id.isEmpty()) {
            return id;
        }
        return lon + "," + lat;
    }

    public String subtitle() {
        if (adm1 != null && !adm1.isEmpty() && adm2 != null && !adm2.isEmpty()
                && !adm1.equals(adm2)) {
            return adm1 + " " + adm2;
        }
        if (adm2 != null && !adm2.isEmpty()) {
            return adm2;
        }
        if (adm1 != null && !adm1.isEmpty()) {
            return adm1;
        }
        return "";
    }

    public JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("key", key);
        o.put("id", id);
        o.put("name", name);
        o.put("lat", lat);
        o.put("lon", lon);
        o.put("tz", tz);
        o.put("adm1", adm1);
        o.put("adm2", adm2);
        return o;
    }

    public static CityData fromJson(JSONObject o) {
        if (o == null) {
            return null;
        }
        String key = o.optString("key", "");
        String name = o.optString("name", "");
        if (key.isEmpty() || name.isEmpty()) {
            return null;
        }
        return new CityData(key, o.optString("id", ""), name,
                o.optDouble("lat", 0d), o.optDouble("lon", 0d),
                o.optString("tz", "Asia/Shanghai"),
                o.optString("adm1", ""), o.optString("adm2", ""));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CityData && key.equals(((CityData) other).key);
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }
}
