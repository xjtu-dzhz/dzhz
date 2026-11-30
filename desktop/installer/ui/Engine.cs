using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using Microsoft.Win32;

namespace DaizongBox.Installer
{
    /// <summary>给用户看的失败原因。</summary>
    internal sealed class InstallException : Exception
    {
        public InstallException(string message) : base(message) { }
    }

    /// <summary>驱动 Inno 静默引擎：安装、卸载、探测已装版本、关掉正在运行的应用。</summary>
    internal static class Engine
    {
        public const string AppName = "岱宗盒子";
        private const string AppExe = AppName + ".exe";
        private const string UninstallKey = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\DaizongBox_is1";
        private const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
        private const string RunValue = "DaizongBox";
        private const string LegacyUpgradeCode = "{528A294E-23EE-4307-A37A-1A71BB591FA0}";
        private const string PayloadName = "engine.exe";

        /// <summary>带着安装内容的是安装程序，否则是卸载程序。</summary>
        public static bool HasPayload =>
            Assembly.GetExecutingAssembly().GetManifestResourceInfo(PayloadName) != null;

        public static string Version
        {
            get
            {
                var v = Assembly.GetExecutingAssembly().GetName().Version;
                return $"{v.Major}.{v.Minor}.{v.Build}";
            }
        }

        public static string DefaultDir => Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs", "DaizongBox");

