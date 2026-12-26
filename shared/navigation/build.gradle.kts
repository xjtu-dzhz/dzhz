// :shared:navigation —— `AppRoute`（路由键）与会话失效的路由端口；各端壳负责注册路由。
plugins {
    id("toolbox.kmp.library")
    id("toolbox.kmp.compose")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":shared:model"))
            api(libs.dzhz.ui)
            // 把页内右滑发成系统返回手势（导航库本来就带着它）
            implementation(libs.navigationevent.compose)
        }
        jvmTest.dependencies {
            // 返回手势：离屏场景里真走一遍导航
            implementation(compose.desktop.currentOs)
        }
    }
}
