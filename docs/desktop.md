# 桌面端

Windows、macOS 与 Linux 共用 `:desktop` 模块（Compose Desktop + jpackage）。jpackage 不支持交叉构建，安装包只能在对应系统上打。

## 打包

| 安装包 | 任务 | 系统 |
|---|---|---|
| Windows 安装程序 `.exe` | `:desktop:packageInstaller` | Windows（Inno Setup ≥ 6.3、.NET SDK） |
| Linux `.deb` | `:desktop:packageReleaseDeb` | Linux |
| 免安装目录（app-image） | `:desktop:createReleaseDistributable` / `:desktop:packageReleaseAppImage` | 当前系统 |
| Linux `.tar.gz` | `:desktop:packageTarGz` | Linux |
| macOS `.dmg`（arm64） | `:desktop:packageReleaseDmg` | macOS（Apple Silicon） |

jpackage 产物在 `desktop/build/compose/binaries/main-release/`（`.dmg` 在 `dmg/`），Windows 安装程序在 `desktop/build/installer/`。

## 配置

- 应用名：Windows 为「岱宗盒子」，Linux 与 macOS 为 `xjtu-dzhz`。发布文件统一以 `xjtu-dzhz-<版本>` 开头。
- 数据目录由 `JvmAppDirs` 给出，**发版后严禁更改**，否则用户数据会丢失：

| 系统 | 数据 | 缓存 |
|---|---|---|
| Windows、Linux | `~/.local/share/xjtu-dzhz` | `~/.cache/xjtu-dzhz`（或 `$XDG_CACHE_HOME/xjtu-dzhz`） |
| macOS | `~/Library/Application Support/com.xjtu.toolbox` | `~/Library/Caches/com.xjtu.toolbox` |

- 图标在 `desktop/icons/`。`windows.ico` 必须含 256×256 尺寸；`macos.icns` 由 `gen-macos-icon.py` 生成。
- ProGuard 只裁剪、不改名，规则在 `gradle/proguard-common.pro` 和 `desktop/proguard-rules.pro`。打包时移除其他平台的 JNA 原生库，JAR 不压缩，由安装包统一压缩。

## 本地运行

| 命令 | 作用 |
|---|---|
| `./gradlew :desktop:run` | 编译并打开窗口，不需要打安装包 |
| `./gradlew :desktop:hotRun --auto` | 热重载：保存后自动编译并替换正在运行的界面代码 |

- 两个命令都把 `desktop/.dev-data` 当用户目录，与装好的正式版互不影响，可以同时打开。登录状态保留在其中，删除该目录即恢复为全新安装。保存到「下载」的文件也在其中。
- 热重载由 Compose 插件自带，需要 JetBrains Runtime，没有时由 Gradle 下载。修改 `main`、存储格式或依赖后要重新运行。

## 窗口

- 默认 1080×760，按屏幕可用区域缩小，最小 360×520。
- macOS 打开 `skiko.rendering.macos.metalSynchronousLiveResize`，拖动边缘时内容与窗口同步重画。Compose 将其改为默认后可以删除。
- Hyprland、sway 等平铺桌面不给窗口加标题栏，启动时为 AWT 设置 `_JAVA_AWT_WM_NONREPARENTING`，否则内容停在初始尺寸。识别范围见 `DesktopWindow.kt`，其他同类桌面可自行设置该环境变量。

## Windows 启动加速

- 桌面端把 C2 编译的门槛提到默认的四倍（`Tier4*` 参数），启动时基本只用 C1。不使用 `-XX:TieredStopAtLevel=1`：关闭 C2 后 AES-GCM 解密约慢一百倍，影响大文件下载。
- Windows 安装版另外使用 JVM 的类数据共享（CDS）归档。归档记录 jar 的绝对路径和修改时间，只能在用户电脑上生成：`prepareStartupImage` 在打包时试运行一次，得到类清单 `app/startup.classlist`；应用第一次打开 30 秒后，由 `DesktopStartupArchive` 在后台生成 `app/startup.jsa`（约 55 MB），从下一次启动起生效。
- 更新、重装后自动重新生成。归档缺失、过期或损坏时照常启动，只是不加速。
- `prepareStartupImage` 需要能打开窗口的桌面会话。

## Windows 安装程序

源码在 `desktop/installer/`：`engine.iss` 是 Inno Setup 静默引擎，负责复制、快捷方式、注册表和卸载；`ui/` 是 WPF 界面（.NET Framework 4.8）。`packageInstaller` 将引擎嵌入界面，生成单个 exe；不含引擎的同一界面即安装目录中的 `uninstall.exe`。

- 按用户安装，默认在 `%LOCALAPPDATA%\Programs\DaizongBox`，不需要管理员权限。用户数据不在安装目录中。
- 检测到旧版 MSI（按 `upgradeUuid`）时静默卸载。
- 快捷方式带 AppUserModelID `XJTU.DaizongBox`，系统通知据此显示名称和图标。`xjtu://` 协议注册到启动器。
- 升级、卸载前依次尝试：发送 `--quit`，5 秒后关闭窗口，仍未退出则结束进程。
- 开机自启写在 `HKCU\...\Run` 的 `DaizongBox`，命令带 `--background`。

| 参数 | 作用 |
|---|---|
| `/S` | 无界面安装或卸载 |
| `/D=目录` | 指定安装位置，路径有空格时整个参数加引号 |
| `/update` | 直接开始安装，完成后重新打开应用 |
| `--theme=light\|dark` | 固定深浅色 |

## macOS 安装包

