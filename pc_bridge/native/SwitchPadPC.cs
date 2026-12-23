using System;
using System.Drawing;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Collections.Concurrent;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Windows.Forms;

static class SDL
{
    const string Dll = "SDL2.dll";

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern int SDL_Init(uint flags);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern int SDL_InitSubSystem(uint flags);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern void SDL_QuitSubSystem(uint flags);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern void SDL_JoystickUpdate();

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern int SDL_NumJoysticks();

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern IntPtr SDL_JoystickOpen(int index);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern int SDL_JoystickGetDeviceInstanceID(int index);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern IntPtr SDL_JoystickName(IntPtr joystick);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern IntPtr SDL_JoystickPath(IntPtr joystick);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern int SDL_JoystickGetAttached(IntPtr joystick);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern int SDL_JoystickNumButtons(IntPtr joystick);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern int SDL_JoystickNumAxes(IntPtr joystick);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern short SDL_JoystickGetAxis(IntPtr joystick, int axis);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern byte SDL_JoystickGetButton(IntPtr joystick, int button);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern byte SDL_JoystickGetHat(IntPtr joystick, int hat);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern void SDL_JoystickClose(IntPtr joystick);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern void SDL_PumpEvents();

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern int SDL_SetHint(string name, string value);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern void SDL_Quit();

    public const uint INIT_JOYSTICK = 0x00000200;
    public const uint INIT_EVENTS = 0x00004000;
    public const byte HAT_UP = 1;
    public const byte HAT_RIGHT = 2;
    public const byte HAT_DOWN = 4;
    public const byte HAT_LEFT = 8;
}

static class ViGEm
{
    const string Dll = "ViGEmClient.dll";
    public const uint ERROR_NONE = 0x20000000;

    [StructLayout(LayoutKind.Sequential)]
    public struct XUSB_REPORT
    {
        public ushort wButtons;
        public byte bLeftTrigger;
        public byte bRightTrigger;
        public short sThumbLX;
        public short sThumbLY;
        public short sThumbRX;
        public short sThumbRY;
    }

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern IntPtr vigem_alloc();

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern void vigem_free(IntPtr client);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern uint vigem_connect(IntPtr client);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern void vigem_disconnect(IntPtr client);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern IntPtr vigem_target_x360_alloc();

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern void vigem_target_free(IntPtr target);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern uint vigem_target_add(IntPtr client, IntPtr target);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern uint vigem_target_remove(IntPtr client, IntPtr target);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern uint vigem_target_x360_update(IntPtr client, IntPtr target, XUSB_REPORT report);

    [DllImport(Dll, CallingConvention = CallingConvention.Cdecl)]
    public static extern uint vigem_target_x360_get_user_index(
            IntPtr client, IntPtr target, out uint index);
}

static class Buttons
{
    public const ushort DPAD_UP = 0x0001;
    public const ushort DPAD_DOWN = 0x0002;
    public const ushort DPAD_LEFT = 0x0004;
    public const ushort DPAD_RIGHT = 0x0008;
    public const ushort START = 0x0010;
    public const ushort BACK = 0x0020;
    public const ushort LEFT_THUMB = 0x0040;
    public const ushort RIGHT_THUMB = 0x0080;
    public const ushort LEFT_SHOULDER = 0x0100;
    public const ushort RIGHT_SHOULDER = 0x0200;
    public const ushort GUIDE = 0x0400;
    public const ushort A = 0x1000;
    public const ushort B = 0x2000;
    public const ushort X = 0x4000;
    public const ushort Y = 0x8000;
}

class BridgeForm : Form
{
    const string AppName = "手机手柄接收器";
    const int MAX_PHONES = 4;

    class PhoneSlot
    {
        public IntPtr Joystick = IntPtr.Zero;
        public IntPtr Target = IntPtr.Zero;
        public int InstanceId = -1;
        public int LastHeartbeat = -1;
        public int HeartbeatAt;
        public int OpenedAt;
        public bool HeartbeatSeen;
        public int LastCapture;
        public int TargetTryAt;
        public int XboxIndex = -1;
        public string Name = "";
        public float GyroP;
        public float GyroY;
        public float GyroR;
        public float AccX;
        public float AccY;
        public float AccZ;
        public bool MotionConnected;
        public IntPtr HidHandle = IntPtr.Zero;
        public Thread MotionThread;
        public volatile bool MotionRunning;
        public string LastStatus = "";
        public bool Network;
        public string DeviceId;
        public IPEndPoint EndPoint;
        public uint NetButtons;
        public int NetHat;
        public short NetLX, NetLY, NetRX, NetRY;
        public int NetLastAt;
    }

    readonly PhoneSlot[] slots = new PhoneSlot[]
    {
        new PhoneSlot(), new PhoneSlot(), new PhoneSlot(), new PhoneSlot()
    };
    static readonly System.Collections.Generic.Dictionary<string, string> btNameCache =
            new System.Collections.Generic.Dictionary<string, string>();
    readonly Label[] phoneNameLabels = new Label[MAX_PHONES];
    readonly Label[] xboxLabels = new Label[MAX_PHONES];
    readonly Label padStatus;
    readonly NotifyIcon tray;

    Thread worker;
    volatile bool running = true;

    IntPtr client = IntPtr.Zero;
    DsuServer dsu;
    WifiServer wifi;
    readonly ConcurrentQueue<WifiInput> netPackets = new ConcurrentQueue<WifiInput>();
    int lastScan;
    int lastVigemTry;
    int lastXboxIndexRefresh;
    string lastPadState = "";
    int lastSdlReset;

    [DllImport("user32.dll")]
    static extern void keybd_event(byte vk, byte scan, uint flags, UIntPtr extra);

    [DllImport("user32.dll")]
    static extern IntPtr GetForegroundWindow();

    [DllImport("user32.dll")]
    static extern uint GetWindowThreadProcessId(IntPtr hwnd, out uint pid);

    const uint KEYUP = 0x0002;

