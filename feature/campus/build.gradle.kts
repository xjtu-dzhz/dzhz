// :feature:campus —— 校园服务：校园卡、场馆、付款码、优惠券、电费、空教室、黄页、体测、课堂人脸、师资。只依赖 :shared:*，不依赖别的 feature。
plugins {
    id("toolbox.kmp.library")
    id("toolbox.kmp.compose")
    id("toolbox.kmp.l10n")
}

// 联网底图的密钥打包时由环境变量给；没有就不用 CARTO，浅色改用 OpenStreetMap
val generateBasemapKey = tasks.register<GenerateBasemapKeyTask>("generateBasemapKey") {
    key.set(providers.environmentVariable("CARTO_BASEMAP_KEY").orElse(""))
    outputDir.set(layout.buildDirectory.dir("generated/basemapKey/kotlin"))
}

kotlin {
    sourceSets {
        commonMain {
            kotlin.srcDir(generateBasemapKey)
        }
        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.navigationevent.compose)
        }
        commonMain.dependencies {
            api(project(":shared:model"))
            api(project(":shared:navigation"))
            api(project(":shared:designsystem"))
            api(project(":shared:network"))
        }
    }
}
