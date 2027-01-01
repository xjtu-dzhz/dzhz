# 安装与核对

安装包只在 [dzhz.top](https://dzhz.top)、本仓库的 [Releases](https://github.com/xjtu-dzhz/dzhz/releases) 和应用内更新发布，**请勿安装他人转发的文件**。iPhone 和 iPad 见 [ios.md](ios.md)。

## macOS 首次打开

支持 Apple 芯片、macOS 12 及以上。应用尚未经 Apple 公证，首次打开会被系统拦截：

1. 打开 `.dmg`，将「岱宗盒子」（`xjtu-dzhz.app`）拖入「应用程序」。
2. 右键点击应用，选择「打开」。仍被拦截时，在「系统设置 → 隐私与安全性」中点击「仍要打开」。
3. 提示「已损坏」时，确认安装包来自上述渠道，再在终端运行：

```bash
xattr -dr com.apple.quarantine /Applications/xjtu-dzhz.app
```

## 桌面端经代理访问校园网

桌面端和自行部署的网页端默认直连学校网站，不使用系统代理。依靠代理才能进入校园网时，会无法登录或被识别为校外，请先**完全退出**应用（包括托盘），再按以下方式启动。设置仅本次有效，代理地址和分流规则需自行配置。

macOS（Linux 的路径为 `/opt/xjtu-dzhz/bin/xjtu-dzhz`）：

```sh
JAVA_TOOL_OPTIONS="-Dxjtu.toolbox.proxyCampus=true" /Applications/xjtu-dzhz.app/Contents/MacOS/xjtu-dzhz
```

Windows，保存为 `.cmd` 文件后运行：

```bat
setlocal
set "JAVA_TOOL_OPTIONS=-Dxjtu.toolbox.proxyCampus=true"
"%LOCALAPPDATA%\Programs\DaizongBox\岱宗盒子.exe"
endlocal
```

## 核对安卓安装包

所有官方版本使用同一签名证书。来源不明的安装包请与下表核对，**不一致就不要安装，也不要在其中登录**。

| 项目 | 官方值 |
|---|---|
| 正式版、测试版包名 | `com.xjtu.toolbox` |
| 开发版「岱宗盒子 Dev」包名 | `com.xjtu.toolbox.dev` |
| 证书 SHA-256 | `FF:17:8F:0A:0B:B0:B1:29:95:0E:BF:21:74:3F:E7:99:02:97:20:04:22:D2:D1:75:3C:A3:F8:B3:9F:53:2A:8D` |
| 证书 SHA-1 | `02:89:17:8A:2A:D4:EE:7B:E8:D1:8D:85:C0:8D:AC:69:82:BA:55:05` |
| 证书主体 | `CN=XJTUApp, OU=Dev, O=Personal, L=Xian, ST=Shaanxi, C=CN` |

- **手机**：用 AppVerifier 或 MT 管理器查看安装包的包名和签名证书。
- **电脑**：用 Android SDK 的 `apksigner` 查看，结果不区分大小写和冒号：

```bash
apksigner verify --print-certs app-release.apk
```

「岱宗盒子 PR」（`com.xjtu.toolbox.pr`）使用公开的测试签名，仅供开发测试，不属于官方版本。

## 核对文件完整性

从 6.7.0 起，正式版的 Release 附有各安装包的校验值 `SHA256SUMS.txt`，并可验证文件由本仓库构建：

```bash
gh attestation verify <文件> --repo xjtu-dzhz/dzhz
```

文件校验值每个版本不同，用于确认下载完整；证书指纹固定不变，用于确认发布者。两者不能互相替代。
