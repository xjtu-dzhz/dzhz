package com.xjtu.toolbox.liveview

/**
 * Pure cross-platform policy for campus live activity surfaces (e.g. LiveView / Live Activities).
 *
 * Privacy invariant: snapshots carry only display titles, campus location, timing, and
 * run distance/duration — never student IDs, tokens, or account identifiers.
 */
object CampusLiveActivityPolicy {
    const val NEXT_CLASS_LEAD_MINUTES = 30
    const val CLASS_LIVE_VIEW_ID = 4101
    const val RUN_LIVE_VIEW_ID = 4102
    const val EVENT_SCHEDULE = "QUEUE"
    const val EVENT_SPORTS = "WORKOUT"

    sealed interface Snapshot {
        data object None : Snapshot

        data class NextClass(
            val courseName: String,
            val location: String,
            val startMinuteOfDay: Int,
            val endMinuteOfDay: Int,
            val remainingMinutes: Int,
            val inProgress: Boolean,
        ) : Snapshot

        data class SportsRun(
            val elapsedSeconds: Long,
            val distanceText: String,
            val paused: Boolean,
        ) : Snapshot
    }

    data class ClassCandidate(
        val courseName: String,
        val location: String,
        val startMinuteOfDay: Int,
        val endMinuteOfDay: Int,
    )

    data class Payload(
        val id: Int,
        val event: String,
        val sequence: Int,
        val title: String,
        val content: String,
        val capsuleText: String,
        val clickUri: String,
        val countdownEndMs: Long? = null,
        val paused: Boolean = false,
    )

    /**
     * Resolves what should appear on the live activity surface.
     * Active sports run always takes precedence over class countdown.
     */
    fun resolve(
        isDemoOrGuest: Boolean,
        nowMinuteOfDay: Int,
        classes: List<ClassCandidate>,
        activeRun: Snapshot.SportsRun? = null,
    ): Snapshot {
        if (isDemoOrGuest) return Snapshot.None
        if (activeRun != null && activeRun.elapsedSeconds >= 0L) return activeRun

        val active = classes
            .filter { it.courseName.isNotBlank() && it.endMinuteOfDay > it.startMinuteOfDay }
            .sortedBy { it.startMinuteOfDay }
            .firstOrNull { candidate ->
                nowMinuteOfDay in (candidate.startMinuteOfDay - NEXT_CLASS_LEAD_MINUTES) until candidate.endMinuteOfDay
            } ?: return Snapshot.None

        val inProgress = nowMinuteOfDay >= active.startMinuteOfDay
        val remaining = if (inProgress) {
            (active.endMinuteOfDay - nowMinuteOfDay).coerceAtLeast(0)
        } else {
            (active.startMinuteOfDay - nowMinuteOfDay).coerceAtLeast(0)
        }
        return Snapshot.NextClass(
            courseName = active.courseName.trim(),
            location = active.location.trim(),
            startMinuteOfDay = active.startMinuteOfDay,
            endMinuteOfDay = active.endMinuteOfDay,
            remainingMinutes = remaining,
            inProgress = inProgress,
        )
    }

    /** Deduplicates unchanged updates and assigns monotonically increasing sequence numbers. */
    class Sequencer {
        private var lastKey: String? = null
        private var lastId: Int? = null
        private var sequence: Int = 0

        sealed interface Update {
            data object NoChange : Update
            data class Stop(val id: Int) : Update
            data class Publish(val payload: Payload, val stopId: Int? = null) : Update
        }

        fun next(snapshot: Snapshot, nowEpochMs: Long = 0L): Update {
            val (nextId, key) = when (snapshot) {
                Snapshot.None -> null to null
                is Snapshot.NextClass -> CLASS_LIVE_VIEW_ID to
                    "c:${snapshot.courseName}|${snapshot.location}|${snapshot.startMinuteOfDay}|${snapshot.endMinuteOfDay}|${snapshot.remainingMinutes}|${snapshot.inProgress}"
                is Snapshot.SportsRun -> RUN_LIVE_VIEW_ID to
                    "r:${snapshot.elapsedSeconds / 5}|${snapshot.distanceText}|${snapshot.paused}"
            }
            if (key == lastKey) return Update.NoChange
            val previousId = lastId
            lastKey = key
            lastId = nextId
            if (snapshot is Snapshot.None) {
                return if (previousId != null) Update.Stop(previousId) else Update.NoChange
            }
            val nextSeq = ++sequence
            val payload = when (snapshot) {
                is Snapshot.NextClass -> {
                    val status = if (snapshot.inProgress) "上课中" else "${snapshot.remainingMinutes}分钟后上课"
                    val place = snapshot.location.ifBlank { "查看课表" }
                    val capsule = if (snapshot.inProgress) "上课中" else "${snapshot.remainingMinutes}分"
                    val countdownEnd = if (!snapshot.inProgress && nowEpochMs > 0L) {
                        nowEpochMs + snapshot.remainingMinutes * 60_000L
                    } else null
                    Payload(
                        id = CLASS_LIVE_VIEW_ID,
                        event = EVENT_SCHEDULE,
                        sequence = nextSeq,
                        title = snapshot.courseName.take(40),
                        content = "$status · $place".take(80),
                        capsuleText = capsule,
                        clickUri = "xjtu://schedule",
                        countdownEndMs = countdownEnd,
                    )
                }
                is Snapshot.SportsRun -> {
                    val stateLabel = if (snapshot.paused) "已暂停" else "跑步中"
                    val mins = snapshot.elapsedSeconds / 60
                    val secs = (snapshot.elapsedSeconds % 60).toString().padStart(2, '0')
                    val dist = snapshot.distanceText.ifBlank { "0.00 km" }
                    Payload(
                        id = RUN_LIVE_VIEW_ID,
                        event = EVENT_SPORTS,
                        sequence = nextSeq,
                        title = "校园乐跑 · $stateLabel",
                        content = "$dist · $mins:$secs",
                        capsuleText = "$mins:$secs",
                        clickUri = "xjtu://sports",
                        paused = snapshot.paused,
                    )
                }
                Snapshot.None -> error("unreachable")
            }
            val stopId = if (previousId != null && previousId != payload.id) previousId else null
            return Update.Publish(payload, stopId = stopId)
        }

        fun reset() {
            lastKey = null
            lastId = null
        }
    }
}
