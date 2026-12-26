package dev.healthlog.android.screens.environment

import dev.healthlog.android.models.DawarichStatus
import dev.healthlog.android.models.DayMovement
import dev.healthlog.android.models.DayMovementPayload
import dev.healthlog.android.models.DayRead
import dev.healthlog.android.models.DayWeather
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.stores.MovementStore
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `DayWeatherTests.swift`: the weather of a day under its movement. */
class DayWeatherTests : HealthRecordTest() {
    private fun payload(json: String): DayMovementPayload = hlJson.decodeFromString(DayMovementPayload.serializer(), json)

    private val full = checkNotNull(
        payload(
            """
            {"date":"2026-12-18","movement":null,
             "weather":{"temperature":{"unit":"celsius","min":-0.5,"max":6.9},"precipitation":{"unit":"mm","total":1.2},"pressureSwingHpa":3.6,
                        "flags":{"hotNight":false,"veryPoorAir":true,"highPollen":["grass","birch"]}}}
            """,
        ).weather,
    )

    private fun rows(weather: DayWeather) = EnvironmentMovementSection.weatherRows(weather, Locale.GERMANY)

    @Test
    fun `the weather is read as it is sent`() = assertEquals(
        DayWeather(
            temperatureUnit = "celsius", low = -0.5, high = 6.9, precipitationUnit = "mm", precipitation = 1.2, pressureSwingHpa = 3.6,
            flags = DayWeather.Flags(hotNight = false, veryPoorAir = true, highPollen = listOf("grass", "birch")),
        ),
        full,
    )

    @Test
    fun `without a weather, or with a broken one, the movement stays`() {
        for (json in listOf("""{"date":"2026-12-18","movement":null}""", """{"date":"2026-12-18","movement":null,"weather":"x"}""")) {
            assertNull(json, payload(json).weather)
            assertTrue(json, payload(json).blockPresent)
        }
    }

    @Test
    fun `null is left out and never nought`() {
        val weather = checkNotNull(
            payload(
                """
                {"movement":null,"weather":{"temperature":{"unit":"fahrenheit","min":null,"max":44.4},"precipitation":{"unit":"in","total":null},"pressureSwingHpa":null,
                 "flags":{"hotNight":true,"veryPoorAir":false,"highPollen":[]}}}
                """,
            ).weather,
        )
        assertEquals(listOf("high" to "44,4 °F"), rows(weather).map { it.id to it.value })
        assertEquals(1, EnvironmentMovementSection.weatherFlags(weather).size)
        val nothing = DayWeather()
        assertFalse(nothing.hasContent)
        assertEquals(emptyList<Any>(), rows(nothing) + EnvironmentMovementSection.weatherFlags(nothing))
    }

    @Test
    fun `the lines stand in the order of the web, in the units of the server`() {
        assertEquals(
            listOf("low" to "-0,5 °C", "high" to "6,9 °C", "precip" to "1,2 mm", "pressure" to "3,6 hPa"), rows(full).map { it.id to it.value },
        )
        assertEquals("0,05 in", rows(DayWeather(precipitationUnit = "in", precipitation = 0.05)).first().value)
    }

    @Test
    fun `what stands out is said in the order of the web, a pollen without a name is left out`() {
        val lines = EnvironmentMovementSection.weatherFlags(DayWeather(flags = DayWeather.Flags(hotNight = true, veryPoorAir = true, highPollen = listOf("grass", "cedar"))))
        assertEquals(3, lines.size)
        assertEquals(localized("environment.weather.flag.hotNight") to localized("environment.weather.flag.veryPoorAir"), lines.first() to lines.last())
        assertEquals(localized("environment.weather.flag.highPollen %@", localized("environment.weather.pollen.grass")), lines[1])
    }

    @Test
    fun `each day has its own weather, and a day without one has none`() = onMain {
        val sunny = DayWeather(low = 1.0, high = 5.0)
        val store = MovementStore(
            fetchStatus = { DawarichStatus(connected = true, oldestDay = "2026-12-01", latestDay = "2026-12-18") },
            fetchDay = { day -> DayRead(movement = null, weather = sunny.takeIf { day == "2026-12-18" }) },
            today = { "2026-12-19" },
        )
        store.load()
        assertEquals(sunny, store.weather)
        store.step(by = -1)
        assertNull(store.weather)
        store.step(by = 1)
        assertEquals(sunny, store.weather)
    }

    @Test
    fun `a server without weather shows the movement alone`() = onMain {
        val movement = DayMovement(distance = null, placesVisited = 3, awayFromHomeMinutes = null, travel = null)
        val store = MovementStore(
            fetchStatus = { DawarichStatus(connected = true, latestDay = "2026-12-18") }, fetchDay = { DayRead(movement) }, today = { "2026-12-19" },
        )
        store.load()
        assertEquals(MovementStore.Phase.ready, store.phase)
        assertEquals(MovementStore.DayPhase.Loaded(movement), store.dayPhase)
        assertNull(store.weather)
    }
}
