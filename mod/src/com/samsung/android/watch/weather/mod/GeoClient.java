package com.samsung.android.watch.weather.mod;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * QWeather GeoAPI：城市搜索与经纬度反查。
 *
 * 适配说明（2026-12-08 实测，专属 Host）：
 * - /geo/v2/city/lookup?location=guangzhou&range=cn&number=10&lang=zh
 * - /geo/v2/city/lookup?location=113.12,23.02&range=cn&number=1&lang=zh
 * 返回 location[]：name/id/lat/lon/adm1/adm2/tz。
 *
 * [MOD] mod.8：不请求 /geo/v2/city/top（用户明确不需要热门城市），
 * 页面首次打开为空列表，只有输入关键词才发起搜索。
 */
public final class GeoClient {
    private static final String TAG = ModConfig.TAG;
    private static final int TIMEOUT_MS = 6_000;

    private final ModConfig cfg;

    public GeoClient(ModConfig cfg) {
        this.cfg = cfg;
    }

    public List<CityData> lookup(String query, int number) throws Exception {
        if (query == null || query.trim().isEmpty()) {
            return new ArrayList<>();
        }
        return request(query.trim(), Math.max(1, Math.min(10, number)));
    }

    public CityData reverse(double lat, double lon) throws Exception {
        List<CityData> list = request(lon + "," + lat, 1);
        return list.isEmpty() ? null : list.get(0);
    }

    private List<CityData> request(String location, int number) throws Exception {
        if (cfg.key == null || cfg.key.isEmpty()) {
            throw new IOException("QWeather key missing");
        }
        String urlStr = "https://" + cfg.host + "/geo/v2/city/lookup"
                + "?location=" + URLEncoder.encode(location, StandardCharsets.UTF_8.name())
                + "&range=cn&number=" + number
                + "&lang=zh"
                + "&key=" + URLEncoder.encode(cfg.key, StandardCharsets.UTF_8.name());

        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("X-QW-Api-Key", cfg.key);
            conn.setRequestProperty("Accept-Encoding", "gzip");

            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("GeoAPI HTTP " + code);
            }

            String encoding = conn.getHeaderField("Content-Encoding");
            InputStream raw = conn.getInputStream();
            InputStream in = (encoding != null && encoding.toLowerCase().contains("gzip"))
                    ? new GZIPInputStream(raw) : raw;

            String body;
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                StringBuilder sb = new StringBuilder();
                char[] buf = new char[4096];
                int n;
                while ((n = reader.read(buf)) > 0) {
                    sb.append(buf, 0, n);
                }
                body = sb.toString();
            }

            JSONObject obj = new JSONObject(body);
            String c = obj.optString("code", "");
            if ("404".equals(c)) {
                return new ArrayList<>();
            }
            if (!"200".equals(c)) {
                throw new IOException("GeoAPI business code=" + c);
            }

            List<CityData> out = new ArrayList<>();
            JSONArray arr = obj.optJSONArray("location");
            if (arr == null) {
                return out;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                String id = o.optString("id", "");
                String name = o.optString("name", "");
                double lat = o.optDouble("lat", Double.NaN);
                double lon = o.optDouble("lon", Double.NaN);
                if (id.isEmpty() || name.isEmpty() || Double.isNaN(lat) || Double.isNaN(lon)) {
                    continue;
                }
                out.add(CityData.fromGeo(id, name, lat, lon,
                        o.optString("tz", "Asia/Shanghai"),
                        o.optString("adm1", ""), o.optString("adm2", "")));
            }
            return out;
        } finally {
            conn.disconnect();
        }
    }
}
