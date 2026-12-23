package com.switchpad.pro;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** Full-screen, hand-drawn Switch Pro style controller. */
public class GamepadView extends View {

    private static final int C_NONE = 0;
    private static final int C_LSTICK = 1;
    private static final int C_RSTICK = 2;
    private static final int C_DPAD = 3;
    private static final int C_A = 4;
    private static final int C_B = 5;
    private static final int C_X = 6;
    private static final int C_Y = 7;
    private static final int C_L = 8;
    private static final int C_R = 9;
    private static final int C_ZL = 10;
    private static final int C_ZR = 11;
    private static final int C_MINUS = 12;
    private static final int C_PLUS = 13;
    private static final int C_HOME = 14;
    private static final int C_CAPTURE = 15;
    private static final int C_L3 = 16;
    private static final int C_R3 = 17;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float w, h, dp;

    private final RectF zlRect = new RectF();
    private final RectF lRect = new RectF();
    private final RectF zrRect = new RectF();
    private final RectF rRect = new RectF();

    private float lStickX, lStickY, lStickR;
    private float rStickX, rStickY, rStickR;
    private float dpadX, dpadY, dpadHalf, dpadThick;
    private float aR, bR, xR, yR;
    private float xButtonX, xButtonY, aButtonX, aButtonY;
    private float bButtonX, bButtonY, yButtonX, yButtonY;
    private float minusX, minusY, plusX, plusY, minusR, plusR;
    private float homeX, homeY, homeR, capX, capY, capR;
    private float l3X, l3Y, l3R, r3X, r3Y, r3R;

    private final Path bodyPath = new Path();
    private Shader bodyShader;
    private Shader bgShader;

    private boolean a, b, x, y, l, r, zl, zr, minus, plus, home, capture;
    private boolean l3, r3;
    private boolean l3Button, r3Button;
    private boolean up, down, left, right;
    private float lx, ly, rx, ry;
    private boolean hapticsEnabled = true;
    private boolean stickClickEnabled = false;
    private boolean extrasVisible = false;
    private boolean l3r3Visible = true;
    private boolean relativeStickCenter = true;
    private boolean lStickActive, rStickActive;
    private float lOriginX, lOriginY, rOriginX, rOriginY;

    private final SparseArray<Pointer> pointers = new SparseArray<>();

    public interface EditorListener {
        void onSelectionChanged(String key);

        void onLayoutEdited();

        void onScaleRequested(String key);
    }

    private PadLayout layout;
    private boolean editMode;
    private boolean gridSnap = true;
    private int gridPx = 16;
    private String selectedKey;
    private EditorListener editorListener;

    private float dragStartX, dragStartY;
    private float dragStartCx, dragStartCy;
    private boolean dragging;
    private float pinchStartDistance;
    private float pinchStartScale = 1f;
    private boolean longPressFired;
    private boolean pinchOccurred;
    private Runnable longPressRunnable;
    private float downX, downY;

    private static final float STICK_MAX = 0.65f;
    private static final float STICK_DEADZONE = 0.06f;

    private static final class Pointer {
        int control;
        boolean stickButtonArmed;
    }

