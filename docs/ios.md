# 在 iPhone、iPad 上安装

需要 iOS / iPadOS 16.0 及以上。TestFlight 正在接入，开放前需自行签名安装。

## 下载安装包

1. 登录 GitHub，打开 [iOS Build](https://github.com/xjtu-dzhz/dzhz/actions/workflows/ios.yml?query=branch%3Adev) 中 `dev` 或 `main` 分支的最新构建。
2. 在页面底部下载 `dzhz-ios-ipa`，解压后选用：

| 文件 | 适用方式 | 小组件 |
|---|---|---|
| `dzhz-ios-no-widget.ipa` | LiveContainer、SideStore，也适用于 iDroid | 无 |
| `dzhz-ios.ipa` | Xcode 签名，或付费 Apple Developer 账号重签 | 有 |

这两个分支的构建从 6.7.0 发布后开始提供，由维护者手动触发。没有可用的构建时，请在[社区](https://github.com/xjtu-dzhz/dzhz/discussions)提出。

**请勿安装其他分支的构建，更不要在其中登录学校账号。** 它们来自尚未合并的 PR，代码未经审核。

> **旧版 IPA 一次性升级说明**：包名与 App Group 已由 `com.xjtu.toolbox` 迁移为 `com.xjtu.dzhz`（与 TestFlight 对齐）。装过旧包名 IPA 的设备导入新版时会生成独立新应用，不会自动迁移本地数据与登录态；请先在旧版「设置 → 数据与隐私」导出存档，在新版重新登录并导入存档后，再卸载旧版。

## 选择安装方式

| 方式 | 续签 | 占用名额 | 小组件与后台刷新 | 适合 |
|---|---|---|---|---|
| **LiveContainer（推荐）** | 每 7 天刷新容器 | 仅容器占 1 个 | 不支持 | 免费 Apple Account 日常使用 |
| SideStore 直装 | 每 7 天刷新应用 | 占 1 个，最多 3 个侧载应用 | 不支持 | 作为独立应用安装 |
| Mac + Xcode 自行签名 | 免费账号 7 天，付费账号 1 年 | 免费账号受限 | 支持 | 有 Mac 的开发者 |

### LiveContainer

需要一台电脑（仅首次配对使用）、免费 Apple Account 和 App Store 中的 [LocalDevVPN](https://apps.apple.com/us/app/localdevvpn/id6755208044)。

1. 按 [LiveContainer](https://github.com/LiveContainer/LiveContainer) 和 [SideStore](https://docs.sidestore.io/docs/installation/install) 的官方说明安装 LiveContainer + SideStore。**只从官方仓库下载，切勿使用第三方修改版**：容器可以读取其中应用的数据。
2. 在「设置 → 通用 → VPN 与设备管理」中信任证书，在「设置 → 隐私与安全性」中打开开发者模式并重启。
3. 连接 Wi-Fi 和 LocalDevVPN，在内置的 SideStore 中登录并刷新一次，再到 LiveContainer 设置中导入证书，启用 JIT-Less 模式。
4. 点击右上角 **+**，导入 `dzhz-ios-no-widget.ipa` 并启动。长按可添加到主屏幕。

到期前连接 LocalDevVPN，在 SideStore 中刷新 LiveContainer，无需重新导入盒子。

### SideStore 直装

1. 安装 SideStore，并先刷新一次 SideStore 自身。
2. 连接 Wi-Fi 和 LocalDevVPN，在 **My Apps → +** 中选择 `dzhz-ios-no-widget.ipa`。
3. 到期前执行 **Refresh All**。

常规更新时直接导入新版，**不要先卸载，否则本机数据会丢失**。若从旧包名 `com.xjtu.toolbox` 升级，会作为独立新应用安装，请按上方说明先在旧版「设置 → 数据与隐私」导出存档，在新版重新登录并导入后再卸载旧版。

### Mac + Xcode 自行签名

先按 [`iosApp/README.md`](../iosApp/README.md) 生成工程。把 `iosApp` 和 `ToolboxWidgets` 两个 target 的 Team 换成自己的，Bundle ID 改成自己的标识。要用小组件，再把 App Group 换成自己的，以下四处保持一致：

- `iosApp/iosApp/iosApp.entitlements`
- `iosApp/Widget/Widget.entitlements`
- `ios/src/iosMain/kotlin/com/xjtu/toolbox/ios/IosWidgets.kt` 的 `APP_GROUP`
- `iosApp/Widget/WidgetData.swift` 的 `group`

## 注意事项

- LiveContainer 中各应用的隔离不如系统原生，登录信息可能串写或丢失。更换安装方式、更新或切换账号后，请确认登录状态。
- LocalDevVPN 仅用于刷新签名，与连接学校的 WebVPN 无关。
- 安装包只经过模拟器测试和启动检查，尚未在真机和真实账号上充分验证。

Apple 芯片的 Mac 可下载 `dzhz-ios-simulator`，解压后将 `DaizongBox.app` 拖入 Simulator 运行。
