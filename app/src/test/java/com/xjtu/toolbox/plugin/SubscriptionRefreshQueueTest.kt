package com.xjtu.toolbox.plugin

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SubscriptionRefreshQueueTest {
    @Test(timeout = 5_000)
    fun channelChangesWaitForTheCurrentRefreshWhileManualDuplicatesAreIgnored() = runBlocking {
        val queue = SubscriptionRefreshQueue(this)
        val finish = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val active = queue.submit {
            finish.await()
            events += "old"
        }
        val beta = queue.submit(afterBetaChange = true) { events += "beta" }
        val manual = queue.submit { events += "duplicate" }
        val stable = queue.submit(afterBetaChange = true) { events += "stable" }

        assertEquals(emptyList<String>(), events)
        finish.complete(Unit)
        joinAll(active, beta, manual, stable)
        assertEquals(listOf("old", "beta", "stable"), events)
    }

    @Test(timeout = 5_000)
    fun cancellingTheActiveRefreshAllowsThePendingChannelRefreshToRun() = runBlocking {
        val queue = SubscriptionRefreshQueue(this)
        val active = queue.submit { awaitCancellation() }
        var refreshed = 0
        val pending = queue.submit(afterBetaChange = true) { refreshed++ }

        active.cancelAndJoin()
        pending.join()
        assertEquals(1, refreshed)
    }
}
