using System;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Net.NetworkInformation;
using System.Collections.Concurrent;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

public sealed class WifiInput
{
    public string DeviceId;
    public string Name;
    public IPEndPoint EndPoint;
    public uint Sequence;
    public uint Buttons;
    public int Hat;
    public short LX, LY, RX, RY;
    public float GyroP, GyroY, GyroR, AccX, AccY, AccZ;
    public int ReceivedAt;
}

/// <summary>
/// UDP discovery + input transport. Discovery listens on 26762, input on 26761.
/// Packet layout (little endian): "SPAD", version, type, uint seq,
/// 16-byte device id, name length + UTF-8 name, uint buttons, byte hat,
/// four int16 sticks, six float motion values.
/// </summary>
public sealed class WifiServer
{
    public const int InputPort = 26761;
    public const int DiscoveryPort = 26762;
    static readonly byte[] Magic = { (byte)'S', (byte)'P', (byte)'A', (byte)'D' };

    readonly Action<string> log;
    UdpClient inputSocket;
    UdpClient discoverySocket;
    Thread inputThread;
    Thread discoveryThread;
    Thread scanThread;
    readonly ConcurrentDictionary<string, TcpClient> tcpClients = new ConcurrentDictionary<string, TcpClient>();
    volatile bool running;
    string receiverName;

    public Action<WifiInput> OnInput;

    public WifiServer(Action<string> log)
    {
        this.log = log;
        receiverName = Environment.MachineName;
    }

    public bool Start()
    {
        try
        {
            inputSocket = new UdpClient(new IPEndPoint(IPAddress.Any, InputPort));
            discoverySocket = new UdpClient(new IPEndPoint(IPAddress.Any, DiscoveryPort));
            running = true;
            inputThread = new Thread(InputLoop); inputThread.IsBackground = true; inputThread.Start();
            discoveryThread = new Thread(DiscoveryLoop); discoveryThread.IsBackground = true; discoveryThread.Start();
            scanThread = new Thread(TcpScanLoop); scanThread.IsBackground = true; scanThread.Start();
            if (log != null) log("WiFi input " + InputPort + ", discovery " + DiscoveryPort);
            return true;
        }
        catch (Exception ex)
        {
            if (log != null) log("WiFi start failed: " + ex.Message);
            Stop();
            return false;
        }
    }

    public void Stop()
    {
        running = false;
        try { if (inputSocket != null) inputSocket.Close(); } catch { }
        try { if (discoverySocket != null) discoverySocket.Close(); } catch { }
        inputSocket = null;
        discoverySocket = null;
        foreach (TcpClient c in tcpClients.Values)
        {
            try { c.Close(); } catch { }
        }
        tcpClients.Clear();
    }

    void InputLoop()
    {
        while (running)
        {
            try
            {
                IPEndPoint remote = new IPEndPoint(IPAddress.Any, 0);
                byte[] data = inputSocket.Receive(ref remote);
                WifiInput packet = ParseInput(data, remote);
                if (packet != null && OnInput != null) OnInput(packet);
            }
            catch (SocketException) { if (running && log != null) log("WiFi input stopped"); break; }
            catch (ObjectDisposedException) { break; }
            catch (Exception ex) { if (log != null) log("WiFi input error: " + ex.Message); }
        }
    }

    void DiscoveryLoop()
    {
        while (running)
        {
            try
            {
                IPEndPoint remote = new IPEndPoint(IPAddress.Any, 0);
                byte[] data = discoverySocket.Receive(ref remote);
                if (data == null || data.Length < 6) continue;
                if (data[0] != Magic[0] || data[1] != Magic[1] || data[2] != Magic[2] || data[3] != Magic[3]) continue;
                if (data[5] != 2) continue;
                byte[] name = Encoding.UTF8.GetBytes(receiverName);
                int len = Math.Min(name.Length, 40);
                byte[] reply = new byte[7 + len];
                Buffer.BlockCopy(Magic, 0, reply, 0, 4);
                reply[4] = 1;
                reply[5] = 3;
                reply[6] = (byte)len;
                Buffer.BlockCopy(name, 0, reply, 7, len);
                discoverySocket.Send(reply, reply.Length, remote);
            }
            catch (SocketException) { if (running && log != null) log("WiFi discovery stopped"); break; }
            catch (ObjectDisposedException) { break; }
            catch (Exception ex) { if (log != null) log("WiFi discovery error: " + ex.Message); }
        }
    }

    void TcpScanLoop()
    {
        while (running)
        {
            try
            {
                if (tcpClients.IsEmpty) ScanSubnet();
            }
            catch (Exception ex) { if (log != null) log("TCP scan error: " + ex.Message); }
            Thread.Sleep(5000);
        }
    }

    void ScanSubnet()
    {
        var targets = new System.Collections.Generic.List<string>();
        foreach (UnicastIPAddressInformation info in LocalIpv4())
        {
            byte[] ip = info.Address.GetAddressBytes();
            byte[] mask = info.IPv4Mask.GetAddressBytes();
            if (ip.Length != 4 || mask.Length != 4) continue;
            if (ip[0] == 127) continue;
            for (int host = 1; host <= 254; host++)
            {
                if (host == ip[3]) continue;
                targets.Add(ip[0] + "." + ip[1] + "." + ip[2] + "." + host);
            }
        }
        Parallel.ForEach(targets, new ParallelOptions { MaxDegreeOfParallelism = 32 },
                delegate (string target) { TryTcpPeer(target); });
    }

