package com.switchpad.pro;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Surface;

/**
 * Reads the phone gyroscope/accelerometer and exposes DSU-compatible motion
 * values: gyro in degrees/second and acceleration in g.
 */
public final class MotionSource implements SensorEventListener {
    /** Temporary switch until the phone/landscape axis mapping is verified. */
    public static final boolean DISABLED = true;

    private static final float MPS2_TO_G = 1f / 9.8066f;
    private static final float BIAS_TRACK_RATE = 0.002f;
    private static final float BIAS_NEAR_ZERO = 2.0f;
    private static final float GYRO_DEADZONE_DPS = 0.25f;

    private final SensorManager manager;
    private final Sensor gyro;
    private final Sensor accel;
    private boolean running;

    private final float[] gyroBias = new float[3];
    private volatile int displayRotation = Surface.ROTATION_0;

    private volatile float gyroPitch;
    private volatile float gyroYaw;
    private volatile float gyroRoll;
    private volatile float accelX;
    private volatile float accelY;
    private volatile float accelZ;

    public MotionSource(Context context) {
        manager = (SensorManager) context.getApplicationContext()
                .getSystemService(Context.SENSOR_SERVICE);
        gyro = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        accel = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    }

    public void setDisplayRotation(int rotation) {
        displayRotation = rotation;
    }

    public boolean hasSensor() {
        return gyro != null || accel != null;
    }

    public boolean hasGyro() {
        return gyro != null;
    }

    public void start() {
        if (DISABLED || running || manager == null) return;
        running = true;
        if (accel != null) {
            manager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
        }
        if (gyro != null) {
            manager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME);
        }
    }

    public void stop() {
        if (!running || manager == null) return;
        manager.unregisterListener(this);
        running = false;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            float[] v = screenVector(
                    (float) Math.toDegrees(event.values[0]),
                    (float) Math.toDegrees(event.values[1]),
                    (float) Math.toDegrees(event.values[2]));
            float gx = filteredGyro(v[0], 0);
            float gy = filteredGyro(v[1], 1);
            float gz = filteredGyro(v[2], 2);
            gyroPitch = gx;
            gyroYaw = -gz;
            gyroRoll = gy;
        } else if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            // Rotate the phone vector into the current landscape screen frame.
            float[] v = screenVector(
                    event.values[0] * MPS2_TO_G,
                    event.values[1] * MPS2_TO_G,
                    event.values[2] * MPS2_TO_G);
            // DSU/Eden maps accel as x, -z, y internally; invert that here.
            accelX = v[0];
            accelY = v[2];
            accelZ = -v[1];
        }
    }

    /** Rotates a device-frame vector into the current screen/landscape frame. */
    private float[] screenVector(float x, float y, float z) {
        switch (displayRotation) {
            case Surface.ROTATION_90:
                return new float[]{y, -x, z};
            case Surface.ROTATION_180:
                return new float[]{-x, -y, z};
            case Surface.ROTATION_270:
                return new float[]{-y, x, z};
            default:
                return new float[]{x, y, z};
        }
    }

    /**
     * Removes the phone's slowly changing gyro bias. Without this the emulator's
     * motion cube keeps drifting even when the phone is lying still.
     */
    private float filteredGyro(float raw, int axis) {
        float bias = gyroBias[axis];
        float delta = raw - bias;
        if (Math.abs(delta) < BIAS_NEAR_ZERO) {
            bias += delta * BIAS_TRACK_RATE;
            gyroBias[axis] = bias;
        }
        float value = raw - bias;
        return Math.abs(value) < GYRO_DEADZONE_DPS ? 0f : value;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    public float gyroPitch() { return gyroPitch; }
    public float gyroYaw() { return gyroYaw; }
    public float gyroRoll() { return gyroRoll; }
    public float accelX() { return accelX; }
    public float accelY() { return accelY; }
    public float accelZ() { return accelZ; }
}