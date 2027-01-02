package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.plugin.DistributionChannel
import com.xjtu.toolbox.plugin.PluginCapabilityMatrix
import com.xjtu.toolbox.plugin.PluginHostEnvironment
import com.xjtu.toolbox.plugin.PluginInstallReview
import com.xjtu.toolbox.plugin.PluginJsChannelPolicy
import com.xjtu.toolbox.plugin.PluginManifest
import com.xjtu.toolbox.plugin.PluginPlatform
import com.xjtu.toolbox.plugin.PluginRecord
import com.xjtu.toolbox.plugin.SUPPORTED_JS_RUNTIME
import com.xjtu.toolbox.plugin.missingRequiredConsent
import com.xjtu.toolbox.plugin.requireCurrent
import com.xjtu.toolbox.util.AppJson
import kotlinx.serialization.Serializable

/**
 * Pure KMP capability, channel-gating, consent-persistence, and generation-lifecycle policy for
 * HarmonyOS JS plugins.
 *
 * Kept free of OHOS cinterop and Compose UI types so JVM unit tests exercise the exact same
 * authorization and lifecycle logic used by `PluginHost.ohos.kt`.
 */
@Serializable
internal data class PersistedHarmonyPluginConsent(
    val versionCode: Int,
    val granted: List<String> = emptyList(),
    val denied: List<String> = emptyList(),
    val updateSource: String = "",
)

internal object HarmonyPluginPolicy {
    const val CONSENT_STORE_NAME: String = "plugin_consent"
    const val CATALOG_STORE_NAME: String = "plugin_catalog_cache"
    const val SUBSCRIPTIONS_STORE_NAME: String = "plugin_subscriptions"
    const val REMINDER_SLOTS_STORE_NAME: String = "plugin_reminder_slots"
    const val REMINDER_SLOT_BASE: Int = 0x500000
    const val REMINDER_SLOT_COUNT: Int = 0x100000

    /**
     * Capabilities that do not yet have a HarmonyOS host delegate or ArkTS IPC channel.
     *
     * Mirrors `IOS_UNIMPLEMENTED_CAPABILITIES` so manifests fail closed instead of granting
     * dead capabilities at install time.
     */
    val UNIMPLEMENTED_CAPABILITIES: Set<String> = setOf(
        "cap.cas_site",
        "cap.file_pick",
        "cap.file_export",
        "cap.dialog_sheet",
        "cap.wifi_info",
        "cap.http_wifi_bind",
        "cap.clipboard",
        "cap.pdf_read",
        "cap.image_ops",
        "cap.self_todo",
        "cap.agent_handoff",
        "cap.home_shortcut",
        "cap.custom_schedule_draft",
        "cap.school_tool",
        "cap.user_profile",
        "cap.reader_extension",
        "cap.reader_page_grant",
        "cap.qr_scan_pick",
        "cap.offline_ocr",
        "cap.offline_speech",
        "cap.agent_tool",
        "cap.judge_read",
        "cap.campus_activity",
        "cap.dzpz_read",
        "cap.iclassface_read",
        "cap.ebook_shelf",
        "cap.community_read",
        "cap.bulletin_read",
        "cap.inbox_read",
    )

    fun channelPolicy(appGalleryChannel: Boolean): PluginJsChannelPolicy = PluginJsChannelPolicy(
        channel = if (appGalleryChannel) {
            DistributionChannel.APP_STORE_STRICT
        } else {
            DistributionChannel.OPEN_SOURCE_SIDELOAD
        },
        allowJsPlugins = !appGalleryChannel,
    )

    fun hostEnvironment(
        hostVersionCode: Int,
        appGalleryChannel: Boolean,
    ): PluginHostEnvironment = PluginHostEnvironment(
        platform = "harmonyos",
        supportedRuntimes = setOf("web", "web-ui", SUPPORTED_JS_RUNTIME),
        hostVersionCode = hostVersionCode,
        supportedCapabilities = PluginCapabilityMatrix.supportedIdsFor(PluginPlatform.HARMONYOS, hostVersionCode) -
            UNIMPLEMENTED_CAPABILITIES,
        jsEnabledByChannel = !appGalleryChannel,
        capabilityRuntimes = setOf(SUPPORTED_JS_RUNTIME),
    )

    fun consentKey(pluginId: String, versionCode: Int): String = "$pluginId:$versionCode"

