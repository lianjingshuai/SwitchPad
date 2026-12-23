using System;
using System.Collections.Generic;
using System.Net;
using System.Net.Sockets;
using System.Threading;

public struct MotionState
{
    public bool Connected;
    public float GyroPitch;
    public float GyroYaw;
    public float GyroRoll;
    public float AccelX;
    public float AccelY;
    public float AccelZ;
}

/// <summary>
/// Minimal Cemuhook/DSU server on 127.0.0.1:26760. It only carries motion;
/// buttons and sticks continue to come from the virtual Xbox pad.
/// The DSU client asks for PadData every 3 seconds; after that request the
/// server must PUSH PadData continuously (about 100-125 Hz). Replying only to
/// the request makes the emulator see one stale-looking sample every 3 seconds.
/// </summary>
public sealed class DsuServer
{
    public const int Port = 26760;

    const uint TypeProtocol = 0x100000;
    const uint TypeInfo = 0x100001;
    const uint TypeData = 0x100002;

    const int StreamIntervalMs = 8;
    const int ClientTimeoutMs = 5000;

    // Eden's Cemuhook client multiplies DSU gyro values by 1/312 to get
    // radians/second. The phone reports degrees/second, so convert once here.
    const float DegreesToDsu = 312.0f / 57.2957795f;

    static readonly byte[] Magic = { (byte)'D', (byte)'S', (byte)'U', (byte)'S' };
    static readonly uint[] CrcTable = BuildCrcTable();
    static readonly byte[] Mac = { 0x02, 0x00, 0x00, 0x00, 0x00, 0x01 };

    sealed class ClientInfo
    {
        public IPEndPoint EndPoint;
        public uint Id;
        public int LastSeen;
    }

    readonly Func<int, MotionState> provider;
    readonly Action<string> log;
    readonly Dictionary<string, ClientInfo> clients = new Dictionary<string, ClientInfo>();
    readonly object clientsLock = new object();
    readonly object sendLock = new object();

    UdpClient socket;
    Thread thread;
    Thread senderThread;
    volatile bool running;
    int packetCounter;
    string lastClient;

    public DsuServer(Func<int, MotionState> provider, Action<string> log)
    {
        this.provider = provider;
        this.log = log;
    }

    public bool Start()
    {
        try
        {
            socket = new UdpClient(new IPEndPoint(IPAddress.Loopback, Port));
            DisableUdpConnReset(socket);
            running = true;
            thread = new Thread(Loop);
            thread.IsBackground = true;
            thread.Start();
            senderThread = new Thread(StreamLoop);
            senderThread.IsBackground = true;
            senderThread.Start();
            if (log != null) log("DSU listening on 127.0.0.1:" + Port);
            return true;
        }
        catch (Exception ex)
        {
            if (log != null) log("DSU start failed: " + ex.Message);
            if (socket != null)
            {
                try { socket.Close(); } catch { }
                socket = null;
            }
            return false;
        }
    }

    static void DisableUdpConnReset(UdpClient client)
    {
        try
        {
            // SIO_UDP_CONNRESET: do not wake Receive with ICMP port-unreachable
            // from a client that has already closed its ephemeral port.
            const int SioUdpConnReset = -1744830452;
            client.Client.IOControl((IOControlCode)SioUdpConnReset,
                    new byte[] { 0, 0, 0, 0 }, null);
        }
        catch { }
    }

    public void Stop()
    {
        running = false;
        if (socket != null)
        {
            try { socket.Close(); } catch { }
            socket = null;
        }
        if (thread != null)
        {
            try { thread.Join(500); } catch { }
            thread = null;
        }
        if (senderThread != null)
        {
            try { senderThread.Join(500); } catch { }
            senderThread = null;
        }
        lock (clientsLock) clients.Clear();
    }

