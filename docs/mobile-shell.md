# 手机外壳

安卓、iOS 和鸿蒙的手机界面共用 `:core` 的 `commonMain` 里的外壳，各平台只提供数据和系统能力。桌面端和网页端窗口结构不同，只共用 `AppShell`（`core/.../shell/`）。

## 加一个页面

页面、ViewModel 和取数写在公共层，再按下表登记：

| 平台 | 文件 | 登记内容 |
|---|---|---|
| 公共 | `shared/navigation/.../nav/AppRoute.kt` | 声明路由。不带参数的加进 `simpleRoutes`，带参数的在 `appRouteOf` 里解析 |
| 公共 | `shared/navigation/.../home/AppServices.kt`、`feature/home/.../HomeIcons.kt` | 在首页和搜索里显示的，写名称、分类和图标 |
| 安卓 | `app/.../nav/AppNavHost.kt` | 在 `appPageEntries` 里加 `page<路由>` |
| iOS | `ios/.../IosPages.kt`、`IosShell.kt` | 在 `iosPageEntries` 里加 `page<路由>()`，在 `IosPage` 里加分支，并加进 `IOS_OPENABLE_ROUTE_IDS` |
| 鸿蒙 | `data/src/ktorMain/.../mobile/KtorMobilePages.kt`、`KtorMobileShell.kt` | 在 `ktorPageEntries` 里加 `page<路由>()`，在 `KtorPage` 里加分支，并加进 `KTOR_OPENABLE_ROUTE_IDS` |
| 桌面端 | `desktop/.../ToolboxDesktopApp.kt` | 在 `DesktopPage` 里加分支，并加进 `DESKTOP_SUPPORTED_ROUTES` |
| 网页端 | `web/.../ToolboxWebApp.kt`、`WebSupport.kt` | 在 `AppPage` 里加分支，并加进 `openableRouteTypes` |

- 某个平台暂不支持时也要登记：iOS 和鸿蒙写 `unsupported<路由>()`，桌面端写 `NotPortedScreen`，网页端在 `WebSupport.kt` 文件头写明原因。
- 只从其他页面带参数进入、不在首页显示的页面，在 `RouteRegistrationGuardTest` 的 `iosOpenedFromPages` 和 `harmonyOpenedFromPages` 登记。iOS 的插件页面由 `PluginHomeServices.kt` 提供入口，不用加进 `IOS_OPENABLE_ROUTE_IDS`。
- 漏登记由测试检查：安卓、iOS 和鸿蒙是 `RouteRegistrationGuardTest`，桌面端是 `DesktopRouteCoverageJvmTest`，网页端是 `WebRouteCoverageTest`。**`AppServices.kt`、`HomeIcons.kt` 和 `DESKTOP_SUPPORTED_ROUTES` 没有测试**，漏了就不显示入口，需要自行核对。

## 外壳结构

由外到内，文件均在 `core/src/commonMain/kotlin/com/xjtu/toolbox/`：

| 层 | 文件 | 职责 |
|---|---|---|
| 窗口 | `main/MobileWindow.kt` | 导航、小岱和短提示的层级，宽屏判断，界面风格 |
| 导航 | `nav/MobileNavHost.kt` | 返回栈、放大转场、进退场时的遮挡与触摸、登录门禁、壁纸 |
| 跳转 | `main/AppRouter.kt` | 打开页面的唯一入口：切换底栏、压栈或弹出付款码。能否打开由 `shared/navigation` 的 `MobileRoutePolicy` 判断 |
| 主界面 | `main/MobileMainScreen.kt` | 底栏、顶栏、首页搜索、小岱球、返回键 |
| 独立页面 | `main/StandalonePages.kt` | 日程、小岱、学辅移出底栏后，单独打开时的顶栏和留白 |
| 登录门禁 | `main/LoginGate.kt` | 需要登录的页面先打开，在页面内等待登录 |
| 登录失效 | `main/StayOnAuthExpiry.kt` | 登录失效时在原页重新登录，保留已有内容。桌面端共用 |
| 公告 | `main/LaunchBulletins.kt` | 首页公告条、启动弹框、投票，并与消息收纳同步 |
| 首页 | `home/MobileHomeTab.kt` | 首页与搜索、设置抽屉的衔接，连接状态、余额和考试的文字 |

## 平台接口

鸿蒙的文件在 `data/src/ktorMain/.../mobile/`。

| 接口 | 提供的内容 | 安卓 | iOS | 鸿蒙 |
|---|---|---|---|---|
| `AppRouterHost` | 网络状态、是否有账号、使用次数记录 | `AndroidRouterHost.kt` | `IosShell.kt` | `KtorMobileShell.kt` |
| `SiteLoginHost` | 会话是否有效、登录指定站点 | `AppLoginState.kt` | `IosShell.kt` | `KtorMobileShell.kt` |
| `MobilePageHost` | 该平台的 `SiteLoginHost`，以及是否为演示账号 | `AppNavHost.kt` | `IosShell.kt` | `KtorMobileShell.kt` |
| `MobileTabPages` | 底栏各页的内容 | `MainScreen.kt` | `IosMainShell.kt` | `KtorMobileShell.kt` |
| `MobileSearchHost` | 搜索里的 WebVPN、插件入口，以及官方服务、地图和黄页目录 | `MainScreen.kt` | `IosMainShell.kt` | `KtorMobileShell.kt` |
| `LaunchUpdateHost` | 应用更新 | `LaunchNotices.kt` | `IosBulletins.kt` | `KtorMobileApp.kt` |
| `HomeHost` | 首页数据 | `AppHomeHost.kt` | `IosHome.kt` | `KtorMobileHome.kt` |
| `PidaiStageEnv` | 小岱读取界面文字、截图 | `AndroidPidaiStage.kt` | `IosMainShell.kt` | `KtorMobileShell.kt` |

屏幕圆角由各平台读取，以像素传给 `MobileNavHost` 和 `MobileMainScreen`，读不到时传 0。

## 约定

- 外壳不判断平台。某个平台独有的内容（如安卓的一镜到底、剪贴板提醒和插件覆盖层）以参数传入。
- 未用 `mobilePage` 登记的路由在该平台打不开，入口须先按路由筛除。
- 关闭侧滑返回的页面统一写在 `MobileNavHost.kt` 的 `noSwipeBack`。
