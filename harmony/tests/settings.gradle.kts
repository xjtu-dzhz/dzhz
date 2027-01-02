pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
    versionCatalogs {
        create("libs") { from(files("../../gradle/libs.versions.toml")) }
        // 组件库自己的版本目录，位置与 build.gradle.kts 的 uiRoot 一致
        create("dzhzUi") {
            val ui = file("../../thirdparty/compose-dzhz-ui").takeIf { it.resolve("ui/src/commonMain/kotlin").isDirectory }
                ?: file("../.deps/dzhz-ui")
            from(files(ui.resolve("gradle/libs.versions.toml")))
        }
    }
}
rootProject.name = "harmony-campus-tests"
