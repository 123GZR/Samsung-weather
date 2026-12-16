package com.samsung.android.watch.weather.mod;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPOutputStream;

/**
 * 主流程（docs/design.md §3 / §11）：
 *   读取 CityStore → 逐城市取数 → 多城市 WearDto → 官方落库链
 *   → 更新收藏城市 → 刷新 Complication/Provider。
 *
 * [MOD] mod.8：城市清单来自用户添加，APK 不预置任何城市；为空时整轮跳过。
 */
public final class ModUpdater {
    private static final String TAG = ModConfig.TAG;
    private static final String MIGRATION_PREFS = "weather_mod_migration";
    private static final String MIGRATION_MOD8 = "mod8_legacy_cleanup_done";
    private static final String[] LEGACY_KEYS = {
            "cityId:101280805", WearDtoBuilder.KEY_REPRESENT_LOCATION
    };

    public static final int ADD_OK = 0;
    public static final int ADD_DUPLICATE = 1;
    public static final int ADD_FAILED = 2;

    private static final String[] COMPLICATION_SERVICES = {
            "com.samsung.android.watch.weather.complication.WeatherComplicationService",
            "com.samsung.android.watch.weather.complication.PrecipitationComplicationService",
            "com.samsung.android.watch.weather.complication.FeelsLikeTempComplicationService",
            "com.samsung.android.watch.weather.complication.SunriseSunsetComplicationService",
            "com.samsung.android.watch.weather.complication.UvIndexComplicationService",
    };

    private static final String[] PROVIDER_AUTHORITIES = {
            "com.samsung.android.watch.weather.provider",
            "com.samsung.android.watch.weather.provider.level.dangerous",
            "com.samsung.android.watch.weather.provider.level.system",
    };

    private static final String[] PROVIDER_PATHS = {
            "weatherinfo", "weatherinfo_hour", "weatherinfo_daily", "settings",
    };

    private ModUpdater() {
    }

    /** [MOD] mod.13：前台手动刷新的重入闸门与节流戳。 */
    private static final AtomicBoolean sRefreshBusy = new AtomicBoolean(false);
    private static volatile long sLastRefreshRequestAt = 0L;
    private static final long REFRESH_MIN_GAP_MS = 30_000L;

