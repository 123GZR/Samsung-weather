package com.samsung.android.watch.weather.mod;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/**
 * 把 QWeather now / 24h / 7d 三份响应组装成官方 WearDto JSON。
 * 字段映射依据 docs/parts/model.md §7；图标兜底分组见 §6.3。
 *
 * 本类只依赖 org.json 与 JDK，可在纯 JVM 侧编译验证（见 scripts/mod/gen-payload-jvm.sh）。
 */
public final class WearDtoBuilder {

    private WearDtoBuilder() {
    }

    /**
     * 官方代表地点 key（LocationKt.KEY_REPRESENT_LOCATION）。
     *
     * [MOD] mod.5：主页面「有没有地点」的判定不是 isExist("cityId:represent")，而是
     * MainViewModel.isWeatherDataExist() → GetUserSavedLocationCount > 0，而该计数把
     * represent 行**排除**（smali: GetUserSavedLocationCount$invoke$2 → isRepresentative → return false）。
     * mod.8 起不再使用任何默认/代表城市；该常量只用于一次性清理旧版预置行。
     */
    public static final String KEY_REPRESENT_LOCATION = "cityId:represent";

    /** 一个城市的原始三接口响应；由 ModUpdater 在后台取数后传入。 */
    public static final class CityWeather {
        public final CityData city;
        public final JSONObject now;
        public final JSONObject h24;
        public final JSONObject d7;

        public CityWeather(CityData city, JSONObject now, JSONObject h24, JSONObject d7) {
            this.city = city;
            this.now = now;
            this.h24 = h24;
            this.d7 = d7;
        }
    }

    // ---- 图标兜底映射（model.md §6.3，未经设备图标核对） ----
    private static int mapInternal(int qwIcon) {
        if (qwIcon == 100) return 0;
        if (qwIcon == 101 || qwIcon == 102 || qwIcon == 103 || qwIcon == 150
                || qwIcon == 151 || qwIcon == 152 || qwIcon == 153) return 2;
        if (qwIcon == 104) return 4;
        if (qwIcon == 300 || qwIcon == 301 || qwIcon == 305 || qwIcon == 306
                || qwIcon == 309 || qwIcon == 399) return 10;
        if (qwIcon == 302 || qwIcon == 303 || qwIcon == 304) return 12;
        if (qwIcon == 307 || qwIcon == 308 || qwIcon == 310 || qwIcon == 311
                || qwIcon == 312 || qwIcon == 313 || qwIcon == 314 || qwIcon == 315
                || qwIcon == 316 || qwIcon == 317 || qwIcon == 318) return 11;
        if (qwIcon == 400 || qwIcon == 401 || qwIcon == 499) return 15;
        if (qwIcon == 402 || qwIcon == 403) return 16;
        if (qwIcon == 404 || qwIcon == 405 || qwIcon == 406 || qwIcon == 407) return 17;
        if (qwIcon >= 500 && qwIcon <= 515) return 20;
        return -1;
    }

    /**
     * [MOD] mod.11：取 QWeather 响应的 updateTime（epoch ms）。这是写入 Room 后
     * ForecastEntity.updateTime 的期望值，用于落库回读校验（数据源主权）。
     */
    public static long updateTimeOf(JSONObject nowResp) {
        if (nowResp == null) {
            return 0L;
        }
        return ms(nowResp.optString("updateTime", ""));
    }

    private static long ms(String iso) {
        if (iso == null || iso.isEmpty()) return 0;
        try {
            return OffsetDateTime.parse(iso).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            return 0;
        }
    }

    private static long msOfDate(String date, String time, String tz) {
        if (date == null || date.isEmpty() || time == null || time.isEmpty()) return 0;
        try {
            ZoneId zone = ZoneId.of(tz == null || tz.isEmpty() ? "Asia/Shanghai" : tz);
            ZonedDateTime zdt = ZonedDateTime.of(LocalDate.parse(date), LocalTime.parse(time), zone);
            return zdt.toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            return 0;
        }
    }

