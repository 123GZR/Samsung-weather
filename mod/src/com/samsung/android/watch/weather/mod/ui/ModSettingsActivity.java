package com.samsung.android.watch.weather.mod.ui;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.wear.widget.SwipeDismissFrameLayout;

import com.samsung.android.watch.weather.mod.CityData;
import com.samsung.android.watch.weather.mod.CityStore;
import com.samsung.android.watch.weather.mod.ModConfig;
import com.samsung.android.watch.weather.mod.ModEntry;
import com.samsung.android.watch.weather.mod.ModUpdater;

import java.util.List;

/**
 * [MOD] mod.10：手表端自力设置页（关于 / 城市管理 / 手动刷新）。
 *
 * 为什么自建：官方 SettingsFragment(→SettingsPrefFragment→SettingsViewModel) 在
 * 真机 remote 状态下点开即闪退（mod.9 真机反馈），模拟器（isDetachMode() 恒 true）
 * 无法复现。为避免再把用户导向会崩溃的官方页面，设置入口改由本页承载；
 * 视觉复用 res/layout/mod_settings.xml 与官方 detail_background / Sec 字体样式。
 */
public final class ModSettingsActivity extends Activity {
    private static final String TAG = ModConfig.TAG;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setContentView(Ui.layout(this, "mod_settings"));
        } catch (Throwable t) {
            Log.d(TAG, "mod settings inflate failed: " + t);
            finish();
            return;
        }

        SwipeDismissFrameLayout root = findViewById(Ui.id(this, "mod_settings_root"));
        if (root != null) {
            root.addCallback(new SwipeDismissFrameLayout.Callback() {
                @Override
                public void onDismissed(SwipeDismissFrameLayout layout) {
                    finish();
                }
            });
        }

        LinearLayout items = findViewById(Ui.id(this, "mod_settings_items"));
        if (items == null) {
            finish();
            return;
        }

        List<CityData> cities = CityStore.load(this);
        String citySummary = cities.isEmpty() ? "搜索或 GPS 添加" : (cities.size() + " 个城市");
        addAction(items, Ui.text(this, "menu_settings_locations", "管理城市"),
                citySummary, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        ModEntry.openAddCity(ModSettingsActivity.this);
                        finish();
                    }
                });

        // 标题用字面量，不取官方 menu_settings_update（它是「自动刷新」偏好项标签，语义不符）
        addAction(items, "立即刷新",
                "现在取一次和风天气", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        triggerRefresh();
                    }
                });

        addInfo(items, "数据来源", "和风天气 QWeather");
        addInfo(items, "刷新方式", "每 30 分钟 · 手动");
        addInfo(items, "版本", "1.1.30.60-mod.10");
        addInfo(items, "说明", "独立联网版：不依赖手机与蓝牙");
    }

    private void triggerRefresh() {
        try {
            android.content.Intent intent = ModUpdater.refreshIntent();
            intent.setPackage(getPackageName());
            sendBroadcast(intent);
            Ui.toast(this, "已触发刷新");
        } catch (Throwable t) {
            Log.d(TAG, "trigger refresh failed: " + t);
            Ui.toast(this, "刷新失败");
        }
    }

    private void addAction(LinearLayout parent, String title, String summary,
                           View.OnClickListener listener) {
        TextView row = row(parent, title + "\n" + summary, true);
        if (row != null) {
            row.setOnClickListener(listener);
        }
    }

    private void addInfo(LinearLayout parent, String title, String value) {
        row(parent, title + "：" + value, false);
    }

    private TextView row(LinearLayout parent, CharSequence text, boolean clickable) {
        if (parent == null) {
            return null;
        }
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(14.0f);
        tv.setTextColor(Ui.color(this, "my_location_item_title"));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        tv.setLineSpacing(0.0f, 1.1f);
        tv.setClickable(clickable);
        tv.setFocusable(clickable);
        parent.addView(tv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return tv;
    }
}