    /**
     * [MOD] mod.13：前台手动刷新入口。
     *
     * 详情页「已更新 HH:mm ⟳」按钮走 {@code DetailFragment.startRefreshScenario} →
     * {@code StartForegroundRefreshImpl.invoke(RefreshParam)} → 官方 ForegroundRefreshWorker，
     * 整条链只向三星远端取数，永远不碰 ModUpdater，所以点了按钮和风数据不会更新
     * （必须删城市重加走 addCity 才拉新数据）。smali 侧
     * （scripts/mod/patch-foreground-refresh.py）在该 invoke 入口调用本方法补一次和风取数，
     * 官方 worker 流程保持不动，详情页 spinner 仍由 StatusRepo 的 REFRESH 状态收尾。
     *
     * 约束：不阻塞调用线程；{@link AtomicBoolean} 防重入 + 30s 节流，避免连点导致多轮并发取数。
     */
    public static void requestRefresh(Context context, String source) {
        if (context == null) {
            return;
        }
        final Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        final String src = (source == null || source.isEmpty()) ? "unknown" : source;
        final long now = System.currentTimeMillis();
        synchronized (ModUpdater.class) {
            if (now - sLastRefreshRequestAt < REFRESH_MIN_GAP_MS) {
                Log.d(TAG, "mod refresh: source=" + src + " throttled ("
                        + (now - sLastRefreshRequestAt) + "ms < " + REFRESH_MIN_GAP_MS + "ms)");
                return;
            }
            sLastRefreshRequestAt = now;
        }
        if (!sRefreshBusy.compareAndSet(false, true)) {
            Log.d(TAG, "mod refresh: source=" + src + " skipped (previous round still running)");
            return;
        }
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                long start = System.currentTimeMillis();
                Log.d(TAG, "mod refresh: source=" + src + " start");
                try {
                    ModUpdater.run(appCtx);
                } catch (Throwable t) {
                    Log.d(TAG, "mod refresh: source=" + src + " failed: " + describe(t));
                } finally {
                    sRefreshBusy.set(false);
                    Log.d(TAG, "mod refresh: source=" + src + " done in "
                            + (System.currentTimeMillis() - start) + "ms");
                }
            }
        }, "mod-refresh-" + src);
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        try {
            worker.start();
        } catch (Throwable t) {
            sRefreshBusy.set(false);
            Log.d(TAG, "mod refresh: source=" + src + " spawn failed: " + describe(t));
        }
    }

    public static void run(Context context) {
        Context appCtx = context.getApplicationContext();
        try {
            migrateLegacyOnce(appCtx);
            List<CityData> cities = CityStore.load(appCtx);
            if (cities.isEmpty()) {
                Log.d(TAG, "no user city, skip network round (mod.8 no preset)");
                return;
            }
            refreshCities(appCtx, cities);
        } catch (Throwable t) {
            Log.d(TAG, "mod updater failed: " + describe(t));
        } finally {
            ModScheduler.ensure(appCtx);
        }
    }

    /**
     * 用户在城市页点选搜索结果/GPS 后调用（后台线程）。
     * 先把新城市写入 CityStore，再按完整清单取数落库；失败回滚新城市。
     */
    public static int addCity(Context context, CityData city) {
        Context appCtx = context.getApplicationContext();
        if (city == null || city.key == null || city.key.isEmpty()) {
            return ADD_FAILED;
        }
        try {
            List<CityData> cities = CityStore.load(appCtx);
            if (CityStore.contains(cities, city.key)) {
                return ADD_DUPLICATE;
            }
            cities.add(0, city);
            if (!CityStore.save(appCtx, cities)) {
                return ADD_FAILED;
            }
            if (!refreshCities(appCtx, cities)) {
                CityStore.remove(appCtx, city.key);
                return ADD_FAILED;
            }
            return ADD_OK;
        } catch (Throwable t) {
            Log.d(TAG, "add city failed: " + describe(t));
            CityStore.remove(appCtx, city.key);
            return ADD_FAILED;
        }
    }

    /**
     * 删除用户城市：只做本地数据库 + CityStore + 收藏设置更新，不联网。
     */
    public static boolean deleteCity(Context context, String key) {
        Context appCtx = context.getApplicationContext();
        if (key == null || key.isEmpty()) {
            return false;
        }
        try {
            if (!deleteDaoKey(appCtx, key)) {
                return false;
            }
            List<CityData> cities = CityStore.load(appCtx);
            CityStore.remove(appCtx, key);
            cities = CityStore.load(appCtx);

            String favorite = getFavorite(appCtx);
            if (favorite == null || favorite.isEmpty() || favorite.equals(key)
                    || !CityStore.contains(cities, favorite)) {
                setFavorite(appCtx, cities.isEmpty() ? "" : cities.get(0).key);
            }
            if (cities.isEmpty()) {
                // 旧版代表地点行若还在，一并清理，保证回到官方空态。
                deleteDaoKey(appCtx, WearDtoBuilder.KEY_REPRESENT_LOCATION);
            }
            refreshComplications(appCtx);
            notifyProviders(appCtx);
            Log.d(TAG, "deleted city key=" + key + " remaining=" + cities.size());
            return true;
        } catch (Throwable t) {
            Log.d(TAG, "delete city failed: " + describe(t));
            return false;
        }
    }

    /** 全量刷新所有已添加城市；返回是否至少一个城市成功落库。 */
    private static boolean refreshCities(Context appCtx, List<CityData> cities) {
        if (cities == null || cities.isEmpty()) {
            return false;
        }
        ModConfig cfg = ModConfig.load(appCtx);
        QWeatherClient client = new QWeatherClient(cfg);
        List<WearDtoBuilder.CityWeather> items = new ArrayList<>();
        for (CityData city : cities) {
            try {
                Map<String, JSONObject> raw = client.fetchAll(city);
                // [MOD] mod.15：空气/预警为尽力拉取，失败仅记日志并传 null，
                // 不影响核心三接口成功的整轮落库（空气失败时 indexList 省略 16/17/26）。
                JSONObject air = null;
                JSONObject alert = null;
                try {
                    air = client.fetchAir(city);
                } catch (Throwable t) {
                    Log.d(TAG, "air fetch failed city=" + city.name + " " + t);
                }
                try {
                    alert = client.fetchAlert(city);
                } catch (Throwable t) {
                    Log.d(TAG, "alert fetch failed city=" + city.name + " " + t);
                }
                items.add(new WearDtoBuilder.CityWeather(city,
                        raw.get("now"), raw.get("24h"), raw.get("7d"), air, alert));
            } catch (Throwable t) {
                Log.d(TAG, "fetch failed city=" + city.name + " " + t);
            }
        }
        if (items.isEmpty()) {
            Log.d(TAG, "all city fetch failed, keep cached data");
            return false;
        }

        String favorite = getFavorite(appCtx);
        if (favorite == null || favorite.isEmpty()
                || !CityStore.contains(cities, favorite)) {
            favorite = items.get(0).city.key;
        }

        try {
            String json = WearDtoBuilder.buildWearDtoJson(items, favorite);
            byte[] gz = gzip(json.getBytes("UTF-8"));

            Object wearDto = parseWearDto(gz);
            if (wearDto == null) {
                Log.d(TAG, "toWearDto returned null, abort round");
                return false;
            }
            List<?> weathers = getWeathers(wearDto);
            if (weathers == null || weathers.isEmpty()) {
                Log.d(TAG, "empty weathers, abort round");
                return false;
            }

            saveToRepository(wearDto, weathers);
            setFavorite(appCtx, favorite);

            final Object savedDto = wearDto;
            final List<?> savedWeathers = weathers;
            final int weatherCount = weathers.size();
            final String firstKey = items.get(0).city.key;
            final List<String> verifyKeys = new ArrayList<>();
            final List<Long> verifyTimes = new ArrayList<>();
            for (WearDtoBuilder.CityWeather item : items) {
                verifyKeys.add(item.city.key);
                verifyTimes.add(WearDtoBuilder.updateTimeOf(item.now));
            }
            Thread refresh = new Thread(() -> {
                sleep(1000L);
                diagnoseRepository(weatherCount, firstKey);
                if (!verifyWrite(verifyKeys, verifyTimes)) {
                    // [MOD] mod.11 数据源主权：DB 的 updateTime 不是本轮和风写入值时，
                    // 说明被其它写入方（官方刷新 / 手机下行）覆盖，立即用本轮数据重写一次。
                    Log.d(TAG, "guard: db drift detected, rewrite once");
                    saveToRepository(savedDto, savedWeathers);
                    sleep(1500L);
                    verifyWrite(verifyKeys, verifyTimes);
                }
                refreshComplications(appCtx);
                notifyProviders(appCtx);
            });
            refresh.start();
            return true;
        } catch (Throwable t) {
            Log.d(TAG, "refresh cities failed: " + describe(t));
            return false;
        }
    }

    // ---- 官方 DTO 解析 ----

    private static Object parseWearDto(byte[] gz) throws Exception {
        Class<?> kt = Class.forName(
                "com.samsung.android.weather.wear.service.converter.WearConverterKt");
        Method m = kt.getMethod("toWearDto", byte[].class);
        return m.invoke(null, (Object) gz);
    }

    @SuppressWarnings("unchecked")
    private static List<?> getWeathers(Object wearDto) throws Exception {
        Method m = wearDto.getClass().getMethod("getWeathers");
        return (List<?>) m.invoke(wearDto);
    }

    // ---- 官方落库链（字段名来自 smali，见 design.md §1/§2） ----

    private static void saveToRepository(Object wearDto, List<?> weathers) {
        Object handler = ModBridge.handler;
        if (handler == null) {
            Log.d(TAG, "ModBridge.handler not registered, skip save");
            return;
        }
        ModCont cont = new ModCont();

        // 顺序照 B3/u.java：settings → weathers → profile → units → restore → sync
        try {
            Object saveWeathers = field(handler, "b");
            call(saveWeathers, new String[]{"invoke"}, weathers, cont);
            Log.d(TAG, "save weathers ok");
        } catch (Throwable t) {
            Log.d(TAG, "save weathers failed: " + describe(t));
        }

        try {
            Object saveProfile = field(handler, "d");
            call(saveProfile, new String[]{"invoke", "a"}, wearDto, cont);
            Log.d(TAG, "save profile ok");
        } catch (Throwable t) {
            Log.d(TAG, "save profile failed: " + describe(t));
        }

        try {
            Object restore = field(handler, "f");
            call(restore, new String[]{"invoke"}, cont);
            Log.d(TAG, "restore auto refresh ok");
        } catch (Throwable t) {
            Log.d(TAG, "restore auto refresh failed: " + describe(t));
        }

        try {
            syncData(handler, cont);
            Log.d(TAG, "data sync ok");
        } catch (Throwable t) {
            Log.d(TAG, "data sync failed: " + describe(t));
        }
    }

    // ---- 删除 / 收藏 ----

    private static boolean deleteDaoKey(Context context, String key) {
        Object dao = dao();
        if (dao == null) {
            Log.d(TAG, "delete skipped: dao not ready");
            return false;
        }
        try {
            ModCont cont = new ModCont();
            Object direct = invokeDao(dao, "delete", key, cont);
            unwrapSuspend(direct, cont, 3000L);
        } catch (Throwable t) {
            Log.d(TAG, "dao delete failed: " + describe(t));
            return false;
        }
        // 以 isExist == false 为删除成功判据（suspend 返回值不一定可靠）。
        try {
            ModCont check = new ModCont();
            Object r = invokeDao(dao, "isExist", key, check);
            Object v = unwrapSuspend(r, check, 3000L);
            return !(v instanceof Boolean) || !((Boolean) v);
        } catch (Throwable t) {
            Log.d(TAG, "dao delete verify failed: " + describe(t));
            return false;
        }
    }

    private static Object dao() {
        try {
            Object handler = ModBridge.handler;
            if (handler == null) {
                return null;
            }
            Object save = field(handler, "b");
            Object direct = field(save, "f");
            return field(direct, "dao");
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object invokeDao(Object dao, String method, String arg, ModCont cont)
            throws Exception {
        for (Method m : dao.getClass().getMethods()) {
            if (m.getName().equals(method) && m.getParameterCount() == 2
                    && m.getParameterTypes()[0] == String.class) {
                return m.invoke(dao, arg, cont);
            }
        }
        throw new NoSuchMethodException(method);
    }

    private static Object settings() {
        try {
            Object handler = ModBridge.handler;
            if (handler == null) {
                return null;
            }
            Object settingsUseCase = field(handler, "c");
            return field(settingsUseCase, "a");
        } catch (Throwable t) {
            return null;
        }
    }

    private static String getFavorite(Context context) {
        Object repo = settings();
        if (repo == null) {
            return null;
        }
        try {
            ModCont cont = new ModCont();
            Object direct = callMethod(repo, "getFavoriteLocation", 1, cont);
            Object v = unwrapSuspend(direct, cont, 2500L);
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            Log.d(TAG, "get favorite failed: " + describe(t));
            return null;
        }
    }

    private static void setFavorite(Context context, String key) {
        Object repo = settings();
        if (repo == null) {
            return;
        }
        try {
            ModCont cont = new ModCont();
            callMethod(repo, "setFavoriteLocation", 2, key, cont);
            Log.d(TAG, "set favorite=" + key);
        } catch (Throwable t) {
            Log.d(TAG, "set favorite failed: " + describe(t));
        }
    }

    // ---- 旧版预置清理（一次性） ----

    private static void migrateLegacyOnce(Context context) {
        SharedPreferences p = context.getSharedPreferences(MIGRATION_PREFS, Context.MODE_PRIVATE);
        if (p.getBoolean(MIGRATION_MOD8, false)) {
            return;
        }
        Object dao = dao();
        if (dao == null) {
            // handler 尚未注册时不要写标记，下轮再试。
            Log.d(TAG, "legacy cleanup postponed: handler not ready");
            return;
        }
        boolean allOk = true;
        for (String key : LEGACY_KEYS) {
            try {
                ModCont check = new ModCont();
                Object r = invokeDao(dao, "isExist", key, check);
                Object v = unwrapSuspend(r, check, 2000L);
                boolean exists = v instanceof Boolean && (Boolean) v;
                if (exists && !deleteDaoKey(context, key)) {
                    allOk = false;
                }
            } catch (Throwable t) {
                allOk = false;
                Log.d(TAG, "legacy cleanup failed key=" + key + " " + describe(t));
            }
        }
        if (allOk) {
            p.edit().putBoolean(MIGRATION_MOD8, true).commit();
            Log.d(TAG, "legacy preset cleanup done");
        }
    }

    // ---- 落库后自检日志（真机排障用，docs/verify-on-device.md） ----

    private static void diagnoseRepository(int weatherCount, String locationKey) {
        Object handler = ModBridge.handler;
        if (handler == null) {
            Log.d(TAG, "diagnostics skipped: ModBridge.handler not registered");
            return;
        }
        String exist = "unknown";
        String count = "unknown";
        try {
            Object saved = field(handler, "b");
            Object direct = field(saved, "f");
            Object dao = field(direct, "dao");

            ModCont existCont = new ModCont();
            Object r1 = invokeDao(dao, "isExist", locationKey, existCont);
            exist = String.valueOf(unwrapSuspend(r1, existCont, 1500L));

            ModCont countCont = new ModCont();
            Object r2 = invokeDao(dao, "getCount", WearDtoBuilder.KEY_REPRESENT_LOCATION, countCont);
            count = String.valueOf(unwrapSuspend(r2, countCont, 1500L));
        } catch (Throwable t) {
            Log.d(TAG, "diagnostics failed: " + describe(t));
        }
        Log.d(TAG, "saved key=" + locationKey
                + " weathers=" + weatherCount
                + " firstExist=" + exist + " daoCount=" + count);
    }

    // ---- [MOD] mod.11 数据源主权：落库回读校验 ----

    /**
     * 读 WeatherDao.getByKey(key) → WeatherEntity.forecastEntity 的 updateTime / providerName，
     * 与本轮 QWeather 响应的 updateTime 比对。不一致说明 DB 已被其它写入方覆盖。
     *
     * @return true 全部一致（或被读侧限制跳过）；false 存在漂移
     */
    private static boolean verifyWrite(List<String> keys, List<Long> expected) {
        Object dao = dao();
        if (dao == null) {
            Log.d(TAG, "guard: dao not ready, verify skipped");
            return true;
        }
        boolean ok = true;
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            long want = expected.get(i);
            Object entity;
            try {
                ModCont cont = new ModCont();
                Object direct = invokeDao(dao, "getByKey", key, cont);
                entity = unwrapSuspend(direct, cont, 2500L);
            } catch (Throwable t) {
                Log.d(TAG, "guard: read failed key=" + key + " " + describe(t));
                ok = false;
                continue;
            }
            if (entity == null) {
                Log.d(TAG, "guard: row missing key=" + key);
                ok = false;
                continue;
            }
            long got = 0L;
            Object provider = null;
            try {
                got = readLong(entity, "updateTime", "getUpdateTime");
                provider = readObject(entity, "providerName", "getProviderName");
            } catch (Throwable t) {
                Log.d(TAG, "guard: entity read failed key=" + key + " " + describe(t));
                ok = false;
                continue;
            }
            boolean same = want <= 0L || got == want;
            if (!same) {
                ok = false;
            }
            Log.d(TAG, "guard: key=" + key + " want=" + want + " dbUpdateTime=" + got
                    + " provider=" + provider + " -> " + (same ? "OK" : "DRIFT"));
        }
        return ok;
    }

    private static long readLong(Object weatherEntity, String fieldName, String getter)
            throws Exception {
        Object v = readObject(weatherEntity, fieldName, getter);
        return v instanceof Number ? ((Number) v).longValue() : 0L;
    }

    /** 从 WeatherEntity → forecastEntity 取字段（先 getter，再 public 字段）。 */
    private static Object readObject(Object weatherEntity, String fieldName, String getter)
            throws Exception {
        Object forecast = field(weatherEntity, "forecastEntity");
        if (forecast == null) {
            return null;
        }
        try {
            Method m = forecast.getClass().getMethod(getter);
            return m.invoke(forecast);
        } catch (NoSuchMethodException ignored) {
            Field f = forecast.getClass().getField(fieldName);
            return f.get(forecast);
        }
    }

    private static Object unwrapSuspend(Object directReturn, ModCont cont, long timeoutMs) {
        boolean suspended = false;
        try {
            suspended = directReturn != null
                    && Class.forName("N4.a").isInstance(directReturn);
        } catch (Throwable ignored) {
            // 拿不到哨兵类型就按直接返回处理
        }
        if (suspended) {
            return cont.await(timeoutMs);
        }
        return directReturn;
    }

    private static void syncData(Object handler, ModCont cont) throws Exception {
        Object mgr = field(handler, "i");
        Class<?> reasonCls = Class.forName(
                "com.samsung.android.weather.domain.sync.DataSyncReason");
        Object reason = reasonCls.getField("WEAR_DATA_RECEIVED").get(null);
        for (Method m : mgr.getClass().getMethods()) {
            if ("sync".equals(m.getName()) && m.getParameterCount() == 3) {
                m.invoke(mgr, reason, null, cont);
                return;
            }
        }
        throw new NoSuchMethodException("sync(reason, arg, continuation)");
    }

    // ---- Complication / Provider 刷新 ----

    private static void refreshComplications(Context context) {
        try {
            Class<?> itf = Class.forName(
                    "androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester");
            Object companion = null;
            for (String fieldName : new String[]{"Companion", "INSTANCE"}) {
                try {
                    companion = itf.getField(fieldName).get(null);
                    if (companion != null) {
                        break;
                    }
                } catch (Throwable ignored) {
                    // 继续尝试下一个
                }
            }
            if (companion == null) {
                companion = itf;
            }
            Method create = companion.getClass().getMethod(
                    "create", Context.class, ComponentName.class);
            for (String cls : COMPLICATION_SERVICES) {
                try {
                    ComponentName component = new ComponentName(context, Class.forName(cls));
                    Object requester = create.invoke(companion, context, component);
                    requester.getClass().getMethod("requestUpdateAll").invoke(requester);
                } catch (Throwable t) {
                    Log.d(TAG, "complication refresh failed: " + cls + " " + t);
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "complication requester unavailable: " + t);
        }
    }

    private static void notifyProviders(Context context) {
        for (String authority : PROVIDER_AUTHORITIES) {
            for (String path : PROVIDER_PATHS) {
                try {
                    Uri uri = Uri.parse("content://" + authority + "/" + path);
                    context.getContentResolver().notifyChange(uri, null);
                } catch (Throwable t) {
                    Log.d(TAG, "notifyChange failed: " + authority + "/" + path + " " + t);
                }
            }
        }
    }

    // ---- 反射工具 ----

    private static String describe(Throwable t) {
        StringBuilder sb = new StringBuilder();
        Throwable cur = t;
        for (int i = 0; cur != null && i < 4; i++) {
            if (i > 0) {
                sb.append(" <- ");
            }
            sb.append(cur.getClass().getName());
            String msg = cur.getMessage();
            if (msg != null) {
                sb.append(": ").append(msg);
            }
            cur = cur.getCause() == cur ? null : cur.getCause();
        }
        return sb.toString();
    }

    private static Object field(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static Object callMethod(Object target, String name, int paramCount, Object... args)
            throws Exception {
        for (Method m : target.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == paramCount) {
                return m.invoke(target, args);
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static Object call(Object target, String[] names, Object... args) throws Exception {
        for (String name : names) {
            for (Method m : target.getClass().getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                    return m.invoke(target, args);
                }
            }
        }
        throw new NoSuchMethodException(String.join("/", names));
    }

    private static byte[] gzip(byte[] raw) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(raw);
        }
        return out.toByteArray();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    /** 供 Receiver/Service 拉起时复用的广播动作。 */
    public static Intent refreshIntent() {
        return new Intent(ModReceiver.ACTION_REFRESH);
    }
}
