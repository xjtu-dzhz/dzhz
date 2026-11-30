package com.xjtu.toolbox.notification

import android.content.Context

/** [ReminderState]（共享的开关与去重游标）的 Android 入口：存储文件与键名都在那边，这里只转发。 */
internal object ReminderStore {
    const val DEFAULT_ENABLED = false

    private val state by lazy { ReminderState() }

    fun isEnabled(@Suppress("UNUSED_PARAMETER") context: Context, kind: ReminderKind): Boolean = state.isEnabled(kind)

    fun setEnabled(@Suppress("UNUSED_PARAMETER") context: Context, kind: ReminderKind, value: Boolean) = state.setEnabled(kind, value)

    fun isBaselined(@Suppress("UNUSED_PARAMETER") context: Context, kind: ReminderKind): Boolean = state.isBaselined(kind)

    fun setBaselined(@Suppress("UNUSED_PARAMETER") context: Context, kind: ReminderKind) = state.setBaselined(kind)

    fun hasSeen(@Suppress("UNUSED_PARAMETER") context: Context, kind: ReminderKind, id: String): Boolean = state.hasSeen(kind, id)

    fun markSeen(@Suppress("UNUSED_PARAMETER") context: Context, kind: ReminderKind, ids: Collection<String>) = state.markSeen(kind, ids)

    fun forget(@Suppress("UNUSED_PARAMETER") context: Context, kind: ReminderKind, ids: Collection<String>) = state.forget(kind, ids)

    fun seen(@Suppress("UNUSED_PARAMETER") context: Context, kind: ReminderKind): List<String> = state.seen(kind)
}
