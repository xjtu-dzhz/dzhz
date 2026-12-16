// :ios —— iOS 壳：导出给 Xcode 的静态 framework `ToolboxKit`（Xcode 工程在 iosApp/，用 XcodeGen 生成）。
// 骨架阶段走 serve 模式（与 :web 同一种形态）：学校的登录与取数在开发机上的 :server 里，
// 本模块只依赖 :core（界面与 :shared:network 的 Ktor 客户端），不依赖 :shared:data。
// 只有 iOS 两个目标：没有 android / jvm / wasm，所以不走 toolbox.kmp.* 约定插件。
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    // IosServe 的登录、短信请求体是 @Serializable
    alias(libs.plugins.kotlin.serialization)
}

// 本地开关：`toolbox.ios=false`（用户级 ~/.gradle/gradle.properties 或 -Ptoolbox.ios=false）时不声明任何目标，
// 本模块就是空壳，只做 Android 的人同步工程不受影响。CI 必须保持开启。
val iosEnabled = (findProperty("toolbox.ios") as? String)?.trim()?.lowercase() != "false"

kotlin {
    if (iosEnabled) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
            target.binaries.framework {
                baseName = "ToolboxKit"
                // 静态库：Xcode 侧不用嵌入 / 签名动态 framework
                isStatic = true
                // 不设会在链接时警告「Cannot infer a bundle ID」
                binaryOption("bundleId", "com.xjtu.toolbox.kit")
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            // :core 用 api 转发全部 :shared:{model,navigation,designsystem,network} 与 :feature:*（Compose、miuix、Ktor 也在里面）
            implementation(project(":core"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
    }
}
