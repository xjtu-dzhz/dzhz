package com.xjtu.toolbox.sports

import android.app.Application
import com.xjtu.toolbox.fitness.*
import com.xjtu.toolbox.data.InMemorySharedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SportsWriteStoreTest {
    @Test fun restoredJournalReconcilesOnlyTheAffectedEntity() = runBlocking {
        val prefs = InMemorySharedPreferences()
        val store = SportsWriteStore(prefs)
        val pending = PendingSportsWrite("cancelExemption", "request")
        store.save(pending)
        assertEquals(pending, SportsWriteStore(prefs).read())
        val source = CampusSportsViewModelTest.FakeSource()
        val other = SportsPage.Exemptions(listOf(SportsFitnessRecord("request", "2026年", "")))
        assertFalse(pending.resolvedBy(SportsDestination.Exemptions, other, source))
        assertFalse(pending.resolvedBy(SportsDestination.Notices(), SportsPage.Notices(emptyList()), source))
        assertTrue(pending.resolvedBy(SportsDestination.Exemptions, SportsPage.Exemptions(emptyList()), source))
        store.save(null)
        assertNull(SportsWriteStore(prefs).read())
    }

    @Test fun newExemptionMustBeANewRecordForTheSubmittedYear() = runBlocking {
        val pending = PendingSportsWrite("exemption", term = "2026", previousIds = setOf("old"))
        val source = CampusSportsViewModelTest.FakeSource()
        fun rows(vararg records: SportsFitnessRecord) = SportsPage.Exemptions(records.toList())
        assertFalse(pending.resolvedBy(SportsDestination.Exemptions, rows(SportsFitnessRecord("old", "2026年", "")), source))
        assertFalse(pending.resolvedBy(SportsDestination.Exemptions, rows(SportsFitnessRecord("new", "2025年", "")), source))
        assertTrue(pending.resolvedBy(SportsDestination.Exemptions, rows(SportsFitnessRecord("new", "2026年", "")), source))
    }
}
