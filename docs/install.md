# 安装与验证

安装包只在 [dzhz.top](https://dzhz.top)、本仓库的 [Releases](https://github.com/xjtu-dzhz/dzhz/releases) 和应用内更新发布。不要安装群聊里转发的文件。

iPhone 和 iPad 的安装方法见 [ios.md](ios.md)。

## macOS 首次打开

目前只有 Apple 芯片（M 系列）的版本，还没有经过苹果的开发者认证，所以首次打开会被系统拦下。

1. 打开 `.dmg`，把 `xjtu-dzhz.app` 拖进「应用程序」。
2. 在「应用程序」里右键点它，选「打开」。较新的系统要到「系统设置 → 隐私与安全性」里点「仍要打开」。
3. 如果提示「已损坏」，在终端运行下面这行，再打开一次：

```bash
xattr -dr com.apple.quarantine /Applications/xjtu-dzhz.app
```

## 桌面端经代理访问校园网

桌面端和自行部署的网页端默认直连学校网站。如果你要靠系统代理才能进校园网，可能会被识别为校外，或者无法登录。这时先**完全退出**应用（包括托盘），再用下面的方式启动：

macOS（Linux 把路径换成 `/opt/xjtu-dzhz/bin/xjtu-dzhz`）：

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

`-D` 是 Java 参数，直接加在程序名后面不起作用。设置只对这一次启动有效，从图标正常打开就恢复直连。代理地址和分流规则仍要自己配置。

## 核对安卓安装包是不是官方的

来源不确定时，可以核对签名证书。证书相当于安装包上的印章，只有我们能盖，所有官方版本都相同。对不上就不要安装，也不要在里面登录。

| 项目 | 官方的值 |
|---|---|
| 正式版、测试版的包名 | `com.xjtu.toolbox` |
| 开发版「岱宗盒子 Dev」的包名 | `com.xjtu.toolbox.dev` |
| 证书 SHA-256 | `FF:17:8F:0A:0B:B0:B1:29:95:0E:BF:21:74:3F:E7:99:02:97:20:04:22:D2:D1:75:3C:A3:F8:B3:9F:53:2A:8D` |
| 证书 SHA-1 | `02:89:17:8A:2A:D4:EE:7B:E8:D1:8D:85:C0:8D:AC:69:82:BA:55:05` |
| 证书主体 | `CN=XJTUApp, OU=Dev, O=Personal, L=Xian, ST=Shaanxi, C=CN` |

核对时不用管大小写和冒号。「岱宗盒子 PR」（`com.xjtu.toolbox.pr`）只供开发测试，用的是公开的测试签名，不属于官方版本。

**在手机上**：用 AppVerifier 或 MT 管理器打开安装包，查看包名和签名证书，与上表比对。

**在电脑上**：用 Android SDK 自带的 `apksigner`：

```bash
apksigner verify --print-certs app-release.apk
```

## 核对下载的文件是否完整

从 6.7.0 起，每个正式版的 Release 里附有 `SHA256SUMS.txt`，列出各个安装包的校验值，也可以用 `gh attestation verify` 查验文件由本仓库构建。

文件校验值每个版本都不同，只用来确认下载没有出错；上面的证书指纹固定不变，用来确认是谁发布的。两者不要混用。
