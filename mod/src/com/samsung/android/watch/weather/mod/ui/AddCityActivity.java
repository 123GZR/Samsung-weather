package com.samsung.android.watch.weather.mod.ui;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.wear.widget.SwipeDismissFrameLayout;
import androidx.wear.widget.WearableRecyclerView;

import com.samsung.android.watch.weather.mod.CityData;
import com.samsung.android.watch.weather.mod.CityStore;
import com.samsung.android.watch.weather.mod.GeoClient;
import com.samsung.android.watch.weather.mod.GpsHelper;
import com.samsung.android.watch.weather.mod.ModConfig;
import com.samsung.android.watch.weather.mod.ModEntry;
import com.samsung.android.watch.weather.mod.ModUpdater;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/**
 * 手表端“城市”页：已添加城市 + 删除；搜索城市；GPS 当前位置。
 *
 * 视觉复用官方 locations_fragment / locations_item_view_holder / 添加页进度层，
 * 列表使用 WearableRecyclerView（自带 fish-eye 与表圈滚动）。
 */
public final class AddCityActivity extends Activity implements CityAdapter.Listener {
    private static final String TAG = ModConfig.TAG;

    private SwipeDismissFrameLayout root;
    private WearableRecyclerView list;
    private EditText search;
    private View progress;
    private TextView progressText;
    private View confirm;
    private TextView confirmMessage;
    private ImageButton confirmNegative;
    private ImageButton confirmPositive;

    private CityAdapter adapter;
    private GpsHelper gps;
    private Handler handler;
    private Runnable searchTask;
    private int searchSeq;
    private String query = "";
    private boolean loading;
    private boolean busy;
    private List<CityData> results;
    private String searchError;
    private List<CityData> added = new ArrayList<>();
    private CityData pendingDelete;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(Ui.layout(this, "mod_add_city"));

        handler = new Handler(Looper.getMainLooper());
        gps = new GpsHelper(this);
        root = findViewById(Ui.id(this, "mod_root"));
        if (root == null) {
            finish();
            return;
        }
        root.addCallback(new SwipeDismissFrameLayout.Callback() {
            @Override
            public void onDismissed(SwipeDismissFrameLayout layout) {
                finish();
            }
        });

        list = findViewById(Ui.id(this, "mod_list"));
        search = findViewById(Ui.id(this, "mod_search"));
        progress = findViewById(Ui.id(this, "mod_progress"));
        progressText = findViewById(Ui.id(this, "mod_progress_text"));

