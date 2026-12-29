package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.platform.synchronizedBlock

/** Aggregated screen UX state across active foreground plugin leases (`cap.screen_ux`). */
data class ScreenUxState(
    val keepScreenOn: Boolean = false,
    val brightness: Float? = null,
    val sensitiveContent: Boolean = false,
)

/**
 * Tracks per-page-session foreground leases for `cap.screen_ux`.
 *
 * Aggregate rules:
 * - `keepScreenOn`: true if any active lease requests it.
 * - `brightness`: most recently updated non-null brightness clamped to `0.05f..1.0f`.
 * - `sensitiveContent`: true if any active lease requests it.
 */
class PluginScreenUxLeases(
    private val onStateChanged: (ScreenUxState) -> Unit = {},
) {
    private data class LeaseKey(val pluginId: String, val sessionId: String)

    private data class Lease(
        val keepScreenOn: Boolean,
        val brightness: Float?,
        val sensitiveContent: Boolean,
    )

    private val lock = Any()
    private val leases = LinkedHashMap<LeaseKey, Lease>()
    private var lastEmittedState = ScreenUxState()

    fun acquireOrUpdate(
        pluginId: String,
        sessionId: String,
        keepScreenOn: Boolean? = null,
        brightness: Float? = null,
        sensitiveContent: Boolean? = null,
    ): ScreenUxState {
        require(PLUGIN_ID_PATTERN.matches(pluginId)) { "Invalid pluginId: $pluginId" }
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
        val clampedBrightness = brightness?.let {
            require(!it.isNaN()) { "brightness must not be NaN" }
            it.coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
        }
        return synchronizedBlock(lock) {
            val key = LeaseKey(pluginId, sessionId)
            val existing = leases.remove(key)
            leases[key] = Lease(
                keepScreenOn = keepScreenOn ?: existing?.keepScreenOn ?: false,
                brightness = clampedBrightness ?: existing?.brightness,
                sensitiveContent = sensitiveContent ?: existing?.sensitiveContent ?: false,
            )
            emitIfChangedLocked()
        }
    }

    fun releaseSession(pluginId: String, sessionId: String): ScreenUxState {
        require(PLUGIN_ID_PATTERN.matches(pluginId)) { "Invalid pluginId: $pluginId" }
        return synchronizedBlock(lock) {
            leases.remove(LeaseKey(pluginId, sessionId))
            emitIfChangedLocked()
        }
    }

    fun releasePlugin(pluginId: String): ScreenUxState {
        require(PLUGIN_ID_PATTERN.matches(pluginId)) { "Invalid pluginId: $pluginId" }
        return synchronizedBlock(lock) {
            val iterator = leases.entries.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().key.pluginId == pluginId) iterator.remove()
            }
            emitIfChangedLocked()
        }
    }

    fun currentState(): ScreenUxState = synchronizedBlock(lock) {
        aggregateLocked()
    }

    private fun aggregateLocked(): ScreenUxState = ScreenUxState(
        keepScreenOn = leases.values.any { it.keepScreenOn },
        brightness = leases.values.lastOrNull { it.brightness != null }?.brightness,
        sensitiveContent = leases.values.any { it.sensitiveContent },
    )

    private fun emitIfChangedLocked(): ScreenUxState {
        val next = aggregateLocked()
        if (next != lastEmittedState) {
            lastEmittedState = next
            onStateChanged(next)
        }
        return next
    }

    companion object {
        const val MIN_BRIGHTNESS: Float = 0.05f
        const val MAX_BRIGHTNESS: Float = 1.0f
    }
}