    void Loop()
    {
        while (running)
        {
            try
            {
                IPEndPoint client = new IPEndPoint(IPAddress.Any, 0);
                byte[] request = socket.Receive(ref client);
                if (request == null || request.Length < 20) continue;
                string endpoint = client.ToString();
                if (endpoint != lastClient)
                {
                    lastClient = endpoint;
                    if (log != null) log("DSU client " + endpoint);
                }

                uint type = ReadU32(request, 16);
                uint id = ReadU32(request, 12);
                if (type == TypeProtocol)
                {
                    Send(BuildProtocol(id), client);
                }
                else if (type == TypeInfo)
                {
                    for (int slot = 0; slot < 4; slot++)
                    {
                        Send(BuildInfo(id, slot, provider(slot).Connected), client);
                    }
                }
                else if (type == TypeData)
                {
                    RegisterClient(client, id);
                    // Reply immediately, then keep pushing from StreamLoop.
                    SendPadData(client, id);
                }
            }
            catch (SocketException ex)
            {
                if (!running || socket == null) break;
                // Windows reports ICMP "port unreachable" from a closed DSU
                // client as a reset on the listening UDP socket. That must not
                // kill the server; the next emulator socket still needs answers.
                if (ex.SocketErrorCode == SocketError.ConnectionReset ||
                    ex.SocketErrorCode == SocketError.ConnectionRefused ||
                    ex.SocketErrorCode == SocketError.NetworkUnreachable ||
                    ex.SocketErrorCode == SocketError.HostUnreachable ||
                    ex.SocketErrorCode == SocketError.TimedOut)
                {
                    continue;
                }
                if (log != null) log("DSU receive stopped: " + ex.SocketErrorCode);
                break;
            }
            catch (ObjectDisposedException)
            {
                break;
            }
            catch (Exception ex)
            {
                if (log != null) log("DSU error: " + ex.Message);
            }
        }
    }

    void RegisterClient(IPEndPoint endpoint, uint id)
    {
        string key = endpoint.ToString();
        int now = Environment.TickCount;
        lock (clientsLock)
        {
            ClientInfo info;
            if (!clients.TryGetValue(key, out info))
            {
                info = new ClientInfo();
                info.EndPoint = endpoint;
                clients[key] = info;
            }
            info.Id = id;
            info.LastSeen = now;
        }
    }

    void StreamLoop()
    {
        while (running)
        {
            try
            {
                List<ClientInfo> snapshot = new List<ClientInfo>();
                int now = Environment.TickCount;
                lock (clientsLock)
                {
                    List<string> dead = null;
                    foreach (KeyValuePair<string, ClientInfo> pair in clients)
                    {
                        ClientInfo info = pair.Value;
                        if (now - info.LastSeen > ClientTimeoutMs)
                        {
                            if (dead == null) dead = new List<string>();
                            dead.Add(pair.Key);
                            continue;
                        }
                        ClientInfo copy = new ClientInfo();
                        copy.EndPoint = info.EndPoint;
                        copy.Id = info.Id;
                        snapshot.Add(copy);
                    }
                    if (dead != null)
                    {
                        for (int i = 0; i < dead.Count; i++) clients.Remove(dead[i]);
                    }
                }

                for (int i = 0; i < snapshot.Count; i++)
                {
                    SendPadData(snapshot[i].EndPoint, snapshot[i].Id);
                }
            }
            catch (Exception ex)
            {
                if (log != null) log("DSU stream error: " + ex.Message);
            }
            Thread.Sleep(StreamIntervalMs);
        }
    }

    void SendPadData(IPEndPoint endpoint, uint id)
    {
        // Eden asks with RegisterFlags::AllPads and only uses the configured pad
        // (0-3). Send all four so any phone slot works without extra config.
        for (int slot = 0; slot < 4; slot++)
        {
            Send(BuildData(id, slot, provider(slot)), endpoint);
        }
    }

    void Send(byte[] packet, IPEndPoint client)
    {
        UdpClient s = socket;
        if (s == null) return;
        try
        {
            lock (sendLock) s.Send(packet, packet.Length, client);
        }
        catch { }
    }

    static byte[] StartPacket(int size, uint type, uint id)
    {
        byte[] packet = new byte[size];
        Buffer.BlockCopy(Magic, 0, packet, 0, 4);
        WriteU16(packet, 4, 1001);
        WriteU16(packet, 6, (ushort)(size - 16));
        WriteU32(packet, 12, id);
        WriteU32(packet, 16, type);
        return packet;
    }

    static void Finish(byte[] packet)
    {
        uint crc = Crc32(packet);
        WriteU32(packet, 8, crc);
    }

    static byte[] BuildProtocol(uint id)
    {
        byte[] packet = StartPacket(20, TypeProtocol, id);
        Finish(packet);
        return packet;
    }

