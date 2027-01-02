package com.xjtu.toolbox.game

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HarmonyGameAudioPolicyTest {
    @Test
    fun lobbyPreloadEnablesPlaybackAndTracksNestedPages() {
        val policy = HarmonyGameAudioPolicy()
        assertFalse(policy.canPlay)
        assertEquals(0, policy.pageCount)

        // Entering the Games lobby enables GameSound.prepare().
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.acquirePage())
        assertTrue(policy.canPlay)
        assertEquals(1, policy.pageCount)

        // Pushing a concrete game route keeps the bank warm.
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.acquirePage())
        assertTrue(policy.canPlay)
        assertEquals(2, policy.pageCount)

        // Returning to the lobby drops the count to 1 without releasing the bank.
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.releasePage())
        assertTrue(policy.canPlay)
        assertEquals(1, policy.pageCount)

        // Leaving the lobby releases the bank and cancels all streams.
        assertEquals(HarmonyGameAudioPolicy.Action.RELEASE_ALL, policy.releasePage())
        assertFalse(policy.canPlay)
        assertEquals(0, policy.pageCount)

        // Extra releases are no-ops.
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.releasePage())
        assertEquals(0, policy.pageCount)
    }

    @Test
    fun backgroundCancelsStreamsWithoutReleasingPageAndForegroundResumes() {
        val policy = HarmonyGameAudioPolicy()
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.acquirePage())
        assertTrue(policy.canPlay)

        // Backgrounding while inside a game cancels active streams but keeps the page lease.
        assertEquals(HarmonyGameAudioPolicy.Action.CANCEL_STREAMS, policy.setForeground(false))
        assertTrue(policy.canPrepare)
        assertFalse(policy.canPlay)
        assertFalse(policy.isForeground)
        assertEquals(1, policy.pageCount)

        // Duplicate background transitions are no-ops.
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.setForeground(false))

        // Returning to foreground restores eligibility immediately.
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.setForeground(true))
        assertTrue(policy.canPlay)
        assertTrue(policy.isForeground)
        assertEquals(1, policy.pageCount)
    }

    @Test
    fun backgroundOutsideGamesDoesNotCancelAndDetachResetsEverything() {
        val policy = HarmonyGameAudioPolicy()
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.setForeground(false))
        assertFalse(policy.canPrepare)
        assertFalse(policy.canPlay)
        // Holding a page lease during a push transition allows preload before RESUMED.
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.acquirePage())
        assertTrue(policy.canPrepare)
        assertFalse(policy.canPlay)
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.setForeground(true))
        assertTrue(policy.canPrepare)
        assertTrue(policy.canPlay)

        assertEquals(HarmonyGameAudioPolicy.Action.RELEASE_ALL, policy.detach())
        assertFalse(policy.canPrepare)
        assertFalse(policy.canPlay)
        assertFalse(policy.isForeground)
        assertEquals(0, policy.pageCount)

        // After detach, a new controller lease needs foreground restored before playback resumes.
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.acquirePage())
        assertTrue(policy.canPrepare)
        assertFalse(policy.canPlay)
        assertEquals(HarmonyGameAudioPolicy.Action.NONE, policy.setForeground(true))
        assertTrue(policy.canPlay)
    }
}
