package com.switchpad.pro;

import android.os.SystemClock;

/**
 * Minimal Nintendo Switch Pro Controller Bluetooth protocol.
 *
 * <p>The host (Windows + SDL / Eden) sends subcommands in output report 0x01 and
 * expects a 0x21 reply for each one. Once it asks for full mode (0x30) we stream
 * 49-byte state reports at roughly 60 Hz.</p>
 *
 * <p>This mode is experimental: Android does not expose the Bluetooth vendor /
 * product id, so Windows may not label the device as a real Pro Controller even
 * though the HID descriptor and protocol match.</p>
 */
final class SwitchProtocol {

    private static final byte ACK_SIMPLE = (byte) 0x80;
    private static final byte ACK_DATA = (byte) 0x81;
    private static final byte ACK_INFO = (byte) 0x82;
    private static final byte ACK_TRIGGER = (byte) 0x83;
    private static final byte ACK_SPI = (byte) 0x90;
    private static final byte ACK_NFC = (byte) 0xA0;
    private static final byte ACK_LIGHTS = (byte) 0xB0;

    private final HidController hid;
    private final byte[] eeprom;
    private final byte[] mac;

    private boolean connected;
    private boolean fullMode;
    private long lastSimple;
    private long lastFull;
    private int timer;
    private int lights = 0x01;
    private PadSnapshot last = PadSnapshot.IDLE;

    SwitchProtocol(HidController hid, byte[] eeprom, byte[] mac) {
        this.hid = hid;
        this.eeprom = eeprom;
        this.mac = mac;
    }

    synchronized void onConnected() {
        connected = true;
        fullMode = false;
        timer = 0;
        lastSimple = 0;
        lastFull = 0;
        last = PadSnapshot.IDLE;
    }

    synchronized void onDisconnected() {
        connected = false;
        fullMode = false;
    }

    synchronized void send(PadSnapshot snapshot) {
        if (!connected) return;
        last = snapshot;
        long now = SystemClock.uptimeMillis();
        if (!fullMode) {
            if (now - lastSimple >= 100) {
                hid.sendRaw(0x3F, buildSimple(snapshot));
                lastSimple = now;
            }
        } else if (now - lastFull >= 16) {
            hid.sendRaw(0x30, buildFull(snapshot));
            lastFull = now;
        }
    }

    synchronized byte[] getReport(byte id) {
        if (id == 0x30) {
            return buildFull(last);
        }
        if (id == 0x3F || id == 0x01) {
            return buildSimple(last);
        }
        return buildSimple(last);
    }

    synchronized void onOutputReport(byte reportId, byte[] data) {
        if (reportId != 0x01 || data == null || data.length < 10) {
            return;
        }
        int sub = data[9] & 0xFF;
        switch (sub) {
            case 0x01: { // Bluetooth manual pairing
                int type = data.length > 10 ? data[10] & 0xFF : 0;
                if (type == 0x01) {
                    byte[] out = new byte[32];
                    out[0] = 0x01;
                    for (int i = 0; i < 6; i++) out[1 + i] = mac[5 - i];
                    reply(ACK_DATA, (byte) 0x01, out);
                } else if (type == 0x02) {
                    byte[] out = new byte[16];
                    for (int i = 0; i < out.length; i++) out[i] = (byte) 0xAA;
                    reply(ACK_DATA, (byte) 0x01, out);
                } else {
                    reply(ACK_SIMPLE, (byte) 0x01, null);
                }
                break;
            }
            case 0x02: { // Device info
                byte[] info = new byte[12];
                info[0] = 0x04;
                info[1] = 0x21;
                info[2] = 0x03; // Pro Controller
                info[3] = 0x02;
                for (int i = 0; i < 6; i++) info[4 + i] = mac[5 - i];
                info[10] = 0x01;
                info[11] = eeprom.length > 0x601B ? eeprom[0x601B] : 0x01;
                reply(ACK_INFO, (byte) 0x02, info);
                break;
            }
            case 0x03: { // Set input report mode
                int reportMode = data.length > 10 ? data[10] & 0xFF : 0x3F;
                if (reportMode == 0x30 || reportMode == 0x31) {
                    fullMode = true;
                    lastFull = 0;
                } else if (reportMode == 0x3F) {
                    fullMode = false;
                    lastSimple = 0;
                }
                reply(ACK_SIMPLE, (byte) 0x03, null);
                break;
            }
            case 0x04: // Trigger buttons elapsed time
                reply(ACK_TRIGGER, (byte) 0x04, null);
                break;
            case 0x08: // Shipment low power state
                reply(ACK_SIMPLE, (byte) 0x08, null);
                break;
            case 0x10: { // SPI flash read
                int address = u32(data, 10);
                int len = data.length > 14 ? data[14] & 0xFF : 0;
                int copy = Math.min(len, 29);
                byte[] out = new byte[5 + copy];
                for (int i = 0; i < 4; i++) out[i] = data[10 + i];
                out[4] = (byte) len;
                for (int i = 0; i < copy; i++) {
                    int pos = (address + i) & (eeprom.length - 1);
                    out[5 + i] = eeprom.length > 0 ? eeprom[pos] : 0;
                }
                reply(ACK_SPI, (byte) 0x10, out);
                break;
            }
            case 0x11: { // SPI flash write
                int address = u32(data, 10);
                int len = data.length > 14 ? data[14] & 0xFF : 0;
                for (int i = 0; i < len && 15 + i < data.length; i++) {
                    int pos = (address + i) & (eeprom.length - 1);
                    if (eeprom.length > 0) eeprom[pos] = data[15 + i];
                }
                reply(ACK_SIMPLE, (byte) 0x11, null);
                break;
            }
            case 0x21: // NFC/IR MCU config
            case 0x22: // NFC/IR MCU state
                reply(ACK_NFC, (byte) sub, null);
                break;
            case 0x30: // Set player lights
                if (data.length > 10) lights = data[10] & 0xFF;
                reply(ACK_SIMPLE, (byte) 0x30, null);
                break;
            case 0x31: { // Get player lights
                reply(ACK_LIGHTS, (byte) 0x31, new byte[]{(byte) lights});
                break;
            }
            case 0x40: // Enable IMU
            case 0x41: // IMU sensitivity
            case 0x48: // Enable vibration
            case 0x00: // Controller state
            default:
                reply(ACK_SIMPLE, (byte) sub, null);
                break;
        }
    }

