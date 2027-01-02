package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.schedule.CalendarSyncBatchPlan
import com.xjtu.toolbox.schedule.CalendarSyncChange
import com.xjtu.toolbox.schedule.CalendarSyncDestination
import com.xjtu.toolbox.schedule.CalendarSyncFields
import com.xjtu.toolbox.schedule.CalendarSyncKey
import com.xjtu.toolbox.schedule.CalendarSyncRemoval

/**
 * HarmonyOS system calendar write guardrails for #1199 / #1617.
 *
 * Allows verified app-owned local calendar writes for both `self-created` and `timetable`
 * sources as well as owned removals whose previous snapshots and IDs are confirmed.
 * Rejects non-app-owned targets, mixed account/term/source scopes, duplicate keys,
 * non-positive IDs, and empty/invalid previous snapshots before touching CalendarKit.
 */
internal object HarmonyTermCalendarPolicy {
    const val UNSUPPORTED_DESTINATION_MESSAGE =
        "鸿蒙端仅支持写入本应用专属日历，请切换目标日历或改用 ICS 导出"
    const val INVALID_SCOPE_MESSAGE =
        "日历同步范围不一致，请重新预览"
    const val INVALID_PREVIOUS_SNAPSHOT_MESSAGE =
        "待更新或清理的日历记录缺少有效快照，请重新预览"
    const val DUPLICATE_KEYS_MESSAGE =
        "日历同步计划存在重复记录，请重新预览"
    const val UNSUPPORTED_RECURRENCE_MESSAGE =
        "鸿蒙端暂不支持重复规则日程直写，请改用单次课程同步或 ICS 导出"

    private fun isSupportedSource(source: String): Boolean =
        source == CalendarSyncKey.SOURCE || source == CalendarSyncKey.TIMETABLE

    private fun isValidDestination(destination: CalendarSyncDestination?, requireId: Boolean): Boolean {
        if (destination == null || !destination.isAppOwned) return false
        val id = destination.calendarId
        return if (requireId) id != null && id > 0L else id == null || id > 0L
    }

    private fun isValidSnapshotFields(fields: CalendarSyncFields?): Boolean =
        fields != null && fields.title.isNotBlank() && fields.startMs < fields.endMs

    /** Returns a user-facing error when any change violates HarmonyOS ownership or scope checks. */
    fun rejectUnsupportedChanges(changes: List<CalendarSyncChange>): String? {
        if (changes.isEmpty()) return null
        val sample = changes.first().key
        val sampleDestination = changes.first().destination
        if (!isValidDestination(sampleDestination, requireId = false)) return UNSUPPORTED_DESTINATION_MESSAGE
        val seenKeys = HashSet<CalendarSyncKey>(changes.size)
        for (change in changes) {
            if (!isSupportedSource(change.key.source)) return INVALID_SCOPE_MESSAGE
            if (change.key.accountNamespace != sample.accountNamespace ||
                change.key.term != sample.term ||
                change.key.source != sample.source
            ) return INVALID_SCOPE_MESSAGE
            if (!seenKeys.add(change.key)) return DUPLICATE_KEYS_MESSAGE
            if (change.destination != sampleDestination) return UNSUPPORTED_DESTINATION_MESSAGE
            if (change.fields.recurrence != null) return UNSUPPORTED_RECURRENCE_MESSAGE
            val previous = change.previous
            if (previous != null) {
                if (previous.eventId <= 0L || !isValidSnapshotFields(previous.fields)) {
                    return INVALID_PREVIOUS_SNAPSHOT_MESSAGE
                }
                if (previous.fields.recurrence != null) return UNSUPPORTED_RECURRENCE_MESSAGE
                if (!isValidDestination(change.destination, requireId = true)) {
                    return UNSUPPORTED_DESTINATION_MESSAGE
                }
            }
        }
        return null
    }

    /** Validates both changes and owned removals in a full-term batch plan before touching CalendarKit. */
    fun rejectUnsupportedPlan(plan: CalendarSyncBatchPlan): String? {
        if (!plan.hasMutations) return null
        if (!isValidDestination(plan.destination, requireId = plan.removals.isNotEmpty())) {
            return UNSUPPORTED_DESTINATION_MESSAGE
        }
        val sampleKey = plan.changes.firstOrNull()?.key ?: plan.removals.first().key
        if (!isSupportedSource(sampleKey.source)) return INVALID_SCOPE_MESSAGE

        val seenKeys = HashSet<CalendarSyncKey>(plan.changes.size + plan.removals.size)
        for (change in plan.changes) {
            if (change.destination != null && change.destination != plan.destination) {
                return UNSUPPORTED_DESTINATION_MESSAGE
            }
            if (!isSupportedSource(change.key.source) ||
                change.key.accountNamespace != sampleKey.accountNamespace ||
                change.key.term != sampleKey.term ||
                change.key.source != sampleKey.source
            ) return INVALID_SCOPE_MESSAGE
            if (!seenKeys.add(change.key)) return DUPLICATE_KEYS_MESSAGE
            if (change.fields.recurrence != null) return UNSUPPORTED_RECURRENCE_MESSAGE
            val previous = change.previous
            if (previous != null) {
                if (previous.eventId <= 0L || !isValidSnapshotFields(previous.fields)) {
                    return INVALID_PREVIOUS_SNAPSHOT_MESSAGE
                }
                if (previous.fields.recurrence != null) return UNSUPPORTED_RECURRENCE_MESSAGE
                if (!isValidDestination(plan.destination, requireId = true)) {
                    return UNSUPPORTED_DESTINATION_MESSAGE
                }
            }
        }
        for (removal: CalendarSyncRemoval in plan.removals) {
            if (removal.destination != plan.destination) return UNSUPPORTED_DESTINATION_MESSAGE
            if (!isSupportedSource(removal.key.source) ||
                removal.key.accountNamespace != sampleKey.accountNamespace ||
                removal.key.term != sampleKey.term ||
                removal.key.source != sampleKey.source
            ) return INVALID_SCOPE_MESSAGE
            if (!seenKeys.add(removal.key)) return DUPLICATE_KEYS_MESSAGE
            if (removal.previous.eventId <= 0L || !isValidSnapshotFields(removal.previous.fields)) {
                return INVALID_PREVIOUS_SNAPSHOT_MESSAGE
            }
            if (removal.previous.fields.recurrence != null) return UNSUPPORTED_RECURRENCE_MESSAGE
        }
        return null
    }

    /** Returns the positive calendar ID when the destination is already confirmed. */
    fun confirmedCalendarId(change: CalendarSyncChange): Long? =
        change.destination?.takeIf { it.isAppOwned }?.calendarId?.takeIf { it > 0L }
}