- `bundleID` 为 `com.xjtu.toolbox`，**发版后严禁更改**：协议登记、系统通知和数据目录都依赖它。
- 文件名为 `xjtu-dzhz`，菜单栏和访达中显示「岱宗盒子」。`xjtu://` 协议写在 `Info.plist` 的 `CFBundleURLTypes`。
- 仅支持 arm64。使用临时签名（ad-hoc），未公证，首次打开的步骤见 [install.md](install.md#macos-首次打开)。
- `embedSparkle` 在打包时放入 `Sparkle.framework` 和 JNI 桥（`desktop/src/main/native/sparkle_bridge.m`），写入更新源与公钥，再由内到外重新签名。外层签名必须保留 JVM 所需的 JIT 权限。

## CI

`desktop-linux.yml`、`desktop-windows.yml`、`desktop-macos.yml` 在 PR 修改打包配置、图标、凭据存储或版本目录时构建安装包（macOS 还包括 `desktop/src/`，Windows 还包括 `desktop/src/main/`）；发正式版时由 `build.yml` 调用，将安装包附到同一个 Release。

- **Windows**：运行 DPAPI 测试，并用 `smoke-test.ps1` 静默安装、卸载一遍。
- **macOS**：运行钥匙串测试和 `:desktop:test`，核对 `.dmg` 的标识、版本、架构和签名，并启动一次。发正式版时用仓库密钥 `SPARKLE_ED_PRIVATE_KEY` 生成并上传 `appcast.xml`。

## 凭据存储

账号密码、会话、serve 令牌和小岱密钥加密保存；课表缓存、设置和下载队列为明文。

| 系统 | 方式 | 发版后严禁更改 |
|---|---|---|
| Windows | DPAPI，限当前用户 | 熵值 `xjtu-toolbox/credentials/v1` |
| Linux | AES-256-GCM，主密钥存 Secret Service | 属性 `application=xjtu-dzhz`、`purpose=credentials-v1`，信封 id `secret-service` |
| macOS | AES-256-GCM，主密钥存登录钥匙串 | 服务名 `xjtu-dzhz`、账户名 `credentials-v1`，信封 id `keychain` |
| 其他 | `0600` 明文文件 | |

Linux、macOS 无法取得主密钥时：

| 情况 | 尚无密文 | 已有密文 |
|---|---|---|
| 系统没有密钥服务 | 明文 + `0600` | 无法读取，拒绝写入 |
| 密钥环锁定、拒绝授权或超时（20 秒） | 明文 + `0600`，下次启动时转换 | 无法读取，拒绝写入；解锁后重启恢复 |
| 确认密钥不存在 | 新建 | 新建，需要重新登录 |

- 解密失败时抛出 `SecretProtectionException`。**严禁**把密文当作密码使用，或当作「从未保存」处理。会话解密失败按未登录处理。
- 加密失败即写入失败，**严禁**回落为明文。拒绝写入期间仍可退出登录和清空数据。旧的明文文件可以读取。
- macOS 通过系统自带的 `/usr/bin/security` 读写，避免升级后反复弹出授权。因此同一用户的其他进程也能读取主密钥，新建时主密钥会短暂出现在命令行参数中：这一层只防止磁盘文件被拷走。只有退出码为 44（条目不存在）时才允许新建；新建时不带 `-U`，已有条目则报错，不覆盖。

## 更新

- **macOS**：由 Sparkle（`SparkleBridge`）检查、下载并替换应用，更新包必须通过 Ed25519 签名校验。未嵌入 Sparkle 或启动失败时，改用以下方式检查更新。
- **Windows**：从 GitHub Releases 下载安装包，核对 SHA-256 后以 `/update` 启动安装程序。
- **Linux、免安装版，或缺少校验值时**：只打开发布页，不自动安装。

`embedSparkle` 仅用于 `packageReleaseDmg`。正式发版由 CI 传入 `SPARKLE_ED_PRIVATE_KEY`，公钥由它推导；本地打包使用开发密钥（`~/.config/xjtu-dzhz/sparkle-dev-ed25519.key`），不能更新到正式版。测试更新时，用 `SPARKLE_FEED_URL` 指定自己签名的更新源，离线时用 `SPARKLE_LOCAL_DIR` 指定 Sparkle 目录。

## 提醒

判定规则与手机端共用（`:data` 的 `ReminderChecks`），桌面端只负责检查时机与通知方式。

- `DesktopReminderService` 每 4 小时检查一次，成绩每 6 小时，自建待办每 1 分钟。**应用退出后不再提醒。**
- 依次尝试系统通知和托盘气泡。macOS 通过「脚本编辑器」发送，点击不会回到应用；用户关闭脚本编辑器的通知后无法收到。
- 图书馆签到和返座提醒仅手机端提供。

## 单实例与命令行

同一数据目录只允许一个实例写入（`InstanceLock`）。后启动的进程不访问存储，只把命令写入数据目录的 `commands/`，由正在运行的实例每 300 毫秒读取并执行，文件消失即为送达。

| 参数 | 作用 |
|---|---|
| `--quit` | 请正在运行的实例退出，供安装程序使用 |
| `--background` | 最小化启动，用于开机自启；同时带深链时正常显示 |
| `xjtu://…` | 深链，按 `XjtuDeepLink` 白名单解析后打开对应页面；没有实例运行时正常启动，登录后再跳转 |

macOS 的深链以 Apple Event 传入，由 `Desktop.setOpenURIHandler`（`DesktopOpenUri`）接收，使用同一份白名单。`open -n` 打开的只读实例会将链接转交给可写入的实例。
