using System;
using System.Drawing;
using System.IO;
using System.Diagnostics;
using System.Reflection;
using System.ServiceProcess;
using System.Windows.Forms;
using Microsoft.Win32;

static class Program
{
    [STAThread]
    static void Main(string[] args)
    {
        bool silent = Array.IndexOf(args, "/S") >= 0;
        if (silent)
        {
            try { Installer.Install(null); }
            catch (Exception ex) { System.Console.WriteLine(ex.ToString()); }
            return;
        }
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        Application.Run(new InstallForm());
    }
}

class InstallForm : Form
{
    private Label status;
    private TextBox installPath;
    private Button installButton;
    private Button exitButton;

    public InstallForm()
    {
        Text = "手机手柄接收器 安装程序";
        ClientSize = new Size(560, 380);
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        BackColor = Color.FromArgb(11, 13, 18);
        ForeColor = Color.FromArgb(234, 240, 248);
        Font = new Font("Microsoft YaHei UI", 9F);

        Label title = new Label();
        title.Text = "手机手柄接收器";
        title.Font = new Font("Microsoft YaHei UI", 20F, FontStyle.Bold);
        title.ForeColor = Color.White;
        title.AutoSize = true;
        title.Location = new Point(28, 24);
        Controls.Add(title);

        Label desc = new Label();
        desc.Text = "把手机变成一个标准 Xbox 360 手柄，支持 Eden、Ryujinx\r\n以及所有支持手柄的 PC 游戏。";
        desc.ForeColor = Color.FromArgb(170, 180, 195);
        desc.AutoSize = true;
        desc.Location = new Point(31, 78);
        Controls.Add(desc);

        Label note = new Label();
        note.Text = "安装会包含 ViGEmBus 虚拟手柄驱动（仅一次），如弹出 UAC 请点“是”。" + Environment.NewLine
                + "安装不会开机自启，也不会在后台自动运行；需要时双击桌面快捷方式启动。" + Environment.NewLine
                + "如 360 拦截，请选择“允许”，或把安装目录加入信任区。";
        note.ForeColor = Color.FromArgb(255, 200, 87);
        note.AutoSize = true;
        note.Location = new Point(31, 124);
        Controls.Add(note);

        Label pathLabel = new Label();
        pathLabel.Text = "安装位置";
        pathLabel.ForeColor = Color.FromArgb(170, 180, 195);
        pathLabel.AutoSize = true;
        pathLabel.Location = new Point(31, 184);
        Controls.Add(pathLabel);

        installPath = new TextBox();
        installPath.Text = Installer.DefaultDest;
        installPath.BackColor = Color.FromArgb(20, 24, 32);
        installPath.ForeColor = Color.FromArgb(220, 228, 238);
        installPath.BorderStyle = BorderStyle.FixedSingle;
        installPath.Location = new Point(31, 204);
        installPath.Size = new Size(400, 26);
        Controls.Add(installPath);

        Button browse = new Button();
        browse.Text = "浏览…";
        browse.FlatStyle = FlatStyle.Flat;
        browse.FlatAppearance.BorderColor = Color.FromArgb(70, 78, 92);
        browse.BackColor = Color.FromArgb(20, 24, 32);
        browse.ForeColor = Color.FromArgb(220, 228, 238);
        browse.Size = new Size(78, 26);
        browse.Location = new Point(444, 203);
        browse.Click += delegate
        {
            using (FolderBrowserDialog dialog = new FolderBrowserDialog())
            {
                dialog.Description = "选择安装位置";
                dialog.SelectedPath = installPath.Text;
                if (dialog.ShowDialog(this) == DialogResult.OK)
                {
                    installPath.Text = dialog.SelectedPath;
                }
            }
        };
        Controls.Add(browse);

        status = new Label();
        status.Text = "点击“开始安装”后，桌面会创建快捷方式；接收器不会自动启动。";
        status.ForeColor = Color.FromArgb(139, 149, 166);
        status.AutoSize = true;
        status.Location = new Point(31, 248);
        Controls.Add(status);

        installButton = new Button();
        installButton.Text = "开始安装";
        installButton.FlatStyle = FlatStyle.Flat;
        installButton.FlatAppearance.BorderSize = 0;
        installButton.BackColor = Color.FromArgb(0, 190, 170);
        installButton.ForeColor = Color.FromArgb(8, 12, 16);
        installButton.Font = new Font("Microsoft YaHei UI", 10F, FontStyle.Bold);
        installButton.Size = new Size(140, 42);
        installButton.Location = new Point(270, 306);
        installButton.Click += OnInstall;
        Controls.Add(installButton);

        exitButton = new Button();
        exitButton.Text = "退出";
        exitButton.FlatStyle = FlatStyle.Flat;
        exitButton.FlatAppearance.BorderColor = Color.FromArgb(70, 78, 92);
        exitButton.BackColor = Color.FromArgb(20, 24, 32);
        exitButton.ForeColor = Color.FromArgb(220, 228, 238);
        exitButton.Size = new Size(88, 42);
        exitButton.Location = new Point(428, 306);
        exitButton.Click += delegate { Close(); };
        Controls.Add(exitButton);
    }

