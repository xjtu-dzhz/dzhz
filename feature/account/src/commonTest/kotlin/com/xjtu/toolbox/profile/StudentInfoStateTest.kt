package com.xjtu.toolbox.profile

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class StudentInfoStateTest {
    @Test
    fun initialFetchIsSilentAndCachedProfileSurvivesUntilInteractiveRetry() = runTest {
        val cached = StudentInfoDoc(emptyList())
        val fresh = StudentInfoDoc(emptyList())
        val requests = mutableListOf<Boolean>()
        val saved = mutableListOf<StudentInfoDoc>()
        val state = StudentInfoState(
            scope = this,
            fetch = { interactive ->
                requests += interactive
                if (!interactive) error("verification required")
                fresh
            },
            save = { saved += it },
            io = StandardTestDispatcher(testScheduler),
            classifyError = { StudentInfoError.VERIFICATION_REQUIRED },
            cached = cached,
        )

        state.load()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(false), requests)
        assertSame(cached, state.doc)
        assertNotNull(state.error)

        state.load(interactive = true)
        testScheduler.advanceUntilIdle()
        assertSame(fresh, state.doc)
        assertNull(state.error)
        assertEquals(listOf(false, true), requests)
        assertEquals(listOf(fresh), saved)
    }

    @Test
    fun lateSilentResultCannotReplaceTheLatestRequest() = runTest {
        val stale = StudentInfoDoc(emptyList())
        val verified = StudentInfoDoc(emptyList())
        val old = CompletableDeferred<Unit>()
        val latest = CompletableDeferred<Unit>()
        val saved = mutableListOf<StudentInfoDoc>()
        val state = StudentInfoState(
            scope = this,
            fetch = { interactive ->
                if (interactive) {
                    latest.await()
                    verified
                } else {
                    withContext(NonCancellable) { old.await() }
                    stale
                }
            },
            save = { saved += it },
            io = StandardTestDispatcher(testScheduler),
            classifyError = { StudentInfoError.UNAVAILABLE },
            cached = null,
        )
        state.load()
        testScheduler.runCurrent()
        state.load(interactive = true)
        old.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(true, state.loading)
        assertNull(state.doc)
        latest.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertSame(verified, state.doc)
        assertEquals(false, state.loading)
        assertEquals(listOf(verified), saved)
    }
}
