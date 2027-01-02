// :feature:mail —— 学校邮箱：绑定、收信、读信、写信。协议和邮件解析在 kmp-email（子模块 thirdparty/kmp-email）。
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
            api(libs.kmp.email.coremail)
        }
        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
        }
    }
}