    private void OnInstall(object sender, EventArgs e)
    {
        installButton.Enabled = false;
        status.ForeColor = Color.FromArgb(93, 225, 255);
        status.Text = "正在安装，请稍候…";
        Application.DoEvents();
        try
        {
            Installer.Install(installPath.Text);
            status.ForeColor = Color.FromArgb(0, 229, 192);
            status.Text = Installer.DriverNeedsRestart
                    ? "安装完成，请重启电脑后使用虚拟手柄驱动；桌面快捷方式已创建。"
                    : "安装完成，桌面快捷方式已创建。需要时双击启动；关闭窗口即退出。";
            installButton.Text = "完成";
            installButton.Click -= OnInstall;
            installButton.Click += delegate { Close(); };
            installButton.Enabled = true;
        }
        catch (Exception ex)
        {
            status.ForeColor = Color.FromArgb(255, 92, 119);
            status.Text = "安装失败：" + ex.Message;
            installButton.Enabled = true;
        }
    }
}

static class Installer
{
    const string DisplayName = "手机手柄接收器";
    const string ExeName = "SwitchPadPC.exe";
    const string DriverName = "ViGEmBusSetup.exe";

    static string installDir;

    public static bool DriverNeedsRestart;

    public static string DefaultDest
    {
        get
        {
            // D: is preferred when it exists, but many PCs only have C:.
            try
            {
                DriveInfo d = new DriveInfo("D");
                if (d.IsReady && d.DriveType == DriveType.Fixed)
                {
                    return @"D:\Program Files\手机手柄接收器";
                }
            }
            catch { }
            return @"C:\Program Files\手机手柄接收器";
        }
    }

    static string Dest
    {
        get
        {
            if (string.IsNullOrEmpty(installDir)) installDir = DefaultDest;
            return installDir;
        }
    }

