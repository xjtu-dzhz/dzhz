# iosApp

岱宗盒子的 iOS 壳（骨架阶段）。界面是 Compose Multiplatform，与安卓、桌面、网页共用同一套屏；本目录只有一层很薄的 SwiftUI 外壳。

## 现状

- **后端走 serve 模式**：学校的统一认证、短信验证与取数都在开发机上运行的 `:server` 里，App 只连它，不保存校园密码。与网页版（`:web`）同一种形态，接口见 [`docs/api-contract.md`](../docs/api-contract.md)。
- **已接入**：首页、课表（含考试）、成绩、空闲教室、校园卡、账号管理、设置、我的。其余功能显示「iOS 暂不支持」。
- **没接**：通知、数据存档、更新、小岱、深链；二维码与条码生成、图片裁剪返回空；版本号是占位。
- 代码从未在 Mac 上编译、链接或运行过，第一次跑起来多半要修一轮。

## 跑起来

1. 准备：Mac、Xcode、JDK 21，`brew install xcodegen`。
2. 在电脑上启动服务器（与手机或模拟器同一局域网）：

   ```bash
   ./gradlew :server:run --args="--host 0.0.0.0"
   ```

   启动横幅里会打印访问令牌。
3. 在本目录运行 `xcodegen` 生成 `iosApp.xcodeproj`（工程文件不入库），用 Xcode 打开并运行。预构建脚本会调用 `./gradlew :ios:embedAndSignAppleFrameworkForXcode`。
4. App 里填服务器地址和访问令牌，再用统一认证账号登录。地址建议用 Mac 的局域网主机名，例如 `http://MacBook.local:8123`（在「系统设置 → 通用 → 共享」里能看到）：`Info.plist` 用 `NSAllowsLocalNetworking` 放行局域网明文 HTTP，它覆盖 `.local` 主机名。

明文 HTTP 下 `:server` 的账号接口只读，所以 App 里能切换账号，但不能新增、删除或改密码。

## 代码在哪

| 位置 | 内容 |
|---|---|
| `ios/src/iosMain/kotlin/com/xjtu/toolbox/ios/` | iOS 壳：入口 `MainViewController`、外壳 `ToolboxIosApp`、路由表 `IosPages`、serve 连接 `IosServe`、登录页 `IosLogin`、账号 `IosAccounts`、课表宿主 `IosScheduleHost` |
| `shared/*/src/iosMain`、`feature/*/src/iosMain` | 共享层里平台相关的 iOS 实现（`expect` 的 `actual`），以 `.ios.kt` 结尾 |
| `iosApp/` | XcodeGen 配置 `project.yml`、SwiftUI 入口 `iOSApp.swift`、`Info.plist` |
| `shared/http/` | 将来「不依赖电脑独立运行」要用的别名层与迷你 OkHttp，已写好但未纳入构建，见该目录 README |

## 开发提示

- Kotlin 代码用 Android Studio 或 IntelliJ IDEA 写；Xcode 只负责运行和调试 Swift 外壳。
- 在 Xcode 里给 Kotlin 代码下断点，需要装 Touchlab 的 [xcode-kotlin](https://github.com/touchlab/xcode-kotlin) 插件。
- iOS 代码在 Windows、Linux 上也能编到 klib（`./gradlew :ios:compileKotlinIosArm64`），能查出缺 `actual`、签名不对、iOS API 调错这类问题；链接、打包、运行必须在 Mac 上。
- 只做安卓的人可以在用户级 `~/.gradle/gradle.properties` 写 `toolbox.ios=false` 关掉 iOS 目标，CI 保持开启。
