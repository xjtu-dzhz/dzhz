package com.xjtu.toolbox.archive.remote

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoSyncDueTest {
    private val now = 1_000_000_000L
    private val minute = 60_000L
    private fun state(interval: Int, last: Long) = AutoSyncState().let {
        it.copy(options = it.options.copy(enabled = true, intervalMinutes = interval), lastAtMs = last)
    }

    @Test
    fun onlyOnOpenStillSyncsButNotOnEverySwitch() {
        assertTrue(state(0, 0L).isDueOnOpen(now))
        assertFalse(state(0, now - 5 * minute).isDueOnOpen(now))
        assertTrue(state(0, now - 11 * minute).isDueOnOpen(now))
        assertTrue(state(0, now + 60 * minute).isDueOnOpen(now), "手机时间往回拨过")
    }

    @Test
    fun offPausedOrBackingOffDoesNotSync() {
        val due = state(0, 0L)
        assertFalse(due.copy(options = due.options.copy(enabled = false)).isDueOnOpen(now))
        assertFalse(due.copy(pausedAuth = true).isDueOnOpen(now))
        assertFalse(due.copy(nextRetryAtMs = now + 1).isDueOnOpen(now))
    }
}