    public static void Install(string dest)
    {
        installDir = string.IsNullOrWhiteSpace(dest)
                ? DefaultDest
                : Path.GetFullPath(dest.Trim());
        DriverNeedsRestart = false;

        Directory.CreateDirectory(Dest);
        foreach (Process p in Process.GetProcessesByName("SwitchPadPC"))
        {
            try { p.Kill(); p.WaitForExit(2000); }
            catch { }
        }

        string exe = Path.Combine(Dest, ExeName);
        Extract("SwitchPadPC.exe", exe);
        Extract("app.ico", Path.Combine(Dest, "app.ico"));
        Extract("SDL2.dll", Path.Combine(Dest, "SDL2.dll"));
        Extract("ViGEmClient.dll", Path.Combine(Dest, "ViGEmClient.dll"));
        Extract("ViGEmBusSetup.exe", Path.Combine(Dest, DriverName));

        EnsureDriver();
        EnsureWifiFirewall(exe);

        CreateShortcut(Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory),
                DisplayName + ".lnk"), exe, "", true);
        CreateShortcut(Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.Programs),
                DisplayName + ".lnk"), exe, "", true);

        string startupLink = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.Startup),
            DisplayName + ".lnk");
        if (File.Exists(startupLink))
        {
            File.Delete(startupLink);
        }

        WriteUninstaller(exe);
        RegisterUninstall();

    }

    static void EnsureWifiFirewall(string exe)
    {
        try
        {
            RunNetsh("advfirewall firewall delete rule name=\"switchpadpc\"");
            RunNetsh("advfirewall firewall delete rule name=\"SwitchPad WiFi\"");
            RunNetsh("advfirewall firewall add rule name=\"SwitchPad WiFi\" dir=in action=allow protocol=UDP localport=26761,26762 profile=any");
            RunNetsh("advfirewall firewall add rule name=\"SwitchPad PC\" dir=in action=allow program=\"" + exe + "\" enable=yes profile=any");
        }
        catch
        {
        }
    }

    static void RunNetsh(string args)
    {
        try
        {
            ProcessStartInfo psi = new ProcessStartInfo("netsh", args);
            psi.UseShellExecute = false;
            psi.CreateNoWindow = true;
            Process p = Process.Start(psi);
            if (p != null) p.WaitForExit(5000);
        }
        catch
        {
        }
    }

    static void EnsureDriver()
    {
        try
        {
            using (ServiceController sc = new ServiceController("ViGEmBus"))
            {
                if (sc.Status == ServiceControllerStatus.Running) return;
            }
        }
        catch
        {
        }

        string setup = Path.Combine(Dest, DriverName);
        int exitCode = 0;
        try
        {
            // ViGEmBus 1.22 is a WiX/Burn bootstrapper: /VERYSILENT is not a
            // valid argument and makes it show "Invalid command line".
            ProcessStartInfo psi = new ProcessStartInfo(setup);
            psi.Arguments = "/quiet /norestart";
            psi.UseShellExecute = true;
            psi.Verb = "runas";
            Process p = Process.Start(psi);
            if (p == null) throw new Exception("安装程序没有启动。");
            if (!p.WaitForExit(180000))
            {
                try { p.Kill(); } catch { }
                throw new Exception("驱动安装超时，请重试。");
            }
            try { exitCode = p.ExitCode; } catch { exitCode = 0; }
        }
        catch (Exception ex)
        {
            throw new Exception("需要管理员权限安装虚拟手柄驱动。已取消或失败：" + ex.Message);
        }

        if (exitCode != 0 && exitCode != 3010 && exitCode != 1641)
        {
            throw new Exception("虚拟手柄驱动安装失败（错误码 " + exitCode + "）。");
        }

        // The service may only appear after a reboot on a fresh machine.
        for (int attempt = 0; attempt < 10; attempt++)
        {
            try
            {
                using (ServiceController sc = new ServiceController("ViGEmBus"))
                {
                    sc.Refresh();
                    if (sc.Status == ServiceControllerStatus.Running) return;
                    if (sc.Status == ServiceControllerStatus.Stopped)
                    {
                        try
                        {
                            sc.Start();
                            sc.WaitForStatus(ServiceControllerStatus.Running,
                                    TimeSpan.FromSeconds(4));
                            if (sc.Status == ServiceControllerStatus.Running) return;
                        }
                        catch { }
                    }
                }
            }
            catch (InvalidOperationException)
            {
                // Driver is not visible until Windows reboots.
                if (exitCode == 0 || exitCode == 3010 || exitCode == 1641)
                {
                    DriverNeedsRestart = true;
                    return;
                }
                throw new Exception("虚拟手柄驱动安装失败，请重启电脑后再安装一次。");
            }
            catch { }
            System.Threading.Thread.Sleep(1000);
        }

        if (exitCode == 0 || exitCode == 3010 || exitCode == 1641)
        {
            DriverNeedsRestart = true;
            return;
        }
        throw new Exception("虚拟手柄驱动已安装，但服务未运行，请重启电脑后再试。");
    }

    static void Extract(string resourceName, string path)
    {
        using (Stream input = Assembly.GetExecutingAssembly().GetManifestResourceStream(resourceName))
        {
            if (input == null) throw new Exception("安装文件缺少：" + resourceName);
            using (FileStream output = File.Create(path))
            {
                input.CopyTo(output);
            }
        }
    }

    static void CreateShortcut(string path, string target, string args, bool icon)
    {
        object shell = Activator.CreateInstance(Type.GetTypeFromProgID("WScript.Shell"));
        object shortcut = shell.GetType().InvokeMember(
            "CreateShortcut", BindingFlags.InvokeMethod, null, shell, new object[] { path });
        Type type = shortcut.GetType();
        type.InvokeMember("TargetPath", BindingFlags.SetProperty, null, shortcut, new object[] { target });
        type.InvokeMember("WorkingDirectory", BindingFlags.SetProperty, null, shortcut, new object[] { Dest });
        type.InvokeMember("Arguments", BindingFlags.SetProperty, null, shortcut, new object[] { args });
        if (icon)
        {
            string ico = Path.Combine(Dest, "app.ico");
            type.InvokeMember("IconLocation", BindingFlags.SetProperty, null, shortcut,
                new object[] { (File.Exists(ico) ? ico : target) + ",0" });
        }
        type.InvokeMember("Save", BindingFlags.InvokeMethod, null, shortcut, null);
    }

    static void WriteUninstaller(string exe)
    {
        string cmd = Path.Combine(Dest, "卸载手机手柄接收器.cmd");
        string text =
            "@echo off\r\n" +
            "chcp 65001 >nul\r\n" +
            "taskkill /IM SwitchPadPC.exe /F >nul 2>&1\r\n" +
            "del \"" + Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory), DisplayName + ".lnk") + "\" >nul 2>&1\r\n" +
            "del \"" + Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Programs), DisplayName + ".lnk") + "\" >nul 2>&1\r\n" +
            "del \"" + Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Startup), DisplayName + ".lnk") + "\" >nul 2>&1\r\n" +
            "reg delete \"HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\SwitchPadPC\" /f >nul 2>&1\r\n" +
            "start \"\" cmd /c \"ping 127.0.0.1 -n 2 >nul & rd /s /q \\\"" + Dest + "\\\"\"\r\n";
        File.WriteAllText(cmd, text, new System.Text.UTF8Encoding(false));
        CreateShortcut(Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.Programs),
                "卸载手机手柄接收器.lnk"), cmd, "", false);
    }

    static void RegisterUninstall()
    {
        string key = "Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\SwitchPadPC";
        using (RegistryKey k = Registry.CurrentUser.CreateSubKey(key))
        {
            k.SetValue("DisplayName", DisplayName);
            k.SetValue("DisplayIcon", Path.Combine(Dest, ExeName) + ",0");
            k.SetValue("InstallLocation", Dest);
            k.SetValue("Publisher", "SwitchPad");
            k.SetValue("UninstallString",
                "cmd /c \"" + Path.Combine(Dest, "卸载手机手柄接收器.cmd") + "\"");
        }
    }
}
