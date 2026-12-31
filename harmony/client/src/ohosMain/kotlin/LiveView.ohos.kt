package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.liveview.CampusLiveActivityPolicy
import com.xjtu.toolbox.platform.synchronizedBlock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Thin HarmonyOS host binder for `@kit.LiveViewKit`.
 * All eligibility, priority, deduplication, and sequence rules stay in [CampusLiveActivityPolicy].
 */
internal object HarmonyLiveView {
    private val lock = Any()
    private val sequencer = CampusLiveActivityPolicy.Sequencer()

    suspend fun sync(snapshot: CampusLiveActivityPolicy.Snapshot, nowEpochMs: Long = 0L): String {
        val update = synchronizedBlock(lock) { sequencer.next(snapshot, nowEpochMs) }
        return when (update) {
            CampusLiveActivityPolicy.Sequencer.Update.NoChange -> "noop"
            is CampusLiveActivityPolicy.Sequencer.Update.Stop -> {
                runCatching { Host.call("liveViewStop", update.id.toString()) }.getOrDefault("unavailable")
            }
            is CampusLiveActivityPolicy.Sequencer.Update.Publish -> {
                update.stopId?.let { oldId ->
                    runCatching { Host.call("liveViewStop", oldId.toString()) }
                }
                val payload = update.payload
                val json = buildJsonObject {
                    put("id", payload.id)
                    put("event", payload.event)
                    put("sequence", payload.sequence)
                    put("title", payload.title)
                    put("content", payload.content)
                    put("capsuleText", payload.capsuleText)
                    put("clickUri", payload.clickUri)
                    payload.countdownEndMs?.let { put("countdownEndMs", it) }
                    put("paused", payload.paused)
                }.toString()
                runCatching { Host.call("liveViewSync", "", json) }.getOrDefault("unavailable")
            }
        }
    }

    suspend fun clear() {
        synchronizedBlock(lock) { sequencer.reset() }
        runCatching { Host.call("liveViewStop", CampusLiveActivityPolicy.CLASS_LIVE_VIEW_ID.toString()) }
        runCatching { Host.call("liveViewStop", CampusLiveActivityPolicy.RUN_LIVE_VIEW_ID.toString()) }
    }
}
