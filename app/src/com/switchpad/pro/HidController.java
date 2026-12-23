package com.switchpad.pro;

import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.DhcpInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.DataOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Wi-Fi transport. The phone broadcasts a discovery packet; the receiver
 * answers with its machine name and then receives 125 Hz input packets over
 * UDP. Bluetooth HID is intentionally not used.
 */
public class HidController {

    private static final String TAG = "SwitchPadWiFi";
    private static final int INPUT_PORT = 26761;
    private static final int DISCOVERY_PORT = 26762;
    private static final byte[] MAGIC = {(byte) 'S', (byte) 'P', (byte) 'A', (byte) 'D'};

    public enum Mode { STANDARD, SWITCH_PRO }

    public interface Listener {
        void onStateChanged(State state);

        void onMessage(String message);
    }

    public interface PadProvider {
        PadSnapshot snapshot();
    }

    public static final class State {
        public boolean bluetoothOn = true;
        public boolean profileReady;
        public boolean registered;
        public boolean connected;
        public boolean connecting;
        public String deviceName;
        public String lastError;
    }

    private final Context context;
    private final Listener listener;
    private final PadProvider padProvider;
    private final SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final byte[] deviceId = new byte[16];
    private volatile String deviceName;

    private volatile boolean running;
    private volatile boolean manualDisconnect;
    private volatile boolean autoConnectEnabled = true;
    private volatile boolean connected;
    private volatile boolean connecting;
    private volatile InetAddress serverAddress;
    private volatile String serverName;
    private volatile String lastError;
    private volatile int sequence;
    private volatile boolean foreground = true;

    private DatagramSocket discoverySocket;
    private DatagramSocket inputSocket;
    private WifiManager.MulticastLock multicastLock;
    private Thread discoveryThread;
    private Thread senderThread;
    private ServerSocket tcpServer;
    private Thread tcpAcceptThread;
    private final List<TcpClient> tcpClients =
            Collections.synchronizedList(new ArrayList<>());