    private void reply(byte ack, byte subCommand, byte[] payload) {
        if (!connected) return;
        byte[] buffer = new byte[48];
        buffer[0] = (byte) (timer++ & 0xFF);
        buffer[1] = (byte) 0x8E; // full battery, connected
        fillFullButtons(last, buffer, 2);
        buffer[11] = (byte) 0xB0;
        buffer[12] = ack;
        buffer[13] = subCommand;
        if (payload != null) {
            int n = Math.min(payload.length, 34);
            System.arraycopy(payload, 0, buffer, 14, n);
        }
        hid.sendRaw(0x21, buffer);
    }

    private void fillFullButtons(PadSnapshot s, byte[] b, int index) {
        b[index] = 0;
        b[index + 1] = 0;
        b[index + 2] = 0;

        if (s.has(PadSnapshot.BTN_Y)) b[index] |= 0x01;
        if (s.has(PadSnapshot.BTN_X)) b[index] |= 0x02;
        if (s.has(PadSnapshot.BTN_B)) b[index] |= 0x04;
        if (s.has(PadSnapshot.BTN_A)) b[index] |= 0x08;
        if (s.has(PadSnapshot.BTN_R)) b[index] |= 0x40;
        if (s.has(PadSnapshot.BTN_ZR)) b[index] |= 0x80;

        if (s.has(PadSnapshot.BTN_MINUS)) b[index + 1] |= 0x01;
        if (s.has(PadSnapshot.BTN_PLUS)) b[index + 1] |= 0x02;
        if (s.has(PadSnapshot.BTN_R3)) b[index + 1] |= 0x04;
        if (s.has(PadSnapshot.BTN_L3)) b[index + 1] |= 0x08;
        if (s.has(PadSnapshot.BTN_HOME)) b[index + 1] |= 0x10;
        if (s.has(PadSnapshot.BTN_CAPTURE)) b[index + 1] |= 0x20;

        if (s.has(PadSnapshot.BTN_L)) b[index + 2] |= 0x40;
        if (s.has(PadSnapshot.BTN_ZL)) b[index + 2] |= 0x80;

        int hat = s.hat;
        if (hat == 0 || hat == 1 || hat == 7) b[index + 2] |= 0x02; // up
        if (hat == 4 || hat == 3 || hat == 5) b[index + 2] |= 0x01; // down
        if (hat == 2 || hat == 1 || hat == 3) b[index + 2] |= 0x04; // right
        if (hat == 6 || hat == 5 || hat == 7) b[index + 2] |= 0x08; // left

        int sx = stick12(s.lx);
        int sy = stick12(s.ly);
        b[index + 3] = (byte) (sx & 0xFF);
        b[index + 4] = (byte) (((sx >> 8) & 0x0F) | ((sy & 0x0F) << 4));
        b[index + 5] = (byte) ((sy >> 4) & 0xFF);

        int rx = stick12(s.rx);
        int ry = stick12(s.ry);
        b[index + 6] = (byte) (rx & 0xFF);
        b[index + 7] = (byte) (((rx >> 8) & 0x0F) | ((ry & 0x0F) << 4));
        b[index + 8] = (byte) ((ry >> 4) & 0xFF);
    }

    private byte[] buildFull(PadSnapshot s) {
        byte[] buffer = new byte[48];
        buffer[0] = (byte) (timer++ & 0xFF);
        buffer[1] = (byte) 0x8E;
        fillFullButtons(s, buffer, 2);
        buffer[11] = (byte) 0xB0;
        // bytes 12..47: three IMU samples, left at zero
        return buffer;
    }

    private byte[] buildSimple(PadSnapshot s) {
        byte[] buffer = new byte[11];
        buffer[0] = (byte) (s.buttons & 0xFF);
        buffer[1] = (byte) ((s.buttons >> 8) & 0xFF);
        buffer[2] = (byte) (s.hat & 0x0F);
        putShort(buffer, 3, s.lx);
        putShort(buffer, 5, s.ly);
        putShort(buffer, 7, s.rx);
        putShort(buffer, 9, s.ry);
        return buffer;
    }

    private static void putShort(byte[] b, int off, float v) {
        int value = Math.round(v * 32767f);
        b[off] = (byte) (value & 0xFF);
        b[off + 1] = (byte) ((value >> 8) & 0xFF);
    }

    private static int stick12(float value) {
        int v = Math.round((value + 1f) * 0.5f * 4095f);
        if (v < 0) v = 0;
        if (v > 4095) v = 4095;
        return v;
    }

    private static int u32(byte[] data, int offset) {
        if (data.length < offset + 4) return 0;
        return (data[offset] & 0xFF)
                | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16)
                | ((data[offset + 3] & 0xFF) << 24);
    }
}
