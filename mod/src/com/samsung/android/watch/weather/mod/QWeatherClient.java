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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * QWeather 取数：now / 24h / 7d。任一接口失败即整轮放弃（不清库，由下轮重试）。
 *
 * 实测事实（见 docs/design.md §3 备注）：
 * - 服务端即使未带 Accept-Encoding 也可能回 Content-Encoding: gzip；
 *   HttpURLConnection 不会自动解压，必须按响应头手动包 GZIPInputStream。
 * - location 参数为 经度在前、纬度在后：{lon},{lat}；有 LocationID 时优先用 ID。
 */
public final class QWeatherClient {
    private static final String TAG = ModConfig.TAG;
    private static final int TIMEOUT_MS = 6_000;

    private final ModConfig cfg;

    public QWeatherClient(ModConfig cfg) {
        this.cfg = cfg;
    }

    /**
     * [MOD] mod.8：按单个用户城市取数。优先用和风 LocationID；GPS 兜底城市用经纬度。
     */
    public Map<String, JSONObject> fetchAll(CityData city) throws Exception {
        Map<String, JSONObject> out = new LinkedHashMap<>();
        String[] kinds = {"now", "24h", "7d"};
        for (String kind : kinds) {
            out.put(kind, fetch(kind, city));
        }
        return out;
    }

    /**
     * [MOD] mod.15：v1 空气质量（CN-MEE AQI + 污染物浓度）。
     * GET https://{host}/airquality/v1/current/{lat}/{lon}?lang=zh
     * 新接口无 v7 的 code 字段，HTTP 200 即成功；indexes 为空视为失败（抛 IOException），
     * 由 ModUpdater 尽力拉取并在失败时省略 16/17/26。
     */
    public JSONObject fetchAir(CityData city) throws Exception {
        JSONObject obj = fetchV1("/airquality/v1/current/", city);
        JSONArray indexes = obj.optJSONArray("indexes");
        if (indexes == null || indexes.length() == 0) {
            throw new IOException("QWeather airquality indexes empty");
        }
        return obj;
    }

    /**
     * [MOD] mod.15：v1 天气预警。
     * GET https://{host}/weatheralert/v1/current/{lat}/{lon}?lang=zh
     * 空 alerts 是合法响应（metadata.zeroResult=true），不抛异常。
     */
    public JSONObject fetchAlert(CityData city) throws Exception {
        return fetchV1("/weatheralert/v1/current/", city);
    }

    /**
     * v1 接口公共骨架：pathPrefix 形如 /airquality/v1/current/ 或 /weatheralert/v1/current/，
     * 路径参数为 lat/lon（注意不是 v7 的 lon,lat location），
     * 同时带 X-QW-Api-Key 头与 key query；手动解 gzip；只认 HTTP 200。
     */
    private JSONObject fetchV1(String pathPrefix, CityData city) throws Exception {
        String urlStr = "https://" + cfg.host + pathPrefix
                + URLEncoder.encode(String.valueOf(city.lat), StandardCharsets.UTF_8.name())
                + "/"
                + URLEncoder.encode(String.valueOf(city.lon), StandardCharsets.UTF_8.name())
                + "?lang=zh"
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
                throw new IOException("QWeather " + pathPrefix + " HTTP " + code);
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
            return new JSONObject(body);
        } finally {
            conn.disconnect();
        }
    }

    private JSONObject fetch(String kind, CityData city) throws Exception {
        String location = city.weatherLocation();
        String urlStr = "https://" + cfg.host + "/v7/weather/" + kind
                + "?location=" + URLEncoder.encode(location, StandardCharsets.UTF_8.name())
                + "&lang=zh&unit=m"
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
                throw new IOException("QWeather " + kind + " HTTP " + code);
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
            if (!"200".equals(obj.optString("code", ""))) {
                throw new IOException("QWeather " + kind + " business code="
                        + obj.optString("code", "?"));
            }
            return obj;
        } finally {
            conn.disconnect();
        }
    }
}
