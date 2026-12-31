package com.xjtu.toolbox.liveview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CampusLiveActivityPolicyTest {
    private val sampleClass = CampusLiveActivityPolicy.ClassCandidate(
        courseName = "计算机图形学",
        location = "教2楼-西403",
        startMinuteOfDay = 16 * 60 + 10,
        endMinuteOfDay = 18 * 60,
    )

    @Test
    fun hidesForGuestOrOutsideLeadWindow() {
        assertEquals(
            CampusLiveActivityPolicy.Snapshot.None,
            CampusLiveActivityPolicy.resolve(
                isDemoOrGuest = true,
                nowMinuteOfDay = 16 * 60,
                classes = listOf(sampleClass),
            ),
        )
        assertEquals(
            CampusLiveActivityPolicy.Snapshot.None,
            CampusLiveActivityPolicy.resolve(
                isDemoOrGuest = false,
                nowMinuteOfDay = 15 * 60,
                classes = listOf(sampleClass),
            ),
        )
        assertEquals(
            CampusLiveActivityPolicy.Snapshot.None,
            CampusLiveActivityPolicy.resolve(
                isDemoOrGuest = false,
                nowMinuteOfDay = 18 * 60,
                classes = listOf(sampleClass),
            ),
        )
    }

    @Test
    fun resolvesPreClassCountdownAndInProgressWindow() {
        val pre = assertIs<CampusLiveActivityPolicy.Snapshot.NextClass>(
            CampusLiveActivityPolicy.resolve(
                isDemoOrGuest = false,
                nowMinuteOfDay = 15 * 60 + 50,
                classes = listOf(sampleClass),
            ),
        )
        assertEquals(20, pre.remainingMinutes)
        assertEquals(false, pre.inProgress)

        val during = assertIs<CampusLiveActivityPolicy.Snapshot.NextClass>(
            CampusLiveActivityPolicy.resolve(
                isDemoOrGuest = false,
                nowMinuteOfDay = 16 * 60 + 20,
                classes = listOf(sampleClass),
            ),
        )
        assertEquals(100, during.remainingMinutes)
        assertEquals(true, during.inProgress)
    }

    @Test
    fun activeSportsRunOverridesClassCountdownAndSequencerDeduplicates() {
        val run = CampusLiveActivityPolicy.Snapshot.SportsRun(
            elapsedSeconds = 122L,
            distanceText = "0.42 km",
            paused = false,
        )
        assertEquals(
            run,
            CampusLiveActivityPolicy.resolve(
                isDemoOrGuest = false,
                nowMinuteOfDay = 16 * 60,
                classes = listOf(sampleClass),
                activeRun = run,
            ),
        )

        val seq = CampusLiveActivityPolicy.Sequencer()
        val first = assertIs<CampusLiveActivityPolicy.Sequencer.Update.Publish>(
            seq.next(
                CampusLiveActivityPolicy.Snapshot.NextClass("计算机图形学", "教2楼", 970, 1080, 15, false),
                nowEpochMs = 1_000_000L,
            ),
        )
        assertEquals(1, first.payload.sequence)
        assertNull(first.stopId)
        assertEquals("xjtu://schedule", first.payload.clickUri)

        // Same snapshot deduplicates.
        assertEquals(
            CampusLiveActivityPolicy.Sequencer.Update.NoChange,
            seq.next(
                CampusLiveActivityPolicy.Snapshot.NextClass("计算机图形学", "教2楼", 970, 1080, 15, false),
                nowEpochMs = 1_001_000L,
            ),
        )

        // Switching to SportsRun stops the previous class live view ID and bumps sequence.
        val second = assertIs<CampusLiveActivityPolicy.Sequencer.Update.Publish>(seq.next(run))
        assertEquals(2, second.payload.sequence)
        assertEquals(CampusLiveActivityPolicy.CLASS_LIVE_VIEW_ID, second.stopId)
        assertEquals(CampusLiveActivityPolicy.RUN_LIVE_VIEW_ID, second.payload.id)
        assertEquals("xjtu://sports", second.payload.clickUri)

        // Stopping emits Stop for the active run ID.
        val stop = assertIs<CampusLiveActivityPolicy.Sequencer.Update.Stop>(
            seq.next(CampusLiveActivityPolicy.Snapshot.None),
        )
        assertEquals(CampusLiveActivityPolicy.RUN_LIVE_VIEW_ID, stop.id)
        assertTrue(seq.next(CampusLiveActivityPolicy.Snapshot.None) is CampusLiveActivityPolicy.Sequencer.Update.NoChange)
    }
}