    public HidController(Context context, Listener listener, PadProvider padProvider,
                         Mode mode, String savedMac) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.padProvider = padProvider;
        this.prefs = this.context.getSharedPreferences("switchpad", Context.MODE_PRIVATE);
        loadDeviceId();
        String savedName = prefs.getString("phone_name", null);
        deviceName = savedName == null || savedName.trim().isEmpty()
                ? defaultDeviceName()
                : cleanDeviceName(savedName);
    }

    public String getDeviceName() {
        return deviceName;
    }

    /**
     * Sets the name shown in the receiver. An empty name resets to the default
     * model + short id, so several identical phones can still be told apart.
     */
    public void setDeviceName(String name) {
        String clean = cleanDeviceName(name);
        if (clean.isEmpty()) {
            prefs.edit().remove("phone_name").apply();
            deviceName = defaultDeviceName();
        } else {
            prefs.edit().putString("phone_name", clean).apply();
            deviceName = clean;
        }
        publish();
    }

    public void start() {
        if (running) {
            if (manualDisconnect) {
                publish();
                return;
            }
            startTcpServer();
            publish();
            return;
        }
        running = true;
        connecting = true;
        lastError = null;
        acquireMulticastLock();
        createSockets();
        discoveryThread = new Thread(this::discoveryLoop, "SwitchPad-Discovery");
        discoveryThread.setDaemon(true);
        discoveryThread.start();
        startTcpServer();
        senderThread = new Thread(this::senderLoop, "SwitchPad-WiFiTx");
        senderThread.setDaemon(true);
        senderThread.start();
        publish();
    }

    public void setAutoConnectEnabled(boolean enabled) {
        autoConnectEnabled = enabled;
        if (!enabled) {
            connected = false;
            serverAddress = null;
            serverName = null;
            publish();
        }
    }

    public void setMode(Mode mode) {
        // The network protocol always carries the standard report.
    }

    public void setForeground(boolean value) {
        foreground = value;
    }

    public void onForegroundResumed() {
        if (!manualDisconnect) start();
    }

    public void onBluetoothStateChanged(int state) {
        // Kept for the existing activity API; Wi-Fi threads manage state.
        if (!manualDisconnect) start();
    }

    public void permissionDenied() {
    }

    void sendRaw(int reportId, byte[] data) {
        // Legacy Switch protocol is not used over Wi-Fi.
    }

    public void connect(BluetoothDevice ignored) {
        manualDisconnect = false;
        start();
    }

    /** Re-enables the Wi-Fi link after the user pressed "断开". */
    public void reconnect() {
        manualDisconnect = false;
        if (!running) {
            start();
            return;
        }
        connected = false;
        connecting = true;
        serverAddress = null;
        serverName = null;
        closeTcp();
        startTcpServer();
        publish();
    }

    public void disconnect() {
        manualDisconnect = true;
        connected = false;
        connecting = false;
        serverAddress = null;
        serverName = null;
        closeTcp();
        publish();
    }

    public boolean isBluetoothEnabled() {
        return true;
    }

    public String getSavedMac() {
        return null;
    }

    public List<BluetoothDevice> bondedDevices() {
        return new ArrayList<>();
    }

    public void destroy() {
        running = false;
        manualDisconnect = true;
        closeTcp();
        closeSockets();
        releaseMulticastLock();
    }

    private void createSockets() {
        try {
            if (discoverySocket == null) {
                discoverySocket = new DatagramSocket();
                discoverySocket.setBroadcast(true);
                discoverySocket.setSoTimeout(700);
            }
            if (inputSocket == null) {
                inputSocket = new DatagramSocket();
            }
        } catch (Throwable t) {
            lastError = "Wi-Fi 初始化失败: " + t.getMessage();
            Log.e(TAG, "socket init", t);
        }
    }

    private void closeSockets() {
        try {
            if (discoverySocket != null) discoverySocket.close();
        } catch (Throwable ignored) {
        }
        try {
            if (inputSocket != null) inputSocket.close();
        } catch (Throwable ignored) {
        }
        discoverySocket = null;
        inputSocket = null;
    }

    private void discoveryLoop() {
        byte[] request = new byte[6];
        System.arraycopy(MAGIC, 0, request, 0, 4);
        request[4] = 1;
        request[5] = 2;
        while (running) {
            if (!autoConnectEnabled || manualDisconnect) {
                sleep(300);
                continue;
            }
            if (serverAddress == null) {
                connecting = true;
                publish();
                sendDiscovery(request);
                try {
                    if (discoverySocket == null) {
                        sleep(1000);
                        continue;
                    }
                    byte[] buf = new byte[128];
                    DatagramPacket packet = new DatagramPacket(buf, buf.length);
                    discoverySocket.receive(packet);
                    parseDiscovery(packet);
                } catch (SocketTimeoutException ignored) {
                } catch (Throwable t) {
                    if (running) lastError = "搜索电脑失败: " + t.getMessage();
                }
            }
            sleep(1000);
        }
    }

    private void sendDiscovery(byte[] request) {
        try {
            if (discoverySocket == null) return;
            DatagramPacket packet = new DatagramPacket(request, request.length,
                    InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT);
            discoverySocket.send(packet);
            InetAddress subnet = subnetBroadcast();
            if (subnet != null && !subnet.equals(packet.getAddress())) {
                discoverySocket.send(new DatagramPacket(request, request.length,
                        subnet, DISCOVERY_PORT));
            }
        } catch (Throwable t) {
            if (running) lastError = "发送搜索失败: " + t.getMessage();
        }
    }

    private InetAddress subnetBroadcast() {
        try {
            WifiManager wm = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            DhcpInfo info = wm == null ? null : wm.getDhcpInfo();
            if (info == null || info.ipAddress == 0 || info.netmask == 0) return null;
            int broadcast = (info.ipAddress & info.netmask) | ~info.netmask;
            byte[] addr = new byte[]{
                    (byte) (broadcast & 0xff),
                    (byte) ((broadcast >> 8) & 0xff),
                    (byte) ((broadcast >> 16) & 0xff),
                    (byte) ((broadcast >> 24) & 0xff)
            };
            return InetAddress.getByAddress(addr);
        } catch (Throwable t) {
            return null;
        }
    }

    private void parseDiscovery(DatagramPacket packet) {
        byte[] data = packet.getData();
        int len = packet.getLength();
        if (len < 7 || data[0] != MAGIC[0] || data[1] != MAGIC[1]
                || data[2] != MAGIC[2] || data[3] != MAGIC[3] || data[5] != 3) return;
        int nameLen = data[6] & 0xff;
        String name = new String(data, 7, Math.min(nameLen, len - 7),
                StandardCharsets.UTF_8);
        serverAddress = packet.getAddress();
        serverName = name.isEmpty() ? "电脑" : name;
        connected = true;
        connecting = false;
        lastError = null;
        Log.i(TAG, "discovered " + serverName + " "
                + serverAddress.getHostAddress());
        publish();
    }

    private void senderLoop() {
        while (running) {
            if (!autoConnectEnabled || manualDisconnect) {
                sleep(120);
                continue;
            }
            InetAddress address = serverAddress;
            try {
                PadSnapshot s = padProvider.snapshot();
                byte[] data = buildPacket(s);
                if (address != null && inputSocket != null) {
                    inputSocket.send(new DatagramPacket(data, data.length, address, INPUT_PORT));
                }
                sendTcp(data);
                if (!connected && (address != null || !tcpClients.isEmpty())) {
                    connected = true;
                    connecting = false;
                    publish();
                }
            } catch (Throwable t) {
                connected = false;
                connecting = true;
                serverAddress = null;
                serverName = null;
                lastError = "连接中断，正在重新搜索";
                publish();
            }
            sleep(8);
        }
    }

    private void startTcpServer() {
        try {
            if (tcpServer != null) return;
            final ServerSocket server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(INPUT_PORT));
            tcpServer = server;
            tcpAcceptThread = new Thread(() -> {
                while (running) {
                    try {
                        Socket socket = server.accept();
                        socket.setTcpNoDelay(true);
                        TcpClient client = new TcpClient();
                        client.socket = socket;
                        client.out = new DataOutputStream(socket.getOutputStream());
                        tcpClients.add(client);
                        connected = true;
                        connecting = false;
                        if (serverName == null) serverName = "电脑";
                        Log.i(TAG, "TCP receiver connected " + socket.getRemoteSocketAddress());
                        publish();
                    } catch (Throwable t) {
                        // closeTcp() replaces the listener; only the thread that owns
                        // the current socket may keep accepting.
                        if (!running || tcpServer != server) break;
                        sleep(200);
                    }
                }
            }, "SwitchPad-TCP");
            tcpAcceptThread.setDaemon(true);
            tcpAcceptThread.start();
        } catch (Throwable t) {
            Log.w(TAG, "TCP server failed: " + t.getMessage());
        }
    }

    private void sendTcp(byte[] data) {
        synchronized (tcpClients) {
            for (int i = tcpClients.size() - 1; i >= 0; i--) {
                TcpClient c = tcpClients.get(i);
                try {
                    c.out.writeInt(data.length);
                    c.out.write(data);
                    c.out.flush();
                } catch (Throwable t) {
                    tcpClients.remove(i);
                    try { c.socket.close(); } catch (Throwable ignored) { }
                }
            }
        }
        if (tcpClients.isEmpty() && serverAddress == null && connected && !manualDisconnect) {
            connected = false;
            connecting = true;
            publish();
        }
    }

    private void closeTcp() {
        try { if (tcpServer != null) tcpServer.close(); } catch (Throwable ignored) { }
        tcpServer = null;
        synchronized (tcpClients) {
            for (TcpClient c : tcpClients) {
                try { c.socket.close(); } catch (Throwable ignored) { }
            }
            tcpClients.clear();
        }
    }

    private static final class TcpClient {
        Socket socket;
        DataOutputStream out;
    }

    private byte[] buildPacket(PadSnapshot s) {
        byte[] name = deviceName.getBytes(StandardCharsets.UTF_8);
        int nameLen = Math.min(name.length, 40);
        ByteBuffer b = ByteBuffer.allocate(26 + 1 + nameLen + 4 + 1 + 8 + 24);
        b.order(ByteOrder.LITTLE_ENDIAN);
        b.put(MAGIC);
        b.put((byte) 1);
        b.put((byte) 1);
        b.putInt(sequence++);
        b.put(deviceId);
        b.put((byte) nameLen);
        b.put(name, 0, nameLen);
        b.putInt(s.buttons);
        b.put((byte) s.hat);
        b.putShort(toShort(s.lx));
        b.putShort(toShort(s.ly));
        b.putShort(toShort(s.rx));
        b.putShort(toShort(s.ry));
        b.putFloat(s.gyroPitch);
        b.putFloat(s.gyroYaw);
        b.putFloat(s.gyroRoll);
        b.putFloat(s.accelX);
        b.putFloat(s.accelY);
        b.putFloat(s.accelZ);
        return b.array();
    }

    private static short toShort(float value) {
        float v = Math.max(-1f, Math.min(1f, value));
        return (short) Math.round(v * 32767f);
    }

    private void publish() {
        final State state = new State();
        state.bluetoothOn = true;
        state.profileReady = running;
        state.registered = discoverySocket != null;
        state.connected = connected;
        state.connecting = connecting || (!connected && !manualDisconnect);
        state.deviceName = serverName;
        state.lastError = lastError;
        mainHandler.post(() -> listener.onStateChanged(state));
    }

    private String systemPhoneName() {
        try {
            String name = android.provider.Settings.Global.getString(
                    context.getContentResolver(),
                    android.provider.Settings.Global.DEVICE_NAME);
            if (name != null && !name.trim().isEmpty()) return name.trim();
        } catch (Throwable ignored) {
        }
        return Build.MODEL == null ? "手机手柄" : Build.MODEL;
    }

    private String defaultDeviceName() {
        // Default names use lucky digits only: mostly 6 and 8, plus 9.
        // No 4 (and no leading zero), while staying stable per phone.
        final char[] lucky = {'6', '8', '6', '8', '9'};
        int seed = ((deviceId[0] & 0xFF) << 16)
                | ((deviceId[1] & 0xFF) << 8)
                | (deviceId[2] & 0xFF);
        StringBuilder name = new StringBuilder(3);
        for (int i = 0; i < 3; i++) {
            seed = seed * 1664525 + 1013904223;
            int index = (seed >>> 16) % lucky.length;
            name.append(lucky[Math.abs(index)]);
        }
        return name.toString();
    }

    private static String cleanDeviceName(String value) {
        if (value == null) return "";
        String name = value.replace((char) 10, ' ').replace((char) 13, ' ').trim();
        while (!name.isEmpty()
                && name.getBytes(StandardCharsets.UTF_8).length > 40) {
            name = name.substring(0, name.length() - 1);
        }
        return name;
    }

    private void loadDeviceId() {
        String id = prefs.getString("wifi_device_id", null);
        UUID uuid;
        try {
            uuid = id == null ? UUID.randomUUID() : UUID.fromString(id);
        } catch (Throwable t) {
            uuid = UUID.randomUUID();
        }
        prefs.edit().putString("wifi_device_id", uuid.toString()).apply();
        ByteBuffer b = ByteBuffer.allocate(16);
        b.putLong(uuid.getMostSignificantBits());
        b.putLong(uuid.getLeastSignificantBits());
        System.arraycopy(b.array(), 0, deviceId, 0, 16);
    }

    private void acquireMulticastLock() {
        try {
            WifiManager wm = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                multicastLock = wm.createMulticastLock("SwitchPadWiFi");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
            }
        } catch (Throwable ignored) {
        }
    }

    private void releaseMulticastLock() {
        try {
            if (multicastLock != null && multicastLock.isHeld()) multicastLock.release();
        } catch (Throwable ignored) {
        }
        multicastLock = null;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
