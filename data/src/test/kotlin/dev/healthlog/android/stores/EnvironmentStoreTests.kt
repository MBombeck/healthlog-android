package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.environment.EnvironmentOverviewDTO
import dev.healthlog.android.repositories.EnvironmentRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `EnvironmentStoreTests.swift`: the surroundings, and the credit of the weather data that never goes away. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EnvironmentStoreTests {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val main = MainThread()

    private fun store() = EnvironmentStore(EnvironmentRepository(World(server).api))

    @Test
    fun `the credit is there before anything is loaded`() {
        val store = store()
        assertEquals(EnvironmentOverviewDTO.defaultAttribution, store.attribution)
        assertTrue(store.attribution.isNotEmpty())
        assertFalse(store.hasLoaded)
    }

    @Test
    fun `an answer fills the page and keeps the credit`() {
        server.answer = {
            Answer.data(
                """{"home":{"lat":51.48,"lon":7.22,"label":"Springfield","timezone":"Europe/Berlin","since":"2026-01-01T00:00:00Z"},"travel":[{"id":"t1","startDate":"2026-06-01","endDate":"2026-06-08","lat":48.1,"lon":11.6,"label":"By the sea"}],"context":{"days":9,"latestDate":"2026-07-20","latestFetchedAt":"2026-07-21T03:00:00Z"},"attribution":"Weather data by Open-Meteo.com"}""",
            )
        }
        val store = store()
        main.run { store.load() }
        assertTrue(store.hasLoaded && store.hasHome && store.hasContent)
        assertFalse(store.isDisabled)
        assertNull(store.lastError)
        assertEquals("Springfield", store.home?.label)
        assertEquals(1, store.travel.size)
        assertEquals(9, store.context.days)
        assertEquals("Weather data by Open-Meteo.com", store.attribution)
    }

    @Test
    fun `a module that is off is empty and no error, with the credit`() {
        server.answer = { Answer(403, """{"data":null,"error":"disabled","meta":{"errorCode":"module.disabled","module":"environment"}}""") }
        val store = store()
        main.run { store.load() }
        assertTrue(store.isDisabled && store.hasLoaded)
        assertNull("no error state", store.lastError)
        assertFalse(store.hasContent)
        assertNull(store.home)
        assertTrue(store.travel.isEmpty())
        assertEquals(EnvironmentOverviewDTO.defaultAttribution, store.attribution)
    }

    @Test
    fun `a failure says so in words and keeps what is there`() {
        var isDown = false
        server.answer = {
            if (isDown) Answer.refusal(422, "environment") else Answer.data("""{"home":{"lat":1,"lon":2,"label":"X"},"travel":[],"context":{"days":5},"attribution":"Weather data by Open-Meteo.com"}""")
        }
        val store = store()
        main.run {
            store.load()
            isDown = true
            store.load()
        }
        assertEquals("X", store.home?.label)
        assertTrue(store.lastError.orEmpty().isNotEmpty())
    }
}
