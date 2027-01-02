import java.security.MessageDigest

plugins {
    kotlin("multiplatform") version "2.4.21-0.1.0"
    kotlin("plugin.serialization") version "2.4.21-0.1.0"
    kotlin("plugin.compose") version "2.4.21-0.1.0"
    id("org.jetbrains.compose") version "1.12.0-0.1.0"
}

val cmp = "1.12.0-0.1.0"
val repo = rootDir.parentFile
val uiRoot = repo.resolve("thirdparty/compose-dzhz-ui").takeIf {
    it.resolve("ui/src/commonMain/kotlin").isDirectory
} ?: rootProject.file(".deps/dzhz-ui")
val emailRoot = repo.resolve("thirdparty/kmp-email")
val projectArtwork = providers.environmentVariable("DZHZ_ARTWORK_AUTHORIZED").orNull == "true"

// Use the same version as the APK and the generated HAP manifest for bulletin targeting.
val phoneVersion = tasks.register("phoneVersion") {
    val app = repo.resolve("app/build.gradle.kts")
    val output = layout.buildDirectory.dir("phoneVersion")
    val requestedName = providers.environmentVariable("DZHZ_VERSION_NAME").orElse("")
    val requestedCode = providers.environmentVariable("DZHZ_VERSION_CODE").orElse("")
    val market = providers.environmentVariable("DZHZ_APPGALLERY_CHANNEL").orElse("false")
    inputs.property("market", market)
    inputs.file(app)
    inputs.property("versionName", requestedName)
    inputs.property("versionCode", requestedCode)
    outputs.dir(output)
    doLast {
        val source = app.readText()
        val base = Regex("""\bversionName\s*=\s*"([^"]+)"""").find(source)!!.groupValues[1]
        val code = Regex("""\bversionCode\s*=\s*(\d+)""").find(source)!!.groupValues[1].toInt()
        val name = requestedName.get().ifEmpty { base }
        check(requestedName.get().isEmpty() == requestedCode.get().isEmpty())
        check(requestedCode.get().isEmpty() || requestedCode.get() == code.toString())
        check(base.matches(Regex("[0-9A-Za-z_.-]+")) && (name == base ||
            name.matches(Regex("""${Regex.escape(base)}-(dev|beta)\.[1-9]\d*""")))) {
            "Version from Build & Release does not match the Android application"
        }
        val dir = output.get()
        dir.file("version.properties").asFile.writeText("versionName=$name\nversionCode=$code\n")
        dir.file("PhoneVersion.kt").asFile.writeText(
            "package com.xjtu.toolbox.harmony\ninternal const val PHONE_VERSION = \"$name\"\ninternal const val PHONE_CODE = $code\ninternal const val PHONE_PREVIEW = ${name != base}\n" +
                "internal const val APPGALLERY_CHANNEL = ${market.get() == "true"}\n",
        )
    }
}

// 首页搜索与反馈问答沿用 shared/navigation 的词条和生成方式。
val embedSearchWords = tasks.register<EmbedJsonTask>("embedSearchWords") {
    sources.from(fileTree(repo.resolve("shared/navigation/search-words")) { include("*.json") })
    packageName.set("com.xjtu.toolbox.home")
    constantName.set("SEARCH_WORDS_JSON")
    outputDir.set(layout.buildDirectory.dir("generated/searchWords/kotlin"))
}

// 校园地图的底图密钥，与 feature/campus/build.gradle.kts 同一种生成方式。
val generateBasemapKey = tasks.register<GenerateBasemapKeyTask>("generateBasemapKey") {
    key.set(providers.environmentVariable("CARTO_BASEMAP_KEY").orElse(""))
    outputDir.set(layout.buildDirectory.dir("generated/basemapKey/kotlin"))
}

// 反馈问答的词典，与 feature/community 用同一个生成任务。
val embedQaDictionary = tasks.register<EmbedJsonTask>("embedQaDictionary") {
    sources.from(fileTree(repo.resolve("feature/community/dictionary")) { include("*.json") })
    packageName.set("com.xjtu.toolbox.feedback")
    constantName.set("QA_DICTIONARY_JSON")
    outputDir.set(layout.buildDirectory.dir("generated/qaDictionary/kotlin"))
}

// 与 :shared:model 一样同步纯 Kotlin 的 PluginUi.kt（无 Android 依赖），供 PluginUiRenderer / UiNodeWireCodec / PluginJsPageScreen 使用。
val syncPluginUi = tasks.register<Sync>("syncPluginUi") {
    from(repo.resolve("plugin/api/src/main/java")) {
        include("com/xjtu/toolbox/plugin/api/PluginUi.kt")
    }
    into(layout.buildDirectory.dir("generated/pluginUi/kotlin"))
}

// 公共代码按模块整个编译，模块和文案表都从仓库里找，新增文件、模块不用在这里登记。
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

val shapeSources = tasks.register<Sync>("shapeSources") {
    from(zipTree(rootProject.file(".deps/shapes.jar"))) { include("commonMain/**/*.kt") }
    into(layout.buildDirectory.dir("shapeSources"))
}

// Licensing changes the resources, never the page or its source set.
val artworkResources = tasks.register<Sync>("artworkResources") {
    inputs.property("projectArtwork", projectArtwork)
    from(repo.resolve("shared/designsystem/src/jvmMain/composeResources")) {
        if (!projectArtwork) exclude("drawable/daizong_avatar.webp")
    }
    into(layout.buildDirectory.dir("artworkResources"))
}

compose.resources {
    packageOfResClass = "xjtutoolbox.shared.designsystem.generated.resources"
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(artworkResources.map { it.destinationDir }),
    )
}

