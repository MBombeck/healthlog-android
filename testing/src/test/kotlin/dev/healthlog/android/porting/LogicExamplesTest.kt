package dev.healthlog.android.porting

import dev.healthlog.android.testing.MainDispatcherRule
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LogicExamplesTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `an action does not run twice`() = runTest(main.dispatcher) {
        val finish = CompletableDeferred<Boolean>()
        val runner = HLSheetActionRunner()
        val first = async { runner.run(HLSheetAction(isEnabled = true) { finish.await() }) }
        runCurrent()
        assertTrue(runner.isRunning)
        assertFalse(runner.run(HLSheetAction(isEnabled = true) { error("must not run") }))
        finish.complete(true)
        assertTrue(first.await())
        assertFalse(runner.isRunning)
    }

    /** With `Main.immediate` the task would end before its handle is stored, and no reload would ever start again. */
    @Test
    fun `a task that ends at once leaves no handle behind`() = runTest(main.dispatcher) {
        var loads = 0
        val reload = ForegroundReload { loads++ }
        val start = Instant.parse("2026-11-30T08:00:00Z")
        reload.startForegroundRevalidation(start)?.join()
        assertNull(reload.foregroundRevalidationTask)
        assertNull("throttled", reload.startForegroundRevalidation(start.plusSeconds(29)))
        assertNotNull(reload.startForegroundRevalidation(start.plusSeconds(30)))
        runCurrent()
        assertEquals(2, loads)
    }

    @Test
    fun `callers share one flight, also when the first one leaves`() = runTest(main.dispatcher) {
        val coordinator = SWRCoordinator(main.dispatcher)
        val answer = CompletableDeferred<String>()
        var fetches = 0
        suspend fun fetch(): String {
            fetches++
            return answer.await()
        }
        val leaving = launch { coordinator.revalidateSingleFlight("a", ::fetch) }
        runCurrent()
        leaving.cancel()
        runCurrent()
        val staying = async { coordinator.revalidateSingleFlight("a", ::fetch) }
        runCurrent()
        answer.complete("done")
        assertEquals("done", staying.await())
        assertEquals(1, fetches)
    }

    @Test
    fun `a stream delivers the stored answer, then the fresh one`() = runTest(main.dispatcher) {
        assertEquals(listOf(SWRState.Cached("old"), SWRState.Fresh("new")), observe({ "old" }, { "new" }).toList())
        assertEquals(
            listOf(SWRState.Empty, SWRState.Failed("offline", null)),
            observe<String>({ null }, { error("offline") }).toList(),
        )
    }

    @Test
    fun `an answer from before a change is skipped, one after a sign-out ends the loop`() = runTest(main.dispatcher) {
        var signedIn = true
        val loader = MedicationsLoader { signedIn }
        val stream = flowOf(SWRState.Cached(listOf("a")), SWRState.Fresh(listOf("a", "b")))
        loader.load(stream) {}
        assertEquals(listOf("a", "b"), loader.medications)

        // continue: the stream goes on, the value is not taken.
        loader.load(observe({ null }, { loader.mutationGeneration++; listOf("old") })) {}
        assertEquals(listOf("a", "b"), loader.medications)
        assertFalse(loader.isLoading)

        // return: nothing after the sign-out is looked at.
        loader.load(observe({ signedIn = false; listOf("other") }, { error("must not be fetched") })) {}
        assertEquals(listOf("a", "b"), loader.medications)
        assertNull(loader.error)
    }

    @Test
    fun `an unknown case falls back`() {
        assertEquals(LabRangeStatus.inRange, hlJson.decodeFromString<LabRangeStatus>("\"in-range\""))
        assertEquals(LabRangeStatus.unknown, hlJson.decodeFromString<LabRangeStatus>("\"critical\""))
        assertEquals("\"in-range\"", hlJson.encodeToString(LabRangeStatus.inRange))
    }

    @Test
    fun `a hand-written decoder keeps the three answers apart`() {
        fun decode(rest: String) = hlJson.decodeFromString<MedicationIntakeWireDTO>(
            """{"id": "a", "scheduledFor": "2026-05-31T06:00:00.000Z"$rest}""",
        )
        assertEquals(IntakeAnsweredSlot.Unstated, decode("").slot)
        assertEquals(IntakeAnsweredSlot.NoSlot, decode(""", "slotInstant": null""").slot)
        val slot = IntakeAnsweredSlot.Slot(Instant.parse("2026-05-31T08:00:00Z"))
        assertEquals(slot, decode(""", "slotInstant": "2026-05-31T08:00:00.000Z"""").slot)
        assertNull(decode(""", "syncVersion": "7"""").syncVersion)
        assertEquals(7, decode(""", "syncVersion": 7""").syncVersion)

        val written = hlJson.encodeToJsonElement(MedicationIntakeWireDTO.serializer(), decode(""", "slotInstant": null""")).jsonObject
        assertEquals(setOf("id", "scheduledFor", "skipped", "slotInstant"), written.keys)
        assertEquals(JsonNull, written["slotInstant"])
    }
}
