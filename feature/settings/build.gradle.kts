// :feature:settings —— 设置、协议、档案导入导出。只依赖 :shared:*，不依赖别的 feature。
plugins {
    id("toolbox.kmp.library")
    id("toolbox.kmp.compose")
}

kotlin {
    sourceSets {
        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
        }
        commonMain.dependencies {
            api(project(":shared:model"))
            api(project(":shared:navigation"))
            api(project(":shared:designsystem"))
            api(project(":shared:network"))
        }
        wasmJsMain.dependencies {
            implementation(libs.kotlinx.browser)
        }
    }
}

// 更新日志的数据源 `:app` 的 AppChangelog.kt 不挪位置（CI 按这个路径解析它）：
// 桌面把它当资源带进包里，运行时按同一套格式解析（见 ChangelogSource）。
tasks.named<ProcessResources>("jvmProcessResources") {
    from(rootProject.file("app/src/main/java/com/xjtu/toolbox/update/AppChangelog.kt")) {
        rename { "AppChangelog.kt.txt" }
    }
}
