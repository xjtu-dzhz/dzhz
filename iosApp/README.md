# iOS 端

`iosApp/` 是 SwiftUI 外壳和小组件的 Xcode 工程，界面与业务来自 `:ios` 及公共层，使用 Compose Multiplatform。支持 iOS / iPadOS 16.0 及以上。安装方法见 [`docs/ios.md`](../docs/ios.md)。

## 现状

- CI 运行模拟器测试（`:ios:iosSimulatorArm64Test`），并在 iPhone 和 iPad 模拟器上检查冷启动与演示账号。**真机和真实校园账号尚未充分验证。**
- 界面使用公共手机外壳，新增页面见 [`docs/mobile-shell.md`](../docs/mobile-shell.md)。演示账号不登录学校；学辅和通知读取公开内容，会联网。
- 以下功能暂不支持：

| 功能 | 现状 |
|---|---|
| 插件 | 支持 `js-v1`、`web`、`web-ui` 和 `declarative`，不支持安卓的 DEX 插件 |
| 应用更新 | 只打开发布页，不在应用内下载安装 |
| 自动勿扰 | 不支持 |
| 研究生评教、自选头像 | 不支持 |
| 校园体育 | 不能在应用内跑步，其余与鸿蒙相同 |
| 小岱的骨骼角色 | 显示经典小岱，见 [`docs/pidai-rive.md`](../docs/pidai-rive.md) |

## 运行

需要 Mac、Xcode、JDK 21 和 XcodeGen（`brew install xcodegen`）。在 `iosApp/` 目录执行：

```bash
xcodegen                # 生成 iosApp.xcodeproj，不入库
open iosApp.xcodeproj
```

Xcode 构建时会自动运行 `./gradlew :ios:embedAndSignAppleFrameworkForXcode`。应用与小组件的版本号写在 `project.yml`，随 `app/build.gradle.kts` 修改，两者必须一致；CI 打包时以 `app/build.gradle.kts` 为准。

没有 Mac 时，可以在 Windows 或 Linux 上运行 `./gradlew :ios:compileKotlinIosArm64` 检查编译。链接、打包和运行必须使用 Mac。

## 代码位置

| 位置 | 内容 |
|---|---|
| `ios/src/iosMain/kotlin/com/xjtu/toolbox/ios/` | iOS 入口 `MainViewController`，以及系统能力：`IosMobilePlatform` 实现公共接口 `KtorMobilePlatform`，其余文件为相机、日历、通知、网页、小组件等 |
| `data/src/ktorMain/.../mobile/` | 外壳的接入、页面登记、首页和设置，与鸿蒙共用。修改后须检查两端 |
| `shared/data/src/iosMain/.../campus/` | 学校数据源的公开入口，供 `:ios` 使用。取数实现在 `ktorMain` |
| `data/src/commonMain/` | 通知检查、学辅资料页等，由 `:ios` 依赖 |
| `shared/*/src/iosMain/`、`feature/*/src/iosMain/` | `expect` 的 iOS 实现，文件名以 `.ios.kt` 结尾 |
| `iosApp/iosApp/` | SwiftUI 入口 `iOSApp.swift`、`Info.plist`、权限声明 |
| `iosApp/Widget/` | 主屏与锁屏小组件（SwiftUI）。数据由 `IosWidgets.kt` 写入 App Group，两边的字段名必须同步修改 |

## 开发须知

- 密码和令牌只存入钥匙串（`secureKeyValueStore`），**严禁**写入其他存储。缺少钥匙串权限时只保存在内存中，退出应用后需重新登录。
- 明文 HTTP 的站点在 `Info.plist` 的 `NSExceptionDomains` 中逐个放行，**严禁**全局关闭 ATS。
- 在 Xcode 中为 Kotlin 代码设置断点，需要安装 Touchlab 的 [xcode-kotlin](https://github.com/touchlab/xcode-kotlin)。

## 真机检查

修改登录、存储或外壳后，在真机上检查：

1. 登录学校账号。失败时不会自动重试，核对后再提交，**不要连续点击**：频繁提交密码可能触发学校的风控。
2. 打开课表，彻底退出后重新启动，确认仍为登录状态。
3. 依次打开成绩、校园卡、图书馆、思源学堂和官方服务。
4. 退出登录或切换账号，确认看不到上一个账号的内容。
