plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    testImplementation(kotlin("test-junit"))
}

tasks.test {
    // 被扫的源码要声明成输入，否则源码改了、检查没改时会直接取缓存里的旧结果
    inputs.files(
        fileTree(layout.projectDirectory.dir("..")) {
            include("**/*.kt", "**/build.gradle.kts", "settings.gradle.kts")
            // SigningFilesGuardTest 查有没有提交签名文件
            include("**/*.jks", "**/*.jks.b64", "**/*.keystore", "**/*.p12", "**/*.p7b", "**/*.pfx", "**/keystore.properties")
            exclude(".*/**", "**/build/**", "**/node_modules/**", "thirdparty/**")
        },
    ).withPropertyName("repoSources").withPathSensitivity(PathSensitivity.RELATIVE)
    // fileTree 默认跳过 .gitignore，单独声明
    inputs.property("gitignore", providers.fileContents(layout.projectDirectory.file("../.gitignore")).asText)
    // 整个仓库的源码会同时留在内存里
    maxHeapSize = "2g"
}