    private static float f(JSONObject o, String key, float dflt) {
        if (o == null) return dflt;
        String v = o.optString(key, "");
        if (v == null || v.isEmpty()) return dflt;
        try {
            return Float.parseFloat(v);
        } catch (NumberFormatException e) {
            return dflt;
        }
    }

    private static int i(JSONObject o, String key, int dflt) {
        if (o == null) return dflt;
        String v = o.optString(key, "");
        if (v == null || v.isEmpty()) return dflt;
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return dflt;
        }
    }

    private static String s(JSONObject o, String key) {
        return o == null ? "" : o.optString(key, "");
    }

    private static JSONObject emptyAqi() throws Exception {
        JSONObject o = new JSONObject();
        o.put("icon", 0);
        o.put("category", "");
        o.put("title", "");
        o.put("value", 0.0);
        o.put("maxValue", 0);
        o.put("level", 0);
        o.put("levelText", "");
        o.put("valueText", "");
        o.put("levelRange", 0);
        o.put("phrase", "");
        o.put("url", "");
        return o;
    }

    private static JSONObject wind(JSONObject qw) throws Exception {
        JSONObject o = new JSONObject();
        o.put("icon", 0);
        o.put("title", "");
        o.put("speed", f(qw, "windSpeed", 0f));
        o.put("phrase", "");
        o.put("direction", s(qw, "windDir"));
        o.put("directionIcon", 0);
        o.put("description", "");
        o.put("url", "");
        return o;
    }

    private static JSONObject simpleIndex(JSONObject qw, String key) throws Exception {
        JSONObject o = new JSONObject();
        o.put("icon", 0);
        o.put("value", f(qw, key, 0f));
        o.put("title", "");
        o.put("phrase", "");
        o.put("description", "");
        o.put("url", "");
        return o;
    }

    private static JSONObject precipitation(JSONObject qw) throws Exception {
        JSONObject o = new JSONObject();
        o.put("title", "");
        o.put("epochTime", 0L);
        o.put("timeZone", "");
        o.put("type", 0);
        o.put("probability", f(qw, "pop", 0f));
        o.put("probabilityPhrase", "");
        o.put("amount", f(qw, "precip", 0f));
        o.put("amountPhrase", "");
        o.put("url", "");
        return o;
    }

    private static JSONObject uv(int uvIndex) throws Exception {
        JSONObject o = new JSONObject();
        o.put("icon", 0);
        o.put("title", "");
        o.put("value", (float) uvIndex);
        o.put("valuePhrase", "");
        o.put("level", 0);
        o.put("levelPhrase", "");
        o.put("levelRange", 0);
        o.put("description", "");
        o.put("url", "");
        return o;
    }

    private static JSONObject lifeIndex(JSONObject qw, int uvIndex) throws Exception {
        JSONObject o = new JSONObject();
        o.put("wind", wind(qw));
        o.put("humidity", simpleIndex(qw, "humidity"));
        o.put("dewPoint", simpleIndex(qw, "dew"));
        o.put("pressure", simpleIndex(qw, "pressure"));
        o.put("precipitation", precipitation(qw));
        o.put("visibility", simpleIndex(qw, "vis"));
        o.put("uv", uv(uvIndex));
        return o;
    }

    private static JSONObject riseObject(String date, String time, String tz) throws Exception {
        JSONObject o = new JSONObject();
        o.put("epochTime", msOfDate(date, time, tz));
        o.put("title", "");
        o.put("phrase", "");
        o.put("arcticType", "NORMAL");
        o.put("url", "");
        return o;
    }

    private static JSONObject moonRiseObject(String date, String time, String tz) throws Exception {
        JSONObject o = new JSONObject();
        o.put("epochTime", msOfDate(date, time, tz));
        o.put("title", "");
        o.put("phrase", "");
        o.put("url", "");
        return o;
    }

    private static JSONObject celestial(JSONObject day, String tz) throws Exception {
        JSONObject sunIndex = new JSONObject();
        String date = day == null ? "" : s(day, "fxDate");
        sunIndex.put("sunrise", riseObject(date, day == null ? "" : s(day, "sunrise"), tz));
        sunIndex.put("sunset", riseObject(date, day == null ? "" : s(day, "sunset"), tz));
        sunIndex.put("civilDawn", 0L);
        sunIndex.put("civilDusk", 0L);
        sunIndex.put("nauticalDawn", 0L);
        sunIndex.put("nauticalDusk", 0L);
        sunIndex.put("astronomicalDawn", 0L);
        sunIndex.put("astronomicalDusk", 0L);

        JSONObject moonIndex = new JSONObject();
        moonIndex.put("moonrise", moonRiseObject(date, day == null ? "" : s(day, "moonrise"), tz));
        moonIndex.put("moonset", moonRiseObject(date, day == null ? "" : s(day, "moonset"), tz));
        JSONObject phase = new JSONObject();
        phase.put("code", day == null ? 807 : i(day, "moonPhaseIcon", 807));
        phase.put("phrase", day == null ? "" : s(day, "moonPhase"));
        phase.put("url", "");
        phase.put("moonProgress", 0.0);
        moonIndex.put("phase", phase);

        JSONObject celestial = new JSONObject();
        celestial.put("sunIndex", sunIndex);
        celestial.put("moonIndex", moonIndex);
        return celestial;
    }

    private static JSONObject condition(JSONObject qw, Float tmax, Float tmin,
                                        JSONObject celestial, int uvIndex) throws Exception {
        int icon = qw == null ? 0 : i(qw, "icon", i(qw, "iconDay", 0));
        JSONObject o = new JSONObject();
        o.put("externalCode", icon);
        o.put("internalCode", mapInternal(icon));
        o.put("expansionCode", -1);
        o.put("iconNum", -1);
        o.put("temp", f(qw, "temp", 0f));
        o.put("feelsLikeTemp", f(qw, "feelsLike", f(qw, "temp", 0f)));
        o.put("maxTemp", tmax == null ? 999.0f : tmax);
        o.put("minTemp", tmin == null ? 999.0f : tmin);
        o.put("yesterdayMaxTemp", 999.0f);
        o.put("yesterdayMinTemp", 999.0f);
        o.put("weatherText", s(qw, "text"));
        o.put("narrative", "");
        o.put("indexList", new JSONArray());
        o.put("lifeIndex", lifeIndex(qw, uvIndex));
        o.put("celestialInfo", celestial == null ? celestial(null, "Asia/Shanghai") : celestial);
        JSONObject air = new JSONObject();
        air.put("aqi", emptyAqi());
        air.put("pm10", emptyAqi());
        air.put("pm25", emptyAqi());
        o.put("airPollution", air);
        return o;
    }

    private static JSONObject forecastTime(long epochMs, JSONObject day, long nowMs, String tz) throws Exception {
        long rise = 0, set = 0, mrise = 0, mset = 0;
        if (day != null) {
            rise = msOfDate(s(day, "fxDate"), s(day, "sunrise"), tz);
            set = msOfDate(s(day, "fxDate"), s(day, "sunset"), tz);
            mrise = msOfDate(s(day, "fxDate"), s(day, "moonrise"), tz);
            mset = msOfDate(s(day, "fxDate"), s(day, "moonset"), tz);
        }
        JSONObject o = new JSONObject();
        o.put("epochTime", epochMs);
        o.put("timeZone", "+08:00");
        o.put("ianaTimeZone", tz);
        o.put("isDST", false);
        o.put("sunRiseTime", rise);
        o.put("sunSetTime", set);
        o.put("moonRiseTime", mrise);
        o.put("moonSetTime", mset);
        o.put("updateTime", nowMs);
        o.put("publishTime", epochMs);
        o.put("expireTime", 0L);
        o.put("isDayOrNight", 3);
        o.put("arcticNightType", 0);
        return o;
    }

    /**
     * 组装 WearDto JSON 字符串。
     *
     * @param nowResp QWeather now 响应
     * @param h24Resp QWeather 24h 响应
     * @param d7Resp  QWeather 7d 响应
     */
    public static String buildWearDtoJson(JSONObject nowResp, JSONObject h24Resp,
                                           JSONObject d7Resp, double lat, double lon,
                                           String name, String tz, String locationKey) throws Exception {
        JSONObject now = nowResp.getJSONObject("now");
        JSONArray hourly = h24Resp.getJSONArray("hourly");
        JSONArray daily = d7Resp.getJSONArray("daily");

        long nowMs = ms(nowResp.optString("updateTime", ""));
        JSONObject day0 = daily.getJSONObject(0);
        String fxLink = nowResp.optString("fxLink", "");

        // 当前观测
        JSONObject currentCond = condition(now,
                Float.parseFloat(day0.optString("tempMax")),
                Float.parseFloat(day0.optString("tempMin")),
                celestial(day0, tz), i(day0, "uvIndex", 0));
        JSONObject current = new JSONObject();
        current.put("condition", currentCond);
        current.put("time", forecastTime(ms(now.optString("obsTime", "")), day0, nowMs, tz));
        current.put("webUrl", fxLink);

        // 逐小时
        JSONArray hourlyObs = new JSONArray();
        for (int k = 0; k < hourly.length(); k++) {
            JSONObject h = hourly.getJSONObject(k);
            JSONObject cond = condition(h, null, null, null, 0);
            JSONObject obs = new JSONObject();
            obs.put("condition", cond);
            obs.put("time", forecastTime(ms(h.optString("fxTime", "")), null, nowMs, tz));
            obs.put("webUrl", fxLink);
            hourlyObs.put(obs);
        }

        // 逐日
        JSONArray dailyObs = new JSONArray();
        for (int k = 0; k < daily.length(); k++) {
            JSONObject d = daily.getJSONObject(k);
            JSONObject dayQw = new JSONObject();
            dayQw.put("temp", d.optString("tempMax"));
            dayQw.put("icon", d.optString("iconDay"));
            dayQw.put("text", d.optString("textDay"));
            dayQw.put("windSpeed", d.optString("windSpeedDay"));
            dayQw.put("windDir", d.optString("windDirDay"));
            dayQw.put("humidity", d.optString("humidity"));
            dayQw.put("pressure", d.optString("pressure"));
            dayQw.put("vis", d.optString("vis"));
            dayQw.put("precip", d.optString("precip"));

            JSONObject nightQw = new JSONObject();
            nightQw.put("temp", d.optString("tempMin"));
            nightQw.put("icon", d.optString("iconNight"));
            nightQw.put("text", d.optString("textNight"));
            nightQw.put("windSpeed", d.optString("windSpeedNight"));
            nightQw.put("windDir", d.optString("windDirNight"));
            nightQw.put("humidity", d.optString("humidity"));
            nightQw.put("pressure", d.optString("pressure"));
            nightQw.put("vis", d.optString("vis"));
            nightQw.put("precip", d.optString("precip"));

            JSONObject cel = celestial(d, tz);
            float tmax = Float.parseFloat(d.optString("tempMax"));
            float tmin = Float.parseFloat(d.optString("tempMin"));
            JSONObject dayCond = condition(dayQw, tmax, tmin, cel, i(d, "uvIndex", 0));
            JSONObject nightCond = condition(nightQw, tmax, tmin, cel, 0);

            JSONObject obs = new JSONObject();
            obs.put("dayCondition", dayCond);
            obs.put("nightCondition", nightCond);
            obs.put("time", forecastTime(ms(d.optString("fxDate", "") + "T12:00+08:00"), d, nowMs, tz));
            obs.put("webUrl", fxLink);
            dailyObs.put(obs);
        }

        JSONObject location = new JSONObject();
        location.put("priority", 0);
        if (locationKey == null || locationKey.isEmpty()) {
            throw new IllegalArgumentException("locationKey required");
        }
        location.put("key", locationKey);
        location.put("id", "");
        location.put("latitude", String.valueOf(lat));
        location.put("longitude", String.valueOf(lon));
        location.put("cityName", name);
        location.put("stateName", "");
        location.put("stateCode", "");
        location.put("countryName", "中国");
        location.put("oldKey", "");
        location.put("isDisputedArea", false);
        location.put("countryCode", "CN");
        location.put("postalCode", "");
        location.put("updateTime", nowMs);
        location.put("shortAddress", "");
        location.put("label", "");
        location.put("labelType", "");

        JSONObject weather = new JSONObject();
        weather.put("location", location);
        weather.put("currentObservation", current);
        weather.put("hasIdx", "1");
        weather.put("providerName", "TWC");
        weather.put("hourlyObservations", hourlyObs);
        weather.put("dailyObservations", dailyObs);
        weather.put("insightContentDtos", new JSONArray());
        weather.put("alerts", new JSONArray());
        JSONObject forecastChange = new JSONObject();
        forecastChange.put("uuid", "");
        forecastChange.put("code", 0);
        forecastChange.put("title", "");
        forecastChange.put("description", "");
        forecastChange.put("expireTime", 0L);
        weather.put("forecastChange", forecastChange);

        JSONObject wearDto = new JSONObject();
        wearDto.put("weathers", new JSONArray().put(weather));
        wearDto.put("settings", JSONObject.NULL);
        wearDto.put("profile", JSONObject.NULL);
        wearDto.put("timeStamp", nowMs);
        return wearDto.toString();
    }

    /**
     * [MOD] mod.8：多城市 WearDto。
     *
     * 逐城市复用单城市组装（保证字段映射只维护一份），再合并为一个 weathers 数组。
     * 官方落库链按整表保存，所以添加城市时必须提交完整城市列表，不能只提交新增城市。
     *
     * @param items       已成功取数的城市（至少 1 个）
     * @param favoriteKey 当前收藏城市 key；仅用于 location 顺序/UI 选择，不改变官方 profile
     */
    public static String buildWearDtoJson(java.util.List<CityWeather> items,
                                           String favoriteKey) throws Exception {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("empty city list");
        }
        JSONArray weathers = new JSONArray();
        long timeStamp = 0L;
        for (int idx = 0; idx < items.size(); idx++) {
            CityWeather item = items.get(idx);
            if (item == null || item.city == null) {
                continue;
            }
            String one = buildWearDtoJson(item.now, item.h24, item.d7,
                    item.city.lat, item.city.lon, item.city.name, item.city.tz, item.city.key);
            JSONObject oneDto = new JSONObject(one);
            timeStamp = Math.max(timeStamp, oneDto.optLong("timeStamp", 0L));
            JSONObject weather = oneDto.getJSONArray("weathers").getJSONObject(0);
            JSONObject location = weather.getJSONObject("location");
            location.put("priority", idx);
            location.put("id", item.city.id);
            location.put("stateName", item.city.adm1);
            location.put("shortAddress", item.city.subtitle());
            // 收藏城市优先；官方主页面/详情页从 SettingsRepo 的 favoriteLocation 取当前城市。
            if (favoriteKey != null && favoriteKey.equals(item.city.key)) {
                location.put("priority", -1);
            }
            weathers.put(weather);
        }
        if (weathers.length() == 0) {
            throw new IllegalArgumentException("no valid weather");
        }
        JSONObject wearDto = new JSONObject();
        wearDto.put("weathers", weathers);
        wearDto.put("settings", JSONObject.NULL);
        wearDto.put("profile", JSONObject.NULL);
        wearDto.put("timeStamp", timeStamp > 0 ? timeStamp : System.currentTimeMillis());
        return wearDto.toString();
    }
}
