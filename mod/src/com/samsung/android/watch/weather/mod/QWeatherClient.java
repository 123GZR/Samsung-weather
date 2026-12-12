package com.samsung.android.watch.weather.mod;

import android.util.Log;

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
