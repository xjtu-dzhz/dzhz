package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.platform.DeviceCapabilities
import com.xjtu.toolbox.platform.FormFactor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

internal data class HarmonyDeviceSnapshot(
    val apiLevel: Int = 0,
    val deviceType: String = "phone",
    val supportsNearLink: Boolean = false,
    val supportsPinLauncherCard: Boolean = false,
    val supportsLiveUpdates: Boolean = false,
    val supportsXiaoyiIntents: Boolean = false,
    val supportsDirectCalendarEdit: Boolean = false,
)

private val capabilitiesJson = Json { ignoreUnknownKeys = true }

internal fun parseHarmonyCapabilitiesJson(raw: String): HarmonyDeviceSnapshot {
    if (raw.isBlank()) return HarmonyDeviceSnapshot()
    val obj = runCatching { capabilitiesJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: return HarmonyDeviceSnapshot()

    fun intField(key: String, default: Int = 0): Int {
        val primitive = obj[key] as? JsonPrimitive ?: return default
        if (primitive.isString) return default
        return primitive.intOrNull?.takeIf { it >= 0 } ?: default
    }

    fun boolField(key: String, default: Boolean = false): Boolean {
        val primitive = obj[key] as? JsonPrimitive ?: return default
        if (primitive.isString) return default
        return primitive.booleanOrNull ?: default
    }

    fun stringField(key: String, default: String): String {
        val primitive = obj[key] as? JsonPrimitive ?: return default
        if (!primitive.isString) return default
        return primitive.contentOrNull?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: default
    }

    val apiLevel = intField("apiLevel")
    return HarmonyDeviceSnapshot(
        apiLevel = apiLevel,
        deviceType = stringField("deviceType", "phone"),
        supportsNearLink = boolField("supportsNearLink"),
        supportsPinLauncherCard = boolField("supportsPinLauncherCard", default = apiLevel >= 18),
        supportsLiveUpdates = boolField("supportsLiveUpdates", default = apiLevel >= 23),
        supportsXiaoyiIntents = boolField("supportsXiaoyiIntents", default = apiLevel >= 20),
        supportsDirectCalendarEdit = boolField("supportsDirectCalendarEdit", default = apiLevel >= 26),
    )
}

internal fun HarmonyDeviceSnapshot.toDeviceCapabilities(shortSideDp: Int): DeviceCapabilities =
    DeviceCapabilities.harmony(
        deviceType = deviceType,
        shortSideDp = shortSideDp,
        apiLevel = apiLevel,
        supportsNearLink = supportsNearLink,
        supportsPinLauncherCard = supportsPinLauncherCard,
        supportsLiveUpdates = supportsLiveUpdates,
        supportsXiaoyiIntents = supportsXiaoyiIntents,
        supportsDirectCalendarEdit = supportsDirectCalendarEdit,
    )

internal const val DEVICE_FORM_FACTOR_FILE = "device_form_factor"

internal fun harmonyArchiveFormFactor(capabilities: DeviceCapabilities): DeviceFormFactor =
    when (capabilities.formFactor) {
        FormFactor.DESKTOP -> DeviceFormFactor.DESKTOP_WEB
        FormFactor.TABLET, FormFactor.FOLDABLE -> DeviceFormFactor.TABLET_WIDE
        FormFactor.PHONE -> DeviceFormFactor.MOBILE_COMPACT
    }

internal fun harmonyFormFactorNeedsShortSide(deviceType: String): Boolean {
    val normalized = deviceType.trim().lowercase()
    return normalized != "2in1" && normalized != "pc" && normalized != "desktop" && normalized != "tablet"
}

/**
 * Returns the archive form factor to persist once unambiguous.
 * Phone/foldable devices wait for a positive `shortSideDp` so startup never clobbers a persisted `tablet-wide` slot.
 */
internal fun harmonyFormFactorToPersist(
    snapshot: HarmonyDeviceSnapshot,
    shortSideDp: Int,
): DeviceFormFactor? {
    if (harmonyFormFactorNeedsShortSide(snapshot.deviceType) && shortSideDp <= 0) return null
    return harmonyArchiveFormFactor(snapshot.toDeviceCapabilities(shortSideDp))
}

/**
 * Resolves the sync form factor for foreground and separate-process background workers.
 * Returns null when neither an unambiguous live snapshot nor a persisted slot is known yet so callers can defer profile sync.
 */
internal fun resolveHarmonySyncFormFactor(
    liveReceived: Boolean,
    liveSnapshot: HarmonyDeviceSnapshot,
    shortSideDp: Int,
    persistedSlotId: String?,
): DeviceFormFactor? {
    if (liveReceived) {
        val resolved = harmonyFormFactorToPersist(liveSnapshot, shortSideDp)
        if (resolved != null) return resolved
    }
    return persistedSlotId?.trim()?.takeIf { it.isNotEmpty() }?.let { slot ->
        DeviceFormFactor.entries.firstOrNull { it.slotId == slot }
    }
}
