package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.HeroItemKind
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.util.InMemoryUserDefaults
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Without the line a server takes "other" for the word of an older app and keeps "on the skin". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationTopicalWriteTest {
    @get:Rule
    val server = TestServer()

    @Test
    fun `a write of a medication names what the app can show, where the server knows it`() = runBlocking {
        server.answer = { Answer.data("""{"id":"med-1","name":"M","dose":"1 applications","deliveryForm":"OTHER"}""") }
        val defaults = InMemoryUserDefaults()
        val world = World(server)
        val repo = MedicationsRepository(world.api, world.outbox, capabilityDefaults = defaults)
        suspend fun line(): String? {
            repo.update("med-1", MedicationsRepository.MedicationPatch(deliveryForm = "OTHER"))
            return server.requests.last().headers[HeroItemKind.declaredHeader]
        }
        assertEquals(null, line())
        ServerFeatureKeys.record(listOf("medication.topical"), defaults)
        assertTrue("medication.topical" in line().orEmpty().split(','))
        repo.create(MedicationsRepository.MedicationCreate(name = "M", dose = "1 applications", schedules = emptyList()))
        assertTrue("medication.topical" in server.requests.last().headers[HeroItemKind.declaredHeader].orEmpty().split(','))
    }
}
