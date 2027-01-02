package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.archive.StoreValue
import com.xjtu.toolbox.archive.inferStoreValue
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.ProcessSnapshotStore
import com.xjtu.toolbox.platform.keyValueStore
import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HarmonySyncGuardsTest {
    @Test fun hiddenWriteTimesAndValuesComeFromOneFreshSnapshot() {
        var locked = false
        var snapshots = 0
        val backing = keyValueStore("syntheticSyncSnapshot")
        val store = object : ProcessSnapshotStore, KeyValueStore by backing {
            override fun <T> withFreshSnapshot(block: () -> T): T {
                check(!locked)
                snapshots++
                locked = true
                return try { block() } finally { locked = false }
            }

            override fun keys(): Set<String> {
                check(locked)
                return setOf("code", "theme", "unknown", "removed#written_at")
            }

            override fun getString(key: String): String? {
                check(locked)
                return when (key) {
                    "code" -> "007"
                    "code#written_at" -> "1770000000000"
                    "theme" -> "true"
                    "theme#written_at" -> "bad"
                    "unknown" -> "3.10"
                    "unknown#written_at" -> null
                    else -> error("unexpected key $key")
                }
            }
        }
        val snapshot = store.syncSnapshot { _, value -> inferStoreValue(value) }
        assertEquals(1, snapshots)
        assertEquals(mapOf(
            "code" to StoreValue.S("007"), "code#written_at" to StoreValue.L(1770000000000L),
            "theme" to StoreValue.B(true), "unknown" to StoreValue.S("3.10"),
        ), snapshot)
    }

    @Test fun eitherPlanCanBeChosenOnceAndOnlyInTheOriginalAccount() {
        val previews = SyncRestorePreviews<List<Int>, String>()
        val zip = byteArrayOf(1)
        val merge = listOf(1)
        val mirror = listOf(2)
        val token = previews.begin(zip, 10)
        previews.remember("MERGE", token, 10, merge, "original")
        previews.remember("MIRROR", previews.begin(zip, 10), 10, mirror, "mirror")
        assertFailsWith<CancellationException> { previews.take(listOf(1), 10) }
        assertEquals("original", previews.take(merge, 10))
        assertFailsWith<CancellationException> { previews.take(mirror, 10) }
        previews.remember("MERGE", previews.begin(zip, 10), 10, merge, "new")
        assertFailsWith<CancellationException> { previews.take(merge, 11) }
        assertFailsWith<CancellationException> { previews.begin(zip, 11) }
    }

    @Test fun discardAndNewDownloadInvalidateInFlightPlans() {
        val previews = SyncRestorePreviews<Any, Any>()
        val stale = previews.begin(byteArrayOf(1), 2)
        val current = previews.begin(byteArrayOf(2), 2)
        assertFailsWith<CancellationException> { previews.remember("MERGE", stale, 2, Any(), Any()) }
        assertFailsWith<CancellationException> { previews.remember("MERGE", current, 3, Any(), Any()) }
        previews.clear()
        assertFailsWith<CancellationException> { previews.remember("MERGE", current, 2, Any(), Any()) }
    }

    @Test fun accountSwitchCancellationCannotBecomeAnOrdinaryStorageFailure() {
        val switched = CancellationException("switched")
        val thrown = assertFailsWith<CancellationException> { attemptUnlessCancelled<Unit> { throw switched } }
        assertSame(switched, thrown)
        assertTrue(attemptUnlessCancelled<Unit> { error("read failure") }.isFailure)
    }
}