        private static string LegacyDir => Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), AppName);

        private static string DesktopShortcut => Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory), AppName + ".lnk");

        public static string InstalledDir => ReadUninstallValue("InstallLocation")?.TrimEnd('\\');

        public static string InstalledVersion => ReadUninstallValue("DisplayVersion");

        /// <summary>已装旧版（含 MSI 时代的）：界面据此把「安装」换成「更新」。</summary>
        public static bool IsUpgrade => InstalledDir != null || LegacyInstalled;

        private static bool LegacyInstalled =>
            MsiEnumRelatedProducts(LegacyUpgradeCode, 0, 0, new StringBuilder(39)) == 0;

        /// <summary>升级时沿用现状：用户删掉的桌面图标不补回来。</summary>
        public static bool HasDesktopShortcut => File.Exists(DesktopShortcut);

        public static bool HasAutostart
        {
            get
            {
                using (var key = Registry.CurrentUser.OpenSubKey(RunKey))
                    return key?.GetValue(RunValue) != null;
            }
        }

        private static string ReadUninstallValue(string name)
        {
            using (var key = Registry.CurrentUser.OpenSubKey(UninstallKey))
            {
                var value = key?.GetValue(name) as string;
                return string.IsNullOrWhiteSpace(value) ? null : value;
            }
        }

        // ── 安装 ──

        public static void Install(string dir, bool desktopIcon, bool autostart, Action<double> progress)
        {
            CloseRunning(dir, InstalledDir, LegacyDir);

            var work = Path.Combine(Path.GetTempPath(), "dzhz-setup-" + Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(work);
            try
            {
                var engine = Path.Combine(work, PayloadName);
                Extract(engine, p => progress(p * 0.12));

                var log = Path.Combine(Path.GetTempPath(), "dzhz-setup.log");
                var tasks = string.Join(",", new[] { desktopIcon ? "desktopicon" : null, autostart ? "autostart" : null }
                    .Where(t => t != null));
                // 去掉勾选的自启要自己删：引擎只会按任务新增
                if (!autostart) DeleteAutostart();

                var start = new ProcessStartInfo(engine,
                    $"/VERYSILENT /SUPPRESSMSGBOXES /NORESTART /SP- /NOCANCEL /DIR=\"{dir}\" /TASKS=\"{tasks}\" /LOG=\"{log}\"")
                { UseShellExecute = false, WorkingDirectory = work };
                using (var process = Process.Start(start))
                {
                    while (!process.WaitForExit(80))
                        progress(0.12 + Math.Min(0.86, 0.86 * WriteMeter.BytesWritten(process) / InstalledSize));
                    if (process.ExitCode != 0)
                        throw new InstallException(Explain(process.ExitCode) + "\n日志：" + log);
                }
                progress(1);
            }
            finally
            {
                TryDeleteDirectory(work);
            }
        }

        private static void Extract(string target, Action<double> progress)
        {
            using (var source = Assembly.GetExecutingAssembly().GetManifestResourceStream(PayloadName))
            using (var sink = File.Create(target))
            {
                var buffer = new byte[1 << 20];
                long done = 0;
                int read;
                while ((read = source.Read(buffer, 0, buffer.Length)) > 0)
                {
                    sink.Write(buffer, 0, read);
                    done += read;
                    progress((double)done / source.Length);
                }
            }
        }

        /// <summary>装完占多少字节，打包时写进来。</summary>
        private static double InstalledSize => double.Parse(Assembly.GetExecutingAssembly()
            .GetCustomAttributes<AssemblyMetadataAttribute>().First(a => a.Key == "InstalledSize").Value);

        private static string Explain(int exitCode)
        {
            switch (exitCode)
            {
                case 4: return "写入文件失败，请检查磁盘空间或换一个位置。";
                case 5: return "没有装完。请关闭岱宗盒子后重试；仍不行就看日志。";
                case 7: return "旧版本没能卸载干净，请先手动卸载后重试。";
                default: return $"安装没有完成（代码 {exitCode}）。";
            }
        }

        public static void Launch(string dir)
        {
            var exe = Path.Combine(dir, AppExe);
            if (File.Exists(exe))
                Process.Start(new ProcessStartInfo(exe) { UseShellExecute = true, WorkingDirectory = dir });
        }

        /// <summary>目录能不能用；返回 null 表示可以，否则是原因。</summary>
        public static string CheckDirectory(string dir)
        {
            try
            {
                if (string.IsNullOrWhiteSpace(dir) || !Path.IsPathRooted(dir)) return "请选择一个完整的路径";
                var full = Path.GetFullPath(dir);
                if (Path.GetPathRoot(full) == full) return "不能直接装在磁盘根目录";
                // 卸载会清理安装目录，不和别的文件混在一起
                if (Directory.Exists(full) && Directory.EnumerateFileSystemEntries(full).Any() &&
                    !File.Exists(Path.Combine(full, AppExe)))
                    return "这个文件夹里已有其他文件，请换一个空文件夹";

                var existing = new DirectoryInfo(full);
                while (existing != null && !existing.Exists) existing = existing.Parent;
                if (existing == null) return "这个位置不存在";
                var probe = Path.Combine(existing.FullName, ".dzhz-" + Guid.NewGuid().ToString("N"));
                using (File.Create(probe, 1, FileOptions.DeleteOnClose)) { }

                var drive = new DriveInfo(Path.GetPathRoot(full));
                if (drive.AvailableFreeSpace < 500L * 1024 * 1024) return "磁盘剩余空间不足 500 MB";
                return null;
            }
            catch (Exception e) when (e is UnauthorizedAccessException || e is IOException ||
                                      e is ArgumentException || e is NotSupportedException)
            {
                return "没有权限写入这个位置";
            }
        }

        // ── 卸载 ──

        public static void Uninstall(string dir, bool deleteData)
        {
            var uninstaller = Path.Combine(dir, "unins000.exe");
            if (InstalledDir == null && deleteData)
            {
                // 上次卸载完成、数据没删净时点了重试
                DeleteUserData();
                return;
            }
            CloseRunning(dir);
            if (!File.Exists(uninstaller)) throw new InstallException("找不到卸载信息，可能已经卸载过了。");
            using (var process = Process.Start(new ProcessStartInfo(uninstaller, "/VERYSILENT /SUPPRESSMSGBOXES /NORESTART")
            { UseShellExecute = false }))
                process.WaitForExit();
            // 引擎把自己换到临时目录继续跑，原进程先退；等注册表项消失才算完
            for (var i = 0; i < 600 && InstalledDir != null; i++) Thread.Sleep(100);
            if (InstalledDir != null) throw new InstallException("卸载没有完成，请重启电脑后再试。");
            if (deleteData) DeleteUserData();
        }

        private static void DeleteUserData()
        {
            var home = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
            if (string.IsNullOrEmpty(home)) return;
            var xdg = Environment.GetEnvironmentVariable("XDG_CACHE_HOME");
            var targets = new[]
            {
                Path.Combine(home, ".local", "share", "xjtu-dzhz"),
                Path.Combine(string.IsNullOrWhiteSpace(xdg) ? Path.Combine(home, ".cache") : xdg, "xjtu-dzhz"),
            };
            var left = targets.Where(t => !TryDeleteDirectory(t)).ToArray();
            if (left.Length > 0) throw new InstallException("应用已卸载，但有数据没删掉，请手动删除：\n" + string.Join("\n", left));
        }

        private static void DeleteAutostart()
        {
            using (var key = Registry.CurrentUser.OpenSubKey(RunKey, true))
                key?.DeleteValue(RunValue, false);
        }

        // ── 关掉正在运行的应用 ──

        public static bool IsRunning(params string[] dirs) => Running(dirs).Any();

        private static void CloseRunning(params string[] dirs)
        {
            // 先请它自己退出：`--quit` 走应用自己的退出路径（关窗口、收拾存储），比直接关窗口干净。
            // 只有已装版本认这个参数时才发 —— 老版本不认，会被当成正常启动，反而多开一个窗口。
            if (SupportsQuit) QuitGracefully(dirs);
            var deadline = DateTime.UtcNow.AddSeconds(5);
            while (DateTime.UtcNow < deadline && Running(dirs).Any()) Thread.Sleep(100);

            // 老版本 / 没响应：关它的窗口
            foreach (var process in Running(dirs))
            {
                // 启动器和它的子进程会一起退，轮到后一个时可能已经没了
                try { process.CloseMainWindow(); }
                catch (InvalidOperationException) { }
            }
            deadline = DateTime.UtcNow.AddSeconds(3);
            while (DateTime.UtcNow < deadline && Running(dirs).Any()) Thread.Sleep(150);
            foreach (var process in Running(dirs))
            {
                try { process.Kill(); process.WaitForExit(3000); }
                catch (Exception e) when (e is InvalidOperationException || e is System.ComponentModel.Win32Exception) { }
            }
        }

        /// <summary>
        /// 已装版本是否认 `--quit`：本安装程序与它装的版本同号，装在盘上的版本不低于它就算认
        /// （升级上来的是老版本，不发这个参数）。
        /// </summary>
        private static bool SupportsQuit
        {
            get
            {
                var installed = InstalledVersion;
                return installed != null && CompareVersion(installed, Version) >= 0;
            }
        }

        private static void QuitGracefully(params string[] dirs)
        {
            foreach (var dir in dirs.Where(d => !string.IsNullOrEmpty(d)))
            {
                var exe = Path.Combine(dir, AppExe);
                if (!File.Exists(exe)) continue;
                try
                {
                    // 第二个实例只把「退出」转给正在运行的那个进程，自己不建窗口
                    using (Process.Start(new ProcessStartInfo(exe, "--quit") { UseShellExecute = false })) { }
                }
                catch (Exception e) when (e is System.ComponentModel.Win32Exception || e is IOException || e is UnauthorizedAccessException) { }
            }
        }

        private static int CompareVersion(string left, string right)
        {
            var a = left.Split('.');
            var b = right.Split('.');
            for (var i = 0; i < Math.Max(a.Length, b.Length); i++)
            {
                var x = i < a.Length && int.TryParse(a[i], out var parsedX) ? parsedX : 0;
                var y = i < b.Length && int.TryParse(b[i], out var parsedY) ? parsedY : 0;
                if (x != y) return x.CompareTo(y);
            }
            return 0;
        }

        private static IEnumerable<Process> Running(string[] dirs)
        {
            var roots = dirs.Where(d => !string.IsNullOrEmpty(d)).Select(d => LongPath(d).TrimEnd('\\') + "\\").ToArray();
            return Process.GetProcessesByName(AppName).Where(p =>
            {
                try
                {
                    var path = p.MainModule?.FileName;
                    return path != null && roots.Any(r => LongPath(path).StartsWith(r, StringComparison.OrdinalIgnoreCase));
                }
                catch (Exception e) when (e is System.ComponentModel.Win32Exception || e is InvalidOperationException)
                {
                    return false;
                }
            }).ToArray();
        }

        /// <summary>展开 8.3 短路径（RUNNER~1 这类），两边才能比。</summary>
        private static string LongPath(string path)
        {
            var full = Path.GetFullPath(path);
            var buffer = new StringBuilder(1024);
            var length = GetLongPathName(full, buffer, (uint)buffer.Capacity);
            return length == 0 || length >= buffer.Capacity ? full : buffer.ToString();
        }

        [DllImport("kernel32.dll", CharSet = CharSet.Unicode)]
        private static extern uint GetLongPathName(string path, StringBuilder buffer, uint size);

        /// <summary>删掉了或本来就没有才算成；没权限时 Directory.Exists 也返回 false，所以不靠它判断。</summary>
        private static bool TryDeleteDirectory(string path)
        {
            try
            {
                Directory.Delete(path, true);
                return true;
            }
            catch (DirectoryNotFoundException)
            {
                return true;
            }
            catch (Exception e) when (e is IOException || e is UnauthorizedAccessException)
            {
                return false;
            }
        }

        [DllImport("msi.dll", CharSet = CharSet.Unicode)]
        private static extern uint MsiEnumRelatedProducts(string upgradeCode, uint reserved, uint index, StringBuilder productCode);
    }
}