    const uint GENERIC_READ = 0x80000000;
    const uint FILE_SHARE_READ = 0x00000001;
    const uint FILE_SHARE_WRITE = 0x00000002;
    const uint OPEN_EXISTING = 3;
    static readonly IntPtr INVALID_HANDLE_VALUE = new IntPtr(-1);

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern IntPtr CreateFileW(string fileName, uint access, uint share,
            IntPtr security, uint creation, uint flags, IntPtr template);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool ReadFile(IntPtr handle, byte[] buffer, uint bytesToRead,
            out uint bytesRead, IntPtr overlapped);

    [DllImport("kernel32.dll")]
    static extern bool CancelIoEx(IntPtr handle, IntPtr overlapped);

    [DllImport("kernel32.dll")]
    static extern bool CloseHandle(IntPtr handle);

    static void Log(string text)
    {
        try
        {
            File.AppendAllText(Path.Combine(Path.GetTempPath(), "switchpad_native.log"),
                DateTime.Now.ToString("HH:mm:ss.fff ") + text + Environment.NewLine);
        }
        catch { }
    }

    public BridgeForm(bool startMinimized)
    {
        Text = AppName;
        ClientSize = new Size(600, 450);
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.FixedSingle;
        MaximizeBox = false;
        BackColor = Color.FromArgb(11, 13, 18);
        ForeColor = Color.FromArgb(234, 240, 248);
        Font = new Font("Microsoft YaHei UI", 9F);

        Label title = new Label();
        title.Text = AppName;
        title.Font = new Font("Microsoft YaHei UI", 18F, FontStyle.Bold);
        title.ForeColor = Color.White;
        title.AutoSize = true;
        title.Location = new Point(26, 20);
        Controls.Add(title);

        Label desc = new Label();
        desc.Text = "每台手机独立变成一个 Xbox 360 手柄，最多 4 台。";
        desc.ForeColor = Color.FromArgb(150, 160, 176);
        desc.AutoSize = true;
        desc.Location = new Point(29, 62);
        Controls.Add(desc);

        TableLayoutPanel table = new TableLayoutPanel();
        table.Location = new Point(29, 104);
        table.Size = new Size(542, 146);
        table.ColumnCount = 3;
        table.RowCount = 5;
        table.CellBorderStyle = TableLayoutPanelCellBorderStyle.Single;
        table.BackColor = Color.FromArgb(16, 20, 27);
        table.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 58f));
        table.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 260f));
        table.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 196f));
        for (int r = 0; r < 5; r++) table.RowStyles.Add(new RowStyle(SizeType.Absolute, 26f));
        string[] headers = { "手机", "手机名", "Eden 手柄" };
        for (int c = 0; c < 3; c++)
        {
            Label h = new Label();
            h.Text = headers[c];
            h.Dock = DockStyle.Fill;
            h.TextAlign = ContentAlignment.MiddleLeft;
            h.Padding = new Padding(6, 0, 0, 0);
            h.ForeColor = Color.FromArgb(120, 132, 150);
            h.Font = new Font("Microsoft YaHei UI", 8.5F, FontStyle.Bold);
            table.Controls.Add(h, c, 0);
        }
        for (int i = 0; i < MAX_PHONES; i++)
        {
            Label phone = new Label();
            phone.Text = (i + 1).ToString();
            phone.Dock = DockStyle.Fill;
            phone.TextAlign = ContentAlignment.MiddleLeft;
            phone.Padding = new Padding(6, 0, 0, 0);
            phone.ForeColor = Color.FromArgb(220, 228, 238);
            table.Controls.Add(phone, 0, i + 1);

            phoneNameLabels[i] = new Label();
            phoneNameLabels[i].Text = "等待连接…";
            phoneNameLabels[i].Dock = DockStyle.Fill;
            phoneNameLabels[i].TextAlign = ContentAlignment.MiddleLeft;
            phoneNameLabels[i].Padding = new Padding(6, 0, 0, 0);
            phoneNameLabels[i].ForeColor = Color.FromArgb(139, 149, 166);
            table.Controls.Add(phoneNameLabels[i], 1, i + 1);

            xboxLabels[i] = new Label();
            xboxLabels[i].Text = "—";
            xboxLabels[i].Dock = DockStyle.Fill;
            xboxLabels[i].TextAlign = ContentAlignment.MiddleLeft;
            xboxLabels[i].Padding = new Padding(6, 0, 0, 0);
            xboxLabels[i].ForeColor = Color.FromArgb(139, 149, 166);
            table.Controls.Add(xboxLabels[i], 2, i + 1);
        }
        Controls.Add(table);

        padStatus = new Label();
        padStatus.Text = "虚拟手柄：0/4 已就绪";
        padStatus.ForeColor = Color.FromArgb(139, 149, 166);
        padStatus.AutoSize = true;
        padStatus.Location = new Point(29, 264);
        Controls.Add(padStatus);

        Label mapNote = new Label();
        mapNote.Text = "每台手机对应一个虚拟 Xbox 360 手柄。";
        mapNote.ForeColor = Color.FromArgb(220, 228, 238);
        mapNote.AutoSize = true;
        mapNote.Location = new Point(27, 290);
        Controls.Add(mapNote);

        Label hint = new Label();
        hint.Text = "Eden/Ryujinx 里显示 Xbox 360 Controller 0-3，按编号分配给任意玩家。" + Environment.NewLine + "如 360 拦截，请选择“允许”。";
        hint.ForeColor = Color.FromArgb(92, 102, 118);
        hint.AutoSize = true;
        hint.MaximumSize = new Size(548, 0);
        hint.Location = new Point(29, 316);
        Controls.Add(hint);

        Button minButton = new Button();
        minButton.Text = "最小化";
        minButton.FlatStyle = FlatStyle.Flat;
        minButton.FlatAppearance.BorderColor = Color.FromArgb(70, 78, 92);
        minButton.BackColor = Color.FromArgb(20, 24, 32);
        minButton.ForeColor = Color.FromArgb(220, 228, 238);
        minButton.Size = new Size(100, 36);
        minButton.Location = new Point(364, 386);
        minButton.Click += delegate { WindowState = FormWindowState.Minimized; };
        Controls.Add(minButton);

        Button exitButton = new Button();
        exitButton.Text = "退出";
        exitButton.FlatStyle = FlatStyle.Flat;
        exitButton.FlatAppearance.BorderSize = 0;
        exitButton.BackColor = Color.FromArgb(0, 190, 170);
        exitButton.ForeColor = Color.FromArgb(8, 12, 16);
        exitButton.Font = new Font("Microsoft YaHei UI", 9F, FontStyle.Bold);
        exitButton.Size = new Size(100, 36);
        exitButton.Location = new Point(472, 386);
        exitButton.Click += delegate { Close(); };
        Controls.Add(exitButton);

        tray = new NotifyIcon();
        tray.Text = AppName;
        try
        {
            string icoPath = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "app.ico");
            if (File.Exists(icoPath)) tray.Icon = new Icon(icoPath);
            else tray.Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        }
        catch { tray.Icon = SystemIcons.Application; }
        tray.Visible = true;
        ContextMenuStrip menu = new ContextMenuStrip();
        menu.Items.Add("打开界面", null, delegate { ShowFromTray(); });
        menu.Items.Add("退出", null, delegate { Close(); });
        tray.ContextMenuStrip = menu;
        tray.DoubleClick += delegate { ShowFromTray(); };

        Shown += delegate
        {
            if (startMinimized)
            {
                BeginInvoke(new Action(delegate
                {
                    Hide();
                    ShowInTaskbar = false;
                }));
            }
        };

        FormClosing += delegate
        {
            running = false;
            if (worker != null) worker.Join(1000);
            DisposeAllTargets();
            if (dsu != null) dsu.Stop();
            if (wifi != null) wifi.Stop();
            SDL.SDL_Quit();
            tray.Visible = false;
            tray.Dispose();
        };

        Load += delegate
        {
            worker = new Thread(RunBridge);
            worker.IsBackground = true;
            worker.Start();
            // Motion/DSU is disabled until the phone axis mapping is fixed.
            // dsu = new DsuServer(GetMotion, Log);
            // dsu.Start();
            wifi = new WifiServer(Log);
            wifi.OnInput = delegate (WifiInput p) { netPackets.Enqueue(p); };
            wifi.Start();
        };
    }

    void ShowFromTray()
    {
        Show();
        ShowInTaskbar = true;
        WindowState = FormWindowState.Normal;
        Activate();
    }

    void RunBridge()
    {
        try
        {
            SDL.SDL_SetHint("SDL_JOYSTICK_ALLOW_BACKGROUND_EVENTS", "1");
            int init = SDL.SDL_Init(SDL.INIT_JOYSTICK | SDL.INIT_EVENTS);
            lastSdlReset = Environment.TickCount;
            Log("multi bridge start sdl=" + init);

            while (running)
            {
                int now = Environment.TickCount;
                EnsureClient();
                WifiInput netPacket;
                while (netPackets.TryDequeue(out netPacket)) HandleWifiInput(netPacket);

                // Phone input is Wi-Fi only; do not scan Bluetooth HID devices.
                SDL.SDL_PumpEvents();

                if (now - lastXboxIndexRefresh > 1000)
                {
                    lastXboxIndexRefresh = now;
                    RefreshAllXboxIndices();
                }

                for (int i = 0; i < MAX_PHONES; i++)
                {
                    PhoneSlot s = slots[i];
                    if (s.Network)
                    {
                        if (now - s.NetLastAt > 1600)
                        {
                            DisconnectSlot(i, "手机手柄断开，等待重连…", Color.FromArgb(255, 176, 87));
                        }
                        else
                        {
                            if (s.Target == IntPtr.Zero) EnsureTarget(i);
                            SendNetworkReport(i);
                        }
                        continue;
                    }
                    if (s.Joystick != IntPtr.Zero)
                    {
                        if (SDL.SDL_JoystickGetAttached(s.Joystick) == 0)
                        {
                            DisconnectSlot(i, "手机手柄断开，等待重连…", Color.FromArgb(255, 176, 87));
                        }
                        else
                        {
                            if (s.Target == IntPtr.Zero) EnsureTarget(i);
                            SendReport(i);
                            if (CheckPhoneTimeout(i))
                            {
                                DisconnectSlot(i, "手机手柄断开，等待重连…", Color.FromArgb(255, 176, 87));
                                lastScan = Environment.TickCount + 1500;
                            }
                        }
                    }

                    if (slots[i].Joystick == IntPtr.Zero && slots[i].Target != IntPtr.Zero)
                    {
                        SendNeutral(i);
                    }
                }

                // Some Windows/SDL versions keep a stale joystick list after a
                // Bluetooth HID re-registers. Refresh the enumeration whenever
                // no phone is assigned, so a newly connected phone appears
                // without the user restarting the receiver.
                if (!HasOpenPhone() && now - lastSdlReset > 2000)
                {
                    lastSdlReset = now;
                    try
                    {
                        Log("resetting SDL joystick subsystem");
                        SDL.SDL_QuitSubSystem(SDL.INIT_JOYSTICK);
                        int rr = SDL.SDL_InitSubSystem(SDL.INIT_JOYSTICK);
                        Log("SDL joystick reset result=" + rr);
                    }
                    catch (Exception ex2) { Log("SDL reset failed: " + ex2.Message); }
                }

                Thread.Sleep(8);
            }
        }
        catch (Exception ex)
        {
            Log("THREAD CRASH " + ex);
            SetPadStatus("接收器线程异常，请重启程序", Color.FromArgb(255, 92, 119));
        }
    }

    bool EnsureClient()
    {
        if (client != IntPtr.Zero) return true;
        int now = Environment.TickCount;
        if (now - lastVigemTry < 1500) return false;
        lastVigemTry = now;

        IntPtr c = ViGEm.vigem_alloc();
        if (c == IntPtr.Zero) { SetPadStatus("虚拟手柄初始化失败", Color.FromArgb(255, 92, 119)); return false; }
        uint err = ViGEm.vigem_connect(c);
        if (err != ViGEm.ERROR_NONE)
        {
            ViGEm.vigem_free(c);
            SetPadStatus("未找到 ViGEmBus 驱动，请重新安装", Color.FromArgb(255, 92, 119));
            return false;
        }
        client = c;
        UpdatePadSummary();
        return true;
    }

    bool EnsureTarget(int index)
    {
        if (!EnsureClient()) return false;
        PhoneSlot s = slots[index];
        if (s.Target != IntPtr.Zero) return true;
        int now = Environment.TickCount;
        if (now - s.TargetTryAt < 1500) return false;
        s.TargetTryAt = now;

        IntPtr t = ViGEm.vigem_target_x360_alloc();
        if (t == IntPtr.Zero) { SetPadStatus("虚拟手柄创建失败", Color.FromArgb(255, 92, 119)); return false; }
        uint err = ViGEm.vigem_target_add(client, t);
        if (err != ViGEm.ERROR_NONE)
        {
            ViGEm.vigem_target_free(t);
            SetPadStatus("虚拟手柄未接通，正在重试…", Color.FromArgb(255, 176, 87));
            return false;
        }

        s.Target = t;
        s.XboxIndex = AllocateXboxIndex();
        RefreshXboxIndex(index);
        Log("slot " + index + " target added, xbox " + s.XboxIndex);
        SetXboxStatus(index, s.XboxIndex >= 0 ? "Xbox 360 Controller " + s.XboxIndex : "Xbox 创建失败");
        ViGEm.XUSB_REPORT wake = new ViGEm.XUSB_REPORT();
        wake.sThumbLX = 1;
        ViGEm.vigem_target_x360_update(client, s.Target, wake);
        SendNeutral(index);
        UpdatePadSummary();
        return true;
    }

    void RefreshXboxIndex(int index)
    {
        if (client == IntPtr.Zero) return;
        PhoneSlot s = slots[index];
        if (s.Target == IntPtr.Zero) return;
        uint actual;
        if (ViGEm.vigem_target_x360_get_user_index(client, s.Target, out actual)
                == ViGEm.ERROR_NONE && actual < MAX_PHONES)
        {
            s.XboxIndex = (int)actual;
        }
    }

    void RefreshAllXboxIndices()
    {
        for (int i = 0; i < MAX_PHONES; i++)
        {
            PhoneSlot s = slots[i];
            if (s.Target == IntPtr.Zero) continue;
            int old = s.XboxIndex;
            RefreshXboxIndex(i);
            if (s.XboxIndex != old && s.XboxIndex >= 0)
            {
                SetXboxStatus(i, "Xbox 360 Controller " + s.XboxIndex);
                Log("slot " + i + " actual xbox " + s.XboxIndex);
            }
        }
    }

    int AllocateXboxIndex()
    {
        bool[] used = new bool[MAX_PHONES];
        for (int i = 0; i < MAX_PHONES; i++)
        {
            int x = slots[i].XboxIndex;
            if (slots[i].Target != IntPtr.Zero && x >= 0 && x < MAX_PHONES) used[x] = true;
        }
        for (int i = 0; i < MAX_PHONES; i++) if (!used[i]) return i;
        return -1;
    }



    void DisposeTarget(int index)
    {
        PhoneSlot s = slots[index];
        if (client != IntPtr.Zero && s.Target != IntPtr.Zero)
        {
            try { ViGEm.vigem_target_remove(client, s.Target); } catch { }
        }
        if (s.Target != IntPtr.Zero)
        {
            try { ViGEm.vigem_target_free(s.Target); } catch { }
            s.Target = IntPtr.Zero;
            s.XboxIndex = -1;
        }
    }

    void DisposeAllTargets()
    {
        for (int i = 0; i < MAX_PHONES; i++) DisposeTarget(i);
        if (client != IntPtr.Zero)
        {
            try { ViGEm.vigem_disconnect(client); } catch { }
            try { ViGEm.vigem_free(client); } catch { }
            client = IntPtr.Zero;
        }
    }

    int TargetCount()
    {
        int n = 0;
        for (int i = 0; i < MAX_PHONES; i++) if (slots[i].Target != IntPtr.Zero) n++;
        return n;
    }

    void UpdatePadSummary()
    {
        SetPadStatus("虚拟手柄：" + TargetCount() + "/4 已就绪",
                TargetCount() > 0 ? Color.FromArgb(0, 229, 192) : Color.FromArgb(139, 149, 166));
    }

    void ScanPhones()
    {
        try { SDL.SDL_JoystickUpdate(); } catch { }
        int count = SDL.SDL_NumJoysticks();
        for (int i = 0; i < count; i++)
        {
            int instance = SDL.SDL_JoystickGetDeviceInstanceID(i);
            if (IsAssigned(instance)) continue;

            IntPtr j = SDL.SDL_JoystickOpen(i);
            if (j == IntPtr.Zero) continue;
            string name = "";
            try
            {
                IntPtr p = SDL.SDL_JoystickName(j);
                if (p != IntPtr.Zero) name = PtrToUtf8(p);
                IntPtr pathPtr = SDL.SDL_JoystickPath(j);
                if (pathPtr != IntPtr.Zero)
                {
                    string btName = BluetoothNameForPath(PtrToUtf8(pathPtr));
                    if (!string.IsNullOrEmpty(btName)) name = btName;
                }
            }
            catch { }
            int buttons = SDL.SDL_JoystickNumButtons(j);

            if (buttons >= 24)
            {
                int first = SDL.SDL_JoystickGetButton(j, 23);
                bool alive = false;
                for (int k = 0; k < 10; k++)
                {
                    Thread.Sleep(20);
                    SDL.SDL_PumpEvents();
                    if (SDL.SDL_JoystickGetButton(j, 23) != first)
                    {
                        alive = true;
                        break;
                    }
                }
                if (alive)
                {
                    int free = -1;
                    for (int n = 0; n < MAX_PHONES; n++)
                    {
                        if (slots[n].Joystick == IntPtr.Zero && !slots[n].Network
                                && name.Length > 0 && name.Equals(slots[n].Name))
                        {
                            free = n;
                            break;
                        }
                    }
                    if (free < 0) free = FindFreeSlot();
                    if (free >= 0)
                    {
                        PhoneSlot s = slots[free];
                        s.Joystick = j;
                        s.InstanceId = instance;
                        s.LastHeartbeat = SDL.SDL_JoystickGetButton(j, 23);
                        s.HeartbeatAt = Environment.TickCount;
                        s.OpenedAt = s.HeartbeatAt;
                        s.HeartbeatSeen = true;
                        s.LastCapture = 0;
                        s.MotionConnected = false;
                        s.Name = name;
                        Log("phone assigned slot " + free + ": " + name);
                        StartMotionReader(s, JoystickPath(j));
                        SetPhoneStatus(free, "已连接：" + ShortName(name), Color.FromArgb(0, 229, 192));
                        SetXboxStatus(free, "创建中…");
                        EnsureTarget(free);
                        continue;
                    }
                }
            }
            SDL.SDL_JoystickClose(j);
        }
    }

    bool HasOpenPhone()
    {
        for (int i = 0; i < MAX_PHONES; i++)
        {
            if (slots[i].Joystick != IntPtr.Zero) return true;
        }
        return false;
    }

    void HandleWifiInput(WifiInput p)
    {
        if (p == null || string.IsNullOrEmpty(p.DeviceId)) return;
        int index = -1;
        for (int i = 0; i < MAX_PHONES; i++)
        {
            if (p.DeviceId.Equals(slots[i].DeviceId))
            {
                index = i;
                break;
            }
        }
        if (index < 0)
        {
            for (int i = 0; i < MAX_PHONES; i++)
            {
                if (slots[i].Joystick == IntPtr.Zero && !slots[i].Network
                        && p.Name != null && p.Name.Equals(slots[i].Name))
                {
                    index = i;
                    break;
                }
            }
        }
        if (index < 0) index = FindFreeSlot();
        if (index < 0) return;

        PhoneSlot s = slots[index];
        bool wasOnline = s.Network;
        string oldName = s.Name;
        if (s.Joystick != IntPtr.Zero)
        {
            StopMotionReader(s);
            try { SDL.SDL_JoystickClose(s.Joystick); } catch { }
            s.Joystick = IntPtr.Zero;
            s.InstanceId = -1;
        }
        s.Network = true;
        s.DeviceId = p.DeviceId;
        s.Name = p.Name ?? "手机手柄";
        s.EndPoint = p.EndPoint;
        s.NetLastAt = p.ReceivedAt;
        s.NetButtons = p.Buttons;
        s.NetHat = p.Hat;
        s.NetLX = p.LX; s.NetLY = p.LY; s.NetRX = p.RX; s.NetRY = p.RY;
        s.GyroP = p.GyroP; s.GyroY = p.GyroY; s.GyroR = p.GyroR;
        s.AccX = p.AccX; s.AccY = p.AccY; s.AccZ = p.AccZ;
        s.MotionConnected = true;
        s.HeartbeatSeen = true;
        s.HeartbeatAt = p.ReceivedAt;
        if (s.Target == IntPtr.Zero) EnsureTarget(index);
        if (!wasOnline || !string.Equals(oldName, s.Name, StringComparison.Ordinal))
        {
            Log("WiFi phone slot " + index + ": " + s.Name + " " + p.EndPoint);
            SetPhoneStatus(index, "已连接：" + ShortName(s.Name), Color.FromArgb(0, 229, 192));
        }
    }

    void SendNetworkReport(int index)
    {
        PhoneSlot s = slots[index];
        if (s.Target == IntPtr.Zero || client == IntPtr.Zero) return;
        ViGEm.XUSB_REPORT r = new ViGEm.XUSB_REPORT();
        r.sThumbLX = s.NetLX;
        // Touch Y grows downward, while the Xbox HID axis grows upward.
        r.sThumbLY = (short)(-s.NetLY);
        r.sThumbRX = s.NetRX;
        r.sThumbRY = (short)(-s.NetRY);
        uint b = s.NetButtons;
        if ((b & 1) != 0) r.wButtons |= Buttons.A;
        if ((b & 2) != 0) r.wButtons |= Buttons.B;
        if ((b & 4) != 0) r.wButtons |= Buttons.X;
        if ((b & 8) != 0) r.wButtons |= Buttons.Y;
        if ((b & 16) != 0) r.wButtons |= Buttons.LEFT_SHOULDER;
        if ((b & 32) != 0) r.wButtons |= Buttons.RIGHT_SHOULDER;
        if ((b & 64) != 0) { r.bLeftTrigger = 255; }
        if ((b & 128) != 0) { r.bRightTrigger = 255; }
        if ((b & 256) != 0) r.wButtons |= Buttons.BACK;
        if ((b & 512) != 0) r.wButtons |= Buttons.START;
        if ((b & 1024) != 0) r.wButtons |= Buttons.LEFT_THUMB;
        if ((b & 2048) != 0) r.wButtons |= Buttons.RIGHT_THUMB;
        if ((b & 4096) != 0) r.wButtons |= Buttons.GUIDE;
        switch (s.NetHat)
        {
            case 0: r.wButtons |= Buttons.DPAD_UP; break;
            case 1: r.wButtons |= Buttons.DPAD_UP | Buttons.DPAD_RIGHT; break;
            case 2: r.wButtons |= Buttons.DPAD_RIGHT; break;
            case 3: r.wButtons |= Buttons.DPAD_RIGHT | Buttons.DPAD_DOWN; break;
            case 4: r.wButtons |= Buttons.DPAD_DOWN; break;
            case 5: r.wButtons |= Buttons.DPAD_DOWN | Buttons.DPAD_LEFT; break;
            case 6: r.wButtons |= Buttons.DPAD_LEFT; break;
            case 7: r.wButtons |= Buttons.DPAD_UP | Buttons.DPAD_LEFT; break;
        }
        uint err = ViGEm.vigem_target_x360_update(client, s.Target, r);
        if (err != ViGEm.ERROR_NONE)
        {
            Log("slot " + index + " network update failed 0x" + err.ToString("X8"));
            DisposeTarget(index);
            UpdatePadSummary();
        }
    }

    bool IsAssigned(int instance)
    {
        for (int i = 0; i < MAX_PHONES; i++)
        {
            if (slots[i].Joystick != IntPtr.Zero && slots[i].InstanceId == instance) return true;
        }
        return false;
    }

    int FindFreeSlot()
    {
        for (int i = 0; i < MAX_PHONES; i++)
        {
            if (slots[i].Joystick == IntPtr.Zero && !slots[i].Network) return i;
        }
        return -1;
    }

    static string JoystickPath(IntPtr joystick)
    {
        try
        {
            IntPtr p = SDL.SDL_JoystickPath(joystick);
            return p == IntPtr.Zero ? null : PtrToUtf8(p);
        }
        catch { return null; }
    }

    void StartMotionReader(PhoneSlot s, string path)
    {
        StopMotionReader(s);
        if (string.IsNullOrEmpty(path))
        {
            Log("motion: no HID path");
            return;
        }
        s.MotionRunning = true;
        Thread t = new Thread(delegate () { MotionLoop(s, path); });
        t.IsBackground = true;
        t.Name = "SwitchPadMotion";
        s.MotionThread = t;
        t.Start();
    }

    void StopMotionReader(PhoneSlot s)
    {
        s.MotionRunning = false;
        IntPtr h = s.HidHandle;
        s.HidHandle = IntPtr.Zero;
        if (h != IntPtr.Zero && h != INVALID_HANDLE_VALUE)
        {
            try { CancelIoEx(h, IntPtr.Zero); } catch { }
            try { CloseHandle(h); } catch { }
        }
        Thread t = s.MotionThread;
        s.MotionThread = null;
        if (t != null && t != Thread.CurrentThread)
        {
            try { t.Join(250); } catch { }
        }
        s.MotionConnected = false;
    }

    void MotionLoop(PhoneSlot s, string path)
    {
        IntPtr h = CreateFileW(path, GENERIC_READ,
                FILE_SHARE_READ | FILE_SHARE_WRITE, IntPtr.Zero,
                OPEN_EXISTING, 0, IntPtr.Zero);
        if (h == INVALID_HANDLE_VALUE)
        {
            Log("motion open failed: " + Marshal.GetLastWin32Error());
            s.MotionRunning = false;
            s.MotionThread = null;
            return;
        }
        s.HidHandle = h;
        Log("motion reader open");
        byte[] buffer = new byte[64];
        try
        {
            while (s.MotionRunning && running)
            {
                uint read;
                if (!ReadFile(h, buffer, (uint)buffer.Length, out read, IntPtr.Zero))
                {
                    break;
                }
                if (read >= 28)
                {
                    int baseOffset = (buffer[0] == 0x01 && read >= 29) ? 1 : 0;
                    if (read >= baseOffset + 28)
                    {
                        s.GyroP = RawMotion(buffer, baseOffset + 16, 2000f);
                        s.GyroY = RawMotion(buffer, baseOffset + 18, 2000f);
                        s.GyroR = RawMotion(buffer, baseOffset + 20, 2000f);
                        s.AccX = RawMotion(buffer, baseOffset + 22, 4f);
                        s.AccY = RawMotion(buffer, baseOffset + 24, 4f);
                        s.AccZ = RawMotion(buffer, baseOffset + 26, 4f);
                        s.MotionConnected = true;
                    }
                }
            }
        }
        catch (Exception ex)
        {
            Log("motion read error: " + ex.Message);
        }
        finally
        {
            s.MotionConnected = false;
            IntPtr hh = s.HidHandle;
            s.HidHandle = IntPtr.Zero;
            if (hh != IntPtr.Zero && hh != INVALID_HANDLE_VALUE)
            {
                try { CloseHandle(hh); } catch { }
            }
            s.MotionRunning = false;
            s.MotionThread = null;
            Log("motion reader closed");
        }
    }

    static float RawMotion(byte[] data, int offset, float range)
    {
        int value = data[offset] | (data[offset + 1] << 8);
        return ((value / 65535f) * 2f - 1f) * range;
    }

    void DisconnectSlot(int index, string text, Color color)
    {
        PhoneSlot s = slots[index];
        StopMotionReader(s);
        if (s.Joystick != IntPtr.Zero)
        {
            try { SDL.SDL_JoystickClose(s.Joystick); } catch { }
        }
        s.Joystick = IntPtr.Zero;
        s.InstanceId = -1;
        if (s.Network)
        {
            s.Network = false;
            s.EndPoint = null;
            s.NetButtons = 0;
            s.NetHat = 15;
            s.NetLX = s.NetLY = s.NetRX = s.NetRY = 0;
            s.MotionConnected = false;
        }
        s.HeartbeatSeen = false;
        s.LastHeartbeat = -1;
        s.LastCapture = 0;
        s.MotionConnected = false;
        s.GyroP = s.GyroY = s.GyroR = 0;
        s.AccX = s.AccY = s.AccZ = 0;
        SendNeutral(index);
        // Keep this slot's virtual Xbox alive so the same phone reuses the
        // same controller instance after reconnecting. It is removed on a
        // clean receiver exit (or if another phone takes the slot).
        SetPhoneStatus(index, text, color);
        // Drop SDL's HID handles immediately so a reconnect is not blocked by
        // a stale enumeration/handle.
        lastSdlReset = 0;
        Log("slot " + index + " disconnected");
    }

    bool CheckPhoneTimeout(int index)
    {
        PhoneSlot s = slots[index];
        int now = Environment.TickCount;
        if (!s.HeartbeatSeen)
        {
            if (now - s.OpenedAt > 1800) return true;
            return false;
        }
        return now - s.HeartbeatAt > 1600;
    }

    ushort ButtonMask(int index, int b)
    {
        IntPtr j = slots[index].Joystick;
        if (j == IntPtr.Zero || SDL.SDL_JoystickGetButton(j, b) == 0) return 0;
        switch (b)
        {
            case 0: return Buttons.A;
            case 1: return Buttons.B;
            case 2: return Buttons.X;
            case 3: return Buttons.Y;
            case 4: return Buttons.LEFT_SHOULDER;
            case 5: return Buttons.RIGHT_SHOULDER;
            case 6: return Buttons.BACK;
            case 7: return Buttons.START;
            case 8: return Buttons.LEFT_THUMB;
            case 9: return Buttons.RIGHT_THUMB;
            case 10: return Buttons.GUIDE;
            default: return 0;
        }
    }

    void SendReport(int index)
    {
        PhoneSlot s = slots[index];
        IntPtr j = s.Joystick;
        if (j == IntPtr.Zero) return;

        int hb = SDL.SDL_JoystickGetButton(j, 23);
        int now = Environment.TickCount;
        if (s.LastHeartbeat < 0)
        {
            s.LastHeartbeat = hb;
            s.HeartbeatAt = now;
        }
        else if (hb != s.LastHeartbeat)
        {
            s.LastHeartbeat = hb;
            s.HeartbeatAt = now;
            s.HeartbeatSeen = true;
        }

        int capture = SDL.SDL_JoystickGetButton(j, 11);
        if (capture != 0 && s.LastCapture == 0) SendCaptureHotkey();
        s.LastCapture = capture;

        if (s.Target == IntPtr.Zero || client == IntPtr.Zero) return;

        ViGEm.XUSB_REPORT r = new ViGEm.XUSB_REPORT();
        r.sThumbLX = SDL.SDL_JoystickGetAxis(j, 0);
        r.sThumbLY = (short)(-SDL.SDL_JoystickGetAxis(j, 1));
        r.sThumbRX = SDL.SDL_JoystickGetAxis(j, 2);
        r.sThumbRY = (short)(-SDL.SDL_JoystickGetAxis(j, 3));

        int zl = SDL.SDL_JoystickGetAxis(j, 4);
        int zr = SDL.SDL_JoystickGetAxis(j, 5);
        if (s.MotionThread == null)
        {
            // SDL exposes only the six standard axes on Windows. Motion comes
            // from a parallel raw-HID reader when available.
            if (SDL.SDL_JoystickNumAxes(j) >= 12)
            {
                s.GyroP = AxisValue(j, 6, 2000f);
                s.GyroY = AxisValue(j, 7, 2000f);
                s.GyroR = AxisValue(j, 8, 2000f);
                s.AccX = AxisValue(j, 9, 4f);
                s.AccY = AxisValue(j, 10, 4f);
                s.AccZ = AxisValue(j, 11, 4f);
                s.MotionConnected = true;
            }
            else
            {
                s.GyroP = s.GyroY = s.GyroR = 0;
                s.AccX = s.AccY = s.AccZ = 0;
                s.MotionConnected = false;
            }
        }

        r.bLeftTrigger = (byte)Math.Max(0, Math.Min(255, zl * 255 / 32767));
        r.bRightTrigger = (byte)Math.Max(0, Math.Min(255, zr * 255 / 32767));
        if (SDL.SDL_JoystickGetButton(j, 12) != 0) r.bLeftTrigger = 255;
        if (SDL.SDL_JoystickGetButton(j, 13) != 0) r.bRightTrigger = 255;

        ushort mask = 0;
        for (int b = 0; b <= 10; b++) mask |= ButtonMask(index, b);
        r.wButtons = mask;

        byte hat = 0;
        try { hat = SDL.SDL_JoystickGetHat(j, 0); } catch { }
        if ((hat & SDL.HAT_UP) != 0 || SDL.SDL_JoystickGetButton(j, 16) != 0) r.wButtons |= Buttons.DPAD_UP;
        if ((hat & SDL.HAT_DOWN) != 0 || SDL.SDL_JoystickGetButton(j, 17) != 0) r.wButtons |= Buttons.DPAD_DOWN;
        if ((hat & SDL.HAT_LEFT) != 0 || SDL.SDL_JoystickGetButton(j, 18) != 0) r.wButtons |= Buttons.DPAD_LEFT;
        if ((hat & SDL.HAT_RIGHT) != 0 || SDL.SDL_JoystickGetButton(j, 19) != 0) r.wButtons |= Buttons.DPAD_RIGHT;

        uint err = ViGEm.vigem_target_x360_update(client, s.Target, r);
        if (err != ViGEm.ERROR_NONE)
        {
            Log("slot " + index + " update failed 0x" + err.ToString("X8"));
            DisposeTarget(index);
            UpdatePadSummary();
        }
    }

    void SendNeutral(int index)
    {
        PhoneSlot s = slots[index];
        if (client == IntPtr.Zero || s.Target == IntPtr.Zero) return;
        ViGEm.XUSB_REPORT r = new ViGEm.XUSB_REPORT();
        uint err = ViGEm.vigem_target_x360_update(client, s.Target, r);
        if (err != ViGEm.ERROR_NONE)
        {
            DisposeTarget(index);
            UpdatePadSummary();
        }
    }

    void SendCaptureHotkey()
    {
        try
        {
            uint pid;
            GetWindowThreadProcessId(GetForegroundWindow(), out pid);
            string proc = Process.GetProcessById((int)pid).ProcessName.ToLowerInvariant();
            if (proc.Contains("ryujinx"))
            {
                keybd_event(0x77, 0, 0, UIntPtr.Zero);
                Thread.Sleep(35);
                keybd_event(0x77, 0, KEYUP, UIntPtr.Zero);
                Log("capture hotkey F8");
            }
            else if (proc.Contains("eden") || proc.Contains("yuzu"))
            {
                keybd_event(0x11, 0, 0, UIntPtr.Zero);
                Thread.Sleep(20);
                keybd_event(0x50, 0, 0, UIntPtr.Zero);
                keybd_event(0x50, 0, KEYUP, UIntPtr.Zero);
                Thread.Sleep(20);
                keybd_event(0x11, 0, KEYUP, UIntPtr.Zero);
                Log("capture hotkey Ctrl+P");
            }
            else
            {
                Log("capture ignored: " + proc);
            }
        }
        catch (Exception ex)
        {
            Log("capture error: " + ex.Message);
        }
    }

    float AxisValue(IntPtr j, int index, float range)
    {
        short raw = SDL.SDL_JoystickGetAxis(j, index);
        return raw / 32767f * range;
    }

    MotionState GetMotion(int index)
    {
        MotionState state = new MotionState();
        PhoneSlot s = slots[index];
        state.Connected = (s.Joystick != IntPtr.Zero || s.Network) && s.MotionConnected;
        state.GyroPitch = s.GyroP;
        state.GyroYaw = s.GyroY;
        state.GyroRoll = s.GyroR;
        state.AccelX = s.AccX;
        state.AccelY = s.AccY;
        state.AccelZ = s.AccZ;
        return state;
    }

    static string PtrToUtf8(IntPtr p)
    {
        try
        {
            int len = 0;
            while (Marshal.ReadByte(p, len) != 0) len++;
            byte[] bytes = new byte[len];
            Marshal.Copy(p, bytes, 0, len);
            return Encoding.UTF8.GetString(bytes);
        }
        catch { return ""; }
    }

    [StructLayout(LayoutKind.Sequential)]
    struct DevPropKey
    {
        public Guid fmtid;
        public uint pid;
    }

    [DllImport("cfgmgr32.dll", CharSet = CharSet.Unicode)]
    static extern uint CM_Locate_DevNodeW(out uint devInst, string deviceId, uint flags);

    [DllImport("cfgmgr32.dll")]
    static extern uint CM_Get_Parent(out uint parent, uint devInst, uint flags);

    [DllImport("cfgmgr32.dll")]
    static extern uint CM_Get_Child(out uint child, uint devInst, uint flags);

    [DllImport("cfgmgr32.dll")]
    static extern uint CM_Get_Sibling(out uint sibling, uint devInst, uint flags);

    [DllImport("cfgmgr32.dll", CharSet = CharSet.Unicode)]
    static extern uint CM_Get_Device_IDW(uint devInst, StringBuilder buffer,
            uint bufferLength, uint flags);

    [DllImport("cfgmgr32.dll", CharSet = CharSet.Unicode)]
    static extern uint CM_Get_DevNode_PropertyW(uint devInst, ref DevPropKey key,
            out uint propertyType, byte[] buffer, ref uint bufferSize, uint flags);

    static string DeviceId(uint devInst)
    {
        try
        {
            StringBuilder buffer = new StringBuilder(512);
            return CM_Get_Device_IDW(devInst, buffer, (uint)buffer.Capacity, 0) == 0
                    ? buffer.ToString() : null;
        }
        catch { return null; }
    }

    static string FriendlyName(uint devInst)
    {
        try
        {
            DevPropKey key = new DevPropKey();
            key.fmtid = new Guid("a45c254e-df1c-4efd-8020-67d146a850e0");
            key.pid = 14;
            byte[] data = new byte[1024];
            uint type;
            uint size = (uint)data.Length;
            if (CM_Get_DevNode_PropertyW(devInst, ref key, out type,
                    data, ref size, 0) != 0 || size < 2) return null;
            return Encoding.Unicode.GetString(data, 0, (int)size).TrimEnd('\0');
        }
        catch { return null; }
    }

    /**
     * SDL reports a generic Bluetooth HID as "Pro Controller". Resolve the
     * parent BTHENUM device instead, whose friendly name is the phone's
     * actual Bluetooth name.
     */
    static string BluetoothNameForPath(string path)
    {
        if (string.IsNullOrEmpty(path)) return null;
        uint devInst;
        string instance;
        try
        {
            string p = path;
            if (p.StartsWith(@"\\?\")) p = p.Substring(4);
            int cut = p.LastIndexOf("#{", StringComparison.Ordinal);
            if (cut > 0) p = p.Substring(0, cut);
            instance = p.Replace('#', '\\');
        }
        catch { return null; }

        string cached;
        if (btNameCache.TryGetValue(instance, out cached))
        {
            return string.IsNullOrEmpty(cached) ? null : cached;
        }

        string result = null;
        try
        {
            if (CM_Locate_DevNodeW(out devInst, instance, 0) != 0) return null;
            uint serviceInst;
            if (CM_Get_Parent(out serviceInst, devInst, 0) != 0) return null;
            string serviceId = DeviceId(serviceInst);
            if (string.IsNullOrEmpty(serviceId)) return null;
            Match match = Regex.Match(serviceId, @"([0-9A-Fa-f]{12})_C0+$");
            if (!match.Success) return null;

            uint btRoot;
            if (CM_Get_Parent(out btRoot, serviceInst, 0) != 0) return null;
            string needle = "DEV_" + match.Groups[1].Value;
            uint child;
            if (CM_Get_Child(out child, btRoot, 0) != 0) return null;
            while (true)
            {
                string childId = DeviceId(child);
                if (childId != null && childId.IndexOf(needle,
                        StringComparison.OrdinalIgnoreCase) >= 0)
                {
                    string name = FriendlyName(child);
                    if (!string.IsNullOrWhiteSpace(name))
                    {
                        result = name.Trim();
                        break;
                    }
                }
                uint sibling;
                if (CM_Get_Sibling(out sibling, child, 0) != 0) break;
                child = sibling;
            }
        }
        catch { }
        btNameCache[instance] = result == null ? "" : result;
        return result;
    }

    static string ShortName(string name)
    {
        if (string.IsNullOrEmpty(name)) return "未命名手机";
        return name.Length > 18 ? name.Substring(0, 18) + "…" : name;
    }

    void SetXboxStatus(int index, string text)
    {
        Post(delegate
        {
            if (xboxLabels[index] != null) xboxLabels[index].Text = text;
        });
    }

    void SetPhoneStatus(int index, string text, Color color)
    {
        if (slots[index].LastStatus == text) return;
        slots[index].LastStatus = text;
        Post(delegate
        {
            if (phoneNameLabels[index] != null)
            {
                phoneNameLabels[index].Text = text;
                phoneNameLabels[index].ForeColor = color;
            }
        });
    }

    void SetPadStatus(string text, Color color)
    {
        if (text == lastPadState) return;
        lastPadState = text;
        Post(delegate
        {
            padStatus.Text = text;
            padStatus.ForeColor = color;
        });
    }

    void Post(Action action)
    {
        if (IsDisposed) return;
        try { BeginInvoke(action); }
        catch { }
    }
}

static class Program
{
    [STAThread]
    static void Main(string[] args)
    {
        bool created = false;
        using (Mutex mutex = new Mutex(true, "SwitchPadPC_SingleInstance", out created))
        {
            if (!created) return;

            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new BridgeForm(Array.IndexOf(args, "--minimized") >= 0));
        }
    }
}