// Compile the original KMP sources until matching OHOS artifacts are available.
val syntaxSources = tasks.register<Sync>("syntaxSources") {
    val catalog = repo.resolve("gradle/libs.versions.toml")
    val lock = rootProject.file("markdown-sources.lock")
    inputs.files(lock, catalog)
    into(layout.buildDirectory.dir("syntaxSources"))
    lock.readLines().forEach { entry ->
        val (key, _, artifact, version, digest) = entry.split(" ")
        val archive = rootProject.file(".deps/$artifact.jar")
        inputs.file(archive)
        doFirst {
            check(key == "transitive" || "$key = \"$version\"" in catalog.readLines()) { "Update $artifact source lock" }
            check(MessageDigest.getInstance("SHA-256").digest(archive.readBytes()).toHexString() == digest) {
                "Invalid $artifact sources. Run harmony/tools/sources.sh"
            }
        }
        from(zipTree(archive)) {
            if (artifact != "latex-renderer-jvm") include("commonMain/**/*.kt", "nativeMain/**/*.kt")
            // Same Skia, Compose Font and resource APIs. Object identity comes from Kotlin/Native.
            if (artifact == "latex-renderer") include("appleMain/**/*.kt")
            if (artifact == "latex-renderer-jvm") {
                include("jvmMain/**/Platform.jvm.kt",
                    "jvmMain/**/ActualResourceCollectors.kt")
            }
        }
    }
    // PlatformType has no OHOS member in 1.6.3. Its unused utility must never
    // become an input to layout or device classification on this target.
    doLast {
        val query = Regex("""\b(getCurrentPlatform|isMobilePlatform)\b""")
        destinationDir.walkTopDown().forEach { source ->
            if (source.extension == "kt" && source.name !in setOf("Platform.kt", "Platform.jvm.kt")) {
                check(!query.containsMatchIn(source.readText())) {
                    "Review platform classification before using ${source.name} on HarmonyOS"
                }
            }
        }
    }
}

