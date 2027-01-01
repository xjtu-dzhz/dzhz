import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

/** 把联网底图的密钥写成 Kotlin 常量。密钥只在打包时由环境变量给，没有时是空串。 */
abstract class GenerateBasemapKeyTask : DefaultTask() {
    @get:Input
    abstract val key: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val value = key.get().trim()
        require(value.all { it.isLetterOrDigit() || it in "-_." }) { "CARTO_BASEMAP_KEY 里有不该出现的字符" }
        outputDir.get().file("BasemapKey.kt").asFile
            .writeText("package com.xjtu.toolbox.campusmap\n\ninternal const val CARTO_BASEMAP_KEY = \"$value\"\n")
    }
}