    fun unsupportedManifestReason(
        env: PluginHostEnvironment,
        manifest: PluginManifest,
    ): String? {
        if (manifest.type == "dex") return "此版本需要 Android DEX 运行环境"
        if (manifest.isJs) {
            if (!env.jsEnabledByChannel) return "当前分发渠道不支持 JS 插件"
            if (manifest.jsRuntime != SUPPORTED_JS_RUNTIME) {
                return "JS 插件运行时版本 ${manifest.jsRuntime} 不支持"
            }
            val missing = env.missingCapabilities(manifest.jsRuntime, manifest.requiredCapabilities)
            return if (missing.isEmpty()) null else "当前平台不支持插件必需的能力：${missing.joinToString("、")}"
        }
        if (manifest.type !in env.supportedRuntimes) return "当前平台不支持该插件类型"
        val missing = env.missingCapabilities(manifest.type, manifest.requiredCapabilities)
        return if (missing.isEmpty()) null else "当前平台不支持插件必需的能力：${missing.joinToString("、")}"
    }

    fun acceptedGrants(
        env: PluginHostEnvironment,
        manifest: PluginManifest,
        granted: List<String>,
    ): List<String> {
        if (!manifest.isJs || manifest.jsRuntime != SUPPORTED_JS_RUNTIME) return emptyList()
        val missing = env.missingCapabilities(manifest.jsRuntime, granted).toSet()
        return granted.distinct().filterNot { it in missing }
    }

    fun requireConsent(manifest: PluginManifest, granted: List<String>, denied: List<String>) {
        val missing = manifest.missingRequiredConsent(granted, denied)
        require(missing.isEmpty()) { "缺少必需的插件能力授权：${missing.joinToString(", ")}" }
    }

    fun applyConsent(
        env: PluginHostEnvironment,
        record: PluginRecord,
        raw: String?,
    ): PluginRecord {
        val parsed = raw?.let {
            runCatching { AppJson.decodeFromString(PersistedHarmonyPluginConsent.serializer(), it) }.getOrNull()
        }?.takeIf { it.versionCode == record.versionCode }
        val granted = acceptedGrants(env, record.manifest, parsed?.granted ?: record.grantedCapabilities)
        val denied = (parsed?.denied ?: record.deniedCapabilities).distinct()
        val hasRequired = record.manifest.missingRequiredConsent(granted, denied).isEmpty()
        return record.copy(
            enabled = record.enabled && hasRequired,
            grantedCapabilities = granted,
            deniedCapabilities = denied,
            updateSource = parsed?.updateSource ?: record.updateSource,
        )
    }

