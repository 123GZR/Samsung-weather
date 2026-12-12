package androidx.wear.widget;

/**
 * 编译期桩：三星 WearableRecyclerView 的鱼眼接口。
 * 方法与官方 smali 一致：seslwGetStickyType(I)I / seslwIsResizeEnabled(I)Z。
 */
public interface SeslwWearableRecyclerViewItemInterface {
    int seslwGetStickyType(int position);

    boolean seslwIsResizeEnabled(int position);
}
