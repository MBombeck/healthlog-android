package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.repositories.MedicationPlanRows
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A plan is replaced only over the rows the person saw. */
class MedicationPlanReplaceTests : StoreTest() {
    private fun store() = InMemoryUserDefaults().let { MedicationsStore(MedicationsRepository(world.api, world.outbox, capabilityDefaults = it), capabilityDefaults = it) }

    private fun row(evening: String) =
        """{"id":"m","name":"Test","dose":"5 mg","active":true,"notificationsEnabled":true,"trackIntake":true,"schedules":[
        {"windowStart":"08:00","windowEnd":"08:00","timesOfDay":["08:00"],"rrule":"FREQ=WEEKLY;BYDAY=MO","scheduleType":"SCHEDULED"},
        {"windowStart":"$evening","windowEnd":"$evening","timesOfDay":["$evening"],"rrule":"FREQ=DAILY","scheduleType":"SCHEDULED"}]}"""

    private fun moved(plan: MedicationPlanRows) = plan.copy(rows = listOf(plan.rows[0], plan.rows[1].copy(windowStart = "21:00", windowEnd = "21:00", timesOfDay = listOf("21:00"))))
    private val writes get() = server.requests.filter { it.method != "GET" }.map { "${it.method} ${it.url.encodedPath}" }

    /** The plan has [evenings] in turn, one for each time it is read. */
    private fun answer(vararg evenings: String, put: () -> Answer = { Answer.data(row("21:00")) }, duringRead: (Int) -> Unit = {}) {
        var reads = 0
        server.answer = { request ->
            when {
                request.method == "PUT" -> put()
                request.url.encodedPath == "/api/medications/m" -> {
                    reads += 1
                    duringRead(reads)
                    Answer.data(row(evenings[minOf(reads, evenings.size) - 1]))
                }
                else -> Answer.data("[]")
            }
        }
    }

    @Test
    fun `the plan is as it was opened, so it is written once`() = onMain {
        answer("20:00")
        val store = store()
        val opened = store.planRows("m")
        assertEquals(listOf("21:00"), store.replacePlan(moved(opened), over = opened).rows[1].timesOfDay)
        assertEquals(listOf("PUT /api/medications/m"), writes)
        assertEquals("read once more right before the write", 2, server.requests.count { it.method == "GET" && it.url.encodedPath == "/api/medications/m" })
    }

    @Test
    fun `changed elsewhere meanwhile, nothing is written`() = onMain {
        answer("20:00", "19:00")
        val store = store()
        val opened = store.planRows("m")
        val refusal = runCatching { store.replacePlan(moved(opened), over = opened) }.exceptionOrNull()
        assertEquals(HLError.WriteConflictUnresolved("medications.plan"), refusal)
        assertTrue(writes.isEmpty())
    }

    @Test
    fun `a write that fails waits in no queue`() = onMain {
        answer("20:00", put = { Answer(503) })
        val store = store()
        val opened = store.planRows("m")
        assertNotNull(runCatching { store.replacePlan(moved(opened), over = opened) }.exceptionOrNull())
        assertTrue(world.outbox.snapshot().isEmpty())
    }

    @Test
    fun `signed out between the read and the write, nothing is written`() = onMain {
        val store = store()
        answer("20:00", duringRead = { read -> if (read == 2) runBlocking { withContext(Dispatchers.Main) { store.clearOnLogout() } } })
        val opened = store.planRows("m")
        assertNotNull(runCatching { store.replacePlan(moved(opened), over = opened) }.exceptionOrNull())
        assertTrue(writes.isEmpty())
    }
}
