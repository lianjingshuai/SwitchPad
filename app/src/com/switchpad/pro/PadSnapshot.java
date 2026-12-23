package com.switchpad.pro;

/** Immutable snapshot of the on-screen controller state, safe to read from the Bluetooth thread. */
public final class PadSnapshot {
    public static final int BTN_A = 1;
    public static final int BTN_B = 1 << 1;
    public static final int BTN_X = 1 << 2;
    public static final int BTN_Y = 1 << 3;
    public static final int BTN_L = 1 << 4;
    public static final int BTN_R = 1 << 5;
    public static final int BTN_ZL = 1 << 6;
    public static final int BTN_ZR = 1 << 7;
    public static final int BTN_MINUS = 1 << 8;
    public static final int BTN_PLUS = 1 << 9;
    public static final int BTN_L3 = 1 << 10;
    public static final int BTN_R3 = 1 << 11;
    public static final int BTN_HOME = 1 << 12;
    public static final int BTN_CAPTURE = 1 << 13;

    public static final PadSnapshot IDLE = new PadSnapshot(0, 15, 0f, 0f, 0f, 0f);

    public final int buttons;
    /** HID hat switch: 0=up, 1=up-right ... 7=up-left, 15=neutral. */
    public final int hat;
    public final float lx;
    public final float ly;
    public final float rx;
    public final float ry;

    /** DSU-ready motion, in degrees/second and g. */
    public final float gyroPitch;
    public final float gyroYaw;
    public final float gyroRoll;
    public final float accelX;
    public final float accelY;
    public final float accelZ;

    public PadSnapshot(int buttons, int hat, float lx, float ly, float rx, float ry) {
        this(buttons, hat, lx, ly, rx, ry, 0f, 0f, 0f, 0f, 0f, 0f);
    }

    public PadSnapshot(int buttons, int hat, float lx, float ly, float rx, float ry,
                       float gyroPitch, float gyroYaw, float gyroRoll,
                       float accelX, float accelY, float accelZ) {
        this.buttons = buttons;
        this.hat = hat;
        this.lx = lx;
        this.ly = ly;
        this.rx = rx;
        this.ry = ry;
        this.gyroPitch = gyroPitch;
        this.gyroYaw = gyroYaw;
        this.gyroRoll = gyroRoll;
        this.accelX = accelX;
        this.accelY = accelY;
        this.accelZ = accelZ;
    }

    public PadSnapshot withMotion(float gp, float gy, float gr, float ax, float ay, float az) {
        return new PadSnapshot(buttons, hat, lx, ly, rx, ry, gp, gy, gr, ax, ay, az);
    }

    /** Eden maps Xbox face buttons by position; swap for Switch-style labels. */
    public PadSnapshot withFaceSwap() {
        int out = buttons & ~(BTN_A | BTN_B | BTN_X | BTN_Y);
        if (has(BTN_A)) out |= BTN_B;
        if (has(BTN_B)) out |= BTN_A;
        if (has(BTN_X)) out |= BTN_Y;
        if (has(BTN_Y)) out |= BTN_X;
        return new PadSnapshot(out, hat, lx, ly, rx, ry,
                gyroPitch, gyroYaw, gyroRoll, accelX, accelY, accelZ);
    }

    public boolean has(int bit) {
        return (buttons & bit) != 0;
    }
}