    public GamepadView(Context context) {
        super(context);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setHapticFeedbackEnabled(true);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    public synchronized PadSnapshot snapshot() {
        int buttons = 0;
        if (a) buttons |= PadSnapshot.BTN_A;
        if (b) buttons |= PadSnapshot.BTN_B;
        if (x) buttons |= PadSnapshot.BTN_X;
        if (y) buttons |= PadSnapshot.BTN_Y;
        if (l) buttons |= PadSnapshot.BTN_L;
        if (r) buttons |= PadSnapshot.BTN_R;
        if (zl) buttons |= PadSnapshot.BTN_ZL;
        if (zr) buttons |= PadSnapshot.BTN_ZR;
        if (minus) buttons |= PadSnapshot.BTN_MINUS;
        if (plus) buttons |= PadSnapshot.BTN_PLUS;
        if (l3 || (l3Button && l3r3Visible)) buttons |= PadSnapshot.BTN_L3;
        if (r3 || (r3Button && l3r3Visible)) buttons |= PadSnapshot.BTN_R3;
        if (home && extrasVisible) buttons |= PadSnapshot.BTN_HOME;
        if (capture && extrasVisible) buttons |= PadSnapshot.BTN_CAPTURE;

        int hat = 15;
        if (up && right) hat = 1;
        else if (right && down) hat = 3;
        else if (down && left) hat = 5;
        else if (left && up) hat = 7;
        else if (up) hat = 0;
        else if (right) hat = 2;
        else if (down) hat = 4;
        else if (left) hat = 6;

        return new PadSnapshot(buttons, hat, lx, ly, rx, ry);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldw, int oldh) {
        super.onSizeChanged(width, height, oldw, oldh);
        w = width;
        h = height;
        dp = getResources().getDisplayMetrics().density;

        if (layout == null) {
            layout = PadLayout.defaults(w, h);
        }
        recomputeGeometry();
        lOriginX = lStickX;
        lOriginY = lStickY;
        rOriginX = rStickX;
        rOriginY = rStickY;
        buildBodyPath();
        bgShader = new LinearGradient(0, 0, 0, h,
                new int[]{0xFF0C1016, 0xFF080A0E, 0xFF05070A},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    }

    private void recomputeGeometry() {
        if (w <= 0 || h <= 0) return;
        if (layout == null) layout = PadLayout.defaults(w, h);

        PadLayout.Item ls = layout.get(PadLayout.LSTICK);
        lStickX = ls.cx * w;
        lStickY = ls.cy * h;
        lStickR = Math.min(h * 0.183f, w * 0.135f) * ls.scale;

        PadLayout.Item rs = layout.get(PadLayout.RSTICK);
        rStickX = rs.cx * w;
        rStickY = rs.cy * h;
        rStickR = Math.min(h * 0.183f, w * 0.135f) * rs.scale;

        PadLayout.Item dp = layout.get(PadLayout.DPAD);
        dpadX = dp.cx * w;
        dpadY = dp.cy * h;
        dpadHalf = h * 0.1595f * dp.scale;
        dpadThick = h * 0.090f * dp.scale;

        PadLayout.Item x = layout.get(PadLayout.X);
        PadLayout.Item a = layout.get(PadLayout.A);
        PadLayout.Item b = layout.get(PadLayout.B);
        PadLayout.Item y = layout.get(PadLayout.Y);
        xR = h * 0.072f * x.scale;
        aR = h * 0.072f * a.scale;
        bR = h * 0.072f * b.scale;
        yR = h * 0.072f * y.scale;
        xButtonX = x.cx * w;
        xButtonY = x.cy * h;
        aButtonX = a.cx * w;
        aButtonY = a.cy * h;
        bButtonX = b.cx * w;
        bButtonY = b.cy * h;
        yButtonX = y.cx * w;
        yButtonY = y.cy * h;

        setRect(zlRect, layout.get(PadLayout.ZL), w * 0.135f, h * 0.105f);
        setRect(zrRect, layout.get(PadLayout.ZR), w * 0.135f, h * 0.105f);
        setRect(lRect, layout.get(PadLayout.L), w * 0.135f, h * 0.105f);
        setRect(rRect, layout.get(PadLayout.R), w * 0.135f, h * 0.105f);

        PadLayout.Item mi = layout.get(PadLayout.MINUS);
        minusX = mi.cx * w;
        minusY = mi.cy * h;
        minusR = h * 0.047f * mi.scale;

        PadLayout.Item pl = layout.get(PadLayout.PLUS);
        plusX = pl.cx * w;
        plusY = pl.cy * h;
        plusR = h * 0.047f * pl.scale;

        PadLayout.Item ho = layout.get(PadLayout.HOME);
        homeX = ho.cx * w;
        homeY = ho.cy * h;
        homeR = h * 0.031f * ho.scale;

        PadLayout.Item ca = layout.get(PadLayout.CAPTURE);
        capX = ca.cx * w;
        capY = ca.cy * h;
        capR = h * 0.027f * ca.scale;

        PadLayout.Item lb = layout.get(PadLayout.L3);
        l3X = lb.cx * w;
        l3Y = lb.cy * h;
        l3R = h * 0.042f * lb.scale;

        PadLayout.Item rb = layout.get(PadLayout.R3);
        r3X = rb.cx * w;
        r3Y = rb.cy * h;
        r3R = h * 0.042f * rb.scale;
    }

    private void setRect(RectF out, PadLayout.Item item, float baseW, float baseH) {
        float cw = baseW * item.scale;
        float ch = baseH * item.scale;
        float cx = item.cx * w;
        float cy = item.cy * h;
        out.set(cx - cw / 2f, cy - ch / 2f, cx + cw / 2f, cy + ch / 2f);
    }

    private void buildBodyPath() {
        bodyPath.reset();
        RectF body = new RectF(w * 0.018f, h * 0.100f, w * 0.982f, h * 0.940f);
        float radius = h * 0.060f;
        bodyPath.addRoundRect(body, radius, radius, Path.Direction.CW);

        Path grips = new Path();
        float gripR = h * 0.075f;
        float gripLeftX = w * 0.170f;
        float gripRightX = w * 0.810f;
        grips.addOval(new RectF(gripLeftX - gripR, h * 0.865f - gripR,
                gripLeftX + gripR, h * 0.865f + gripR), Path.Direction.CW);
        grips.addOval(new RectF(gripRightX - gripR, h * 0.865f - gripR,
                gripRightX + gripR, h * 0.865f + gripR), Path.Direction.CW);
        bodyPath.op(grips, Path.Op.UNION);

        bodyShader = new LinearGradient(0, h * 0.10f, 0, h * 0.97f,
                new int[]{0xFF2B303A, 0xFF1A1E26, 0xFF101319},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (w <= 0 || h <= 0) return;

        if (editMode) {
            drawEditor(canvas);
            return;
        }

        // The dark page background belongs to the parent activity, not this
        // canvas. Repainting one pressed button must not repaint (and visibly
        // flash) the whole controller background underneath it.
        drawShoulders(canvas);
        drawSticks(canvas);
        drawDpad(canvas);
        drawAbxy(canvas);
        drawCenterButtons(canvas);
        drawL3R3(canvas);
    }

    private void drawEditor(Canvas canvas) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF07090D);
        canvas.drawRect(0, 0, w, h, p);

        int step = Math.max(4, gridPx);
        for (int x = 0; x < w; x += step) {
            boolean major = (x / step) % 5 == 0;
            p.setColor(major ? 0x26FFFFFF : 0x10FFFFFF);
            p.setStrokeWidth(1f);
            canvas.drawLine(x, 0, x, h, p);
        }
        for (int y = 0; y < h; y += step) {
            boolean major = (y / step) % 5 == 0;
            p.setColor(major ? 0x26FFFFFF : 0x10FFFFFF);
            p.setStrokeWidth(1f);
            canvas.drawLine(0, y, w, y, p);
        }

        int layer = canvas.saveLayerAlpha(0, 0, w, h, 155);
        drawShoulders(canvas);
        drawSticks(canvas);
        drawDpad(canvas);
        drawAbxy(canvas);
        drawCenterButtons(canvas);
        drawL3R3(canvas);
        canvas.restoreToCount(layer);

        if (selectedKey != null) {
            drawSelection(canvas);
        }
    }

    private void drawSelection(Canvas canvas) {
        RectF bounds = boundsFor(selectedKey);
        if (bounds == null) return;
        bounds.inset(-dp * 5, -dp * 5);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp * 2f);
        p.setColor(0xFF00E5C0);
        p.setPathEffect(new DashPathEffect(new float[]{dp * 6, dp * 4}, 0));
        canvas.drawRoundRect(bounds, dp * 12, dp * 12, p);
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
    }

