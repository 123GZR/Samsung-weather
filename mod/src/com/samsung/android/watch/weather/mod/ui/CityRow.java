package com.samsung.android.watch.weather.mod.ui;

import com.samsung.android.watch.weather.mod.CityData;

/** 城市页的一行：分节头、城市、当前位置、空态/加载。 */
public final class CityRow {
    public static final int TYPE_SECTION = 0;
    public static final int TYPE_CITY = 1;
    public static final int TYPE_GPS = 2;
    public static final int TYPE_MESSAGE = 3;
    public static final int TYPE_LOADING = 4;

    public static final int ACTION_NONE = 0;
    public static final int ACTION_OPEN = 1;
    public static final int ACTION_ADD = 2;
    public static final int ACTION_GPS = 3;

    public final int type;
    public final int action;
    public final String title;
    public final String subtitle;
    public final CityData city;
    public final boolean deletable;

    private CityRow(int type, int action, String title, String subtitle,
                    CityData city, boolean deletable) {
        this.type = type;
        this.action = action;
        this.title = title;
        this.subtitle = subtitle;
        this.city = city;
        this.deletable = deletable;
    }

    public static CityRow section(String title) {
        return new CityRow(TYPE_SECTION, ACTION_NONE, title, "", null, false);
    }

    public static CityRow added(CityData city) {
        return new CityRow(TYPE_CITY, ACTION_OPEN, city.name, city.subtitle(), city, true);
    }

    public static CityRow result(CityData city) {
        return new CityRow(TYPE_CITY, ACTION_ADD, city.name, city.subtitle(), city, false);
    }

    public static CityRow gps(String title, String subtitle) {
        return new CityRow(TYPE_GPS, ACTION_GPS, title, subtitle, null, false);
    }

    public static CityRow message(String title, String subtitle) {
        return new CityRow(TYPE_MESSAGE, ACTION_NONE, title, subtitle, null, false);
    }

    public static CityRow loading(String title) {
        return new CityRow(TYPE_LOADING, ACTION_NONE, title, "", null, false);
    }
}
