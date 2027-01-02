# 随包文本

大段文字和静态数据不写进 Kotlin，以单独的文件随应用打包。文件只有一份，在 `shared/model/src/commonMain/resources/content/`：

| 文件 | 内容 | 使用位置 | 格式检查 |
|---|---|---|---|
| `campus-guide.md` | 校园指南，格式见文件开头 | 小岱的 `search_campus_guide` | `CampusGuideTest` |
| `terms-of-service.md`、`privacy-policy.md` | 用户服务协议与隐私政策全文，只有中文。改正文时更新开头的日期，并核对首次打开页的要点（`LegalDocuments.kt`）；需要老用户重新确认时递增协议版本号 | 首次打开页、设置 → 关于 | `LegalDocumentsTest` |
| `changelog.json` | 更新日志 | 应用内更新日志、更新清单、发版脚本 | `ChangelogSourceTest`、`AppChangelogTest`、`test_check_changelog.py` |
| `library-plans.json` | 图书馆平面图，由 `tools/gen-library-plan.py build` 生成，见 [library-plan.md](library-plan.md) | `feature/library` 的 `PlanMap.kt` | |
| `face-navigation.js` | 人脸签到网页的导航脚本 | `feature/attendance` 的 `FaceVerificationFrame.kt` | `FaceNavigationTest` |

## 读取

使用 `:shared:model` 的 `readBundledText("campus-guide.md")`，返回 UTF-8 全文。它是挂起函数，因为网页端需要下载；读取失败时抛出异常。使用时再读取，并自行缓存解析结果，写法见 `CampusGuide.kt`。

界面需要同步使用的数据，先在 `LaunchedEffect` 或 ViewModel 中读取，**严禁**使用 `runBlocking`。需要高频同步调用的码表（二维码、棋盘哈希）不适合放在这里。

## 新增

1. 文件放入 `content/`，文件名使用小写英文和连字符。各平台打包整个目录，不用修改构建脚本。
2. 需要人工编辑的文件**必须**附格式测试。
3. 文件名不能是 `README.md`：CI 会当作文档，修改后不运行测试，也不出包。

## 各平台的打包方式

| 平台 | 打包 | 读取 |
|---|---|---|
| 安卓 | 作为 Java 资源随 AAR 进入 APK | 类路径 |
| 桌面端、`:server` | 随 jar 打包 | 类路径 |
| 网页端 | `web/build.gradle.kts` 的 `bundledContentResources` 复制到站点的 `content/` | `fetch`，相对页面地址 |
| iOS | `iosApp/project.yml` 将 `content` 目录放入 `.app` | `NSBundle.mainBundle` |
| 鸿蒙 | `harmony/tools/package.sh` 复制到 `rawfile/content/` | `BundledText.ohos.kt` |

不使用 Compose 的 `composeResources`：它的 `Res` 类由 Gradle 插件生成，鸿蒙端直接编译源码，没有这一步；`:shared:model` 也不包含 Compose 界面库。

学期札记的样式和脚本在 `feature/termreport/src/commonMain/resources/termreport/`，使用 `reportAsset(name)` 同步读取。安卓和桌面端从类路径读取，iOS 由 `project.yml`、鸿蒙由 `package.sh` 打包到 `termreport/`。
