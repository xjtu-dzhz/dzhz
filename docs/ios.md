# 在 iPhone、iPad 上安装

需要 iOS / iPadOS 16.0 及以上。TestFlight 正在接入，开放前用下面的方法安装，安装包在 [iOS Build](https://github.com/xjtu-dzhz/dzhz/actions/workflows/ios.yml?query=branch%3Adev) 中 `dev` 或 `main` 分支的构建页面底部下载，需要登录 GitHub。这两个分支的构建由维护者手动触发，没有可用的构建时，可以在[社区](https://github.com/xjtu-dzhz/dzhz/discussions)提出。其他分支的构建来自尚未合并的 PR，代码未经审核，不要安装，更不要在其中登录学校账号。

## 安装包说明

每次 `iOS Build` 构建会产出三份产物：

| 产物 | 内容与适用场景 |
| --- | --- |
| `dzhz-ios-no-widget.ipa` | 去掉主屏小组件扩展与 App Group 权限的精简真机包；**推荐用于 LiveContainer 与免费 Apple Account 经 SideStore 侧载**，也适用于 iDroid |
| `dzhz-ios.ipa` | 含主屏/锁屏小组件（`DaizongBoxWidgets.appex`）与 App Group（`group.com.xjtu.toolbox`）；适合自有 Mac + Xcode 签名或付费 Apple Developer 账号重签 |
| `dzhz-ios-simulator.zip` | Apple Silicon Mac 用的 iOS 模拟器调试包，解压出 `DaizongBox.app` 拖入 Simulator 即可运行 |

## 选哪种方式

| 方式 | 续签 | 占用名额 | 小组件与后台刷新 | 适合 |
| --- | --- | --- | --- | --- |
| **LiveContainer（推荐）** | 每 7 天刷新容器 | 只有容器占 1 个 | 不支持 | 免费 Apple Account 日常使用 |
| SideStore 直装 | 每 7 天刷新应用 | 占 1 个，最多 3 个侧载应用 | 不支持 | 想作为独立应用安装 |
| Mac + Xcode 自行签名 | 免费账号 7 天，付费账号 1 年 | 免费账号受限 | 支持 | 有 Mac 的开发者 |

### LiveContainer

需要一台电脑（只在首次配对时用）、免费 Apple Account、App Store 里的 [LocalDevVPN](https://apps.apple.com/us/app/localdevvpn/id6755208044)，以及保存到「文件」里的 `dzhz-ios-no-widget.ipa`。

1. 按 [LiveContainer](https://github.com/LiveContainer/LiveContainer) 和 [SideStore](https://docs.sidestore.io/docs/installation/install) 的官方说明安装 LiveContainer + SideStore。只从官方仓库下载，切勿使用第三方修改版：容器能读到里面应用的数据。
2. 在「设置 → 通用 → VPN 与设备管理」信任证书，在「设置 → 隐私与安全性」打开开发者模式并重启。
3. 连接 Wi-Fi 和 LocalDevVPN，在内置的 SideStore 里登录并刷新一次，再到 LiveContainer 设置里导入证书，启用 JIT-Less 模式。
4. 点右上角 **+** 导入 ipa，点击启动。长按可以添加到主屏幕。

到期前连接 LocalDevVPN，在 SideStore 里刷新 LiveContainer，不用重新导入盒子。

### SideStore 直装

1. 装好 SideStore 并先刷新一次它自己。
2. 连接 Wi-Fi 和 LocalDevVPN，在 **My Apps → +** 选择 `dzhz-ios-no-widget.ipa`。
3. 到期前执行 **Refresh All**。更新时直接导入新版，不要先卸载，否则本机数据会丢。

### 用 Xcode 自行签名

先按 [`iosApp/README.md`](../iosApp/README.md) 生成工程。把 `iosApp` 和 `ToolboxWidgets` 两个 target 的 Team 换成自己的，Bundle ID 改成自己的标识。要用小组件，再把 App Group 换成自己的，以下四处保持一致：

- `iosApp/iosApp/iosApp.entitlements`
- `iosApp/Widget/Widget.entitlements`
- `ios/src/iosMain/kotlin/com/xjtu/toolbox/ios/IosWidgets.kt` 的 `APP_GROUP`
- `iosApp/Widget/WidgetData.swift` 的 `group`

## 说明

- LiveContainer 里各应用的隔离不如系统原生，登录信息偶尔会串写或丢失。换安装方式、更新或切换账号后，请确认登录状态。
- LocalDevVPN 只用于签名刷新，和盒子连接学校的 WebVPN 无关。
- CI 会跑模拟器测试和启动检查，不代表真机和真实账号已验证。
