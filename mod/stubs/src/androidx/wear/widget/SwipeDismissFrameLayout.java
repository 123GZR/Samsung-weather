package androidx.wear.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/**
 * 编译期桩：官方 SwipeDismissFrameLayout。
 * 只声明新页面用到的 addCallback 和 Callback 抽象类。
 */
public class SwipeDismissFrameLayout extends FrameLayout {
    public SwipeDismissFrameLayout(Context context) {
        super(context);
    }

    public SwipeDismissFrameLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public SwipeDismissFrameLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void addCallback(Callback callback) {
    }

    public abstract static class Callback {
        public void onDismissed(SwipeDismissFrameLayout layout) {
        }

        public void onSwipeCanceled(SwipeDismissFrameLayout layout) {
        }

        public void onSwipeDismissAnimationStarted(SwipeDismissFrameLayout layout, float progress) {
        }

        public void onSwipeRecoveryAnimationStarted(SwipeDismissFrameLayout layout, float progress) {
        }

        public void onSwipeStarted(SwipeDismissFrameLayout layout, float progress) {
        }
    }
}
