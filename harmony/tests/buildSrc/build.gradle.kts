plugins {
    `kotlin-dsl`
}

repositories {
    mavenCentral()
    gradlePluginPortal()
}

// 复用根工程的生成任务和模块查找，不配置安卓、iOS 的构建。
kotlin.sourceSets.main {
    kotlin.srcDir("../../../build-logic/src/main/kotlin")
    kotlin.include("GenerateL10nTask.kt", "EmbedJsonTask.kt", "GenerateBasemapKeyTask.kt", "SharedModules.kt")
}
