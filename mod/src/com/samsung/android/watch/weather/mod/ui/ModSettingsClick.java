package com.samsung.android.watch.weather.mod.ui;

import android.view.View;

import com.samsung.android.watch.weather.mod.ModEntry;

/**
 * [MOD] mod.10：详情页底部「设置」的点击监听。
 *
 * 真机反馈 mod.9 在 standalone 下把点击导向官方 SettingsFragment 会立即闪退
 * （模拟器 isDetachMode() 恒 true，官方设置页只在 standalone 状态被走过，remote 分支未被覆盖）。
 * 这里改为始终打开我们自己的设置页，完全不进入官方 settings 组件。
 */
public final class ModSettingsClick implements View.OnClickListener {
    @Override
    public void onClick(View v) {
        ModEntry.openSettings(v == null ? null : v.getContext());
    }
}
