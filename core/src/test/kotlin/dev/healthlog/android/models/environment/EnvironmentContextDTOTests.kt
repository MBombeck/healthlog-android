package dev.healthlog.android.models.environment

import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `EnvironmentContextDTOTests.swift`: what is missing gets its default, and the credit of the weather service is never missing. */
class EnvironmentContextDTOTests {
    private val credit = "Weather data by Open-Meteo.com"

    private fun decode(json: String): EnvironmentOverviewDTO = hlJson.decodeFromString(EnvironmentOverviewDTO.serializer(), json)

    @Test
    fun `everything the server says is read`() {
        val overview = decode(
            """
            {"home": {"lat": 51.48, "lon": 7.22, "label": "Musterstadt, NRW, Germany", "timezone": "Europe/Berlin", "since": "2026-01-01T00:00:00Z"},
             "travel": [{"id": "t1", "startDate": "2026-06-01", "endDate": "2026-06-08", "lat": 48.13, "lon": 11.58, "label": "Munich"}],
             "context": {"days": 42, "latestDate": "2026-07-20", "latestFetchedAt": "2026-07-21T03:00:00Z"},
             "attribution": "Weather data by Open-Meteo.com"}
            """,
        )
        assertEquals("Musterstadt, NRW, Germany", overview.home?.label)
        assertEquals(51.48, checkNotNull(overview.home?.lat), 0.0)
        assertEquals(listOf("Munich"), overview.travel.map { it.label })
        assertEquals(42, overview.context.days)
        assertEquals("2026-07-20", overview.context.latestDate)
        assertEquals(credit, overview.attribution)
    }

    @Test
    fun `without a home there is none`() {
        val overview = decode("""{"home": null, "travel": [], "context": {"days": 0}, "attribution": "$credit"}""")
        assertNull(overview.home)
        assertEquals(emptyList<Any>(), overview.travel)
        assertEquals(0, overview.context.days)
        assertNull(overview.context.latestDate)
    }

    @Test
    fun `half an answer is filled up`() {
        val overview = decode("""{"home": {"label": "Somewhere"}}""")
        assertEquals("Somewhere", overview.home?.label)
        assertNull(overview.home?.lat)
        assertEquals(emptyList<Any>(), overview.travel)
        assertEquals(0, overview.context.days)
        assertEquals(EnvironmentOverviewDTO.defaultAttribution, overview.attribution)
    }

    @Test
    fun `a missing credit is the usual one`() = assertEquals(credit, decode("""{"home": null, "travel": [], "context": {"days": 3}}""").attribution)

    @Test
    fun `an empty credit is the usual one`() =
        assertEquals(EnvironmentOverviewDTO.defaultAttribution, decode("""{"context": {"days": 1}, "attribution": ""}""").attribution)

    @Test
    fun `the credit of an own weather server stands as it is`() {
        val own = "Wetterdaten von Open-Meteo.com"
        assertEquals(own, decode("""{"context": {"days": 1}, "attribution": "$own"}""").attribution)
    }

    @Test
    fun `a journey that is none drops out alone`() {
        val overview = decode(
            """
            {"travel": [{"id": "ok", "startDate": "2026-06-01", "endDate": "2026-06-02", "lat": 1, "lon": 2, "label": "A"}, 42,
                        {"id": "ok2", "startDate": "2026-07-01", "endDate": "2026-07-02", "label": "B"}],
             "context": {"days": 0}}
            """,
        )
        assertEquals(listOf("ok", "ok2"), overview.travel.map { it.id })
        assertNull(overview.travel.last().lat)
        assertEquals("B", overview.travel.last().label)
    }

    @Test
    fun `the credit leads to the service and to its licence`() {
        assertEquals("https://open-meteo.com/", EnvironmentOverviewDTO.attributionURL)
        assertEquals("https://creativecommons.org/licenses/by/4.0/", EnvironmentOverviewDTO.licenseURL)
    }
}
