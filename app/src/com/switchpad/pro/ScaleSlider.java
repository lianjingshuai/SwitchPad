package com.switchpad.pro;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Pink/cyan slider used by the "1.0x" scale card. */
public class ScaleSlider extends View {
    public interface Listener {
        void onScaleChanged(float scale);
    }

    private static final float MIN = 0.4f;
    private static final float MAX = 2.5f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF track = new RectF();
    private float fraction = 0.3f;
    private Listener listener;

    public ScaleSlider(Context context) {
        super(context);
        setFocusable(true);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setScale(float scale) {
        fraction = (Math.max(MIN, Math.min(MAX, scale)) - MIN) / (MAX - MIN);
        invalidate();
    }

    public float getScale() {
        return MIN + fraction * (MAX - MIN);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = dp(58);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = dp(14);
        float right = getWidth() - dp(14);
        float cy = getHeight() * 0.5f;
        float half = dp(4.5f);
        track.set(left, cy - half, right, cy + half);

        float thumbX = left + (right - left) * fraction;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFF2D78);
        canvas.drawRoundRect(new RectF(left, track.top, Math.max(left + dp(5), thumbX), track.bottom),
                half, half, paint);

        paint.setColor(0xFF5DE1FF);
        canvas.drawRoundRect(new RectF(Math.min(thumbX, right - dp(5)), track.top, right, track.bottom),
                half, half, paint);

        paint.setColor(0xFF5DE1FF);
        canvas.drawCircle(right - dp(1), cy, dp(3.2f), paint);

        paint.setColor(0xFF5DE1FF);
        float thumbW = dp(4.5f);
        float thumbH = dp(30);
        canvas.drawRoundRect(new RectF(thumbX - thumbW / 2f, cy - thumbH / 2f,
                thumbX + thumbW / 2f, cy + thumbH / 2f), thumbW / 2f, thumbW / 2f, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE: {
                float left = dp(14);
                float right = getWidth() - dp(14);
                fraction = (event.getX() - left) / Math.max(1f, right - left);
                fraction = Math.max(0f, Math.min(1f, fraction));
                if (listener != null) listener.onScaleChanged(getScale());
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
                performClick();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
