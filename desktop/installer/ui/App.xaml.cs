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
                // 不等副本：本进程不退，装在目录里的这个 exe 就删不掉
                RelaunchFromTemp(e.Args);
                Shutdown();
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

        private static void RelaunchFromTemp(string[] args)
        {
            var self = Assembly.GetExecutingAssembly().Location;
            var dir = Path.Combine(Path.GetTempPath(), "dzhz-uninstall-" + Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(dir);
            var copy = Path.Combine(dir, Path.GetFileName(self));
            File.Copy(self, copy);
            Process.Start(new ProcessStartInfo(copy,
                $"\"{FromArgument}{Path.GetDirectoryName(self)}\" " + string.Join(" ", args))
            { UseShellExecute = false, WorkingDirectory = dir });
        }
    }
}
