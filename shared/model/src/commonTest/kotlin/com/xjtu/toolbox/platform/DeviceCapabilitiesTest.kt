package com.xjtu.toolbox.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeviceCapabilitiesTest {

    @Test
    fun defaultIsConservativeFailSafe() {
        val def = DeviceCapabilities.Default
        assertEquals(PlatformOs.DESKTOP, def.os)
        assertEquals(FormFactor.DESKTOP, def.formFactor)
        assertFalse(def.supportsDexPlugins)
        assertFalse(def.supportsJsPlugins)
        assertFalse(def.supportsLiveUpdates)
        assertFalse(def.supportsSystemDndWrite)
        assertFalse(def.supportsBatteryOptimizationSettings)
        assertFalse(def.supportsBackgroundAppUsageStats)
        assertFalse(def.supportsXiaoyiIntents)
        assertFalse(def.supportsNearLink)
        assertFalse(def.supportsDirectCalendarEdit)
        assertFalse(def.supportsMobileFitnessRun)
        assertFalse(def.supportsPinLauncherCard)
    }

    @Test
    fun androidFactoryRespectsFormFactorAndApiThresholds() {
        val phone21 = DeviceCapabilities.android(smallestScreenWidthDp = 390, apiLevel = 21)
        assertEquals(PlatformOs.ANDROID, phone21.os)
        assertEquals(FormFactor.PHONE, phone21.formFactor)
        assertTrue(phone21.showDexPlugins)
        assertTrue(phone21.showBackgroundAppMonitor)
        assertFalse(phone21.showSystemDndSwitch)
        assertFalse(phone21.showBatteryOptimizationSettings)
        assertFalse(phone21.showPinLauncherCard)
        assertFalse(phone21.supportsLiveUpdates)
        assertTrue(phone21.showDirectCalendarEdit)
        assertTrue(phone21.showMobileFitnessRun)
        assertFalse(phone21.showNearLink)
        assertFalse(phone21.showXiaoyiGuide)

        val tablet36 = DeviceCapabilities.android(
            smallestScreenWidthDp = 800,
            apiLevel = 36,
            supportsPinLauncherCard = true,
            supportsJsPlugins = true,
        )
        assertEquals(FormFactor.TABLET, tablet36.formFactor)
        assertTrue(tablet36.supportsJsPlugins)
        assertTrue(tablet36.supportsLiveUpdates)
        assertTrue(tablet36.showSystemDndSwitch)
        assertTrue(tablet36.showBatteryOptimizationSettings)
        assertTrue(tablet36.showBackgroundAppMonitor)
        assertTrue(tablet36.showPinLauncherCard)
    }

    @Test
    fun harmonyFactoryRespectsDeviceTypeShortSideAndApiThresholds() {
        val phone17 = DeviceCapabilities.harmony(deviceType = "phone", shortSideDp = 360, apiLevel = 17)
        assertEquals(PlatformOs.HARMONY, phone17.os)
        assertEquals(FormFactor.PHONE, phone17.formFactor)
        assertFalse(phone17.showDexPlugins)
        assertFalse(phone17.showBatteryOptimizationSettings)
        assertFalse(phone17.showSystemDndSwitch)
        assertFalse(phone17.showBackgroundAppMonitor)
        assertFalse(phone17.showPinLauncherCard)
        assertFalse(phone17.showXiaoyiGuide)
        assertFalse(phone17.supportsLiveUpdates)
        assertFalse(phone17.showDirectCalendarEdit)
        assertFalse(phone17.showNearLink)
        assertTrue(phone17.showMobileFitnessRun)

        val unfoldedFoldable = DeviceCapabilities.harmony(
            deviceType = "phone",
            shortSideDp = 680,
            apiLevel = 26,
            supportsNearLink = true,
        )
        assertEquals(FormFactor.TABLET, unfoldedFoldable.formFactor)
        assertTrue(unfoldedFoldable.showNearLink)
        assertTrue(unfoldedFoldable.showPinLauncherCard)
        assertTrue(unfoldedFoldable.showXiaoyiGuide)
        assertTrue(unfoldedFoldable.supportsLiveUpdates)
        assertTrue(unfoldedFoldable.showDirectCalendarEdit)
        assertTrue(unfoldedFoldable.showMobileFitnessRun)

        val folded = DeviceCapabilities.harmony(deviceType = "foldable", shortSideDp = 360, apiLevel = 23)
        assertEquals(FormFactor.PHONE, folded.formFactor)

        val foldable = DeviceCapabilities.harmony(deviceType = "foldable", shortSideDp = 720, apiLevel = 23)
        assertEquals(FormFactor.FOLDABLE, foldable.formFactor)
        assertTrue(foldable.supportsLiveUpdates)
        assertFalse(foldable.showDirectCalendarEdit)

        val desktop2in1 = DeviceCapabilities.harmony(deviceType = "2in1", shortSideDp = 960, apiLevel = 26)
        assertEquals(FormFactor.DESKTOP, desktop2in1.formFactor)
        assertFalse(desktop2in1.showMobileFitnessRun)
    }

    @Test
    fun iosFactoryMapsPadAndLiveActivitiesVersion() {
        val phone15 = DeviceCapabilities.ios(isPad = false, majorVersion = 15)
        assertEquals(PlatformOs.IOS, phone15.os)
        assertEquals(FormFactor.PHONE, phone15.formFactor)
        assertTrue(phone15.supportsJsPlugins)
        assertFalse(phone15.supportsLiveUpdates)
        assertFalse(phone15.showDexPlugins)
        assertFalse(phone15.showMobileFitnessRun)
        assertFalse(phone15.showPinLauncherCard)
        assertFalse(phone15.showSystemDndSwitch)
        assertFalse(phone15.showBatteryOptimizationSettings)
        assertFalse(phone15.showBackgroundAppMonitor)
        assertFalse(phone15.showXiaoyiGuide)
        assertFalse(phone15.showNearLink)
        assertTrue(phone15.showDirectCalendarEdit)

        val pad18 = DeviceCapabilities.ios(isPad = true, majorVersion = 18)
        assertEquals(FormFactor.TABLET, pad18.formFactor)
        assertTrue(pad18.supportsLiveUpdates)
    }

    @Test
    fun desktopAndWebFactoriesPruneMobileOnlyCapabilities() {
        val desktop = DeviceCapabilities.desktop()
        assertEquals(PlatformOs.DESKTOP, desktop.os)
        assertEquals(FormFactor.DESKTOP, desktop.formFactor)
        assertFalse(desktop.showDexPlugins)
        assertFalse(desktop.showBatteryOptimizationSettings)
        assertFalse(desktop.showSystemDndSwitch)
        assertFalse(desktop.showBackgroundAppMonitor)
        assertFalse(desktop.showXiaoyiGuide)
        assertFalse(desktop.showNearLink)
        assertFalse(desktop.showDirectCalendarEdit)
        assertFalse(desktop.showMobileFitnessRun)
        assertFalse(desktop.showPinLauncherCard)

        val web = DeviceCapabilities.web()
        assertEquals(PlatformOs.WEB, web.os)
        assertEquals(FormFactor.DESKTOP, web.formFactor)
        assertFalse(web.supportsJsPlugins)
        assertFalse(web.showMobileFitnessRun)
        assertFalse(web.showDirectCalendarEdit)
        assertFalse(web.showPinLauncherCard)
    }
}
