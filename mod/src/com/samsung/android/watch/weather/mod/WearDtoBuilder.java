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

    // ---- [MOD] mod.12：QWeather icon → 官方 internalCode（已设备校准） ----
    //
    // 依据（反向推导，不是猜）：
    //   WeatherIconConverter.table: internalCode → 图标索引（reverse/jadx/.../domain/resource/WeatherIconConverter.java:23）
    //   AnimIconProvider.animation_white: 图标索引 → 动画资源（.../ui/common/resource/impl/AnimIconProvider.java:53）
    //   索引语义：0 sunny / 1 clear / 2 partly_cloud / 3 partly_cloud_night / 4 cloudy /
    //   5 fog / 6 rain / 7 shower / 8 partly_sunny_with_shower / 9 thunderstorm /
    //   10 partly_sunny_with_thunder / 11 light_snow / 12 partly_sunny_with_flurries /
    //   13 snow / 14 rain_and_snow / 15 ice / 16 hot / 17 cold / 18 wind /
    //   19 rain_and_thunder / 20 heavy_rain / 21 sand_storm / 22 hurricane /
    //   23 mostly_sunny / 24 mostly_clear / 25 mostly_cloudy / 26 mostly_cloudy_night /
    //   27 heavy_snow / 28 rain_and_sleet / 29 hail
    //
    // 真机反例（mod.11）：305/306 走 internalCode 10 → 索引 11 = white/light_snow.json，
    // 于是中雨显示雪花。mod.12 改为 4 → 索引 6 = white/rain.json。
    public static int mapInternal(int qwIcon) {
        switch (qwIcon) {
            // 晴 / 少云 / 多云 / 阴
            case 100: case 150: return 0;                       // sunny
            case 102: case 103: case 152: case 153: return 1;    // partly_cloud
            case 101: case 151: return 2;                        // cloudy
            case 104: return 25;                                 // mostly_cloudy（阴）
            // 雨
            case 305: case 306: case 309: case 399: return 4;    // rain（小雨/中雨/毛毛雨）
            case 300: case 301: return 5;                        // shower（阵雨）
            case 302: case 303: return 8;                        // thunderstorm（雷阵雨）
            case 304: return 27;                                 // hail（雷阵雨伴冰雹）
            case 307: case 308: case 310: case 311: case 312:
            case 314: case 315: case 316: case 317: case 318: return 21; // heavy_rain（大雨/暴雨）
            case 313: return 16;                                 // ice（冻雨）
            // 雪
            case 400: case 407: case 408: return 10;             // light_snow（小雪/阵雪/小到中雪）
            case 401: case 409: case 499: return 13;             // snow（中雪/中到大雪/雪）
            case 402: case 403: case 410: return 28;             // heavy_snow（大雪/暴雪/大到暴雪）
            case 404: case 405: return 15;                       // rain_and_snow（雨夹雪）
            case 406: return 26;                                 // rain_and_sleet（阵雨夹雪）
            // 雾 / 霾 / 沙尘
            case 500: case 501: case 509: case 510:
            case 514: case 515: return 3;                        // fog（雾/浓雾/大雾）
            case 502: case 511: case 512: case 513: return 3;    // 霾无独立图标，取雾
            case 503: case 504: case 507: case 508: return 22;   // sand_storm（扬沙/浮尘/沙尘暴）
            // 极值
            case 900: return 17;                                 // hot
            case 901: return 18;                                 // cold
            default: return -1;
        }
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

    /**
     * [MOD] mod.12：实时观测的 indexList（官方 DB → UI 的日月卡片只认这 5 条）。
     *
     * 依据：ConvertStorageToDisplay → DbToCelestialInfo.invoke（reverse/jadx/.../data/source/local/converter/sub/DbToCelestialInfo.java:50/62/149/161/172）
     * 只在 condition.indexList 里找到 type=13 才 setSunIndex、type=14 setSunset、55/56/57 才 setMoonIndex；
     * 找不到时 SunIndex 保持默认（epoch=0），详情页「24 小时日光」卡片判定 WHITE_NIGHT 后只画弧线。
     * 官方写法：new Index(13, 2, 0, "06:59", epochMs(float), 0, "", null, 0, 0, null)（ConvertCurrentSunIndex）。
     * 显示文案取 Index.levelText，所以日出/日落必须填 QWeather 原文 HH:mm。
     */
    private static JSONArray solarIndexList(JSONObject day0, String tz) throws Exception {
        JSONArray list = new JSONArray();
        if (day0 == null) {
            return list;
        }
        String fxDate = s(day0, "fxDate");
        list.put(index(13, s(day0, "sunrise"), msOfDate(fxDate, s(day0, "sunrise"), tz)));
        list.put(index(14, s(day0, "sunset"), msOfDate(fxDate, s(day0, "sunset"), tz)));
        list.put(index(55, s(day0, "moonrise"), msOfDate(fxDate, s(day0, "moonrise"), tz)));
        list.put(index(56, s(day0, "moonset"), msOfDate(fxDate, s(day0, "moonset"), tz)));
        int moonLevel = 8;
        try {
            int raw = Integer.parseInt(s(day0, "moonPhaseIcon"));
            int mapped = raw - 799;
            if (mapped >= 1 && mapped <= 8) {
                moonLevel = mapped;
            }
        } catch (NumberFormatException ignored) {
            // 800-807 之外的码值按满月后的残月兜底（与官方默认一致）
        }
        JSONObject phase = index(57, s(day0, "moonPhase"), -1L);
        phase.put("level", moonLevel);
        phase.put("value", -1.0f);   // 月光率未知：官方 getPhaseProgress 走码值兜底
        list.put(phase);
        return list;
    }

    /**
     * Index JSON：字段名与取值类型严格对齐 IndexJsonAdapter
     * （type/category/level/levelText/value/priority/webUrl/unit/unitType/extra/description）。
     *
     * [MOD] mod.14：官方 adapter 这 11 个字段**全部非空**——`levelText / webUrl / unit / description`
     * 用不带 `nullSafe()` 的 String adapter，遇到 JSON null 会抛
     * `JsonDataException: unit cannot be null`；`WearConverterKt.toWearDto` 会把异常吞掉并返回
     * **空 weathers 的 WearDto**，于是 `ModUpdater.refreshCities` 走 `empty weathers, abort round`，
     * AddCityActivity 再把它显示成「连不上网络」。所以这里绝不能用 JSONObject.NULL，缺值一律给 ""。
     */
    private static JSONObject index(int type, String levelText, long epochMs) throws Exception {
        JSONObject o = new JSONObject();
        o.put("type", type);
        o.put("category", 2);
        o.put("level", 0);
        o.put("levelText", levelText == null ? "" : levelText);
        o.put("value", epochMs <= 0 ? 0.0f : (float) epochMs);
        o.put("priority", 0);
        o.put("webUrl", "");
        o.put("unit", "");
        o.put("unitType", 0);
        o.put("extra", 0);
        o.put("description", "");
        return o;
    }

    private static JSONObject condition(JSONObject qw, Float tmax, Float tmin,
                                        JSONObject celestial, int uvIndex,
                                        JSONArray indexList) throws Exception {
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
        o.put("indexList", indexList == null ? new JSONArray() : indexList);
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
                celestial(day0, tz), i(day0, "uvIndex", 0), solarIndexList(day0, tz));
        JSONObject current = new JSONObject();
        current.put("condition", currentCond);
        current.put("time", forecastTime(ms(now.optString("obsTime", "")), day0, nowMs, tz));
        current.put("webUrl", fxLink);

        // 逐小时
        JSONArray hourlyObs = new JSONArray();
        for (int k = 0; k < hourly.length(); k++) {
            JSONObject h = hourly.getJSONObject(k);
            JSONObject cond = condition(h, null, null, null, 0, null);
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
            JSONObject dayCond = condition(dayQw, tmax, tmin, cel, i(d, "uvIndex", 0), null);
            JSONObject nightCond = condition(nightQw, tmax, tmin, cel, 0, null);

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
