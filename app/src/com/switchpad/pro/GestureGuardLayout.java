package com.switchpad.pro;

import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.util.AttributeSet;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-screen container that asks the system to keep the left/right edge
 * swipe gesture out of this app. The app still receives touches in those
 * strips; only the system back gesture is suppressed.
 */
public class GestureGuardLayout extends FrameLayout {

    private static final int EDGE_DP = 40;

    private final int edgePx;
    private boolean enabled = true;

    public GestureGuardLayout(Context context) {
        this(context, null);
    }

    public GestureGuardLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        edgePx = Math.round(EDGE_DP * getResources().getDisplayMetrics().density);
    }

    public void setEdgeGuardEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        requestLayout();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        updateGestureExclusion();
    }

    private void updateGestureExclusion() {
        if (Build.VERSION.SDK_INT < 29) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        List<Rect> rects = new ArrayList<>(2);
        if (enabled) {
            int edge = Math.min(edgePx, w / 2);
            if (edge > 0) {
                rects.add(new Rect(0, 0, edge, h));
                rects.add(new Rect(w - edge, 0, w, h));
            }
        }
        setSystemGestureExclusionRects(rects);
    }
}
