package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.environment.EnvironmentOverviewDTO
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `EnvironmentRepositoryTests.swift` */
class EnvironmentRepositoryTests : RecordRepositoryTest() {
    private val repository by lazy { EnvironmentRepository(World(server).api) }

    @Test
    fun `the overview is one request`() = runBlocking<Unit> {
        server.answer = {
            Answer.data(
                """{"home":{"lat":51.48,"lon":7.22,"label":"Musterstadt","timezone":"Europe/Berlin","since":"2026-01-01T00:00:00Z"},"travel":[],""" +
                    """"context":{"days":12,"latestDate":"2026-07-20","latestFetchedAt":"2026-07-21T03:00:00Z"},"attribution":"Weather data by Open-Meteo.com"}""",
            )
        }
        val overview = repository.overview()
        assertEquals(listOf("GET /api/environment"), server.asked)
        assertEquals("Musterstadt", overview.home?.label)
        assertEquals(12, overview.context.days)
        assertEquals("Weather data by Open-Meteo.com", overview.attribution)
    }

    @Test
    fun `without a credit from the server the usual one stands`() = runBlocking<Unit> {
        server.answer = { Answer.data("""{"home":null,"travel":[],"context":{"days":0}}""") }
        assertEquals(EnvironmentOverviewDTO.defaultAttribution, repository.overview().attribution)
    }

    @Test
    fun `an area that is off is recognised`() = runBlocking<Unit> {
        server.answer = { Answer(403, """{"data":null,"error":"off","meta":{"errorCode":"module.disabled","module":"environment"}}""") }
        assertTrue(EnvironmentRepository.isEnvironmentDisabled(checkNotNull(failure { repository.overview() })))
    }

    @Test
    fun `another area that is off is not this one`() {
        assertFalse(EnvironmentRepository.isEnvironmentDisabled(HLError.ModuleDisabled("nutrients")))
        assertTrue(EnvironmentRepository.isEnvironmentDisabled(HLError.ModuleDisabled("environment")))
    }

    @Test
    fun `a refusal without a code means the area is off`() {
        assertTrue(EnvironmentRepository.isEnvironmentDisabled(HLError.Server(403, null, "")))
        assertFalse(EnvironmentRepository.isEnvironmentDisabled(HLError.Server(500, null, "")))
    }
}