    private RectF boundsFor(String key) {
        RectF r = new RectF();
        if (key == null) return null;
        switch (key) {
            case PadLayout.LSTICK:
                r.set(lStickX - lStickR, lStickY - lStickR,
                        lStickX + lStickR, lStickY + lStickR);
                return r;
            case PadLayout.RSTICK:
                r.set(rStickX - rStickR, rStickY - rStickR,
                        rStickX + rStickR, rStickY + rStickR);
                return r;
            case PadLayout.DPAD:
                r.set(dpadX - dpadHalf, dpadY - dpadHalf,
                        dpadX + dpadHalf, dpadY + dpadHalf);
                return r;
            case PadLayout.A:
                r.set(aButtonX - aR, aButtonY - aR,
                        aButtonX + aR, aButtonY + aR);
                return r;
            case PadLayout.B:
                r.set(bButtonX - bR, bButtonY - bR,
                        bButtonX + bR, bButtonY + bR);
                return r;
            case PadLayout.X:
                r.set(xButtonX - xR, xButtonY - xR,
                        xButtonX + xR, xButtonY + xR);
                return r;
            case PadLayout.Y:
                r.set(yButtonX - yR, yButtonY - yR,
                        yButtonX + yR, yButtonY + yR);
                return r;
            case PadLayout.ZL:
                r.set(zlRect);
                return r;
            case PadLayout.ZR:
                r.set(zrRect);
                return r;
            case PadLayout.L:
                r.set(lRect);
                return r;
            case PadLayout.R:
                r.set(rRect);
                return r;
            case PadLayout.MINUS:
                r.set(minusX - minusR, minusY - minusR, minusX + minusR, minusY + minusR);
                return r;
            case PadLayout.PLUS:
                r.set(plusX - plusR, plusY - plusR, plusX + plusR, plusY + plusR);
                return r;
            case PadLayout.HOME:
                r.set(homeX - homeR, homeY - homeR, homeX + homeR, homeY + homeR);
                return r;
            case PadLayout.CAPTURE:
                r.set(capX - capR, capY - capR, capX + capR, capY + capR);
                return r;
            case PadLayout.L3:
                if (!l3r3Visible) return null;
                r.set(l3X - l3R, l3Y - l3R, l3X + l3R, l3Y + l3R);
                return r;
            case PadLayout.R3:
                if (!l3r3Visible) return null;
                r.set(r3X - r3R, r3Y - r3R, r3X + r3R, r3Y + r3R);
                return r;
            default:
                return null;
        }
    }

