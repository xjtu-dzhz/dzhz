// :feature:game —— 小游戏。只依赖 :shared:*，不依赖别的 feature。
plugins {
    id("toolbox.kmp.library")
    id("toolbox.kmp.compose")
    id("toolbox.kmp.l10n")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":shared:model"))
            api(project(":shared:navigation"))
            api(project(":shared:designsystem"))
            api(project(":shared:network"))
        }
        commonTest.dependencies {
            implementation(libs.ktor.client.mock)
        }
        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.navigationevent.compose)
        }
    }
}

// 「合成西交大」的页面资源仍放在 :app 的 assets（Android 路径不变），桌面把它当资源带进包里（games/merge/…）。
tasks.named<ProcessResources>("jvmProcessResources") {
    from(rootProject.file("app/src/main/assets")) {
        include("games/merge/**")
        exclude("**/README.md")
    }
}
