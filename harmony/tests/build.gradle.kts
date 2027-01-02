plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

val repo = rootDir.parentFile.parentFile
val uiRoot = repo.resolve("thirdparty/compose-dzhz-ui").takeIf {
    it.resolve("ui/src/commonMain/kotlin").isDirectory
} ?: rootDir.parentFile.resolve(".deps/dzhz-ui")

val emailRoot = repo.resolve("thirdparty/kmp-email")

// 与 harmony/client 编译同一批公共代码，只把鸿蒙的系统能力换成 JVM 的。公共层改坏了鸿蒙，在这里几分钟就能看到。
val modules = SharedModules(repo)
val stringTables = modules.withStrings.map { module ->
    val names = L10nNames.of(module)
    tasks.register<GenerateL10nTask>("generate${names.objectName}") {
        l10nDir.set(module.resolve("src/commonMain/l10n"))
        packageName.set(names.packageName)
        objectName.set(names.objectName)
        outputDir.set(layout.buildDirectory.dir("generated/l10n/${names.objectName}"))
    }
}
val embedSearchWords = tasks.register<EmbedJsonTask>("embedSearchWords") {
    sources.from(fileTree(repo.resolve("shared/navigation/search-words")) { include("*.json") })
    packageName.set("com.xjtu.toolbox.home")
    constantName.set("SEARCH_WORDS_JSON")
    outputDir.set(layout.buildDirectory.dir("generated/searchWords/kotlin"))
}
// 测试不联网取底图，密钥留空。
val generateBasemapKey = tasks.register<GenerateBasemapKeyTask>("generateBasemapKey") {
    key.set("")
    outputDir.set(layout.buildDirectory.dir("generated/basemapKey/kotlin"))
}

val embedQaDictionary = tasks.register<EmbedJsonTask>("embedQaDictionary") {
    sources.from(fileTree(repo.resolve("feature/community/dictionary")) { include("*.json") })
    packageName.set("com.xjtu.toolbox.feedback")
    constantName.set("QA_DICTIONARY_JSON")
    outputDir.set(layout.buildDirectory.dir("generated/qaDictionary/kotlin"))
}

// 与 :shared:model / harmony/client 一样同步纯 Kotlin 的 PluginUi.kt。
val syncPluginUi = tasks.register<Sync>("syncPluginUi") {
    from(repo.resolve("plugin/api/src/main/java")) {
        include("com/xjtu/toolbox/plugin/api/PluginUi.kt")
    }
    into(layout.buildDirectory.dir("generated/pluginUi/kotlin"))
}

// 算法与安卓、桌面相同，只取这几个文件。同目录其余的是 OkHttp 实现，鸿蒙用 ktorMain。
val jvmCrypto = tasks.register<Sync>("jvmCrypto") {
    from(repo.resolve("shared/data/src/jvmAndAndroidMain/kotlin")) {
        include("**/auth/CasJvmCrypto.kt", "**/plugin/PluginJvmCrypto.kt")
    }
    from(repo.resolve("data/src/jvmAndAndroidMain/kotlin")) { include("**/archive/ArchiveIo.kt") }
    into(layout.buildDirectory.dir("jvmCrypto"))
}

compose.resources {
    packageOfResClass = "xjtutoolbox.shared.designsystem.generated.resources"
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = provider {
            layout.projectDirectory.dir(repo.resolve("shared/designsystem/src/jvmMain/composeResources").path)
        },
    )
}