    static byte[] BuildInfo(uint id, int slot, bool connected)
    {
        byte[] packet = StartPacket(32, TypeInfo, id);
        packet[20] = (byte)slot;
        packet[21] = (byte)(connected ? 2 : 0);
        packet[22] = (byte)(connected ? 2 : 0);
        packet[23] = (byte)(connected ? 2 : 0);
        Buffer.BlockCopy(Mac, 0, packet, 24, 6);
        packet[30] = (byte)(connected ? 5 : 0);
        packet[31] = (byte)(connected ? 1 : 0);
        Finish(packet);
        return packet;
    }

    byte[] BuildData(uint id, int slot, MotionState motion)
    {
        byte[] packet = StartPacket(100, TypeData, id);
        packet[20] = (byte)slot;              // slot
        packet[21] = (byte)(motion.Connected ? 2 : 0);
        packet[22] = 2;                       // full gyro
        packet[23] = 2;                       // Bluetooth
        Buffer.BlockCopy(Mac, 0, packet, 24, 6);
        packet[30] = 5;                       // battery full
        packet[31] = (byte)(motion.Connected ? 1 : 0);
        uint seq = unchecked((uint)Interlocked.Increment(ref packetCounter));
        WriteU32(packet, 32, seq);
        // Buttons are neutral: this channel is motion only.
        packet[36] = 0;
        packet[37] = 0;
        packet[38] = 0; packet[39] = 0;
        packet[40] = 0x80; packet[41] = 0x80;
        packet[42] = 0x80; packet[43] = 0x80;
        // DPad / face / shoulder analog bytes and touch bytes stay zero.
        ulong timestamp = (ulong)(DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() * 1000L);
        WriteU64(packet, 68, timestamp);
        if (motion.Connected)
        {
            WriteF32(packet, 76, motion.AccelX);
            WriteF32(packet, 80, motion.AccelY);
            WriteF32(packet, 84, motion.AccelZ);
            WriteF32(packet, 88, motion.GyroPitch * DegreesToDsu);
            WriteF32(packet, 92, motion.GyroYaw * DegreesToDsu);
            WriteF32(packet, 96, motion.GyroRoll * DegreesToDsu);
        }
        else
        {
            // Do not keep a stale gyro alive after the phone disconnects.
            WriteF32(packet, 76, 0f);
            WriteF32(packet, 80, 0f);
            WriteF32(packet, 84, 0f);
            WriteF32(packet, 88, 0f);
            WriteF32(packet, 92, 0f);
            WriteF32(packet, 96, 0f);
        }
        Finish(packet);
        return packet;
    }

    static uint Crc32(byte[] data)
    {
        uint crc = 0xFFFFFFFFu;
        for (int i = 0; i < data.Length; i++)
        {
            byte value = (i >= 8 && i < 12) ? (byte)0 : data[i];
            crc = CrcTable[(crc ^ value) & 0xFF] ^ (crc >> 8);
        }
        return ~crc;
    }

    static uint[] BuildCrcTable()
    {
        uint[] table = new uint[256];
        for (uint i = 0; i < 256; i++)
        {
            uint value = i;
            for (int bit = 0; bit < 8; bit++)
            {
                value = (value & 1) != 0 ? 0xEDB88320u ^ (value >> 1) : value >> 1;
            }
            table[i] = value;
        }
        return table;
    }

    static void WriteU16(byte[] b, int offset, ushort value)
    {
        b[offset] = (byte)(value & 0xFF);
        b[offset + 1] = (byte)((value >> 8) & 0xFF);
    }

    static void WriteU32(byte[] b, int offset, uint value)
    {
        b[offset] = (byte)(value & 0xFF);
        b[offset + 1] = (byte)((value >> 8) & 0xFF);
        b[offset + 2] = (byte)((value >> 16) & 0xFF);
        b[offset + 3] = (byte)((value >> 24) & 0xFF);
    }

    static void WriteU64(byte[] b, int offset, ulong value)
    {
        for (int i = 0; i < 8; i++) b[offset + i] = (byte)((value >> (i * 8)) & 0xFF);
    }

    static void WriteF32(byte[] b, int offset, float value)
    {
        byte[] raw = BitConverter.GetBytes(value);
        Buffer.BlockCopy(raw, 0, b, offset, 4);
    }

    static uint ReadU32(byte[] b, int offset)
    {
        return (uint)(b[offset] | (b[offset + 1] << 8) | (b[offset + 2] << 16) | (b[offset + 3] << 24));
    }
}
