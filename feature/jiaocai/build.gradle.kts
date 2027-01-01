// :feature:jiaocai —— 教材（含全文阅读）。只依赖 :shared:*，不依赖别的 feature。
plugins {
    id("toolbox.kmp.library")
    id("toolbox.kmp.compose")
    id("toolbox.kmp.l10n")
}

kotlin {
    sourceSets {
        // 桌面、网页、iOS 共用，鸿蒙也接这里。手写了 dependsOn，默认层级模板不再套用，iosMain 要自己建
        val skikoMain = create("skikoMain") { dependsOn(commonMain.get()) }
        jvmMain.get().dependsOn(skikoMain)
        wasmJsMain.get().dependsOn(skikoMain)
        if ((findProperty("toolbox.ios") as? String)?.trim()?.lowercase() != "false") {
            val iosMain = create("iosMain") { dependsOn(skikoMain) }
            getByName("iosArm64Main").dependsOn(iosMain)
            getByName("iosSimulatorArm64Main").dependsOn(iosMain)
        }
        androidMain.dependencies {
            implementation("androidx.input:input-motionprediction:1.0.0")
        }
        commonMain.dependencies {
            api(project(":shared:model"))
            api(project(":shared:navigation"))
            api(project(":shared:designsystem"))
            api(project(":shared:network"))
        }
        jvmTest.dependencies {
            // 教材全文库那一族的 serve 支（`ServeJiaocai1Api`）要喂假响应；
            // ⚠️ 放 jvmTest 而不是 commonTest：mock 引擎在 wasmJs 上没必要惊动
            implementation(libs.ktor.client.mock)
            implementation(libs.navigationevent.compose)
        }
    }
}
