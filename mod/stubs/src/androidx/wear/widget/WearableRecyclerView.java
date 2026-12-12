package androidx.wear.widget;

import android.content.Context;
import android.util.AttributeSet;

/**
 * 编译期桩：官方 WearableRecyclerView。
 * 真实类在构造时自动设置 SeslwFishEyeViewLayoutManager，并处理表圈 AXIS_VSCROLL。
 */
public class WearableRecyclerView extends androidx.recyclerview.widget.RecyclerView {
    public WearableRecyclerView(Context context) {
        super(context);
    }

    public WearableRecyclerView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public WearableRecyclerView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public final void seslwSetFishEyeViewItemInterface(
            SeslwWearableRecyclerViewItemInterface itemTypeInterface) {
    }
}
