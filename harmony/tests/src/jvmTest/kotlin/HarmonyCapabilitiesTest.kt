package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.platform.DeviceCapabilities
import com.xjtu.toolbox.platform.FormFactor
import com.xjtu.toolbox.platform.PlatformOs
import com.xjtu.toolbox.plugin.MarketEntry
import com.xjtu.toolbox.plugin.availableMarketTypes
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
    fun apiLevelFallbackDefaultsApplyWhenFlagsAreOmitted() {
        val snapshot = parseHarmonyCapabilitiesJson("""{"apiLevel":20,"deviceType":"phone"}""")
        assertTrue(snapshot.supportsPinLauncherCard)
        assertTrue(snapshot.supportsXiaoyiIntents)
        assertFalse(snapshot.supportsLiveUpdates)
        assertFalse(snapshot.supportsDirectCalendarEdit)
    }
}