        adapter = new CityAdapter(this, this);
        list.setClipToPadding(false);
        list.setFocusableInTouchMode(true);
        list.setAdapter(adapter);
        try {
            list.seslwSetFishEyeViewItemInterface(adapter);
        } catch (Throwable t) {
            Log.d(TAG, "fish-eye unavailable: " + t);
        }
        addRoundedDecoration();
        list.requestFocus();

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                onQueryChanged(s == null ? "" : s.toString());
            }
        });
        search.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
            if (actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                hideKeyboard();
                searchNow();
                return true;
            }
            return false;
        });

        buildConfirmLayer();
        loadRows();
    }

    private void addRoundedDecoration() {
        try {
            Object decoration = Class.forName(
                            "com.samsung.android.watch.app.locations.fragment.LocationsRoundedItemDecoration")
                    .getConstructor().newInstance();
            for (Method m : list.getClass().getMethods()) {
                if ("addItemDecoration".equals(m.getName()) && m.getParameterCount() == 1) {
                    m.invoke(list, decoration);
                    break;
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "rounded decoration unavailable: " + t);
        }
    }

    private void buildConfirmLayer() {
        int layout = Ui.layout(this, "network_permission_dialog");
        if (layout == 0) {
            return;
        }
        confirm = getLayoutInflater().inflate(layout, root, false);
        root.addView(confirm, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView title = confirm.findViewById(Ui.id(this, "tvTitle"));
        title.setText(Ui.text(this, "menu_delete_title", "Delete"));
        FrameLayout messageBox = confirm.findViewById(Ui.id(this, "lytMessage"));
        confirmMessage = new TextView(this);
        confirmMessage.setTextColor(color("dialog_fg", 0xffffffff));
        confirmMessage.setTextSize(14f);
        confirmMessage.setGravity(android.view.Gravity.CENTER);
        confirmMessage.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        messageBox.addView(confirmMessage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        confirmNegative = confirm.findViewById(Ui.id(this, "btnNegative"));
        confirmPositive = confirm.findViewById(Ui.id(this, "btnPositive"));
        confirmNegative.setContentDescription(Ui.text(this, "cancel_tts", "Cancel"));
        confirmPositive.setContentDescription(Ui.text(this, "menu_delete_title", "Delete"));
        confirmNegative.setOnClickListener(v -> hideConfirm());
        confirmPositive.setOnClickListener(v -> doDelete());
        Ui.visible(confirm, false);
    }

    private int color(String name, int fallback) {
        int id = Ui.color(this, name);
        return id == 0 ? fallback : getColor(id);
    }

    private void onQueryChanged(String raw) {
        String q = raw == null ? "" : raw.trim();
        if (q.equals(query)) {
            return;
        }
        query = q;
        if (searchTask != null) {
            handler.removeCallbacks(searchTask);
            searchTask = null;
        }
        if (query.isEmpty()) {
            loading = false;
            results = null;
            searchError = null;
            loadRows();
            return;
        }
        loading = true;
        results = null;
        searchError = null;
        loadRows();
        searchTask = this::searchNow;
        handler.postDelayed(searchTask, 600L);
    }

    private void searchNow() {
        if (searchTask != null) {
            handler.removeCallbacks(searchTask);
            searchTask = null;
        }
        final String q = query == null ? "" : query.trim();
        if (q.isEmpty()) {
            return;
        }
        final int seq = ++searchSeq;
        loading = true;
        loadRows();
        new Thread(() -> {
            List<CityData> found = null;
            Throwable error = null;
            try {
                found = new GeoClient(ModConfig.load(this)).lookup(q, 10);
            } catch (Throwable t) {
                error = t;
                Log.d(TAG, "city search failed: " + t);
            }
            final List<CityData> out = found;
            final Throwable err = error;
            runOnUiThread(() -> {
                if (seq != searchSeq || !q.equals(query)) {
                    return;
                }
                loading = false;
                results = out;
                searchError = err == null ? null : "error";
                loadRows();
            });
        }).start();
    }

    private void loadRows() {
        added = CityStore.load(this);
        List<CityRow> rows = new ArrayList<>();
        if (query == null || query.isEmpty()) {
            if (!added.isEmpty()) {
                rows.add(CityRow.section(Ui.text(this, "mod_added_cities", "Added cities")));
                for (CityData city : added) {
                    rows.add(CityRow.added(city));
                }
            }
            rows.add(CityRow.section(Ui.text(this, "mod_add_city_section", "Add city")));
            rows.add(CityRow.gps(
                    Ui.text(this, "add_current_location", "Add current location"),
                    Ui.text(this, "mod_current_location_sub", "Use GPS")));
        } else if (loading) {
            rows.add(CityRow.loading(Ui.text(this, "searching_ing", "Searching…")));
        } else if (searchError != null) {
            rows.add(CityRow.message(Ui.text(this, "mod_search_failed", "Search failed"), ""));
        } else if (results == null || results.isEmpty()) {
            rows.add(CityRow.message(
                    Ui.text(this, "message_no_search_result_z", "No results found."), ""));
        } else {
            for (CityData city : results) {
                rows.add(CityRow.result(city));
            }
        }
        adapter.setRows(rows);
    }

    @Override
    public void onRow(CityRow row) {
        if (row == null) {
            return;
        }
        if (row.action == CityRow.ACTION_OPEN && row.city != null) {
            ModEntry.openDetail(this, row.city.key);
        } else if (row.action == CityRow.ACTION_ADD && row.city != null) {
            addCity(row.city);
        } else if (row.action == CityRow.ACTION_GPS) {
            startGps();
        }
    }

    @Override
    public void onDelete(CityData city) {
        if (city == null) {
            return;
        }
        pendingDelete = city;
        confirmMessage.setText(Ui.text(this, "mod_delete_city_message",
                "Delete \"%1$s\"?", city.name));
        Ui.visible(confirm, true);
        if (confirmPositive != null) {
            confirmPositive.requestFocus();
        }
    }

    private void hideConfirm() {
        pendingDelete = null;
        Ui.visible(confirm, false);
        if (list != null) {
            list.requestFocus();
        }
    }

    private void doDelete() {
        final CityData city = pendingDelete;
        if (city == null) {
            hideConfirm();
            return;
        }
        Ui.visible(confirm, false);
        pendingDelete = null;
        showProgress(Ui.text(this, "mod_deleting_city", "Deleting city…"));
        busy = true;
        new Thread(() -> {
            boolean ok = ModUpdater.deleteCity(this, city.key);
            runOnUiThread(() -> {
                busy = false;
                hideProgress();
                if (ok) {
                    Ui.toast(this, Ui.text(this, "mod_city_deleted", "City deleted"));
                    loadRows();
                } else {
                    Ui.toast(this, Ui.text(this, "mod_delete_failed", "Delete failed"));
                }
            });
        }).start();
    }

    private void addCity(CityData city) {
        if (busy || city == null) {
            return;
        }
        if (CityStore.contains(this, city.key)) {
            Ui.toast(this, Ui.text(this, "city_added", "City added."));
            return;
        }
        showProgress(Ui.text(this, "mod_adding_city", "Adding city…"));
        busy = true;
        new Thread(() -> {
            int result = ModUpdater.addCity(this, city);
            runOnUiThread(() -> {
                busy = false;
                hideProgress();
                if (result == ModUpdater.ADD_OK) {
                    Ui.toast(this, Ui.text(this, "city_name_added", "%s added", city.name));
                    hideKeyboard();
                    search.setText("");
                    loadRows();
                } else if (result == ModUpdater.ADD_DUPLICATE) {
                    Ui.toast(this, Ui.text(this, "city_added", "City added."));
                } else {
                    Ui.toast(this, Ui.text(this, "message_couldnt_add_cities",
                            "Couldn't add city. Connect to network and try again."));
                }
            });
        }).start();
    }

    private void startGps() {
        if (busy) {
            return;
        }
        showProgress(Ui.text(this, "getting_your_location", "Getting your location…"));
        busy = true;
        gps.request(new GpsHelper.Callback() {
            @Override
            public void onLocation(double lat, double lon) {
                new Thread(() -> {
                    CityData city = null;
                    try {
                        city = new GeoClient(ModConfig.load(AddCityActivity.this)).reverse(lat, lon);
                    } catch (Throwable t) {
                        Log.d(TAG, "gps reverse failed: " + t);
                    }
                    if (city == null) {
                        city = CityData.current(lat, lon, TimeZone.getDefault().getID(),
                                Ui.text(AddCityActivity.this, "use_current_location",
                                        "Use current location"));
                    }
                    final CityData out = city;
                    runOnUiThread(() -> {
                        busy = false;
                        hideProgress();
                        if (out != null) {
                            addCity(out);
                        } else {
                            Ui.toast(AddCityActivity.this,
                                    Ui.text(AddCityActivity.this, "error_current_location",
                                            "Failed to find current location."));
                        }
                    });
                }).start();
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    busy = false;
                    hideProgress();
                    Ui.toast(AddCityActivity.this, Ui.text(AddCityActivity.this,
                            "error_current_location", "Failed to find current location."));
                });
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        gps.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    private void showProgress(String text) {
        if (progressText != null) {
            progressText.setText(text);
        }
        Ui.visible(progress, true);
    }

    private void hideProgress() {
        Ui.visible(progress, false);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager)
                    getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && search != null) {
                imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
            // ignore
        }
    }

    @Override
    public void onBackPressed() {
        if (confirm != null && confirm.getVisibility() == View.VISIBLE) {
            hideConfirm();
            return;
        }
        if (busy) {
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) {
            loadRows();
        }
    }

    @Override
    protected void onDestroy() {
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
        }
        if (gps != null) {
            gps.cancel();
        }
        super.onDestroy();
    }

    private void scrollByRotary(float v) {
        // RotaryEncoder 每格约 1/72（0.0138），归一化到约 40px/格；
        // 若设备直接给 -1..1，则按 64dp 原始比例滚动。
        float delta = -v * Ui.dp(this, 64);
        if (Math.abs(v) < 0.1f) {
            delta *= 40f;
        }
        list.scrollBy(0, (int) delta);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        // 表圈：搜索框持有焦点时也要让列表滚动，因此在分发前拦截 ACTION_SCROLL。
        if (event.getAction() == MotionEvent.ACTION_SCROLL && list != null) {
            float v = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (v == 0f) {
                v = event.getAxisValue(MotionEvent.AXIS_SCROLL);
            }
            if (v == 0f) {
                v = event.getAxisValue(MotionEvent.AXIS_Y);
            }
            if (v != 0f) {
                scrollByRotary(v);
                return true;
            }
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        // 兜底：若焦点不在 RecyclerView，仍让表圈滚动列表。
        if (event.getAction() == MotionEvent.ACTION_SCROLL && list != null) {
            float v = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (v == 0f) {
                v = event.getAxisValue(MotionEvent.AXIS_SCROLL);
            }
            if (v != 0f) {
                scrollByRotary(v);
                return true;
            }
        }
        return super.onGenericMotionEvent(event);
    }
}
