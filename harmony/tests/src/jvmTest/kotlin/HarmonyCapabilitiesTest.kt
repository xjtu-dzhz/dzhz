package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.platform.DeviceCapabilities
import com.xjtu.toolbox.platform.FormFactor
import com.xjtu.toolbox.platform.PlatformOs
import com.xjtu.toolbox.plugin.MarketArtifact
import com.xjtu.toolbox.plugin.MarketEntry
import com.xjtu.toolbox.plugin.MobileMarketSort
import com.xjtu.toolbox.plugin.PluginHostEnvironment
import com.xjtu.toolbox.plugin.availableMarketTypes
import com.xjtu.toolbox.plugin.filterAndSortMarketEntries
import com.xjtu.toolbox.plugin.marketFeaturedEntries
import com.xjtu.toolbox.plugin.resolvePluginTypeFallback
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HarmonyCapabilitiesTest {

    @Test
    fun parsesValidPayloadAndRespectsFlags() {
        val snapshot = parseHarmonyCapabilitiesJson(
            """
            {
              "apiLevel": 26,
              "deviceType": "Tablet",
              "supportsNearLink": true,
              "supportsPinLauncherCard": true,
              "supportsLiveUpdates": true,
              "supportsXiaoyiIntents": true,
              "supportsDirectCalendarEdit": true,
              "extraIgnored": 42
            }
            """.trimIndent(),
        )
        assertEquals(26, snapshot.apiLevel)
        assertEquals("tablet", snapshot.deviceType)
        assertTrue(snapshot.supportsNearLink)
        assertTrue(snapshot.supportsPinLauncherCard)
        assertTrue(snapshot.supportsLiveUpdates)
        assertTrue(snapshot.supportsXiaoyiIntents)
        assertTrue(snapshot.supportsDirectCalendarEdit)

        val caps = snapshot.toDeviceCapabilities(shortSideDp = 720)
        assertEquals(PlatformOs.HARMONY, caps.os)
        assertEquals(FormFactor.TABLET, caps.formFactor)
        assertFalse(caps.showDexPlugins)
        assertFalse(caps.showSystemDndSwitch)
        assertFalse(caps.showBatteryOptimizationSettings)
        assertFalse(caps.showBackgroundAppMonitor)
        assertTrue(caps.showNearLink)
        assertTrue(caps.showPinLauncherCard)
        assertTrue(caps.supportsLiveUpdates)
        assertTrue(caps.showXiaoyiGuide)
        assertTrue(caps.showDirectCalendarEdit)
        assertTrue(caps.showMobileFitnessRun)
    }

    @Test
    fun fallsBackSafelyOnMalformedOrWrongTypedJson() {
        for (raw in listOf("", "  ", "not-json", "[1,2,3]", "null")) {
            val snapshot = parseHarmonyCapabilitiesJson(raw)
            assertEquals(HarmonyDeviceSnapshot(), snapshot, "Failed fallback for: $raw")
        }

        val wrongTypes = parseHarmonyCapabilitiesJson(
            """
            {
              "apiLevel": "26",
              "deviceType": 123,
              "supportsNearLink": "true",
              "supportsPinLauncherCard": "yes",
              "supportsDirectCalendarEdit": -1
            }
            """.trimIndent(),
        )
        assertEquals(0, wrongTypes.apiLevel)
        assertEquals("phone", wrongTypes.deviceType)
        assertFalse(wrongTypes.supportsNearLink)
        assertFalse(wrongTypes.supportsPinLauncherCard)
        assertFalse(wrongTypes.supportsDirectCalendarEdit)
    }

    @Test
    fun derivesArchiveFormFactorReactivelyFromShortSideDp() {
        val folded = parseHarmonyCapabilitiesJson("""{"apiLevel":23,"deviceType":"foldable"}""")
        val foldedCaps = folded.toDeviceCapabilities(shortSideDp = 360)
        assertEquals(FormFactor.PHONE, foldedCaps.formFactor)
        assertEquals(DeviceFormFactor.MOBILE_COMPACT, harmonyArchiveFormFactor(foldedCaps))

        val unfoldedCaps = folded.toDeviceCapabilities(shortSideDp = 680)
        assertEquals(FormFactor.FOLDABLE, unfoldedCaps.formFactor)
        assertEquals(DeviceFormFactor.TABLET_WIDE, harmonyArchiveFormFactor(unfoldedCaps))

        val phoneAsFoldable = parseHarmonyCapabilitiesJson("""{"apiLevel":23,"deviceType":"phone"}""")
        val phoneWideCaps = phoneAsFoldable.toDeviceCapabilities(shortSideDp = 620)
        assertEquals(FormFactor.TABLET, phoneWideCaps.formFactor)
        assertEquals(DeviceFormFactor.TABLET_WIDE, harmonyArchiveFormFactor(phoneWideCaps))

        val desktopCaps = DeviceCapabilities.harmony(deviceType = "2in1", shortSideDp = 1200, apiLevel = 26)
        assertEquals(DeviceFormFactor.DESKTOP_WEB, harmonyArchiveFormFactor(desktopCaps))
    }

    @Test
    fun pluginMarketHelpersFilterDexFeaturedAndFallbackToUnknown() {
        val dexEntry = MarketEntry(
            id = "p.dex", name = "DEX", summary = "", isWeb = false, version = "1.0", author = "", featured = true,
        )
        val webEntry = MarketEntry(
            id = "p.web", name = "WEB", summary = "", isWeb = true, version = "1.0", author = "", featured = true,
        )
        val nonFeaturedWeb = MarketEntry(
            id = "p.web2", name = "WEB2", summary = "", isWeb = true, version = "1.0", author = "", featured = false,
        )
        val entries = listOf(dexEntry, webEntry, nonFeaturedWeb)

        val nonDexTypes = availableMarketTypes(showDex = false)
        assertFalse("dex" in nonDexTypes)
        assertEquals(listOf("p.web"), marketFeaturedEntries(entries, nonDexTypes).map { it.id })

        val allTypes = availableMarketTypes(showDex = true)
        assertTrue("dex" in allTypes)
        assertEquals(listOf("p.dex", "p.web"), marketFeaturedEntries(entries, allTypes).map { it.id })

        assertEquals("unknown", resolvePluginTypeFallback(null, null))
        assertEquals("web", resolvePluginTypeFallback(null, "web"))
        assertEquals("js-v1", resolvePluginTypeFallback("js-v1", "dex"))
    }

    @Test
    fun dualArtifactDexEntryRemainsVisibleByCompatibleRuntimeWhenDexUnavailable() {
        val validSha = "a".repeat(64)
        val dualEntry = MarketEntry(
            id = "p.dual",
            name = "Dual",
            summary = "",
            isWeb = false,
            rawType = "dex",
            version = "1.0",
            author = "",
            featured = true,
            artifacts = listOf(
                MarketArtifact(platform = "android", runtime = "dex", download = "https://example.com/a.zip", sha256 = validSha),
                MarketArtifact(platform = "all", runtime = "js-v1", download = "https://example.com/a-js.zip", sha256 = validSha),
            ),
        )
        val dexOnlyEntry = MarketEntry(
            id = "p.dexonly",
            name = "DexOnly",
            summary = "",
            isWeb = false,
            rawType = "dex",
            version = "1.0",
            author = "",
            featured = true,
            artifacts = listOf(
                MarketArtifact(platform = "android", runtime = "dex", download = "https://example.com/d.zip", sha256 = validSha),
            ),
        )
        val iosEnv = PluginHostEnvironment(
            platform = "ios",
            supportedRuntimes = setOf("js-v1", "web", "web-ui"),
            hostVersionCode = 100,
            supportedCapabilities = emptySet(),
        )
        val nonDexTypes = availableMarketTypes(showDex = false)
        val entries = listOf(dualEntry, dexOnlyEntry)

        assertEquals(
            listOf("p.dual"),
            filterAndSortMarketEntries(entries, nonDexTypes, emptySet(), "", MobileMarketSort.Hot, iosEnv, showDex = false).map { it.id },
        )
        assertEquals(
            listOf("p.dual"),
            marketFeaturedEntries(entries, nonDexTypes, iosEnv, showDex = false).map { it.id },
        )
        // Deselecting js-v1 hides the dual-artifact entry even though its top-level type is dex.
        assertEquals(
            emptyList(),
            filterAndSortMarketEntries(entries, setOf("web", "web-ui"), emptySet(), "", MobileMarketSort.Hot, iosEnv, showDex = false).map { it.id },
        )
        // Without a host environment, dex entries remain hidden when showDex = false.
        assertEquals(
            emptyList(),
            marketFeaturedEntries(entries, nonDexTypes, hostEnv = null, showDex = false).map { it.id },
        )
    }

    @Test
    fun persistedFormFactorPreventsEarlyClobberAndDefersUnknownBackgroundProfileSync() {
        val tablet = HarmonyDeviceSnapshot(apiLevel = 26, deviceType = "tablet")
        assertEquals(DeviceFormFactor.TABLET_WIDE, harmonyFormFactorToPersist(tablet, shortSideDp = 0))

        val foldable = HarmonyDeviceSnapshot(apiLevel = 26, deviceType = "foldable")
        assertEquals(null, harmonyFormFactorToPersist(foldable, shortSideDp = 0))
        assertEquals(DeviceFormFactor.MOBILE_COMPACT, harmonyFormFactorToPersist(foldable, shortSideDp = 360))
        assertEquals(DeviceFormFactor.TABLET_WIDE, harmonyFormFactorToPersist(foldable, shortSideDp = 720))

        // Background worker without signal 59 uses persisted slot or returns null when unknown.
        assertEquals(
            DeviceFormFactor.TABLET_WIDE,
            resolveHarmonySyncFormFactor(liveReceived = false, liveSnapshot = HarmonyDeviceSnapshot(), shortSideDp = 0, persistedSlotId = "tablet-wide"),
        )
        assertEquals(
            null,
            resolveHarmonySyncFormFactor(liveReceived = false, liveSnapshot = HarmonyDeviceSnapshot(), shortSideDp = 0, persistedSlotId = null),
        )
        // Live foldable before signal 54 (shortSideDp == 0) keeps persisted slot instead of falling back to mobile-compact.
        assertEquals(
            DeviceFormFactor.TABLET_WIDE,
            resolveHarmonySyncFormFactor(liveReceived = true, liveSnapshot = foldable, shortSideDp = 0, persistedSlotId = "tablet-wide"),
        )
        // Once signal 54 arrives, live value wins.
        assertEquals(
            DeviceFormFactor.MOBILE_COMPACT,
            resolveHarmonySyncFormFactor(liveReceived = true, liveSnapshot = foldable, shortSideDp = 360, persistedSlotId = "tablet-wide"),
        )
    }

    @Test
    fun apiLevelFallbackDefaultsApplyWhenFlagsAreOmitted() {
        val snapshot = parseHarmonyCapabilitiesJson("""{"apiLevel":20,"deviceType":"phone"}""")
        assertTrue(snapshot.supportsPinLauncherCard)
        assertTrue(snapshot.supportsXiaoyiIntents)
        assertFalse(snapshot.supportsLiveUpdates)
        assertFalse(snapshot.supportsDirectCalendarEdit)
    }
}
