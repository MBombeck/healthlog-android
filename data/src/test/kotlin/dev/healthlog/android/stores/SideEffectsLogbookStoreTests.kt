package dev.healthlog.android.stores

import dev.healthlog.android.screens.glp1.GLP1LocalRepository
import dev.healthlog.android.screens.glp1.GLP1LocalStore
import dev.healthlog.android.screens.glp1.SideEffectKind
import dev.healthlog.android.screens.glp1.SideEffectsLogbookStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The logbook on the phone. How a weight is coloured belongs to its page. */
class SideEffectsLogbookStoreTests : StoreTest() {
    private fun store(windowDays: Int = 90) =
        SideEffectsLogbookStore("med-1", GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null)), windowDays = windowDays)

    private suspend fun SideEffectsLogbookStore.log(kind: SideEffectKind, severity: Int = 1, at: Instant = HLClock.now()) {
        assertNull(log(loggedAt = at, entry = kind.rawValue, severity = severity, note = null))
    }

    @Test
    fun `nothing was logged`() = onMain {
        val store = store()
        store.load()
        assertTrue(store.entries.isEmpty() && store.summaryByKind.isEmpty() && store.entriesByDay.isEmpty())
    }

    @Test
    fun `the newest first, within its limits, and gone when deleted`() = onMain {
        val store = store()
        store.log(SideEffectKind.nausea, at = HLClock.now().minusSeconds(86_400))
        store.log(SideEffectKind.lowEnergy, severity = 99)
        assertEquals(listOf(SideEffectKind.lowEnergy to 5, SideEffectKind.nausea to 1), store.entries.map { it.kind to it.severity })
        assertTrue(store.delete(id = store.entries.first().id))
        assertEquals(listOf(SideEffectKind.nausea), store.entries.map { it.kind })
    }

    @Test
    fun `one severe entry weighs as much as three mild ones`() = onMain {
        val store = store()
        repeat(3) { store.log(SideEffectKind.nausea) }
        store.log(SideEffectKind.lowEnergy, severity = 3)
        val summary = store.summaryByKind.associate { it.kind to (it.count to it.weight) }
        assertEquals(mapOf(SideEffectKind.nausea to (3 to 3), SideEffectKind.lowEnergy to (1 to 3)), summary)
    }

    @Test
    fun `by day, the newest day first`() = onMain {
        val calendar = Calendar(HLClock.zone())
        // Noon, so an hour earlier is the same day whenever this runs.
        val today = calendar.dateBySettingTime(hour = 12, minute = 0, of = HLClock.now())
        val yesterday = calendar.dateByAddingDays(-1, to = today)
        val store = store()
        store.log(SideEffectKind.nausea, at = yesterday)
        store.log(SideEffectKind.lowEnergy, at = today)
        store.log(SideEffectKind.dizziness, at = today.minusSeconds(3600))
        assertEquals(listOf(calendar.startOfDay(today), calendar.startOfDay(yesterday)), store.entriesByDay.map { it.day })
        assertEquals(
            listOf(listOf(SideEffectKind.lowEnergy, SideEffectKind.dizziness), listOf(SideEffectKind.nausea)),
            store.entriesByDay.map { group -> group.rows.map { it.kind } },
        )
    }

    @Test
    fun `a load leaves out what is older than its window`() = onMain {
        val store = store(windowDays = 7)
        store.log(SideEffectKind.nausea, at = HLClock.now().minusSeconds(30L * 86_400))
        store.log(SideEffectKind.lowEnergy)
        store.load()
        assertEquals(listOf(SideEffectKind.lowEnergy), store.entries.map { it.kind })
    }
}