// Use source roots, never JVM/Android artifacts or the desktop serve implementation.
kotlin {
    compilerOptions { freeCompilerArgs.add("-Xreturn-value-checker=check") }
    val phoneTargets = mutableListOf(ohosArm64())
    if (providers.environmentVariable("DZHZ_SIMULATOR_PACKAGE").orNull == "true") {
        phoneTargets += ohosX64()
    }
    phoneTargets.forEach { target ->
        target.compilations.getByName("main").cinterops.create("textbookCharset")
        target.compilations.getByName("main").cinterops.create("kmpemail") {
            defFile(emailRoot.resolve("ohos/src/nativeInterop/cinterop/kmpemail.def"))
        }
        target.compilations.getByName("main").cinterops.create("snapshotLock") { includeDirs("src/nativeInterop/cinterop") }
        target.compilations.getByName("main").cinterops.create("replayRdb") { includeDirs("src/nativeInterop/cinterop") }
        target.compilations.getByName("main").cinterops.create("jsvm") { includeDirs("src/nativeInterop/cinterop") }
        target.binaries.sharedLib(listOf(
            org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.DEBUG,
            org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.RELEASE,
        )) {
            baseName = "kn"
            export("org.jetbrains.compose.export:export:$cmp")
            linkerOpts("--icf=safe", "--build-id")
            freeCompilerArgs += listOf(
                "-Xbinary=cExportEntryPointsPath=${file("c_export_entry_points.txt").absolutePath}",
            )
            if (buildType == org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.RELEASE) {
                val backendThreads = providers.environmentVariable("DZHZ_BACKEND_THREADS").orElse("1").get().toIntOrNull()?.also {
                    require(it in 1..8) { "Invalid DZHZ_BACKEND_THREADS=$it. Expected integer in 1..8" }
                } ?: error("Invalid DZHZ_BACKEND_THREADS: must be an integer")
                freeCompilerArgs += listOf(
                    "-Xbinary=smallBinary=true",
                    "-Xbinary=codesizeOpt=true",
                    "-Xbinary=llvmOptimizationLevel=Os",
                    "-Xbinary=runtimeAssertionsMode=ignore",
                    "-Xoverride-konan-properties=clangOptFlags.ohos_arm64=-O1 -ffunction-sections -fdata-sections;clangOptFlags.ohos_x64=-O1 -ffunction-sections -fdata-sections",
                    "-Xbackend-threads=$backendThreads",
                )
                if (providers.environmentVariable("DZHZ_FULL_LTO").orNull != "true") {
                    freeCompilerArgs += listOf(
                        "-Xdisable-phases=GHAPhase,BuildDFG,DevirtualizationAnalysis,PreCodegenInliner,DCEPhase,Devirtualization,EscapeAnalysis,RemoveRedundantCallsToStaticInitializersPhase",
                        "-Xllvm-lto-passes=internalize,globaldce",
                    )
                }
            }
        }
    }
    sourceSets {
        commonMain {
            for (module in listOf("ui", "markdown", "rive")) kotlin.srcDir(uiRoot.resolve("$module/src/commonMain/kotlin"))
            kotlin.srcDir(uiRoot.resolve("markdown/src/ohosMain/kotlin"))
            for (module in listOf("mime", "client", "coremail")) kotlin.srcDir(emailRoot.resolve("kmp-email-$module/src/commonMain/kotlin"))
            modules.sources("commonMain").forEach { kotlin.srcDir(it) }
            kotlin.srcDir(rootProject.file(".deps/icons"))
            kotlin.srcDir(syntaxSources.map { it.destinationDir.resolve("commonMain") })
            // Coil 没有鸿蒙版，图片由 CommunityPictures.kt、MarkdownPicturesBinding.kt 加载
            kotlin.exclude("**/ui/markdown/GithubCoil.kt")
            kotlin.exclude("**/community/CommunityCoil.kt")
            kotlin.exclude("**/plugin/PluginImageCoil.kt")
            kotlin.exclude("**/DefaultMarkdownBackend.kt")
            kotlin.srcDir(shapeSources)
            kotlin.srcDir(syncPluginUi)
            kotlin.srcDir(phoneVersion)
            kotlin.srcDir(embedQaDictionary.flatMap { it.outputDir })
            kotlin.srcDir(generateBasemapKey.flatMap { it.outputDir })
            kotlin.srcDir(embedSearchWords.flatMap { it.outputDir })
            stringTables.forEach { table -> kotlin.srcDir(table.flatMap { it.outputDir }) }
            dependencies {
                implementation("io.github.xjtu-dzhz:material-color-utilities:6.1.0-ohos.1")
                implementation("io.github.jimmywang0417:miuix-nav:0.9.5-ohos.1-SNAPSHOT")
                implementation("org.jetbrains.androidx.navigationevent:navigationevent-compose:$cmp")
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0-0.1.0")
                implementation("org.jetbrains.compose.foundation:foundation:$cmp")
                implementation("org.jetbrains.compose.material3:material3:$cmp")
                implementation("org.jetbrains.androidx.graphics:graphics-shapes:1.1.0-0.1.0")
                implementation("org.jetbrains.compose.ui:ui-backhandler:$cmp")
                implementation("org.jetbrains.compose.components:components-resources:$cmp")
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0-0.1.0")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0-0.1.0")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0-0.1.0")
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0-0.1.0")
                implementation("io.ktor:ktor-client-content-negotiation:3.5.1-0.1.0")
                implementation("io.ktor:ktor-serialization-kotlinx-json:3.5.1-0.1.0")
                implementation("io.ktor:ktor-client-curl:3.5.1-0.1.0")
            }
        }
        val skikoMain by creating {
            dependsOn(commonMain.get())
            modules.sources("skikoMain").forEach { kotlin.srcDir(it) }
            kotlin.srcDir(uiRoot.resolve("ui/src/skikoMain/kotlin"))
        }
        ohosMain {
            dependsOn(skikoMain)
            dependsOn(nativeMain.get())
            kotlin.srcDir(syntaxSources.map { it.destinationDir.resolve("nativeMain") })
            kotlin.srcDir(syntaxSources.map { it.destinationDir.resolve("appleMain") })
            kotlin.srcDir(syntaxSources.map { it.destinationDir.resolve("jvmMain") })
            kotlin.srcDir(uiRoot.resolve("ui/src/ohosMain/kotlin"))
            kotlin.srcDir(uiRoot.resolve("rive/src/ohosMain/kotlin"))
            for (module in listOf("mime", "client")) kotlin.srcDir(emailRoot.resolve("kmp-email-$module/src/ohosMain/kotlin"))
            modules.sources("ktorMain").forEach { kotlin.srcDir(it) }
            dependencies {
                implementation("org.jetbrains.kotlinx:atomicfu:0.33.0-0.1.0")
                api("org.jetbrains.compose.export:export:$cmp")
            }
        }
        ohosArm64Main {
            dependsOn(ohosMain.get())
        }
        if (providers.environmentVariable("DZHZ_SIMULATOR_PACKAGE").orNull == "true") {
            getByName("ohosX64Main").dependsOn(ohosMain.get())
        }
    }
}
