package com.xjtu.toolbox.growth

import org.junit.Assert.assertEquals
import org.junit.Test

class GrowthPlaybackProgressTest {
    @Test fun delayedFirstSampleStillRecordsContinuousPlayback() {
        val progress = GrowthPlaybackProgress(0.0, 120.0)
        progress.resume(0, 100)
        assertEquals(1.5, progress.sample(1500, 1600, true), 0.001)
        assertEquals(2.0, progress.sample(2000, 2100, true), 0.001)
    }

    @Test fun pauseSettlesFinalFractionAndDoesNotCountPausedTime() {
        val progress = GrowthPlaybackProgress(20.0, 120.0)
        progress.resume(20000, 100)
        assertEquals(20.4, progress.sample(20400, 500, false), 0.001)
        assertEquals(20.4, progress.sample(20400, 5000, false), 0.001)
        progress.resume(20400, 5000)
        assertEquals(20.9, progress.sample(20900, 5500, true), 0.001)
    }

    @Test fun seekDoesNotAwardUnwatchedContentAndReturningToFrontierRecovers() {
        val progress = GrowthPlaybackProgress(5.0, 120.0)
        progress.resume(5000, 0)
        progress.discontinuity(5400, 60000, 400, true)
        assertEquals(5.4, progress.sample(60500, 900, true), 0.001)
        progress.discontinuity(60500, 5400, 900, true)
        assertEquals(5.9, progress.sample(5900, 1400, true), 0.001)
    }

    @Test fun abnormalSpeedDoesNotCountAsNormalPlayback() {
        val progress = GrowthPlaybackProgress(0.0, 120.0)
        progress.resume(0, 0)
        assertEquals(0.0, progress.sample(5000, 500, true), 0.001)
    }
}
