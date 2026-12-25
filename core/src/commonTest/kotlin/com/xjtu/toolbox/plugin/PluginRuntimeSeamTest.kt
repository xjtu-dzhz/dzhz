package com.xjtu.toolbox.plugin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PluginRuntimeSeamTest {

    private fun record(
        id: String,
        enabled: Boolean = true,
        type: String = "dex",
        apiVersion: Int = 2,
        minAppVersionCode: Int = 100,
        assistant: PluginReaderAssistant? = null,
        annotations: PluginReaderAnnotations? = null,
    ): PluginRecord = PluginRecord(
        id = id,
        versionCode = 1,
        versionName = "1.0.0",
        enabled = enabled,
        manifest = PluginManifest(
            id = id,
            name = id,
            versionCode = 1,
            type = type,
            apiVersion = apiVersion,
            minAppVersionCode = minAppVersionCode,
            readerAssistant = assistant,
            readerAnnotations = annotations,
        ),
    )

    @Test
    fun pluginToolCallTargetUsesLengthPrefixedSanitizedName() {
        val target = PluginToolCallTarget(
            record = record("top.dzhz.demo"),
            tool = PluginToolManifest(name = "echo"),
        )
        assertEquals("plugin_13_topDdzhzDdemo_echo", target.name)
    }

    @Test
    fun resolveReaderExtensionsFiltersByEnabledBrokenTypeApiAndHostVersion() {
        val assistant = PluginReaderAssistant(page = "page", label = "伴读")
        val annotations = PluginReaderAnnotations(colors = listOf("#ff0000"), widths = listOf(2f))
        val records = listOf(
            record("disabled.plugin", enabled = false, assistant = assistant, annotations = annotations),
            record("broken.plugin", assistant = assistant, annotations = annotations),
            record("web.plugin", type = "web", assistant = assistant, annotations = annotations),
            record("old.api", apiVersion = 1, assistant = assistant, annotations = annotations),
            record("future.host", minAppVersionCode = 999, assistant = assistant, annotations = annotations),
            record("valid.plugin", assistant = assistant, annotations = annotations),
        )
        val resolvedAssistant = PluginReaderExtensionSeam.resolveReaderAssistant(
            records = records,
            hostVersion = 120,
            supportedApi = 2,
            brokenIds = setOf("broken.plugin"),
        )
        assertEquals("valid.plugin", resolvedAssistant?.pluginId)
        assertEquals(assistant, resolvedAssistant?.extension)

        val resolvedAnnotations = PluginReaderExtensionSeam.resolveReaderAnnotations(
            records = records,
            hostVersion = 120,
            supportedApi = 2,
            brokenIds = setOf("broken.plugin"),
        )
        assertEquals("valid.plugin", resolvedAnnotations?.pluginId)
        assertEquals(annotations, resolvedAnnotations?.extension)

        assertNull(
            PluginReaderExtensionSeam.resolveReaderAssistant(
                records = records,
                hostVersion = 50,
                supportedApi = 2,
                brokenIds = setOf("broken.plugin"),
            ),
        )
    }
}
