using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Windows;

namespace DaizongBox.Installer
{
    /// <summary>
    /// 安装程序：无参数 = 正常安装；/update = 应用内更新，直接开装、装完重新打开；/S = 无界面安装。
    /// 卸载程序：无参数 = 先复制到临时目录再运行（否则删不掉自己）；/S = 无界面卸载。
    /// </summary>
    public partial class App : Application
    {
        private const string FromArgument = "--from=";

        protected override void OnStartup(StartupEventArgs e)
        {
            base.OnStartup(e);
            bool Has(string name) => e.Args.Any(a => string.Equals(a, name, StringComparison.OrdinalIgnoreCase));
            string Value(string prefix) => e.Args.FirstOrDefault(a => a.StartsWith(prefix, StringComparison.OrdinalIgnoreCase))?.Substring(prefix.Length);

            var silent = Has("/S");
            if (Engine.HasPayload)
            {
                var dir = Value("/D=") ?? Engine.InstalledDir ?? Engine.DefaultDir;
                if (silent)
                {
                    RunSilently(() =>
                    {
                        var problem = Engine.CheckDirectory(dir);
                        if (problem != null) throw new InstallException(problem);
                        Engine.Install(dir, !Engine.IsUpgrade || Engine.HasDesktopShortcut, Engine.HasAutostart, _ => { });
                    });
                    return;
                }
                Show(new MainWindow(Has("/update") ? Mode.Update : Mode.Install, dir), Value("--theme="));
                return;
            }

            var installed = Value(FromArgument);
            if (installed == null)
            {
                try { Shutdown(RelaunchFromTemp(e.Args, silent)); }
                catch (Exception error) when (silent && (error is IOException || error is UnauthorizedAccessException)) { Shutdown(1); }
                return;
            }
            if (silent)
            {
                RunSilently(() => Engine.Uninstall(installed, false));
                return;
            }
            Show(new MainWindow(Mode.Uninstall, installed), Value("--theme="));
        }

        protected override void OnExit(ExitEventArgs e)
        {
            base.OnExit(e);
            // 卸载程序跑在临时副本里，退出后让它消失
            var self = Assembly.GetExecutingAssembly().Location;
            if (Engine.HasPayload || !Path.GetFileName(Path.GetDirectoryName(self)).StartsWith("dzhz-uninstall-")) return;
            Process.Start(new ProcessStartInfo("cmd.exe",
                $"/c ping -n 3 127.0.0.1 >nul & rd /s /q \"{Path.GetDirectoryName(self)}\"")
            { UseShellExecute = false, CreateNoWindow = true, WorkingDirectory = Path.GetTempPath() });
        }

        private void Show(MainWindow window, string theme)
        {
            window.ApplyTheme(theme == null ? Theme.SystemIsDark : theme == "dark");
            MainWindow = window;
            window.Show();
        }

        private void RunSilently(Action action)
        {
            try
            {
                action();
                Shutdown(0);
            }
            catch (Exception e)
            {
                try { File.WriteAllText(Path.Combine(Path.GetTempPath(), "dzhz-setup-error.log"), e.ToString()); }
                catch (IOException) { }
                Shutdown(1);
            }
        }

        /// <summary>
        /// 复制到临时目录再运行。静默时等它跑完并传回退出码：运行中的 exe 删不掉但能移走，
        /// 所以先把自己也移过去；只能同盘移，临时目录在别的盘时改用安装目录旁边。
        /// </summary>
        private static int RelaunchFromTemp(string[] args, bool wait)
        {
            var self = Assembly.GetExecutingAssembly().Location;
            var parent = Path.GetTempPath();
            if (wait && !string.Equals(Path.GetPathRoot(self), Path.GetPathRoot(parent), StringComparison.OrdinalIgnoreCase))
                parent = Path.GetDirectoryName(Path.GetDirectoryName(self));
            var dir = Path.Combine(parent, "dzhz-uninstall-" + Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(dir);
            var copy = Path.Combine(dir, Path.GetFileName(self));
            var moved = false;
            Process process;
            try
            {
                File.Copy(self, copy);
                if (wait)
                {
                    File.Move(self, Path.Combine(dir, "moved.exe"));
                    moved = true;
                }
                process = Process.Start(new ProcessStartInfo(copy,
                    $"\"{FromArgument}{Path.GetDirectoryName(self)}\" " + string.Join(" ", args))
                { UseShellExecute = false, WorkingDirectory = dir });
                if (process == null) throw new InvalidOperationException("启动不了临时卸载程序");
            }
            catch (Exception) when (wait)
            {
                // 启动不了也把自己放回去，工作目录别留着，按失败结束
                if (moved && !File.Exists(self)) { try { File.Copy(copy, self); } catch (IOException) { } }
                try { Directory.Delete(dir, true); } catch (IOException) { }
                return 1;
            }
            using (process)
            {
                if (!wait) return 0;
                process.WaitForExit();
                // 没卸成就放回去，还能再试
                if (process.ExitCode != 0 && Directory.Exists(Path.GetDirectoryName(self)) && !File.Exists(self)) File.Copy(copy, self);
                return process.ExitCode;
            }
        }
    }
}
