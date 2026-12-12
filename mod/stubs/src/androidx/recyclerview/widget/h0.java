package androidx.recyclerview.widget;

import android.view.View;
import android.view.ViewGroup;

/**
 * 编译期桩：官方 APK 内 androidx.recyclerview.widget.h0 的混淆名。
 * 仅参与 javac；不进入 classes4.dex，运行时由官方类解析。
 */
public abstract class h0<VH extends Y0> {
    public abstract VH onCreateViewHolder(ViewGroup parent, int viewType);

    public abstract void onBindViewHolder(VH holder, int position);

    public abstract int getItemCount();

    public final void notifyDataSetChanged() {
    }

    public final void notifyItemChanged(int position) {
    }

    public int getItemViewType(int position) {
        return 0;
    }

    public long getItemId(int position) {
        return -1L;
    }

    @SuppressWarnings("unused")
    public final void setHasStableIds(boolean hasStableIds) {
    }

    @SuppressWarnings("unused")
    public final boolean hasStableIds() {
        return false;
    }

    @SuppressWarnings("unused")
    public final void registerAdapterDataObserver(Object observer) {
    }

    @SuppressWarnings("unused")
    public final void unregisterAdapterDataObserver(Object observer) {
    }

    @SuppressWarnings("unused")
    public static abstract class ViewHolder extends Y0 {
        public ViewHolder(View itemView) {
            super(itemView);
        }
    }
}
