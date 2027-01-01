# 桌面端打包

Linux、Windows 与 macOS 共用同一个 `:desktop` 模块（Compose Desktop + jpackage）。jpackage 不能交叉构建，安装包只能在目标系统上打。

| 形态 | 任务 | 打包机 |
|---|---|---|
| Windows 安装程序 `.exe` | `:desktop:packageInstaller` | Windows（Inno Setup ≥ 6.3、.NET SDK） |
| Linux `.deb` | `:desktop:packageReleaseDeb` | Linux |
| app-image（免安装目录） | `:desktop:createReleaseDistributable` / `:desktop:packageReleaseAppImage` | 当前系统 |
| `tar.gz` | `:desktop:packageTarGz`（打包 release app-image） | Linux |
| macOS `.dmg`（arm64） | `:desktop:packageReleaseDmg` | macOS（Apple Silicon） |

jpackage 产物在 `desktop/build/compose/binaries/main-release/`（`.dmg` 在 `dmg/`），Windows 安装程序在 `desktop/build/installer/`。

## 配置要点

- 应用名：Windows 为「岱宗盒子」，Linux 与 macOS 为 `xjtu-dzhz`；发布文件统一用 `xjtu-dzhz-<版本>` 前缀。
- 数据目录由 `JvmAppDirs` 统一给出，发版后不可更改：
  - Linux、Windows：数据在 `~/.local/share/xjtu-dzhz`，缓存在 `~/.cache/xjtu-dzhz`（或 `$XDG_CACHE_HOME`）；
  - macOS：`~/Library/Application Support/com.xjtu.toolbox` 与 `~/Library/Caches/com.xjtu.toolbox`。
- `desktopPackageVersion` 必须与 `:app` 的 `versionName` 相同，且只能是 `x.y.z`（`PackagingConsistencyGuardTest` 校验）。
- 图标在 `desktop/icons/`。`windows.ico` 必须含 256×256 一张；`macos.icns` 由 `gen-macos-icon.py` 生成。
- 体积：ProGuard 只裁剪不改名，规则在 `gradle/proguard-common.pro` 和 `desktop/proguard-rules.pro`；移除其他平台的 JNA 原生库；JAR 不压缩，留给安装包统一压缩。

## Windows 安装程序

源码在 `desktop/installer/`：`engine.iss` 是 Inno Setup 静默引擎（复制、快捷方式、注册表、卸载），`ui/` 是 WPF 界面（.NET Framework 4.8，系统自带）。`packageInstaller` 把引擎嵌进界面，得到单个 exe；同一份界面不带引擎再编一次，就是装进目录里的 `uninstall.exe`。

- 按用户安装，默认在 `%LOCALAPPDATA%\Programs\DaizongBox`，不需要管理员权限。
- 旧版 MSI 按 `upgradeUuid` 找到并静默卸载；用户数据不在安装目录里，不受影响。
- 快捷方式带 AppUserModelID `XJTU.DaizongBox`，系统通知靠它显示名字和图标；`xjtu://` 协议注册到启动器。
- 升级、卸载前先关掉应用：已装版本认 `--quit` 时先发它（应用走自己的退出路径），5 秒不退再关窗口；还不退就结束进程（见下面的「单实例与命令行」）。
- 开机自启写在 `HKCU\...\Run` 的 `DaizongBox`，命令带 `--background`。
- 参数：`/S` 无界面安装或卸载，`/D=目录`（路径有空格时整个参数加引号）指定位置，`/update` 直接开装并在完成后重新打开，`--theme=light|dark` 固定深浅色。
- `smoke-test.ps1` 静默装卸一遍并核对结果，CI 每次出包都跑。

## macOS 安装包