    /**
     * Parses reminder JSON for `syncPluginReminder`.
     *
     * Future-deadline enforcement applies only to `next` reminders (`requireFuture = true`);
     * `completed` reminders normally carry elapsed deadlines and are accepted when positive.
     */
    fun parseReminderPayload(
        raw: String,
        nowMs: Long,
        requireFuture: Boolean,
    ): ParsedPluginReminder? {
        val obj = runCatching { AppJson.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject }.getOrNull()
            ?: return null
        val deadline = (obj["deadlineMs"] as? kotlinx.serialization.json.JsonPrimitive)?.let {
            it.content.toLongOrNull()
        } ?: (obj["endsAtMs"] as? kotlinx.serialization.json.JsonPrimitive)?.let {
            it.content.toLongOrNull()
        } ?: return null
        if (deadline <= 0L) return null
        if (requireFuture && deadline <= nowMs) return null
        val title = (obj["title"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        val text = (obj["text"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        return ParsedPluginReminder(deadline, title, text)
    }

    /**
     * Computes owners and reminder slots to retain during `reconcileInactive()`, keeping both
     * `PluginHostBindings` sessions and authorized enabled JS plugins intact across refreshes
     * and restarts.
     */
    fun retainedOwnersAndSlots(
        env: PluginHostEnvironment,
        bindingIds: Set<String>,
        bindingSlots: Set<Int>,
        installedRecords: List<PluginRecord>,
        reminderSlots: HarmonyPluginReminderSlots,
        consentRaw: (pluginId: String, versionCode: Int) -> String?,
    ): Pair<Set<String>, Set<Int>> {
        val jsIds = installedRecords.asSequence()
            .filter { record ->
                record.enabled &&
                    record.manifest.isJs &&
                    record.manifest.jsRuntime == SUPPORTED_JS_RUNTIME &&
                    unsupportedManifestReason(env, record.manifest) == null
            }
            .map { record -> applyConsent(env, record, consentRaw(record.id, record.versionCode)) }
            .filter { overlaid ->
                overlaid.enabled &&
                    overlaid.manifest.missingRequiredConsent(
                        overlaid.grantedCapabilities,
                        overlaid.deniedCapabilities,
                    ).isEmpty()
            }
            .map { it.id }
            .toSet()
        val retainedIds = bindingIds + jsIds
        val retainedSlots = bindingSlots + reminderSlots.activeSlotsFor(jsIds)
        return retainedIds to retainedSlots
    }

    /** Stages versioned consent durably before archive commit; cleans up staged entry on failure. */
    suspend fun commitWithConsent(
        env: PluginHostEnvironment,
        review: PluginInstallReview,
        installed: List<PluginRecord>,
        granted: List<String>,
        denied: List<String>,
        updateSource: String,
        writeDurably: (String, String?) -> Unit,
        commitArchive: suspend () -> Unit,
    ) {
        review.requireCurrent(installed)
        check(review.previousRecord?.versionCode != review.manifest.versionCode) {
            "请勿重复提交相同版本的授权"
        }
        val accepted = acceptedGrants(env, review.manifest, granted)
        val refused = denied.distinct().filterNot { it in accepted }
        requireConsent(review.manifest, accepted, refused)
        val consent = PersistedHarmonyPluginConsent(
            versionCode = review.manifest.versionCode,
            granted = accepted,
            denied = refused,
            updateSource = updateSource,
        )
        val key = consentKey(review.manifest.id, review.manifest.versionCode)
        writeDurably(key, AppJson.encodeToString(PersistedHarmonyPluginConsent.serializer(), consent))
        try {
            commitArchive()
        } catch (failure: Throwable) {
            runCatching { writeDurably(key, null) }
            throw failure
        }
    }
}

/** Persistent version-scoped consent store backed by a [KeyValueStore]. */
internal class HarmonyPluginConsentStore(private val store: KeyValueStore) {
    fun writeDurably(key: String, value: String?) {
        store.putStringDurably(key, value)
    }

    fun readRaw(pluginId: String, versionCode: Int): String? =
        store.getString(HarmonyPluginPolicy.consentKey(pluginId, versionCode)) ?: store.getString(pluginId)

    fun saveGrant(
        env: PluginHostEnvironment,
        manifest: PluginManifest,
        granted: List<String>,
        denied: List<String>,
        updateSource: String = "",
    ) {
        val accepted = HarmonyPluginPolicy.acceptedGrants(env, manifest, granted)
        val refused = denied.distinct().filterNot { it in accepted }
        HarmonyPluginPolicy.requireConsent(manifest, accepted, refused)
        val encoded = AppJson.encodeToString(
            PersistedHarmonyPluginConsent.serializer(),
            PersistedHarmonyPluginConsent(manifest.versionCode, accepted, refused, updateSource),
        )
        store.putStringDurably(HarmonyPluginPolicy.consentKey(manifest.id, manifest.versionCode), encoded)
    }

    fun revokePlugin(pluginId: String, versionCode: Int? = null) {
        val targets = store.keys().filter { key ->
            if (versionCode != null) key == HarmonyPluginPolicy.consentKey(pluginId, versionCode)
            else key == pluginId || key.startsWith("$pluginId:")
        }
        for (key in targets) {
            store.putStringDurably(key, null)
        }
    }
}

/**
 * Tracks per-plugin load epochs so retiring, disabling, uninstalling, or detaching permanently
 * invalidates any in-flight load token.
 */
internal class HarmonyPluginLifecycle {
    private val lock = Any()
    private val epochs = mutableMapOf<String, Long>()
    private val disabled = mutableSetOf<String>()
    private var disposed = false

    fun dispose() = synchronizedBlock(lock) {
        disposed = true
        epochs.clear()
        disabled.clear()
    }

    fun resetForAccountChange() = synchronizedBlock(lock) {
        val ids = (epochs.keys + disabled).toSet()
        for (id in ids) {
            epochs[id] = (epochs[id] ?: 0L) + 1L
        }
        // Keep disabled fences until explicitly re-validated against persisted store.
    }

    fun invalidate(id: String) = synchronizedBlock(lock) {
        disabled += id
        epochs[id] = (epochs[id] ?: 0L) + 1L
    }

    fun enable(id: String) = synchronizedBlock(lock) {
        disabled -= id
    }

    private fun activeEpochLocked(id: String): Long? =
        if (disposed || id in disabled) null else epochs.getOrPut(id) { 0L }

    fun activeEpoch(id: String): Long? = synchronizedBlock(lock) { activeEpochLocked(id) }

    fun registerIfCurrent(id: String, epoch: Long, register: () -> Unit): Boolean = synchronizedBlock(lock) {
        if (activeEpochLocked(id) != epoch) return@synchronizedBlock false
        register()
        true
    }
}

internal data class ParsedPluginReminder(
    val deadlineMs: Long,
    val title: String,
    val text: String,
)

/**
 * Persistent, collision-checked reminder slot allocator in `[0x500000, 0x5fffff]`, keyed by
 * plugin ID so colliding IDs never overwrite or cancel each other's reminders.
 */
internal class HarmonyPluginReminderSlots(private val store: KeyValueStore) {
    private val lock = Any()

    private fun readSlotLocked(pluginId: String): Int? =
        store.getString(pluginId)?.toIntOrNull()?.takeIf { isValidSlot(it) }

    private fun usedSlotsLocked(excludeId: String? = null): Set<Int> = buildSet {
        for (key in store.keys()) {
            if (key == excludeId) continue
            store.getString(key)?.toIntOrNull()?.takeIf { isValidSlot(it) }?.let(::add)
        }
    }

    private fun isValidSlot(slot: Int): Boolean =
        slot >= HarmonyPluginPolicy.REMINDER_SLOT_BASE &&
            slot < HarmonyPluginPolicy.REMINDER_SLOT_BASE + HarmonyPluginPolicy.REMINDER_SLOT_COUNT

    fun slotOf(pluginId: String): Int? = synchronizedBlock(lock) {
        readSlotLocked(pluginId)
    }

    fun allocate(pluginId: String): Int = synchronizedBlock(lock) {
        readSlotLocked(pluginId)?.let { return@synchronizedBlock it }
        val used = usedSlotsLocked(excludeId = pluginId)
        val base = HarmonyPluginPolicy.REMINDER_SLOT_BASE
        val count = HarmonyPluginPolicy.REMINDER_SLOT_COUNT
        val start = (pluginId.hashCode() and Int.MAX_VALUE) % count
        for (offset in 0 until count) {
            val candidate = base + ((start + offset) % count)
            if (candidate !in used) {
                store.putStringDurably(pluginId, candidate.toString())
                return@synchronizedBlock candidate
            }
        }
        error("没有可用的插件提醒槽位")
    }

    fun release(pluginId: String): Int? = synchronizedBlock(lock) {
        val existing = readSlotLocked(pluginId)
        if (store.contains(pluginId)) {
            store.putStringDurably(pluginId, null)
        }
        existing
    }

    fun activeSlotsFor(activeIds: Set<String>): Set<Int> = synchronizedBlock(lock) {
        activeIds.mapNotNull(::readSlotLocked).toSet()
    }
}

/**
 * Tracks the last account owner for which plugin runtime cleanup completed across unavailable
 * snapshots so vault-lock recovery retires plugins when switching to a different owner while
 * leaving same-owner recovery non-destructive.
 */
internal class HarmonyPluginOwnerTracker(
    private val retire: () -> Unit,
) {
    private val lock = Any()
    private var initialized = false
    private var lastCleanedOwner: String? = null

    fun onOwnerObserved(currentOwner: String?, isUnavailable: Boolean = false) {
        if (isUnavailable) return
        val shouldRetire = synchronizedBlock(lock) {
            if (!initialized) {
                initialized = true
                lastCleanedOwner = currentOwner
                false
            } else if (lastCleanedOwner != currentOwner) {
                lastCleanedOwner = currentOwner
                true
            } else {
                false
            }
        }
        if (shouldRetire) retire()
    }

    fun onExplicitOwnerChanged(currentOwner: String?) {
        synchronizedBlock(lock) {
            initialized = true
            lastCleanedOwner = currentOwner
        }
        retire()
    }
}
