package com.samsung.android.watch.weather.mod;

/**
 * 由 smali 打桩写入的官方 DI 实例登记处（docs/design.md §2）。
 * handler = B3.v 实例；bus = A3.j 实例。
 */
public final class ModBridge {
    public static Object handler;
    public static Object bus;

    private ModBridge() {
    }
}
