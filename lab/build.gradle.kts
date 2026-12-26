// 控件试验场：只装在开发者手机上，和盒子并存，不发布。新样子先在这里和现有控件并排比，定了再换进页面。
// ./gradlew :lab:installRelease
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.xjtu.toolbox.lab"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "com.xjtu.toolbox.lab"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
    buildTypes {
        // 看手感要用不可调试的包，debug 包里的 Compose 明显卡顿；签名用本机的调试签名
        release { signingConfig = signingConfigs.getByName("debug") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":shared:designsystem"))
    implementation(project(":shared:navigation"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
}
