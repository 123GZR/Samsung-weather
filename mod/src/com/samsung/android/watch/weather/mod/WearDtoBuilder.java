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

    /** 一个城市的原始接口响应；由 ModUpdater 在后台取数后传入。 */
    public static final class CityWeather {
        public final CityData city;
        public final JSONObject now;
        public final JSONObject h24;
        public final JSONObject d7;
        /** [MOD] mod.15：v1 空气质量响应；拉取失败为 null（indexList 省略 16/17/26）。 */
        public final JSONObject air;
        /** [MOD] mod.15：v1 预警响应；拉取失败为 null（alerts 写空数组）。 */
        public final JSONObject alert;

        /** 兼容旧调用：无空气/预警数据。 */
        public CityWeather(CityData city, JSONObject now, JSONObject h24, JSONObject d7) {
            this(city, now, h24, d7, null, null);
        }

        /** [MOD] mod.15：6 参构造，air/alert 可空。 */
        public CityWeather(CityData city, JSONObject now, JSONObject h24, JSONObject d7,
                           JSONObject air, JSONObject alert) {
            this.city = city;
            this.now = now;
            this.h24 = h24;
            this.d7 = d7;
            this.air = air;
            this.alert = alert;
        }
    }

    // ---- [MOD] mod.15：详情页生活指数 / 空气 type（逆向 §6.1） ----
    private static final int TYPE_UV = 1;
    private static final int TYPE_HUMIDITY = 27;
    private static final int TYPE_WIND = 18;
    private static final int TYPE_DEW = 59;
    private static final int TYPE_PRESSURE = 58;
    private static final int TYPE_VISIBILITY = 24;
    private static final int TYPE_AQI = 26;
    private static final int TYPE_PM10 = 16;
    private static final int TYPE_PM25 = 17;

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

    /**
     * [MOD] mod.15：解析字符串数字；字段缺失/空串/JSON null/解析失败均返回 null，
     * 由调用方决定「省略该 index」而不是写 0（0 是合法观测值，不能冒充缺失）。
     */
    private static Float fOrNull(JSONObject o, String key) {
        if (o == null) return null;
        return parseFloatOrNull(o.optString(key, ""));
    }

    private static Float parseFloatOrNull(String v) {
        if (v == null || v.isEmpty()) return null;
        try {
            return Float.parseFloat(v.trim());
        } catch (NumberFormatException e) {
            return null;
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

    /**
     * [MOD] mod.15：生活指数/空气条目通用构造（与 mod.12 日月条目的 {@link #index(int, String, long)}
     * 分开，避免改动既有 13/14/55/56/57 语义）。11 个字段全部显式给非空值，
     * 字符串缺省 ""、数值给 0/0f，绝不用 JSONObject.NULL（见 IndexJsonAdapter）。
     *
     * @param value       观测值（float；UV/湿度/能见度/气压/露点/风速/AQI/浓度）
     * @param level       整数等级（UV/湿度等不读 level 的条目传 0）
     * @param levelText   等级文案或风罗盘码；null 归一为 ""
     * @param description 辅助描述（如风中文风向、空气健康提示）；null 归一为 ""
     * @param unit        单位字符串（PM 为 "µg/m3"，其余 ""）；null 归一为 ""
     */
    private static JSONObject indexValue(int type, float value, int level, String levelText,
                                         String description, String unit) throws Exception {
        JSONObject o = new JSONObject();
        o.put("type", type);
        o.put("category", 2);
        o.put("level", level);
        o.put("levelText", levelText == null ? "" : levelText);
        o.put("value", value);
        o.put("priority", 0);
        o.put("webUrl", "");
        o.put("unit", unit == null ? "" : unit);
        o.put("unitType", 0);
        o.put("extra", 0);
        o.put("description", description == null ? "" : description);
        return o;
    }

    /** [MOD] mod.15：UV 中文等级（GetTwcUV 会按 value 自算 level，levelText 仅供 levelPhrase 展示）。 */
    private static String uvLevelText(float uv) {
        if (uv <= 2) return "弱";
        if (uv <= 5) return "中等";
        if (uv <= 7) return "强";
        if (uv <= 10) return "很强";
        return "极强";
    }

    /** [MOD] mod.15：角度四舍五入到 16 方位（N/NNE/.../NNW）。 */
    private static String compass16(double deg) {
        String[] names = {
                "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
                "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
        };
        double normalized = ((deg % 360) + 360) % 360;
        int idx = (int) Math.round(normalized / 22.5) % 16;
        return names[idx];
    }

    /** [MOD] mod.15：中文风向 → 8 方位罗盘码；无风/无法识别返回 ""（无风由调用方先判 NO）。 */
    private static String windDirTo8(String dir) {
        if (dir == null || dir.isEmpty()) {
            return "";
        }
        // 两字方位必须先于单字判断，否则「东南」会被「东」抢先匹配。
        String[][] twoChar = {
                {"东北", "NE"}, {"东南", "SE"}, {"西北", "NW"}, {"西南", "SW"}
        };
        for (String[] pair : twoChar) {
            if (dir.contains(pair[0])) {
                return pair[1];
            }
        }
        String[][] oneChar = {
                {"北", "N"}, {"东", "E"}, {"南", "S"}, {"西", "W"}
        };
        for (String[] pair : oneChar) {
            if (dir.contains(pair[0])) {
                return pair[1];
            }
        }
        return "";
    }

    /**
     * [MOD] mod.15：风罗盘码。风速 0 或中文风向含「无风」→ NO；
     * 否则优先 wind360 十六方位，缺失时用 windDir 映射八方位；都无法解析给 ""。
     */
    private static String windCode(Float speed, String wind360, String windDir) {
        boolean calm = (speed != null && speed == 0f)
                || (windDir != null && windDir.contains("无风"));
        if (calm) {
            return "NO";
        }
        Float deg = parseFloatOrNull(wind360);
        if (deg != null) {
            return compass16(deg);
        }
        return windDirTo8(windDir);
    }

    /** [MOD] mod.15：HJ 633-2012 空气质量分指数 → 1..6 等级。 */
    private static int hjLevel(float aqi) {
        if (aqi <= 50) return 1;
        if (aqi <= 100) return 2;
        if (aqi <= 150) return 3;
        if (aqi <= 200) return 4;
        if (aqi <= 300) return 5;
        return 6;
    }

    /** [MOD] mod.15：HJ 633-2012 等级中文文案。 */
    private static String hjCategory(int level) {
        switch (level) {
            case 1: return "优";
            case 2: return "良";
            case 3: return "轻度污染";
            case 4: return "中度污染";
            case 5: return "重度污染";
            default: return "严重污染";
        }
    }

    /** [MOD] mod.15：在 JSONArray 中按 code 找对象（indexes/pollutants/subIndexes 通用）。 */
    private static JSONObject findByCode(JSONArray arr, String code) {
        if (arr == null || code == null) {
            return null;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && code.equals(o.optString("code", ""))) {
                return o;
            }
        }
        return null;
    }

    /** [MOD] mod.15：cn-mee 健康提示；缺失/空给 ""。 */
    private static String healthEffect(JSONObject mee) {
        if (mee == null) {
            return "";
        }
        JSONObject health = mee.optJSONObject("health");
        return health == null ? "" : s(health, "effect");
    }

    /**
     * [MOD] mod.15：当前观测生活指数列表（type 1/27/24/58/59/18）。
     * 字段缺失/解析失败的条目直接省略（0 是合法值，不能当缺失占位）。
     * UV 仅取 7d day0.uvIndex；now 无该字段。
     */
    private static JSONArray lifeIndexList(JSONObject now, JSONObject day0) throws Exception {
        JSONArray list = new JSONArray();

        Float uv = fOrNull(day0, "uvIndex");
        if (uv != null && uv >= 0f) {
            list.put(indexValue(TYPE_UV, uv, 0, uvLevelText(uv), "", ""));
        }

        Float humidity = fOrNull(now, "humidity");
        if (humidity != null) {
            list.put(indexValue(TYPE_HUMIDITY, humidity, 0, "", "", ""));
        }

        Float visibility = fOrNull(now, "vis");
        if (visibility != null) {
            list.put(indexValue(TYPE_VISIBILITY, visibility, 0, "", "", ""));
        }

        Float pressure = fOrNull(now, "pressure");
        if (pressure != null) {
            list.put(indexValue(TYPE_PRESSURE, pressure, 0, "", "", ""));
        }

        Float dew = fOrNull(now, "dew");
        if (dew != null) {
            list.put(indexValue(TYPE_DEW, dew, 0, "", "", ""));
        }

        Float windSpeed = fOrNull(now, "windSpeed");
        if (windSpeed != null) {
            String windDir = s(now, "windDir");
            String code = windCode(windSpeed, s(now, "wind360"), windDir);
            // description 放中文风向（如「东南风」），TWC 路径仅作辅助展示。
            list.put(indexValue(TYPE_WIND, windSpeed, 0, code, windDir, ""));
        }

        return list;
    }

    /**
     * [MOD] mod.15：空气指数列表（type 26 AQI / 16 PM10 / 17 PM2.5）。
     * 仅当 air 非空且解析到 cn-mee 主指数时追加；否则三条全部省略，
     * 禁止 value=0/level=0 占位（0 是合法 AQI/浓度）。
     * PM 的等级由其 subIndexes[code=cn-mee].aqi 按 HJ 阈值推导。
     */
    private static JSONArray airIndexList(JSONObject air) throws Exception {
        JSONArray list = new JSONArray();
        if (air == null) {
            return list;
        }
        JSONObject mee = findByCode(air.optJSONArray("indexes"), "cn-mee");
        if (mee == null) {
            return list;
        }

        Float aqi = fOrNull(mee, "aqi");
        if (aqi != null) {
            int level = parseAqiLevel(mee.optString("level", ""), aqi);
            String category = s(mee, "category");
            list.put(indexValue(TYPE_AQI, aqi, level, category, healthEffect(mee), ""));
        }

        appendPmIndex(list, air, "pm10", TYPE_PM10);
        appendPmIndex(list, air, "pm2p5", TYPE_PM25);
        return list;
    }

    /** AQI 等级：优先服务端字符串 level（1..6），非法/缺失时按 aqi 国标阈值推导。 */
    private static int parseAqiLevel(String levelText, float aqi) {
        if (levelText != null && !levelText.trim().isEmpty()) {
            try {
                int v = Integer.parseInt(levelText.trim());
                if (v >= 1 && v <= 6) {
                    return v;
                }
            } catch (NumberFormatException ignored) {
                // 落到阈值推导
            }
        }
        return hjLevel(aqi);
    }

    private static void appendPmIndex(JSONArray list, JSONObject air,
                                       String pollutantCode, int type) throws Exception {
        JSONObject pollutant = findByCode(air.optJSONArray("pollutants"), pollutantCode);
        if (pollutant == null) {
            return;
        }
        JSONObject concentration = pollutant.optJSONObject("concentration");
        Float value = concentration == null ? null : fOrNull(concentration, "value");
        if (value == null) {
            return;
        }
        JSONObject sub = findByCode(pollutant.optJSONArray("subIndexes"), "cn-mee");
        if (sub == null) {
            return;
        }
        Float subAqi = fOrNull(sub, "aqi");
        if (subAqi == null) {
            return;
        }
        int level = hjLevel(subAqi);
        list.put(indexValue(type, value, level, hjCategory(level), "", "µg/m3"));
    }

    /**
     * [MOD] mod.15：weather.alerts 映射（逆向 §8.2）。
     * warning 响应缺失/alerts 缺失/空数组均写 []；每条 9 键全非空、类型正确，
     * 不写 JSONObject.NULL。
     */
    private static JSONArray alertList(JSONObject warning) throws Exception {
        JSONArray out = new JSONArray();
        if (warning == null) {
            return out;
        }
        JSONArray alerts = warning.optJSONArray("alerts");
        if (alerts == null) {
            return out;
        }
        for (int i = 0; i < alerts.length(); i++) {
            JSONObject a = alerts.optJSONObject(i);
            if (a == null) {
                continue;
            }
            JSONObject eventType = a.optJSONObject("eventType");
            String eventCode = eventType == null ? "" : s(eventType, "code");
            String eventName = eventType == null ? "" : s(eventType, "name");

            String id = s(a, "id");
            String issuedTime = s(a, "issuedTime");
            // detailKey：id 缺失时用 eventType.code + issuedTime 兜底。
            String detailKey = !id.isEmpty() ? id : (eventCode + issuedTime);

            String description = s(a, "description");
            if (description.isEmpty()) {
                description = s(a, "headline");
            }

            long expireTime = ms(s(a, "expireTime"));
            int severityCode = severityCode(a);

            JSONObject o = new JSONObject();
            o.put("detailKey", detailKey);
            o.put("eventDescription", description);
            o.put("severityCode", severityCode);
            o.put("expireTime", expireTime);
            o.put("issueTime", issuedTime);
            o.put("issueTimeZone", "UTC");
            o.put("linkURL", "");
            o.put("phenomena", eventName);
            o.put("significance", s(a, "severity"));
            out.put(o);
        }
        return out;
    }

    /**
     * severity 字符串映射：unknown=0/minor=1/moderate=2/severe=3/extreme=4；
     * severity 缺失或无法识别时，按 color.code 兜底
     * blue=1/yellow=2/orange=3/red=4；都没有给 0。
     */
    private static int severityCode(JSONObject a) {
        String severity = s(a, "severity");
        if (!severity.isEmpty()) {
            switch (severity) {
                case "unknown":
                    return 0;
                case "minor":
                    return 1;
                case "moderate":
                    return 2;
                case "severe":
                    return 3;
                case "extreme":
                    return 4;
                default:
                    // 未识别的非空 severity：落到 color 兜底。
                    break;
            }
        }
        JSONObject color = a.optJSONObject("color");
        String colorCode = color == null ? "" : s(color, "code");
        switch (colorCode) {
            case "blue":
                return 1;
            case "yellow":
                return 2;
            case "orange":
                return 3;
            case "red":
                return 4;
            default:
                return 0;
        }
    }

    // ---- [MOD] mod.16：AI 洞察（insightType=28）离线确定性文案 ----
    //
    // 契约（docs/logs/mod16-reverse.md §2.1/§2.4）：
    //   - insightContentDtos 挂在每个 WearWeatherDto（weather JSON）上，不在 WearDto 顶层；
    //   - 13 键：2 int（insightType/order）、4 boolean（showNotification/showWidget/
    //     showDetail/showDefault）、7 String（title/content/shortContent/defaultContent/
    //     url/timeDescription/additionalInfoJson）；String 缺省给 ""，严禁 JSONObject.NULL；
    //   - showDetail=true 才会在详情页卡片出现；28 型 additionalInfoJson 固定 ""。
    private static final int INSIGHT_TYPE_AI = 28;

    /**
     * 每个城市生成 1 条 28 型洞察；仅当 now 与 day0 都完全缺失时返回空数组（alerts 为空）。
     * 文案按 §2.4.3 优先级：预警 → 雨雪雷 → UV → 空气 → 温差 → 大风 → 兜底。
     */
    private static JSONArray insightContentList(JSONObject now, JSONObject day0,
                                                JSONObject air, JSONObject alert) throws Exception {
        JSONArray out = new JSONArray();
        int alertCount = 0;
        if (alert != null) {
            JSONArray alerts = alert.optJSONArray("alerts");
            if (alerts != null) {
                alertCount = alerts.length();
            }
        }
        // 仅当 now 与 day0 都完全缺失且无预警时不生成该条；有预警仍出「天气提醒」。
        if (now == null && day0 == null && alertCount == 0) {
            return out;
        }
        JSONObject insight = aiInsight(now, day0, air, alert);
        if (insight != null) {
            out.put(insight);
        }
        return out;
    }

    /** 组装单条洞察；文案全空兜底都失败时返回 null（不写空串条目）。 */
    private static JSONObject aiInsight(JSONObject now, JSONObject day0,
                                       JSONObject air, JSONObject alert) throws Exception {
        int alertCount = 0;
        if (alert != null) {
            JSONArray alerts = alert.optJSONArray("alerts");
            if (alerts != null) {
                alertCount = alerts.length();
            }
        }

        String nowText = s(now, "text");
        String dayText = s(day0, "textDay");
        String text = !nowText.isEmpty() ? nowText : dayText;
        String temp = s(now, "temp");
        String feelsLike = s(now, "feelsLike");
        String windDir = s(now, "windDir");
        Float windSpeed = fOrNull(now, "windSpeed");
        int windScale = i(now, "windScale", 0);
        Float tmax = fOrNull(day0, "tempMax");
        Float tmin = fOrNull(day0, "tempMin");
        Float uv = fOrNull(day0, "uvIndex");
        JSONObject mee = air == null ? null : findByCode(air.optJSONArray("indexes"), "cn-mee");
        Float aqi = mee == null ? null : fOrNull(mee, "aqi");
        String category = mee == null ? "" : s(mee, "category");
        String effect = mee == null ? "" : healthEffect(mee);

        String title;
        String content;

        if (alertCount > 0) {
            // 1. 预警优先
            title = "天气提醒";
            content = "当前有 " + alertCount + " 条预警，请留意天气变化。";
        } else if (containsAny(text, "雨", "雪", "雷")) {
            // 2. 雨 / 雪 / 雷
            title = "出行留意";
            StringBuilder sb = new StringBuilder();
            appendClause(sb, text);
            appendClause(sb, windClause(windDir, windSpeed));
            sb.append("出门记得带好雨具。");
            content = sb.toString();
        } else if (uv != null && uv >= 6f) {
            // 3. 紫外线强
            title = "紫外线强";
            content = "今日紫外线较强（" + num(uv) + "），外出注意防晒。";
        } else if (aqi != null && (aqi >= 100f
                || (!category.isEmpty() && !category.equals("优") && !category.equals("良")))) {
            // 4. 空气质量差
            title = "空气质量";
            StringBuilder sb = new StringBuilder();
            sb.append("当前空气");
            appendClause(sb, category);
            sb.append("（AQI ").append(num(aqi)).append("）");
            if (!effect.isEmpty()) {
                sb.append("，").append(truncate(effect, 24));
            }
            sb.append("。");
            content = sb.toString();
        } else if (tmax != null && tmin != null && tmax - tmin >= 10f) {
            // 5. 昼夜温差大
            title = "温差提醒";
            content = "今日 " + num(tmin) + "~" + num(tmax) + "℃，昼夜温差较大，注意增减衣物。";
        } else if ((windSpeed != null && windSpeed >= 20f) || windScale >= 5) {
            // 6. 大风
            title = "风力提醒";
            String wind = windClause(windDir, windSpeed);
            content = (wind.isEmpty() ? "风力较大" : wind + "，风力较大") + "，请注意防风。";
        } else {
            // 7. 兜底：观测要素逐句安全回落，全缺用平稳文案
            title = "今日天气";
            StringBuilder sb = new StringBuilder();
            boolean any = false;
            if (!text.isEmpty()) {
                sb.append(text);
                any = true;
            }
            if (!temp.isEmpty()) {
                sb.append(any ? "，" : "").append(temp).append("℃");
                any = true;
            }
            if (!feelsLike.isEmpty()) {
                sb.append(any ? "，" : "").append("体感 ").append(feelsLike).append("℃");
                any = true;
            }
            String wind = windClause(windDir, windSpeed);
            if (!wind.isEmpty()) {
                sb.append(any ? "，" : "").append(wind);
                any = true;
            }
            if (!any) {
                content = "天气平稳，出行前请留意最新预报。";
            } else {
                sb.append("。");
                content = sb.toString();
            }
        }

        title = clean(title);
        content = clean(content);
        if (title.isEmpty() || content.isEmpty()) {
            return null;
        }

        JSONObject o = new JSONObject();
        o.put("insightType", INSIGHT_TYPE_AI);
        o.put("order", 0);
        o.put("showNotification", false);
        o.put("showWidget", false);
        o.put("showDetail", true);
        o.put("showDefault", false);
        o.put("title", title);
        o.put("content", content);
        o.put("shortContent", "");
        o.put("defaultContent", "");
        o.put("url", "");
        o.put("timeDescription", "");
        o.put("additionalInfoJson", "");
        return o;
    }

    /** 文本是否包含任一关键词（空串返回 false）。 */
    private static boolean containsAny(String text, String... keys) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (String k : keys) {
            if (text.contains(k)) {
                return true;
            }
        }
        return false;
    }

    /** 风分句：「东南风 11」；缺风向/风速返回 ""。 */
    private static String windClause(String windDir, Float windSpeed) {
        if (windDir == null || windDir.isEmpty()) {
            return "";
        }
        if (windSpeed == null) {
            return windDir;
        }
        return windDir + " " + num(windSpeed);
    }

    /** 数值分句：整数化展示，避免「23.0℃」。 */
    private static String num(Float v) {
        if (v == null) {
            return "";
        }
        return String.valueOf(Math.round(v));
    }

    /** 追加分句：非空且 sb 非空时先补逗号。 */
    private static void appendClause(StringBuilder sb, String clause) {
        if (clause == null || clause.isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append("，");
        }
        sb.append(clause);
    }

    /** 截断长文案（按字符数，省略号收尾）。 */
    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    /** 清掉换行/制表/首尾空白；不允许出现未替换占位符。 */
    private static String clean(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\n", "").replace("\r", "").replace("\t", "").trim();
    }

    /** 把 src 数组的全部元素追加到 dst（保持 solar→life→air 顺序）。 */
    private static void appendAll(JSONArray dst, JSONArray src) throws Exception {
        if (src == null) {
            return;
        }
        for (int i = 0; i < src.length(); i++) {
            dst.put(src.get(i));
        }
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
        // [MOD] mod.15：旧 8 参签名保留，air/alert 缺省为 null（空气/预警条目省略或空数组）。
        return buildWearDtoJson(nowResp, h24Resp, d7Resp, lat, lon, name, tz, locationKey,
                null, null);
    }

    /**
     * [MOD] mod.15：可传 v1 空气 / 预警响应的重载。
     *
     * @param air    /airquality/v1/current 响应；null 或无 cn-mee 时省略 16/17/26
     * @param alert  /weatheralert/v1/current 响应；null/空时 alerts 写 []
     */
    public static String buildWearDtoJson(JSONObject nowResp, JSONObject h24Resp,
                                           JSONObject d7Resp, double lat, double lon,
                                           String name, String tz, String locationKey,
                                           JSONObject air, JSONObject alert) throws Exception {
        JSONObject now = nowResp.getJSONObject("now");
        JSONArray hourly = h24Resp.getJSONArray("hourly");
        JSONArray daily = d7Resp.getJSONArray("daily");

        long nowMs = ms(nowResp.optString("updateTime", ""));
        JSONObject day0 = daily.getJSONObject(0);
        String fxLink = nowResp.optString("fxLink", "");

        // 当前观测 indexList = 既有日月 5 条（13/14/55/56/57）+ 生活指数 6 条 + 空气 3 条。
        // 顺序固定：solar → life → air；13/14/55/56/57 语义与 mod.12 完全一致。
        JSONArray currentIndexes = solarIndexList(day0, tz);
        appendAll(currentIndexes, lifeIndexList(now, day0));
        appendAll(currentIndexes, airIndexList(air));

        // 当前观测
        JSONObject currentCond = condition(now,
                Float.parseFloat(day0.optString("tempMax")),
                Float.parseFloat(day0.optString("tempMin")),
                celestial(day0, tz), i(day0, "uvIndex", 0), currentIndexes);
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
        // [MOD] mod.16：28 型 AI 洞察，挂在每个 weather 对象上（逆向 §2.1）。
        weather.put("insightContentDtos", insightContentList(now, day0, air, alert));
        // [MOD] mod.15：预警来自 v1 weatheralert；缺失/空结果写 []，每条 9 键非空。
        weather.put("alerts", alertList(alert));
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
                    item.city.lat, item.city.lon, item.city.name, item.city.tz, item.city.key,
                    item.air, item.alert);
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
