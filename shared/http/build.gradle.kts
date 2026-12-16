// :shared:http —— OkHttp / jsoup 的「别名层」。
// commonMain 用 expect 声明一份与 OkHttp 5.5.0、jsoup 1.23.2 同形的 API（包 com.xjtu.toolbox.http / .html）；
// JVM 与 Android 用 actual typealias 指回原库（字节码直接调原库，行为零变化），iOS 走迷你 OkHttp 与 Ksoup。
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    // 约定插件负责 android + jvm + iOS 两个目标。
    id("toolbox.kmp.jvm-android")
}

kotlin {
    // typealias 实现 expect class 目前仍要这个开关。
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    // ⚠️ 待编译验证：在默认层级模板（ios / apple / native 分组照旧生成）上追加一个 jvm+android 共用的中间源集
    // jvmSharedMain，typealias 只写一份。按平台类型而不是 withJvm()/withAndroidTarget() 选编译，
    // 是因为 AGP 9 的 KMP 库插件目标不一定被 withAndroidTarget() 认出。不手写 dependsOn。
    applyDefaultHierarchyTemplate {
        common {
            group("jvmShared") {
                withCompilations {
                    it.platformType == KotlinPlatformType.jvm || it.platformType == KotlinPlatformType.androidJvm
                }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            // IOException 等：kotlinx.io.IOException 在 JVM 上就是 java.io.IOException 的 typealias。
            api(libs.kotlinx.io.core)
            // 迷你 OkHttp 的请求体 / 响应体基于 okio（多平台）；JVM 端 OkHttp 本来就带同版本的 okio。
            api(libs.okio)
        }
        // api：OkHttp / jsoup 的类型会出现在使用方（:shared:data）的公开签名里。
        getByName("jvmSharedMain").dependencies {
            api(libs.okhttp)
            api(libs.jsoup)
        }
        // -Ptoolbox.ios=false 时 iosMain 不存在，所以不用类型安全访问器；
        // iosMain 由默认层级模板稍后才建，此刻 findByName 拿到的是 null，所以按名字惰性匹配。
        matching { it.name == "iosMain" }.configureEach {
            dependencies {
                // jsoup 在 iOS 上的替身。用 api：typealias 展开后 Ksoup 的类型会出现在使用方的签名里。
                api(libs.ksoup)
            }
        }
        jvmTest.dependencies {
            // 迷你 OkHttp 对照测试要起假服务器。
            implementation(libs.okhttp.mockwebserver3)
        }
    }
}
