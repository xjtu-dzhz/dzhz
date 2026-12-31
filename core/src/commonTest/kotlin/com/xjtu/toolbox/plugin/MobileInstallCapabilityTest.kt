package com.xjtu.toolbox.plugin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MobileInstallCapabilityTest {
    private val host = PluginHostEnvironment(
        platform = "ios",
        supportedRuntimes = setOf("js-v1", "web", "declarative"),
        hostVersionCode = 1,
        supportedCapabilities = setOf("core.ui", "cap.http"),
        capabilityRuntimes = setOf("js-v1"),
    )

    private fun review(
        type: String,
        required: List<String> = emptyList(),
        optional: List<String> = emptyList(),
        previous: PluginRecord? = null,
    ) = object : PluginInstallReview {
        override val manifest = PluginManifest(
            id = "example.plugin", name = "Example", versionCode = 2, type = type,
            requiredCapabilities = required, optionalCapabilities = optional,
        )
        override val previousRecord = previous
    }

    @Test
    fun webCannotInheritJsGrantsOrRequestConsentForUnavailableCapabilities() {
        val previous = review("js", optional = listOf("core.ui", "cap.http"))
            .installRecordWithCapabilities("test", 0L, listOf("core.ui", "cap.http"), emptyList())
        val pending = review("web", listOf("cap.back_handler"), listOf("cap.http"), previous)
        val state = computeInstallCapabilityState(pending, host.supportedCapabilitiesFor("web"))
        assertEquals(listOf("core.ui"), state.missingRequired)
        assertEquals(listOf("cap.http"), state.degradedOptional)
        assertTrue(state.consentTargets.isEmpty())
        val grants = computeInstallCapabilityDecisions(pending, state, mapOf("cap.http" to true)).first
        assertTrue(grants.isEmpty())
    }

    @Test
    fun emptyDesktopSetAllowsAnOptionalOnlyPackageWithoutGrantingAnything() {
        val pending = review("declarative", optional = listOf("core.ui", "cap.http"))
        val state = computeInstallCapabilityState(pending, emptySet())
        assertTrue(state.missingRequired.isEmpty())
        assertEquals(listOf("core.ui", "cap.http"), state.degradedOptional)
        assertTrue(state.consentTargets.isEmpty())
        assertTrue(computeInstallCapabilityDecisions(pending, state, emptyMap()).first.isEmpty())
    }

    @Test
    fun jsSupportsAliasesAndOnlyOffersConsentForAvailableSensitiveCapabilities() {
        val pending = review("js", listOf("cap.back_handler"), listOf("cap.http", "cap.secure_storage"))
        val state = computeInstallCapabilityState(pending, host.supportedCapabilitiesFor("js"))
        assertTrue(state.missingRequired.isEmpty())
        assertEquals(listOf("cap.secure_storage"), state.degradedOptional)
        assertEquals(listOf("cap.http"), state.consentTargets)
        val (granted, denied) = computeInstallCapabilityDecisions(pending, state, emptyMap())
        assertEquals(listOf("core.ui"), granted)
        assertEquals(listOf("cap.http"), denied)
        val consent = mapOf("cap.http" to true, "cap.secure_storage" to true)
        assertEquals(listOf("core.ui", "cap.http"), computeInstallCapabilityDecisions(pending, state, consent).first)
    }
}
