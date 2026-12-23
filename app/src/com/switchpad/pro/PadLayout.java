package com.switchpad.pro;

import java.util.LinkedHashMap;
import java.util.Map;

/** Editable, resolution independent positions and sizes for every on-screen control. */
public final class PadLayout {

    public static final String LSTICK = "lstick";
    public static final String RSTICK = "rstick";
    public static final String DPAD = "dpad";
    public static final String A = "a";
    public static final String B = "b";
    public static final String X = "x";
    public static final String Y = "y";
    public static final String ZL = "zl";
    public static final String ZR = "zr";
    public static final String L = "l";
    public static final String R = "r";
    public static final String MINUS = "minus";
    public static final String PLUS = "plus";
    public static final String HOME = "home";
    public static final String CAPTURE = "capture";
    public static final String L3 = "l3";
    public static final String R3 = "r3";

    public static final String[] ALL = {
            LSTICK, RSTICK, DPAD, A, B, X, Y,
            ZL, ZR, L, R, MINUS, PLUS, HOME, CAPTURE, L3, R3
    };

    public static final class Item {
        public float cx;
        public float cy;
        public float scale = 1f;

        Item(float cx, float cy) {
            this.cx = cx;
            this.cy = cy;
        }
    }

    private final Map<String, Item> items = new LinkedHashMap<>();

    public static PadLayout defaults(float w, float h) {
        PadLayout layout = new PadLayout();

        put(layout, LSTICK, w * 0.131f, h * 0.572f, w, h);
        put(layout, RSTICK, w * 0.703f, h * 0.790f, w, h);
        put(layout, DPAD, w * 0.300f, h * 0.780f, w, h);

        float abxyX = w * 0.850f;
        float abxyY = h * 0.515f;
        float gap = h * 0.128f;
        put(layout, X, abxyX, abxyY - gap, w, h);
        put(layout, A, abxyX + gap, abxyY, w, h);
        put(layout, B, abxyX, abxyY + gap, w, h);
        put(layout, Y, abxyX - gap, abxyY, w, h);

        // ZL/ZR and L/R: one 16 px grid cell between the two shoulder rows.
        float shoulderTop = h * 0.0205f;
        float shoulderHeight = h * 0.105f;
        float shoulderGap = 16f;
        rect(layout, ZL,
                w * 0.0605f, shoulderTop,
                w * 0.1955f, shoulderTop + shoulderHeight, w, h);
        rect(layout, ZR,
                w * 0.8045f, shoulderTop,
                w * 0.9395f, shoulderTop + shoulderHeight, w, h);
        float lowerTop = shoulderTop + shoulderHeight + shoulderGap;
        rect(layout, L,
                w * 0.0605f, lowerTop,
                w * 0.1955f, lowerTop + shoulderHeight, w, h);
        rect(layout, R,
                w * 0.8045f, lowerTop,
                w * 0.9395f, lowerTop + shoulderHeight, w, h);

        put(layout, MINUS, w * 0.280f, h * 0.120f, w, h);
        put(layout, PLUS, w * 0.710f, h * 0.120f, w, h);
        put(layout, HOME, w * 0.552f, h * 0.610f, w, h);
        put(layout, CAPTURE, w * 0.448f, h * 0.610f, w, h);
        put(layout, L3, w * 0.435f, h * 0.117f, w, h);
        put(layout, R3, w * 0.565f, h * 0.117f, w, h);
        return layout;
    }

    private static void put(PadLayout layout, String key, float x, float y, float w, float h) {
        layout.items.put(key, new Item(x / w, y / h));
    }

    private static void rect(PadLayout layout, String key,
                             float left, float top, float right, float bottom,
                             float w, float h) {
        layout.items.put(key, new Item((left + right) * 0.5f / w, (top + bottom) * 0.5f / h));
    }

    public Item get(String key) {
        Item item = items.get(key);
        if (item == null) {
            item = new Item(0.5f, 0.5f);
            items.put(key, item);
        }
        return item;
    }

    /** Swaps A with B and X with Y, converting between Switch and Xbox face layouts. */
    public void swapFacePositions() {
        swap(A, B);
        swap(X, Y);
    }

    private void swap(String first, String second) {
        Item a = items.get(first);
        Item b = items.get(second);
        if (a == null || b == null) return;
        items.put(first, b);
        items.put(second, a);
    }

    public PadLayout copy() {
        PadLayout copy = new PadLayout();
        for (Map.Entry<String, Item> e : items.entrySet()) {
            Item item = new Item(e.getValue().cx, e.getValue().cy);
            item.scale = e.getValue().scale;
            copy.items.put(e.getKey(), item);
        }
        return copy;
    }

    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (String key : ALL) {
            Item item = get(key);
            if (sb.length() > 0) sb.append(';');
            sb.append(key).append(':')
                    .append(trim(item.cx)).append(',')
                    .append(trim(item.cy)).append(',')
                    .append(trim(item.scale));
        }
        return sb.toString();
    }

    public static PadLayout deserialize(String data, float w, float h) {
        PadLayout layout = defaults(w, h);
        if (data == null || data.trim().isEmpty()) return layout;
        String[] parts = data.split(";");
        for (String part : parts) {
            int colon = part.indexOf(':');
            if (colon <= 0) continue;
            String key = part.substring(0, colon);
            String[] values = part.substring(colon + 1).split(",");
            if (values.length < 2) continue;
            try {
                Item item = layout.get(key);
                item.cx = clamp01(Float.parseFloat(values[0]));
                item.cy = clamp01(Float.parseFloat(values[1]));
                if (values.length > 2) {
                    item.scale = Math.max(0.4f, Math.min(2.5f, Float.parseFloat(values[2])));
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return layout;
    }

    private static String trim(float value) {
        return String.format(java.util.Locale.US, "%.4f", value);
    }

    private static float clamp01(float value) {
        return Math.max(0.02f, Math.min(0.98f, value));
    }
}
