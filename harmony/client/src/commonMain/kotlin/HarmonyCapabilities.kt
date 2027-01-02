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

internal fun harmonyArchiveFormFactor(
    capabilities: DeviceCapabilities,
    shortSideDp: Int,
): DeviceFormFactor = when (capabilities.formFactor) {
    FormFactor.DESKTOP -> DeviceFormFactor.DESKTOP_WEB
    FormFactor.TABLET -> DeviceFormFactor.TABLET_WIDE
    FormFactor.FOLDABLE, FormFactor.PHONE ->
        if (shortSideDp >= 600) DeviceFormFactor.TABLET_WIDE else DeviceFormFactor.MOBILE_COMPACT
}
