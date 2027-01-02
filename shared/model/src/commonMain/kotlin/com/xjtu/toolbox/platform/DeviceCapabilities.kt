package com.xjtu.toolbox.platform

import androidx.compose.runtime.Immutable

/** Target operating system family for runtime capability decisions. */
enum class PlatformOs {
    ANDROID,
    IOS,
    HARMONY,
    DESKTOP,
    WEB,
}

/** High-level window/device form factor derived from OS metadata and short edge width. */
enum class FormFactor {
    PHONE,
    TABLET,
    FOLDABLE,
    DESKTOP,
}

/**
 * Pure KMP capability snapshot describing platform, form factor, OS API level, and hardware/OS
 * features that govern UI pruning and graceful degradation.
 *
 * Uses no `expect`/`actual` so every target (Android, JVM, Wasm, iOS, HarmonyOS, and `harmony/tests`)
 * can construct and test capability matrices directly.
 */
@Immutable
data class DeviceCapabilities(
    val os: PlatformOs,
    val formFactor: FormFactor,
    val apiLevel: Int = 0,
    val supportsDexPlugins: Boolean = false,
    val supportsJsPlugins: Boolean = false,
    val supportsLiveUpdates: Boolean = false,
    val supportsSystemDndWrite: Boolean = false,
    val supportsBatteryOptimizationSettings: Boolean = false,
    val supportsBackgroundAppUsageStats: Boolean = false,
    val supportsXiaoyiIntents: Boolean = false,
    val supportsNearLink: Boolean = false,
    val supportsDirectCalendarEdit: Boolean = false,
    val supportsMobileFitnessRun: Boolean = true,
    val supportsPinLauncherCard: Boolean = false,
) {
    /** Row 1: Android battery optimization / keep-alive settings shortcut. */
    val showBatteryOptimizationSettings: Boolean get() = supportsBatteryOptimizationSettings

    /** Row 2: Global system Do-Not-Disturb auto-write toggle. */
    val showSystemDndSwitch: Boolean get() = supportsSystemDndWrite

    /** Row 3: Background foreground-app usage monitor for study nudges. */
    val showBackgroundAppMonitor: Boolean get() = supportsBackgroundAppUsageStats

    /** Row 4: Native Android DEX plugin installation, filtering, and legend. */
    val showDexPlugins: Boolean get() = supportsDexPlugins

    /** Row 5: Mobile outdoor campus fitness run entry and controls. */
    val showMobileFitnessRun: Boolean get() = supportsMobileFitnessRun

    /** Row 6: NearLink (StarFlash) peer discovery and transport. */
    val showNearLink: Boolean get() = supportsNearLink

    /** Row 7: HarmonyOS Xiaoyi InsightIntent study nudge guide. */
    val showXiaoyiGuide: Boolean get() = supportsXiaoyiIntents

    /** Row 8: Direct jump into system calendar event editing UI. */
    val showDirectCalendarEdit: Boolean get() = supportsDirectCalendarEdit

    /** Row 9: In-app prompt to pin a card/shortcut onto the system launcher. */
    val showPinLauncherCard: Boolean get() = supportsPinLauncherCard

    companion object {
        /** Conservative fail-safe fallback used when no platform shell root provides [DeviceCapabilities]. */
        val Default: DeviceCapabilities = DeviceCapabilities(
            os = PlatformOs.DESKTOP,
            formFactor = FormFactor.DESKTOP,
            apiLevel = 0,
            supportsDexPlugins = false,
            supportsJsPlugins = false,
            supportsLiveUpdates = false,
            supportsSystemDndWrite = false,
            supportsBatteryOptimizationSettings = false,
            supportsBackgroundAppUsageStats = false,
            supportsXiaoyiIntents = false,
            supportsNearLink = false,
            supportsDirectCalendarEdit = false,
            supportsMobileFitnessRun = false,
            supportsPinLauncherCard = false,
        )

        fun android(
            smallestScreenWidthDp: Int,
            apiLevel: Int,
            supportsPinLauncherCard: Boolean = apiLevel >= 26,
            supportsJsPlugins: Boolean = false,
            supportsLiveUpdates: Boolean = apiLevel >= 36,
        ): DeviceCapabilities = DeviceCapabilities(
            os = PlatformOs.ANDROID,
            formFactor = if (smallestScreenWidthDp >= 600) FormFactor.TABLET else FormFactor.PHONE,
            apiLevel = apiLevel,
            supportsDexPlugins = true,
            supportsJsPlugins = supportsJsPlugins,
            supportsLiveUpdates = supportsLiveUpdates,
            supportsSystemDndWrite = apiLevel >= 23,
            supportsBatteryOptimizationSettings = apiLevel >= 23,
            supportsBackgroundAppUsageStats = apiLevel >= 21,
            supportsXiaoyiIntents = false,
            supportsNearLink = false,
            supportsDirectCalendarEdit = true,
            supportsMobileFitnessRun = true,
            supportsPinLauncherCard = supportsPinLauncherCard,
        )

        fun harmony(
            deviceType: String = "phone",
            shortSideDp: Int = 0,
            apiLevel: Int = 0,
            supportsNearLink: Boolean = false,
            supportsPinLauncherCard: Boolean = apiLevel >= 18,
            supportsLiveUpdates: Boolean = apiLevel >= 23,
            supportsXiaoyiIntents: Boolean = apiLevel >= 20,
            supportsDirectCalendarEdit: Boolean = apiLevel >= 26,
            supportsJsPlugins: Boolean = false,
        ): DeviceCapabilities {
            val formFactor = when (deviceType.trim().lowercase()) {
                "2in1", "pc", "desktop" -> FormFactor.DESKTOP
                "tablet" -> FormFactor.TABLET
                "foldable" -> if (shortSideDp >= 600) FormFactor.FOLDABLE else FormFactor.PHONE
                else -> if (shortSideDp >= 600) FormFactor.TABLET else FormFactor.PHONE
            }
            return DeviceCapabilities(
                os = PlatformOs.HARMONY,
                formFactor = formFactor,
                apiLevel = apiLevel,
                supportsDexPlugins = false,
                supportsJsPlugins = supportsJsPlugins,
                supportsLiveUpdates = supportsLiveUpdates,
                supportsSystemDndWrite = false,
                supportsBatteryOptimizationSettings = false,
                supportsBackgroundAppUsageStats = false,
                supportsXiaoyiIntents = supportsXiaoyiIntents,
                supportsNearLink = supportsNearLink,
                supportsDirectCalendarEdit = supportsDirectCalendarEdit,
                supportsMobileFitnessRun = formFactor != FormFactor.DESKTOP,
                supportsPinLauncherCard = supportsPinLauncherCard,
            )
        }

        fun ios(
            isPad: Boolean,
            majorVersion: Int = 0,
            supportsJsPlugins: Boolean = true,
        ): DeviceCapabilities = DeviceCapabilities(
            os = PlatformOs.IOS,
            formFactor = if (isPad) FormFactor.TABLET else FormFactor.PHONE,
            apiLevel = majorVersion,
            supportsDexPlugins = false,
            supportsJsPlugins = supportsJsPlugins,
            supportsLiveUpdates = majorVersion >= 16,
            supportsSystemDndWrite = false,
            supportsBatteryOptimizationSettings = false,
            supportsBackgroundAppUsageStats = false,
            supportsXiaoyiIntents = false,
            supportsNearLink = false,
            supportsDirectCalendarEdit = true,
            supportsMobileFitnessRun = false,
            supportsPinLauncherCard = false,
        )

        fun desktop(supportsJsPlugins: Boolean = false): DeviceCapabilities = DeviceCapabilities(
            os = PlatformOs.DESKTOP,
            formFactor = FormFactor.DESKTOP,
            apiLevel = 0,
            supportsDexPlugins = false,
            supportsJsPlugins = supportsJsPlugins,
            supportsLiveUpdates = false,
            supportsSystemDndWrite = false,
            supportsBatteryOptimizationSettings = false,
            supportsBackgroundAppUsageStats = false,
            supportsXiaoyiIntents = false,
            supportsNearLink = false,
            supportsDirectCalendarEdit = false,
            supportsMobileFitnessRun = false,
            supportsPinLauncherCard = false,
        )

        fun web(): DeviceCapabilities = DeviceCapabilities(
            os = PlatformOs.WEB,
            formFactor = FormFactor.DESKTOP,
            apiLevel = 0,
            supportsDexPlugins = false,
            supportsJsPlugins = false,
            supportsLiveUpdates = false,
            supportsSystemDndWrite = false,
            supportsBatteryOptimizationSettings = false,
            supportsBackgroundAppUsageStats = false,
            supportsXiaoyiIntents = false,
            supportsNearLink = false,
            supportsDirectCalendarEdit = false,
            supportsMobileFitnessRun = false,
            supportsPinLauncherCard = false,
        )
    }
}