    static System.Collections.Generic.IEnumerable<UnicastIPAddressInformation> LocalIpv4()
    {
        foreach (NetworkInterface ni in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (ni.OperationalStatus != OperationalStatus.Up) continue;
            if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback
                    || ni.NetworkInterfaceType == NetworkInterfaceType.Tunnel) continue;
            string name = (ni.Name + " " + ni.Description).ToLowerInvariant();
            if (name.Contains("vpn") || name.Contains("tap") || name.Contains("tun")
                    || name.Contains("wireguard") || name.Contains("vethernet")) continue;
            bool gateway = false;
            foreach (GatewayIPAddressInformation g in ni.GetIPProperties().GatewayAddresses)
            {
                if (g.Address.AddressFamily == AddressFamily.InterNetwork) { gateway = true; break; }
            }
            if (!gateway) continue;
            foreach (UnicastIPAddressInformation info in ni.GetIPProperties().UnicastAddresses)
            {
                if (info.Address.AddressFamily == AddressFamily.InterNetwork) yield return info;
            }
        }
    }

    void TryTcpPeer(string ip)
    {
        if (tcpClients.ContainsKey(ip)) return;
        try
        {
            TcpClient c = new TcpClient();
            IAsyncResult ar = c.BeginConnect(ip, InputPort, null, null);
            if (!ar.AsyncWaitHandle.WaitOne(180))
            {
                c.Close();
                return;
            }
            c.EndConnect(ar);
            c.NoDelay = true;
            if (!tcpClients.TryAdd(ip, c))
            {
                c.Close();
                return;
            }
            if (log != null) log("WiFi TCP peer " + ip);
            Thread t = new Thread(delegate () { TcpReadLoop(c, ip); });
            t.IsBackground = true;
            t.Start();
        }
        catch { }
    }

    void TcpReadLoop(TcpClient client, string ip)
    {
        try
        {
            NetworkStream stream = client.GetStream();
            IPEndPoint remote = (IPEndPoint)client.Client.RemoteEndPoint;
            byte[] lenBuf = new byte[4];
            byte[] data = new byte[2048];
            while (running)
            {
                if (!ReadExact(stream, lenBuf, 4)) break;
                int len = (lenBuf[0] << 24) | (lenBuf[1] << 16) | (lenBuf[2] << 8) | lenBuf[3];
                if (len < 46 || len > data.Length) break;
                if (!ReadExact(stream, data, len)) break;
                byte[] packet = new byte[len];
                Buffer.BlockCopy(data, 0, packet, 0, len);
                WifiInput input = ParseInput(packet, remote);
                if (input != null && OnInput != null) OnInput(input);
            }
        }
        catch { }
        finally
        {
            TcpClient ignored;
            tcpClients.TryRemove(ip, out ignored);
            try { client.Close(); } catch { }
            if (log != null) log("WiFi TCP peer closed " + ip);
        }
    }

    static bool ReadExact(NetworkStream stream, byte[] buffer, int length)
    {
        int offset = 0;
        while (offset < length)
        {
            int n = stream.Read(buffer, offset, length - offset);
            if (n <= 0) return false;
            offset += n;
        }
        return true;
    }

    public static WifiInput ParseInput(byte[] data, IPEndPoint remote)
    {
        if (data == null || data.Length < 46) return null;
        if (data[0] != Magic[0] || data[1] != Magic[1] || data[2] != Magic[2] || data[3] != Magic[3]) return null;
        if (data[4] != 1 || data[5] != 1) return null;
        try
        {
            WifiInput p = new WifiInput();
            p.EndPoint = remote;
            p.Sequence = ReadU32(data, 6);
            StringBuilder id = new StringBuilder(16);
            for (int i = 0; i < 16; i++) id.Append(data[10 + i].ToString("X2"));
            p.DeviceId = id.ToString();
            int offset = 26;
            int nameLen = data[offset++];
            if (nameLen < 0 || offset + nameLen + 4 + 1 + 8 + 24 > data.Length) return null;
            p.Name = Encoding.UTF8.GetString(data, offset, nameLen);
            offset += nameLen;
            p.Buttons = ReadU32(data, offset); offset += 4;
            p.Hat = data[offset++];
            p.LX = ReadI16(data, offset); offset += 2;
            p.LY = ReadI16(data, offset); offset += 2;
            p.RX = ReadI16(data, offset); offset += 2;
            p.RY = ReadI16(data, offset); offset += 2;
            p.GyroP = ReadF32(data, offset); offset += 4;
            p.GyroY = ReadF32(data, offset); offset += 4;
            p.GyroR = ReadF32(data, offset); offset += 4;
            p.AccX = ReadF32(data, offset); offset += 4;
            p.AccY = ReadF32(data, offset); offset += 4;
            p.AccZ = ReadF32(data, offset); offset += 4;
            p.ReceivedAt = Environment.TickCount;
            return p;
        }
        catch { return null; }
    }

    static ushort ReadU16(byte[] b, int o) { return (ushort)(b[o] | (b[o + 1] << 8)); }
    static short ReadI16(byte[] b, int o) { return (short)ReadU16(b, o); }
    static uint ReadU32(byte[] b, int o) { return (uint)(b[o] | (b[o + 1] << 8) | (b[o + 2] << 16) | (b[o + 3] << 24)); }
    static float ReadF32(byte[] b, int o) { return BitConverter.ToSingle(b, o); }
}
