package com.samsung.android.watch.weather.mod;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/**
 * 主流程（docs/design.md §3）：取配置 → 取数 → 建 JSON → GZIP → 官方 toWearDto
 * → 反射官方落库链 → 约 1s 后刷新 Complication 与 Provider。
 * 所有反射调用单点 try/catch，单个失败不影响其它。
 */
public final class ModUpdater {
    private static final String TAG = ModConfig.TAG;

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

    public static void run(Context context) {
        Context appCtx = context.getApplicationContext();
        try {
            ModConfig cfg = ModConfig.load(appCtx);
            Map<String, JSONObject> raw = new QWeatherClient(cfg).fetchAll();

            String json = WearDtoBuilder.buildWearDtoJson(
                    raw.get("now"), raw.get("24h"), raw.get("7d"),
                    cfg.lat, cfg.lon, cfg.name, cfg.tz);
            byte[] gz = gzip(json.getBytes("UTF-8"));

            Object wearDto = parseWearDto(gz);
            if (wearDto == null) {
                Log.d(TAG, "toWearDto returned null, abort round");
                return;
            }
            List<?> weathers = getWeathers(wearDto);
            if (weathers == null || weathers.isEmpty()) {
                Log.d(TAG, "empty weathers, abort round");
                return;
            }

            saveToRepository(wearDto, weathers);

            final int weatherCount = weathers.size();
            Thread refresh = new Thread(() -> {
                sleep(1000L);
                diagnoseRepository(weatherCount);
                refreshComplications(appCtx);
                notifyProviders(appCtx);
            });
            refresh.start();
        } catch (Throwable t) {
            Log.d(TAG, "mod updater failed: " + t);
        } finally {
            // 断点续排：本轮结束后无论成败都重排下一轮闹钟
            ModScheduler.ensure(appCtx);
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
        // settings / units 本轮为 null，跳过（design.md §3）。
        try {
            Object saveWeathers = field(handler, "b");
            call(saveWeathers, new String[]{"invoke"}, weathers, cont);
            Log.d(TAG, "save weathers ok");
        } catch (Throwable t) {
            Log.d(TAG, "save weathers failed: " + t);
        }

        try {
            Object saveProfile = field(handler, "d");
            call(saveProfile, new String[]{"invoke", "a"}, wearDto, cont);
            Log.d(TAG, "save profile ok");
        } catch (Throwable t) {
            Log.d(TAG, "save profile failed: " + t);
        }

        try {
            Object restore = field(handler, "f");
            call(restore, new String[]{"invoke"}, cont);
            Log.d(TAG, "restore auto refresh ok");
        } catch (Throwable t) {
            Log.d(TAG, "restore auto refresh failed: " + t);
        }

        try {
            syncData(handler, cont);
            Log.d(TAG, "data sync ok");
        } catch (Throwable t) {
            Log.d(TAG, "data sync failed: " + t);
        }
    }

    // ---- 落库后自检日志（真机排障用，docs/verify-on-device.md） ----

    /**
     * 通过 handler.b（X2/s）→ f（ReplaceWeatherDirectly）→ dao（WeatherDao）
     * 反查代表地点是否已落库、本地总行数；结果写进日志，失败只记异常类名。
     */
    private static void diagnoseRepository(int weatherCount) {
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
            Object r1 = invokeDao(dao, "isExist", WearDtoBuilder.KEY_REPRESENT_LOCATION, existCont);
            exist = String.valueOf(unwrapSuspend(r1, existCont, 1500L));

            ModCont countCont = new ModCont();
            Object r2 = invokeDao(dao, "getCount", null, countCont);
            count = String.valueOf(unwrapSuspend(r2, countCont, 1500L));
        } catch (Throwable t) {
            Log.d(TAG, "diagnostics failed: " + t.getClass().getName()
                    + ": " + t.getMessage());
        }
        Log.d(TAG, "injected key=" + WearDtoBuilder.KEY_REPRESENT_LOCATION
                + " weathers=" + weatherCount
                + " representExist=" + exist + " daoCount=" + count);
    }

    private static Object invokeDao(Object dao, String method, String arg, ModCont cont)
            throws Exception {
        for (Method m : dao.getClass().getMethods()) {
            if (m.getName().equals(method) && m.getParameterCount() == 2) {
                return m.invoke(dao, arg, cont);
            }
        }
        throw new NoSuchMethodException(method);
    }

    private static Object unwrapSuspend(Object directReturn, ModCont cont, long timeoutMs) {
        Object suspended = null;
        try {
            suspended = Class.forName("N4.a").getField("f3092a").get(null);
        } catch (Throwable ignored) {
            // 拿不到挂起哨兵就按直接返回处理
        }
        if (suspended != null && suspended == directReturn) {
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
            Object companion = itf.getField("INSTANCE").get(null);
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

    private static Object field(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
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
