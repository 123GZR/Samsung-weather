package androidx.recyclerview.widget;

import android.view.View;

/**
 * 编译期桩：官方 APK 内 androidx.recyclerview.widget.Y0（RecyclerView.ViewHolder）。
 */
public abstract class Y0 {
    public final View itemView;

    public Y0(View itemView) {
        this.itemView = itemView;
    }

    @SuppressWarnings("unused")
    public final int getAdapterPosition() {
        return -1;
    }

    @SuppressWarnings("unused")
    public final int getLayoutPosition() {
        return -1;
    }

    @SuppressWarnings("unused")
    public final int getBindingAdapterPosition() {
        return -1;
    }
}
