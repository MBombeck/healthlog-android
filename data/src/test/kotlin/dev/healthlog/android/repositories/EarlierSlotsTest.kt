package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A dose filed later for a day before the medication was entered here belongs to the slot of that day, where the server can name it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EarlierSlotsTest {
    @get:Rule
    val server = TestServer()

    @Test
    fun `asked for where the server knows of it, and offered with the others`() = runBlocking {
        server.answer = {
            Answer.data("""{"from":"2026-12-23T00:00:00Z","to":"2026-12-23T23:59:59Z","rows":[{"kind":"slot","at":"2026-12-23T19:00:00Z","timeOfDay":"20:00","status":"missed"}],"earlierSlots":[{"at":"2026-12-23T07:00:00.000Z","timeOfDay":"08:00"}]}""")
        }
        val defaults = InMemoryUserDefaults()
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox, capabilityDefaults = defaults)
        suspend fun ask() = repo.doseHistory("med-1", from = Instant.parse("2026-12-23T00:00:00Z"), to = Instant.parse("2026-12-23T23:59:59Z"), withEarlierSlots = true)
        ask()
        assertEquals(null, server.requests.last().url.queryParameter("earlierSlots"))
        MedicationCapabilities.record(setOf(MedicationCapability.doseHistoryEarlierSlots), defaults)
        val slots = IntakeSlotAttribution.openDaySlots(ask())
        assertEquals("true", server.requests.last().url.queryParameter("earlierSlots"))
        assertEquals(listOf(8 to "2026-12-23T07:00:00Z", 20 to "2026-12-23T19:00:00Z"), slots.map { it.time.hour to it.instant.toString() })
        repo.doseHistory("med-1", from = Instant.parse("2026-12-23T00:00:00Z"), to = Instant.parse("2026-12-23T23:59:59Z"))
        assertEquals("the history itself asks as before", null, server.requests.last().url.queryParameter("earlierSlots"))
    }
}