    private void drawGlow(Canvas canvas, float cx, float cy, float radius, int color) {
        p.setShader(new RadialGradient(cx, cy, radius, color, 0x00000000,
                Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, radius, p);
        p.setShader(null);
    }

    private void drawShoulders(Canvas canvas) {
        drawShoulder(canvas, zlRect, "ZL", zl, 0xFFFF3C5F);
        drawShoulder(canvas, zrRect, "ZR", zr, 0xFFFF3C5F);
        drawShoulder(canvas, lRect, "L", l, 0xFF00C3FF);
        drawShoulder(canvas, rRect, "R", r, 0xFF00C3FF);
    }

    private void drawShoulder(Canvas canvas, RectF rect, String label, boolean pressed, int accent) {
        float radius = rect.height() * 0.55f;
        p.setShader(null);
        p.setAlpha(255);
        p.setStyle(Paint.Style.FILL);
        if (editMode) {
            p.setColor(0x8A9AA3B2);
        } else {
            // Keep the button surface stable while pressed. Only the outline and
            // label change, so touching a button never makes the background flash.
            p.setColor(0xFF2A3038);
        }
        canvas.drawRoundRect(rect, radius, radius, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp);
        p.setColor(pressed ? accent : (editMode ? 0xAA9AA3B2 : 0x4456606F));
        canvas.drawRoundRect(rect, radius, radius, p);
        p.setStyle(Paint.Style.FILL);

        text.setTextSize(rect.height() * 0.42f);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(editMode ? 0xFF20242C : 0xFFD6DEE9);
        canvas.drawText(label, rect.centerX(),
                rect.centerY() + text.getTextSize() * 0.36f, text);
        text.setColor(Color.WHITE);
    }

    private void drawSticks(Canvas canvas) {
        int left = editMode ? 0xFF98A2B2 : 0xFF00C3FF;
        int right = editMode ? 0xFF98A2B2 : 0xFFFF3C5F;
        float lcx = lStickActive ? lOriginX : lStickX;
        float lcy = lStickActive ? lOriginY : lStickY;
        float rcx = rStickActive ? rOriginX : rStickX;
        float rcy = rStickActive ? rOriginY : rStickY;
        drawStick(canvas, lcx, lcy, lStickR, lx, ly, l3, left, "");
        drawStick(canvas, rcx, rcy, rStickR, rx, ry, r3, right, "");
    }

    private void drawStick(Canvas canvas, float cx, float cy, float radius,
                           float sx, float sy, boolean pressed, int accent, String label) {
        boolean active = Math.abs(sx) > 0.02f || Math.abs(sy) > 0.02f || pressed;

        if (editMode) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x6E8F98A8);
            canvas.drawCircle(cx, cy, radius, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp * 2f);
            p.setColor(0xAA9AA3B2);
            canvas.drawCircle(cx, cy, radius - dp, p);
            p.setStrokeWidth(dp);
            p.setColor(0x669AA3B2);
            canvas.drawCircle(cx, cy, radius * 0.82f, p);

            float cap = radius * 0.64f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x8F9AA3B2);
            canvas.drawCircle(cx, cy, cap, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp * 1.2f);
            p.setColor(0xCCFFFFFF);
            canvas.drawCircle(cx, cy, cap, p);
            return;
        }

        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0F1217);
        canvas.drawCircle(cx, cy, radius, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp * 2f);
        p.setColor(active ? accent : 0xFF39414F);
        p.setAlpha(active ? 190 : 255);
        canvas.drawCircle(cx, cy, radius - dp, p);
        p.setAlpha(255);

        p.setStrokeWidth(dp);
        p.setColor(0x334A5568);
        canvas.drawCircle(cx, cy, radius * 0.82f, p);
        p.setStyle(Paint.Style.FILL);

        float capR = radius * 0.60f;
        float travel = radius * STICK_MAX;
        float ox = cx + sx * travel;
        float oy = cy + sy * travel;

        p.setShader(null);
        p.setColor(0xFF2E343E);
        canvas.drawCircle(ox, oy, capR, p);
        if (pressed) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp * 2f);
            p.setColor(accent);
            canvas.drawCircle(ox, oy, capR - dp * 0.5f, p);
        }

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp * 1.2f);
        p.setColor(pressed ? 0xFFFFFFFF : 0x55606A7C);
        canvas.drawCircle(ox, oy, capR, p);

        p.setStyle(Paint.Style.FILL);

        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(capR * 0.48f);
        text.setColor(pressed ? 0xE60A0C10 : 0x8898A3B5);
        if (label != null && !label.isEmpty()) {
            canvas.drawText(label, ox, oy + text.getTextSize() * 0.36f, text);
        }
        text.setColor(Color.WHITE);
    }

    private void drawL3R3(Canvas canvas) {
        if (!l3r3Visible) return;
        drawTinyButton(canvas, l3X, l3Y, l3R, "L3", l3 || l3Button);
        drawTinyButton(canvas, r3X, r3Y, r3R, "R3", r3 || r3Button);
    }

    private void drawTinyButton(Canvas canvas, float cx, float cy, float radius,
                                String label, boolean pressed) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(editMode ? 0x8F9AA3B2 : 0xFF232833);
        canvas.drawCircle(cx, cy, radius, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp * 1.2f);
        p.setColor(pressed ? 0xFF00E5C0 : (editMode ? 0xAAFFFFFF : 0xFF505A6B));
        canvas.drawCircle(cx, cy, radius, p);
        p.setStyle(Paint.Style.FILL);

        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(radius * 0.72f);
        text.setColor(editMode ? 0xFF20242C : 0xFFB4BECC);
        canvas.drawText(label, cx, cy + text.getTextSize() * 0.34f, text);
        text.setColor(Color.WHITE);
    }

    private void drawDpad(Canvas canvas) {
        p.setShader(null);
        float half = dpadHalf;
        float thick = dpadThick;
        Path horizontal = new Path();
        horizontal.addRoundRect(new RectF(dpadX - half, dpadY - thick / 2f,
                dpadX + half, dpadY + thick / 2f), thick * 0.42f, thick * 0.42f, Path.Direction.CW);
        Path vertical = new Path();
        vertical.addRoundRect(new RectF(dpadX - thick / 2f, dpadY - half,
                dpadX + thick / 2f, dpadY + half), thick * 0.42f, thick * 0.42f, Path.Direction.CW);
        Path path = new Path();
        path.op(horizontal, vertical, Path.Op.UNION);

        p.setStyle(Paint.Style.FILL);
        p.setColor(editMode ? 0x8A9AA3B2 : 0xFF20252E);
        canvas.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp * 1.2f);
        p.setColor(editMode ? 0xAA9AA3B2 : 0xFF414A59);
        canvas.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);

        drawDpadArrow(canvas, dpadX, dpadY - half + thick * 0.30f, 0, up);
        drawDpadArrow(canvas, dpadX, dpadY + half - thick * 0.30f, 2, down);
        drawDpadArrow(canvas, dpadX - half + thick * 0.30f, dpadY, 3, left);
        drawDpadArrow(canvas, dpadX + half - thick * 0.30f, dpadY, 1, right);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp);
        p.setColor(0x334C5768);
        canvas.drawCircle(dpadX, dpadY, thick * 0.16f, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawDpadArrow(Canvas canvas, float cx, float cy, int dir, boolean pressed) {
        float s = dpadThick * 0.19f;
        Path tri = new Path();
        switch (dir) {
            case 0:
                tri.moveTo(cx, cy - s);
                tri.lineTo(cx - s, cy + s * 0.7f);
                tri.lineTo(cx + s, cy + s * 0.7f);
                break;
            case 1:
                tri.moveTo(cx + s, cy);
                tri.lineTo(cx - s * 0.7f, cy - s);
                tri.lineTo(cx - s * 0.7f, cy + s);
                break;
            case 2:
                tri.moveTo(cx, cy + s);
                tri.lineTo(cx - s, cy - s * 0.7f);
                tri.lineTo(cx + s, cy - s * 0.7f);
                break;
            default:
                tri.moveTo(cx - s, cy);
                tri.lineTo(cx + s * 0.7f, cy - s);
                tri.lineTo(cx + s * 0.7f, cy + s);
                break;
        }
        tri.close();
        if (editMode) {
            p.setColor(0xFF20242C);
        } else {
            p.setColor(pressed ? 0xFF00E5C0 : 0xFF7A8597);
        }
        canvas.drawPath(tri, p);
    }

    private void drawAbxy(Canvas canvas) {
        int xColor = editMode ? 0xFFC6CDD8 : 0xFF5AA9FF;
        int aColor = editMode ? 0xFFC6CDD8 : 0xFFFF5C77;
        int bColor = editMode ? 0xFFC6CDD8 : 0xFFFFC857;
        int yColor = editMode ? 0xFFC6CDD8 : 0xFF6EE7B7;
        drawAbxyButton(canvas, xButtonX, xButtonY, xR, "X", x, xColor);
        drawAbxyButton(canvas, aButtonX, aButtonY, aR, "A", a, aColor);
        drawAbxyButton(canvas, bButtonX, bButtonY, bR, "B", b, bColor);
        drawAbxyButton(canvas, yButtonX, yButtonY, yR, "Y", y, yColor);
    }

    private void drawAbxyButton(Canvas canvas, float cx, float cy, float radius, String letter,
                                boolean pressed, int accent) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        if (editMode) {
            p.setColor(0x8F9AA3B2);
        } else {
            // Solid surface stays put on press; accent only appears on the rim/text.
            p.setColor(0xFF20252D);
        }
        canvas.drawCircle(cx, cy, radius, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp * 1.3f);
        p.setColor(pressed ? accent : (editMode ? 0xAAFFFFFF : 0xFF4B5464));
        canvas.drawCircle(cx, cy, radius, p);
        p.setStyle(Paint.Style.FILL);

        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(radius * 1.10f);
        text.setColor(editMode ? 0xFF20242C : accent);
        canvas.drawText(letter, cx, cy + text.getTextSize() * 0.35f, text);
        text.setColor(Color.WHITE);
    }

    private void drawCenterButtons(Canvas canvas) {
        drawSmallCircle(canvas, minusX, minusY, minusR, minus, 0xFF00E5C0);
        drawSmallCircle(canvas, plusX, plusY, plusR, plus, 0xFF00E5C0);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp * 2f);
        p.setColor(editMode ? 0xFF20242C : (minus ? 0xFF00E5C0 : 0xFFE7EDF5));
        canvas.drawLine(minusX - minusR * 0.46f, minusY, minusX + minusR * 0.46f, minusY, p);
        p.setColor(editMode ? 0xFF20242C : (plus ? 0xFF00E5C0 : 0xFFE7EDF5));
        canvas.drawLine(plusX - plusR * 0.46f, plusY, plusX + plusR * 0.46f, plusY, p);
        canvas.drawLine(plusX, plusY - plusR * 0.46f, plusX, plusY + plusR * 0.46f, p);
        p.setStyle(Paint.Style.FILL);

        if (!extrasVisible) return;

        // Home
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF262B34);
        canvas.drawCircle(homeX, homeY, homeR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp * 1.6f);
        p.setColor(home ? 0xFF00E5C0 : 0xFFD8E0EB);
        Path house = new Path();
        house.moveTo(homeX - homeR * 0.38f, homeY - homeR * 0.02f);
        house.lineTo(homeX, homeY - homeR * 0.42f);
        house.lineTo(homeX + homeR * 0.38f, homeY - homeR * 0.02f);
        house.lineTo(homeX + homeR * 0.38f, homeY + homeR * 0.34f);
        house.lineTo(homeX - homeR * 0.38f, homeY + homeR * 0.34f);
        house.close();
        canvas.drawPath(house, p);

        // Capture
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF262B34);
        RectF cap = new RectF(capX - capR, capY - capR, capX + capR, capY + capR);
        canvas.drawRoundRect(cap, capR * 0.32f, capR * 0.32f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp * 1.6f);
        p.setColor(capture ? 0xFF00E5C0 : 0xFFD8E0EB);
        canvas.drawCircle(capX, capY, capR * 0.42f, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawSmallCircle(Canvas canvas, float cx, float cy, float radius,
                                 boolean pressed, int accent) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(editMode ? 0x8F9AA3B2 : 0xFF262B34);
        canvas.drawCircle(cx, cy, radius, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp);
        p.setColor(pressed ? accent : (editMode ? 0xAA9AA3B2 : 0xFF4A5362));
        canvas.drawCircle(cx, cy, radius, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawPlayerLeds(Canvas canvas) {
        float y = h * 0.157f;
        float gap = w * 0.0105f;
        float r = dp * 2.2f;
        for (int i = 0; i < 4; i++) {
            float x = w * 0.5f + (i - 1.5f) * gap;
            p.setColor(i == 0 ? 0xFF00E5C0 : 0xFF2A303B);
            canvas.drawCircle(x, y, r, p);
            if (i == 0) {
                p.setColor(0x5500E5C0);
                canvas.drawCircle(x, y, r * 2.1f, p);
            }
        }
    }

    private void drawBodyLabel(Canvas canvas) {
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(h * 0.016f);
        text.setColor(0xFF37404F);
        canvas.drawText("SWITCH PAD", w * 0.5f, h * 0.498f, text);
        text.setColor(Color.WHITE);
    }

    // ---------------------------------------------------------------- layout

    public void setLayout(PadLayout newLayout) {
        layout = newLayout;
        recomputeGeometry();
        invalidate();
    }

    public void setLayoutFromString(String data) {
        float rw = w > 0 ? w : 1920f;
        float rh = h > 0 ? h : 1080f;
        layout = PadLayout.deserialize(data, rw, rh);
        if (w > 0 && h > 0) recomputeGeometry();
        invalidate();
    }

    public PadLayout getLayout() {
        if (layout == null) {
            layout = PadLayout.defaults(w > 0 ? w : 1920f, h > 0 ? h : 1080f);
        }
        return layout;
    }

    public String getLayoutString() {
        return getLayout().serialize();
    }

    public void setGrid(int px, boolean snap) {
        gridPx = Math.max(4, px);
        gridSnap = snap;
        if (editMode) invalidate();
    }

    public void setHapticsEnabled(boolean enabled) {
        hapticsEnabled = enabled;
    }

    public void setStickClickEnabled(boolean enabled) {
        stickClickEnabled = enabled;
    }

    public void setRelativeStickCenter(boolean enabled) {
        relativeStickCenter = enabled;
    }

    public void setL3R3Visible(boolean visible) {
        l3r3Visible = visible;
        if (!visible && (PadLayout.L3.equals(selectedKey) || PadLayout.R3.equals(selectedKey))) {
            select(null);
        }
        invalidate();
    }

    public void setExtrasVisible(boolean visible) {
        extrasVisible = visible;
        if (!visible && (PadLayout.HOME.equals(selectedKey) || PadLayout.CAPTURE.equals(selectedKey))) {
            select(null);
        }
        invalidate();
    }

    public void setEditorListener(EditorListener listener) {
        editorListener = listener;
    }

    public void setEditMode(boolean editing) {
        editMode = editing;
        pointers.clear();
        a = b = x = y = l = r = zl = zr = minus = plus = home = capture = false;
        l3 = r3 = false;
        l3Button = r3Button = false;
        up = down = left = right = false;
        lx = ly = rx = ry = 0f;
        lStickActive = rStickActive = false;
        selectedKey = null;
        dragging = false;
        longPressFired = false;
        cancelEditorLongPress();
        pinchStartDistance = 0f;
        if (editorListener != null) editorListener.onSelectionChanged(null);
        invalidate();
    }

    public String getSelectedKey() {
        return selectedKey;
    }

    public void select(String key) {
        selectedKey = key;
        if (editorListener != null) editorListener.onSelectionChanged(key);
        invalidate();
    }

    public void changeSelectedScale(float delta) {
        if (selectedKey == null || layout == null) return;
        PadLayout.Item item = layout.get(selectedKey);
        item.scale = Math.max(0.4f, Math.min(2.5f, item.scale + delta));
        recomputeGeometry();
        invalidate();
        if (editorListener != null) editorListener.onLayoutEdited();
    }

    public void setSelectedScale(float scale) {
        if (selectedKey == null || layout == null) return;
        PadLayout.Item item = layout.get(selectedKey);
        item.scale = Math.max(0.4f, Math.min(2.5f, scale));
        recomputeGeometry();
        invalidate();
        if (editorListener != null) editorListener.onLayoutEdited();
    }

    public void resetSelected() {
        if (selectedKey == null) return;
        PadLayout defaults = PadLayout.defaults(w, h);
        PadLayout.Item def = defaults.get(selectedKey);
        PadLayout.Item item = getLayout().get(selectedKey);
        item.cx = def.cx;
        item.cy = def.cy;
        item.scale = def.scale;
        recomputeGeometry();
        invalidate();
        if (editorListener != null) {
            editorListener.onSelectionChanged(selectedKey);
            editorListener.onLayoutEdited();
        }
    }

    public void resetLayout() {
        layout = PadLayout.defaults(w, h);
        selectedKey = null;
        recomputeGeometry();
        invalidate();
        if (editorListener != null) {
            editorListener.onSelectionChanged(null);
            editorListener.onLayoutEdited();
        }
    }

    private String keyForControl(int control) {
        switch (control) {
            case C_LSTICK:
                return PadLayout.LSTICK;
            case C_RSTICK:
                return PadLayout.RSTICK;
            case C_DPAD:
                return PadLayout.DPAD;
            case C_A:
                return PadLayout.A;
            case C_B:
                return PadLayout.B;
            case C_X:
                return PadLayout.X;
            case C_Y:
                return PadLayout.Y;
            case C_ZL:
                return PadLayout.ZL;
            case C_ZR:
                return PadLayout.ZR;
            case C_L:
                return PadLayout.L;
            case C_R:
                return PadLayout.R;
            case C_MINUS:
                return PadLayout.MINUS;
            case C_PLUS:
                return PadLayout.PLUS;
            case C_HOME:
                return PadLayout.HOME;
            case C_CAPTURE:
                return PadLayout.CAPTURE;
            case C_L3:
                return PadLayout.L3;
            case C_R3:
                return PadLayout.R3;
            default:
                return null;
        }
    }

    private boolean handleEditTouch(MotionEvent event) {
        int action = event.getActionMasked();
        float x = event.getX();
        float y = event.getY();

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                cancelEditorLongPress();
                String key = keyForControl(hitTest(x, y));
                if (key == null) {
                    selectedKey = null;
                    dragging = false;
                    if (editorListener != null) editorListener.onSelectionChanged(null);
                } else {
                    selectedKey = key;
                    dragging = true;
                    longPressFired = false;
                    pinchOccurred = false;
                    downX = x;
                    downY = y;
                    dragStartX = x;
                    dragStartY = y;
                    dragStartCx = getLayout().get(key).cx;
                    dragStartCy = getLayout().get(key).cy;
                    if (editorListener != null) editorListener.onSelectionChanged(key);
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);

                    final String pressKey = key;
                    longPressRunnable = () -> {
                        if (dragging && !longPressFired && pressKey.equals(selectedKey)) {
                            longPressFired = true;
                            dragging = false;
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                            if (editorListener != null) editorListener.onScaleRequested(pressKey);
                        }
                    };
                    postDelayed(longPressRunnable, 520);
                }
                pinchStartDistance = 0f;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                cancelEditorLongPress();
                pinchOccurred = true;
                if (selectedKey != null && event.getPointerCount() >= 2) {
                    pinchStartDistance = distance(event, 0, 1);
                    pinchStartScale = getLayout().get(selectedKey).scale;
                    dragging = false;
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (selectedKey == null) return true;
                if (!longPressFired && dragging && dist2(x, y, downX, downY) > sq(dp * 12)) {
                    cancelEditorLongPress();
                }
                if (event.getPointerCount() >= 2) {
                    float now = distance(event, 0, 1);
                    if (pinchStartDistance <= 0f) {
                        pinchStartDistance = now;
                        pinchStartScale = getLayout().get(selectedKey).scale;
                    } else if (now > 0f) {
                        PadLayout.Item item = getLayout().get(selectedKey);
                        item.scale = Math.max(0.4f,
                                Math.min(2.5f, pinchStartScale * (now / pinchStartDistance)));
                        recomputeGeometry();
                        invalidate();
                        if (editorListener != null) editorListener.onLayoutEdited();
                    }
                } else if (dragging) {
                    PadLayout.Item item = getLayout().get(selectedKey);
                    float nx = dragStartCx + (x - dragStartX) / w;
                    float ny = dragStartCy + (y - dragStartY) / h;
                    if (gridSnap) {
                        nx = Math.round(nx * w / gridPx) * gridPx / w;
                        ny = Math.round(ny * h / gridPx) * gridPx / h;
                    }
                    item.cx = Math.max(0.02f, Math.min(0.98f, nx));
                    item.cy = Math.max(0.02f, Math.min(0.98f, ny));
                    recomputeGeometry();
                    invalidate();
                    if (editorListener != null) editorListener.onLayoutEdited();
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                pinchStartDistance = 0f;
                if (event.getPointerCount() > 1) {
                    int remaining = event.getActionIndex() == 0 ? 1 : 0;
                    dragStartX = event.getX(remaining);
                    dragStartY = event.getY(remaining);
                    if (selectedKey != null) {
                        dragStartCx = getLayout().get(selectedKey).cx;
                        dragStartCy = getLayout().get(selectedKey).cy;
                    }
                    dragging = selectedKey != null;
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                cancelEditorLongPress();
                boolean tap = action == MotionEvent.ACTION_UP
                        && selectedKey != null
                        && !longPressFired
                        && !pinchOccurred
                        && dist2(x, y, downX, downY) < sq(dp * 10);
                dragging = false;
                pinchStartDistance = 0f;
                if (tap && editorListener != null) {
                    editorListener.onScaleRequested(selectedKey);
                }
                return true;
            }
            default:
                return true;
        }
    }

    private void cancelEditorLongPress() {
        if (longPressRunnable != null) {
            removeCallbacks(longPressRunnable);
            longPressRunnable = null;
        }
    }

    private float distance(MotionEvent event, int first, int second) {
        float dx = event.getX(first) - event.getX(second);
        float dy = event.getY(first) - event.getY(second);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    // ---------------------------------------------------------------- touch

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (editMode) {
            return handleEditTouch(event);
        }
        int action = event.getActionMasked();
        int index = event.getActionIndex();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int id = event.getPointerId(index);
                float x = event.getX(index);
                float y = event.getY(index);
                int control = hitTest(x, y);
                if (control != C_NONE) {
                    Pointer pointer = new Pointer();
                    pointer.control = control;
                    pointers.put(id, pointer);
                    press(control, x, y, true, pointer);
                    invalidateControl(control);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                boolean full = false;
                for (int i = 0; i < event.getPointerCount(); i++) {
                    Pointer pointer = pointers.get(event.getPointerId(i));
                    if (pointer != null) {
                        move(pointer, event.getX(i), event.getY(i));
                        if (pointer.control == C_LSTICK || pointer.control == C_RSTICK
                                || pointer.control == C_DPAD) {
                            full = true;
                        }
                    }
                }
                if (full) invalidate();
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int id = event.getPointerId(index);
                Pointer pointer = pointers.get(id);
                if (pointer != null) {
                    pointers.remove(id);
                    release(pointer);
                    invalidateControl(pointer.control);
                }
                break;
            }
            case MotionEvent.ACTION_CANCEL: {
                for (int i = 0; i < pointers.size(); i++) {
                    release(pointers.valueAt(i));
                }
                pointers.clear();
                invalidate();
                break;
            }
            default:
                break;
        }
        return true;
    }

    private void invalidateControl(int control) {
        if (w <= 0 || h <= 0) return;
        RectF r = new RectF();
        switch (control) {
            case C_LSTICK:
                r.set(lStickX - lStickR, lStickY - lStickR,
                        lStickX + lStickR, lStickY + lStickR);
                break;
            case C_RSTICK:
                r.set(rStickX - rStickR, rStickY - rStickR,
                        rStickX + rStickR, rStickY + rStickR);
                break;
            case C_DPAD:
                r.set(dpadX - dpadHalf, dpadY - dpadHalf,
                        dpadX + dpadHalf, dpadY + dpadHalf);
                break;
            case C_A:
                r.set(aButtonX - aR, aButtonY - aR, aButtonX + aR, aButtonY + aR);
                break;
            case C_B:
                r.set(bButtonX - bR, bButtonY - bR, bButtonX + bR, bButtonY + bR);
                break;
            case C_X:
                r.set(xButtonX - xR, xButtonY - xR, xButtonX + xR, xButtonY + xR);
                break;
            case C_Y:
                r.set(yButtonX - yR, yButtonY - yR, yButtonX + yR, yButtonY + yR);
                break;
            case C_ZL:
                r.set(zlRect);
                break;
            case C_ZR:
                r.set(zrRect);
                break;
            case C_L:
                r.set(lRect);
                break;
            case C_R:
                r.set(rRect);
                break;
            case C_MINUS:
                r.set(minusX - minusR, minusY - minusR, minusX + minusR, minusY + minusR);
                break;
            case C_PLUS:
                r.set(plusX - plusR, plusY - plusR, plusX + plusR, plusY + plusR);
                break;
            case C_HOME:
                r.set(homeX - homeR, homeY - homeR, homeX + homeR, homeY + homeR);
                break;
            case C_CAPTURE:
                r.set(capX - capR, capY - capR, capX + capR, capY + capR);
                break;
            case C_L3:
                r.set(l3X - l3R, l3Y - l3R, l3X + l3R, l3Y + l3R);
                break;
            case C_R3:
                r.set(r3X - r3R, r3Y - r3R, r3X + r3R, r3Y + r3R);
                break;
            default:
                return;
        }
        r.inset(-dp * 6, -dp * 6);
        invalidate((int) Math.floor(r.left), (int) Math.floor(r.top),
                (int) Math.ceil(r.right), (int) Math.ceil(r.bottom));
    }

    private int hitTest(float x, float y) {
        if (inside(zlRect, x, y, dp * 6)) return C_ZL;
        if (inside(zrRect, x, y, dp * 6)) return C_ZR;
        if (inside(lRect, x, y, dp * 6)) return C_L;
        if (inside(rRect, x, y, dp * 6)) return C_R;

        if (dist2(x, y, minusX, minusY) < sq(minusR * 1.55f)) return C_MINUS;
        if (dist2(x, y, plusX, plusY) < sq(plusR * 1.55f)) return C_PLUS;
        if (extrasVisible && dist2(x, y, homeX, homeY) < sq(homeR * 1.45f)) return C_HOME;
        if (extrasVisible && dist2(x, y, capX, capY) < sq(capR * 1.55f)) return C_CAPTURE;
        if (l3r3Visible && dist2(x, y, l3X, l3Y) < sq(l3R * 1.6f)) return C_L3;
        if (l3r3Visible && dist2(x, y, r3X, r3Y) < sq(r3R * 1.6f)) return C_R3;

        int face = nearestFace(x, y);
        if (face != C_NONE) return face;

        float dx = Math.abs(x - dpadX);
        float dy = Math.abs(y - dpadY);
        if (dx < dpadHalf + dp * 4 && dy < dpadHalf + dp * 4) {
            if (dx < dpadThick * 0.8f || dy < dpadThick * 0.8f) return C_DPAD;
        }

        if (dist2(x, y, lStickX, lStickY) < sq(lStickR * 1.35f)) return C_LSTICK;
        if (dist2(x, y, rStickX, rStickY) < sq(rStickR * 1.35f)) return C_RSTICK;
        return C_NONE;
    }

    private int nearestFace(float x, float y) {
        float[] xs = {xButtonX, aButtonX, bButtonX, yButtonX};
        float[] ys = {xButtonY, aButtonY, bButtonY, yButtonY};
        float[] rs = {xR, aR, bR, yR};
        int[] codes = {C_X, C_A, C_B, C_Y};
        int best = C_NONE;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < codes.length; i++) {
            float d = dist2(x, y, xs[i], ys[i]);
            if (d < sq(rs[i] * 1.25f) && d < bestD) {
                bestD = d;
                best = codes[i];
            }
        }
        return best;
    }

    private boolean inside(RectF rect, float x, float y, float slop) {
        return x >= rect.left - slop && x <= rect.right + slop
                && y >= rect.top - slop && y <= rect.bottom + slop;
    }

    private void press(int control, float px, float py, boolean pressed, Pointer pointer) {
        if (!pressed) return;
        boolean newPress = true;
        switch (control) {
            case C_A:
                newPress = !a || b || x || y;
                a = true;
                b = x = y = false;
                break;
            case C_B:
                newPress = !b || a || x || y;
                b = true;
                a = x = y = false;
                break;
            case C_X:
                newPress = !x || a || b || y;
                x = true;
                a = b = y = false;
                break;
            case C_Y:
                newPress = !y || a || b || x;
                y = true;
                a = b = x = false;
                break;
            case C_L:
                newPress = !l;
                l = true;
                break;
            case C_R:
                newPress = !r;
                r = true;
                break;
            case C_ZL:
                newPress = !zl;
                zl = true;
                break;
            case C_ZR:
                newPress = !zr;
                zr = true;
                break;
            case C_MINUS:
                newPress = !minus;
                minus = true;
                break;
            case C_PLUS:
                newPress = !plus;
                plus = true;
                break;
            case C_HOME:
                newPress = !home;
                home = true;
                break;
            case C_CAPTURE:
                newPress = !capture;
                capture = true;
                break;
            case C_L3:
                newPress = !l3Button;
                l3Button = true;
                break;
            case C_R3:
                newPress = !r3Button;
                r3Button = true;
                break;
            case C_DPAD:
                // Reset stale direction flags on a fresh touch so the haptic
                // always fires when the user presses a D-pad arm (including down).
                this.up = this.down = this.left = this.right = false;
                updateDpad(px, py);
                newPress = this.up || this.down || this.left || this.right;
                break;
            case C_LSTICK:
                pointer.stickButtonArmed = stickClickEnabled
                        && dist2(px, py, lStickX, lStickY) < sq(lStickR * 0.30f);
                lOriginX = relativeStickCenter ? px : lStickX;
                lOriginY = relativeStickCenter ? py : lStickY;
                lStickActive = true;
                lx = 0f;
                ly = 0f;
                if (pointer.stickButtonArmed) {
                    newPress = !l3;
                    l3 = true;
                }
                break;
            case C_RSTICK:
                pointer.stickButtonArmed = stickClickEnabled
                        && dist2(px, py, rStickX, rStickY) < sq(rStickR * 0.30f);
                rOriginX = relativeStickCenter ? px : rStickX;
                rOriginY = relativeStickCenter ? py : rStickY;
                rStickActive = true;
                rx = 0f;
                ry = 0f;
                if (pointer.stickButtonArmed) {
                    newPress = !r3;
                    r3 = true;
                }
                break;
            default:
                break;
        }
        if (newPress && hapticsEnabled) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
    }

    private void move(Pointer pointer, float x, float y) {
        switch (pointer.control) {
            case C_LSTICK:
                if (pointer.stickButtonArmed) {
                    if (dist2(x, y, lStickX, lStickY) > sq(lStickR * 0.44f)) {
                        pointer.stickButtonArmed = false;
                        l3 = false;
                        updateLeftStick(x, y);
                    }
                } else {
                    updateLeftStick(x, y);
                }
                break;
            case C_RSTICK:
                if (pointer.stickButtonArmed) {
                    if (dist2(x, y, rStickX, rStickY) > sq(rStickR * 0.44f)) {
                        pointer.stickButtonArmed = false;
                        r3 = false;
                        updateRightStick(x, y);
                    }
                } else {
                    updateRightStick(x, y);
                }
                break;
            case C_DPAD:
                int beforeDir = (up ? 1 : 0) | (down ? 2 : 0) | (left ? 4 : 0) | (right ? 8 : 0);
                updateDpad(x, y);
                int afterDir = (up ? 1 : 0) | (down ? 2 : 0) | (left ? 4 : 0) | (right ? 8 : 0);
                if (afterDir != beforeDir && afterDir != 0 && hapticsEnabled) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                }
                break;
            default:
                break;
        }
    }

    private void release(Pointer pointer) {
        switch (pointer.control) {
            case C_A:
                a = false;
                break;
            case C_B:
                b = false;
                break;
            case C_X:
                x = false;
                break;
            case C_Y:
                y = false;
                break;
            case C_L:
                l = false;
                break;
            case C_R:
                r = false;
                break;
            case C_ZL:
                zl = false;
                break;
            case C_ZR:
                zr = false;
                break;
            case C_MINUS:
                minus = false;
                break;
            case C_PLUS:
                plus = false;
                break;
            case C_HOME:
                home = false;
                break;
            case C_CAPTURE:
                capture = false;
                break;
            case C_L3:
                l3Button = false;
                break;
            case C_R3:
                r3Button = false;
                break;
            case C_DPAD:
                up = down = left = right = false;
                break;
            case C_LSTICK:
                lx = ly = 0f;
                l3 = false;
                lStickActive = false;
                lOriginX = lStickX;
                lOriginY = lStickY;
                break;
            case C_RSTICK:
                rx = ry = 0f;
                r3 = false;
                rStickActive = false;
                rOriginX = rStickX;
                rOriginY = rStickY;
                break;
            default:
                break;
        }
    }

    private void updateLeftStick(float x, float y) {
        float dx = (x - lOriginX) / (lStickR * STICK_MAX);
        float dy = (y - lOriginY) / (lStickR * STICK_MAX);
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len > 1f) {
            dx /= len;
            dy /= len;
            len = 1f;
        }
        if (len < STICK_DEADZONE) {
            lx = 0f;
            ly = 0f;
        } else {
            lx = dx;
            ly = dy;
        }
    }

    private void updateRightStick(float x, float y) {
        float dx = (x - rOriginX) / (rStickR * STICK_MAX);
        float dy = (y - rOriginY) / (rStickR * STICK_MAX);
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len > 1f) {
            dx /= len;
            dy /= len;
            len = 1f;
        }
        if (len < STICK_DEADZONE) {
            rx = 0f;
            ry = 0f;
        } else {
            rx = dx;
            ry = dy;
        }
    }

    private void updateDpad(float x, float y) {
        float dx = x - dpadX;
        float dy = y - dpadY;
        float threshold = dpadHalf * 0.22f;
        up = dy < -threshold;
        down = dy > threshold;
        left = dx < -threshold;
        right = dx > threshold;
    }

    private static float sq(float v) {
        return v * v;
    }

    private static float dist2(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2;
        float dy = y1 - y2;
        return dx * dx + dy * dy;
    }
}