kotlin {
    jvmToolchain(21)
    jvm()
    sourceSets {
        commonMain {
            for (module in listOf("ui", "markdown", "rive")) kotlin.srcDir(uiRoot.resolve("$module/src/commonMain/kotlin"))
            for (module in listOf("mime", "client", "coremail")) kotlin.srcDir(emailRoot.resolve("kmp-email-$module/src/commonMain/kotlin"))
            kotlin.srcDir(uiRoot.resolve("markdown/src/ohosMain/kotlin"))
            modules.sources("commonMain").forEach { kotlin.srcDir(it) }
            kotlin.srcDir("../client/src/commonMain/kotlin")
            // 排除项与 harmony/client 相同
            kotlin.exclude("**/ui/markdown/GithubCoil.kt")
            kotlin.exclude("**/community/CommunityCoil.kt")
            kotlin.exclude("**/plugin/PluginImageCoil.kt")
            kotlin.exclude("**/DefaultMarkdownBackend.kt")
            // 客户端给 Markdown 源码打的补丁，这里用的是成品库
            kotlin.exclude("org/intellij/**")
            kotlin.srcDir(embedSearchWords.flatMap { it.outputDir })
            kotlin.srcDir(syncPluginUi)
            kotlin.srcDir(embedQaDictionary.flatMap { it.outputDir })
            kotlin.srcDir(generateBasemapKey.flatMap { it.outputDir })
            stringTables.forEach { table -> kotlin.srcDir(table.flatMap { it.outputDir }) }
            resources.srcDir(repo.resolve("shared/model/src/commonMain/resources"))
            resources.srcDir(repo.resolve("feature/termreport/src/commonMain/resources"))
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.ui)
                implementation(compose.animation)
                implementation(compose.material3)
                implementation(compose.components.resources)
                implementation(libs.compose.material.icons.extended)
                implementation(libs.compose.ui.backhandler)
                implementation(libs.navigationevent.compose)
                implementation(libs.androidx.graphics.shapes)
                implementation(libs.jb.lifecycle.viewmodel.compose)
                implementation(libs.jb.lifecycle.runtime.compose)
                implementation(dzhzUi.miuix.nav.kmp)
                implementation(dzhzUi.material.color.utilities)
                implementation(libs.latex.renderer)
                implementation(libs.latex.fonts.katex)
                implementation(libs.highlights)
                implementation(libs.markdown.renderer)
                implementation(libs.jetbrains.markdown)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.kotlinx.datetime)
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
            }
        }
        val skikoMain by creating {
            dependsOn(commonMain.get())
            modules.sources("skikoMain").forEach { kotlin.srcDir(it) }
            kotlin.srcDir(uiRoot.resolve("ui/src/skikoMain/kotlin"))
        }
        jvmMain {
            dependsOn(skikoMain)
            for (module in listOf("ui", "rive")) kotlin.srcDir(uiRoot.resolve("$module/src/jvmMain/kotlin"))
            modules.sources("ktorMain").forEach { kotlin.srcDir(it) }
            for (module in listOf("mime", "client")) kotlin.srcDir(emailRoot.resolve("kmp-email-$module/src/jvmAndAndroidMain/kotlin"))
            // 联网和系统密钥库换成 src/jvmMain 里的替身，测试不连真实的站点，也不碰本机凭据
            modules.sources("jvmMain").filterNot {
                it.startsWith(repo.resolve("shared/data")) || it.startsWith(repo.resolve("shared/network"))
            }.forEach { kotlin.srcDir(it) }
            kotlin.srcDir(jvmCrypto)
            kotlin.srcDir("../tools/profile")
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.zxing.core)
                implementation(dzhzUi.rive.cmp.jvm.get().toString()) { isTransitive = false }
            }
        }
        jvmTest.dependencies {
            implementation(libs.jsoup)
            implementation("org.xerial:sqlite-jdbc:3.41.2.2")
            implementation(libs.ktor.client.mock)
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

tasks.withType<Test>().configureEach {
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    // Shared assertions use the Chinese catalog regardless of the runner locale.
    systemProperty("user.language", "zh")
    systemProperty("user.country", "CN")
    val prefsDir = layout.buildDirectory.dir("preferences")
    doFirst { prefsDir.get().asFile.deleteRecursively() }
    systemProperty("xjtu.toolbox.keyValueRoot", prefsDir.get().asFile.absolutePath)
}

// Use the JVM compilation of the real shared catalog, without running any test classes.
val catalog = kotlin.targets.getByName("jvm").compilations.getByName("main")
tasks.register<JavaExec>("launcherProfile") {
    // The manifest has one static shortcut profile. Keep it independent of the build host.
    systemProperty("user.language", "zh")
    systemProperty("user.country", "CN")
    val app = file("../host/AppScope/app.json5")
    val module = file("../host/entry/src/main/module.json5")
    val resources = layout.buildDirectory.dir("launcher-resources").get().asFile
    inputs.files(app, module)
    outputs.dir(resources)
    doFirst { resources.deleteRecursively() }
    classpath(catalog.output.allOutputs, catalog.runtimeDependencyFiles)
    mainClass.set("com.xjtu.toolbox.harmony.build.LauncherProfileKt")
    args(app, module, resources)
}