- `bundleID` 为 `com.xjtu.toolbox`，发版后不可更改：协议登记、系统通知和数据目录都依赖它。
- 文件名用 `xjtu-dzhz`，菜单栏和访达里显示「岱宗盒子」。`xjtu://` 协议写在 `Info.plist` 的 `CFBundleURLTypes`。
- 只出 arm64。临时签名（ad-hoc），未公证，用户首次打开的步骤见 [install.md](install.md#macos-首次打开)。
- `embedSparkle` 在打包时放入 `Sparkle.framework` 和 JNI 桥（`desktop/src/main/native/sparkle_bridge.m`），写入更新源与公钥，再从内到外重新签名。外层签名要保留 JVM 需要的 JIT 权限。

## CI

`desktop-linux.yml`、`desktop-windows.yml`、`desktop-macos.yml` 在 PR 改到打包配置、图标或版本目录时出包验证；发正式版时由 `build.yml` 调用，把安装包补进同一个 Release。

- Windows：跑真实 DPAPI 测试，并静默装卸一遍安装程序。
- macOS：跑真实钥匙串测试和 `:desktop:test`，挂载 `.dmg` 核对标识、版本、架构和签名，再启动一次。发正式版时用仓库密钥 `SPARKLE_ED_PRIVATE_KEY` 生成并上传 `appcast.xml`。

## 凭据存储

账号密码、会话、serve 令牌和小岱密钥加密保存，课表缓存、设置和下载队列是明文。

| 系统 | 方式 | 发版后不可更改 |
|---|---|---|
| Windows | DPAPI，限当前用户 | 熵值 `xjtu-toolbox/credentials/v1` |
| Linux | AES-256-GCM，主密钥存 Secret Service | 属性 `application=xjtu-dzhz`、`purpose=credentials-v1`，信封 id `secret-service` |
| macOS | AES-256-GCM，主密钥存登录钥匙串 | 服务名 `xjtu-dzhz`、账户名 `credentials-v1`，信封 id `keychain` |
| 其他 | `0600` 明文文件 | |

Linux、macOS 取不到主密钥时：

| 情况 | 还没有密文 | 已有密文 |
|---|---|---|
| 系统没有密钥服务 | 明文 + `0600` | 读不出，拒绝写入 |
| 密钥环锁着、拒绝授权、超时（20 秒） | 明文 + `0600`，下次启动再转 | 读不出，拒绝写入；解锁后重启即恢复 |
| 确认密钥不存在 | 新建 | 新建，需要重新登录 |

- 解不开时抛 `SecretProtectionException`，不把密文当密码，也不当作「从未保存」。会话解不开按未登录处理。
- 加密失败就是写入失败，不回落成明文。拒绝写入期间仍可退出登录、清空。旧的明文文件可以读回。
- macOS 经系统自带的 `/usr/bin/security` 读写，避免升级后反复弹授权。代价是同一用户的其他进程也能读到主密钥，新建时主密钥还会短暂出现在命令行参数里，这一层只防磁盘文件被拷走。只有退出码 44（条目不存在）才允许新建；新建不带 `-U`，已有条目时报错而不覆盖。

## 更新

- **macOS**：用 Sparkle（`SparkleBridge`）检查、下载并替换应用，更新包必须通过 Ed25519 签名校验。设置页可手动检查或关闭自动检查。未嵌入 Sparkle 或启动失败时，改用下面的通用检查。
- **Windows**：从 GitHub Releases 下载安装包，核对 SHA-256 后以 `/update` 启动安装程序。
- **Linux、免安装版、没有校验值时**：只打开发布页，不自动安装。

`embedSparkle` 只挂在 `packageReleaseDmg` 上，正式发版必须由 CI 传入 `SPARKLE_ED_PRIVATE_KEY`，公钥由它推导。本地打包默认使用开发密钥（`~/.config/xjtu-dzhz/sparkle-dev-ed25519.key`），因此不能更新到正式版；要测试更新，用 `SPARKLE_FEED_URL` 指向自己签名的更新源，离线时用 `SPARKLE_LOCAL_DIR` 指定 Sparkle 目录。

## 提醒

判定规则与安卓共用（`:data` 的 `ReminderChecks`），桌面只负责何时检查和怎么通知。

- `DesktopReminderService` 每 4 小时检查一次，成绩 6 小时，自建待办 1 分钟。**应用退出后没有提醒**，设置页有说明。
- 通知依次尝试系统通知和托盘气泡。macOS 经「脚本编辑器」发出，点击不会回到应用，用户关掉脚本编辑器的通知后也收不到，设置页有提示。
- 图书馆签到、返座提醒只在手机上有。

## 单实例与命令行

同一个数据根只允许一个写者（`InstanceLock`）。第二个进程（点通知、安装器 `--quit`、`xjtu://` 协议拉起）不碰存储，把命令写进数据根的 `commands/` 目录，由写者实例每 300 毫秒取走执行，看到文件消失才算送达：

- `--quit`：请正在运行的应用退出（安装器用它替代直接结束进程）。没有实例在跑时该进程自己退出。
- `--background`：开机自启用，窗口最小化启动；同时带深链时照常显示。
- `xjtu://…`：深链，按 `XjtuDeepLink` 白名单解析后跳到对应页面；没有实例在跑时按普通启动处理，登录后再跳。
- macOS 上协议链接不走命令行参数：LaunchServices 对同一个 `.app` 只起一个实例，链接以 Apple Event 送进已在运行的进程（没在运行就先启动，事件排队到启动后），由 `Desktop.setOpenURIHandler`（`DesktopOpenUri`）接收，走同一套白名单解析。`open -n` 多开出的只读实例会把链接转给写者。

