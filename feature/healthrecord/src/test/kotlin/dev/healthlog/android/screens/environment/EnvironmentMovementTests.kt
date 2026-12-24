package dev.healthlog.android.screens.environment

import dev.healthlog.android.models.DayMovement
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.localized
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lines of `MovementTests.swift`: their order, their units and what stays away. */
class EnvironmentMovementTests : HealthRecordTest() {
    private fun movement(distance: DayMovement.Distance? = null, places: Int? = null, away: Int? = null, travel: DayMovement.Travel? = null) =
        DayMovement(distance = distance, placesVisited = places, awayFromHomeMinutes = away, travel = travel)

    private fun rows(movement: DayMovement, locale: Locale) = EnvironmentMovementSection.rows(movement, locale)

    @Test
    fun `the lines stand in one order, in the unit of the server`() {
        val rows = rows(
            movement(DayMovement.Distance("km", total = 42.7, driving = 31.2, train = null), places = 6, away = 412, travel = DayMovement.Travel(true, "NL")),
            Locale.GERMANY,
        )
        assertEquals(listOf("total", "driving", "places", "away", "travel"), rows.map { it.id })
        assertEquals(listOf("42,7 km", "31,2 km", "6"), rows.take(3).map { it.value })
        assertTrue(rows[3].value, "6" in rows[3].value && "52" in rows[3].value)
        assertEquals("Niederlande", rows[4].value)
    }

    @Test
    fun `miles stay miles, and the country speaks the language of the app`() {
        val rows = rows(movement(DayMovement.Distance("mi", total = 26.5, driving = null, train = 20.1), away = 95, travel = DayMovement.Travel(true, "fr")), Locale.US)
        assertEquals(listOf("total", "train", "away", "travel"), rows.map { it.id })
        assertEquals(listOf("26.5 mi", "20.1 mi"), rows.take(2).map { it.value })
        assertTrue(rows[2].value, "1" in rows[2].value && "35" in rows[2].value)
        assertEquals("France", rows[3].value)
    }

    @Test
    fun `nought is a value`() {
        val rows = rows(movement(DayMovement.Distance("km", total = 0.0, driving = null, train = null), places = 0, away = 0, travel = DayMovement.Travel(false, null)), Locale.GERMANY)
        assertEquals(listOf("total", "places", "away"), rows.map { it.id })
        assertEquals(listOf("0,0 km", "0"), rows.take(2).map { it.value })
    }

    @Test
    fun `what the server does not know has no line`() {
        assertEquals(emptyList<Any>(), rows(movement(DayMovement.Distance("mi", null, null, null)), Locale.GERMANY))
        assertEquals("a distance without a unit is none", listOf("places"), rows(movement(places = 2), Locale.US).map { it.id })
    }

    @Test
    fun `a day away without a country says yes, a day at home says nothing`() {
        val away = rows(movement(travel = DayMovement.Travel(isTravelDay = true, countryCode = null)), Locale.GERMANY).single()
        assertEquals("travel" to localized("environment.movement.travelDay.yes"), away.id to away.value)
        assertEquals(emptyList<Any>(), rows(movement(travel = DayMovement.Travel(isTravelDay = false, countryCode = "DE")), Locale.GERMANY))
    }

    @Test
    fun `a code that names no country is shown as it is`() {
        for (code in listOf("1A", "É1", "XYZ", "1")) assertEquals(code, EnvironmentMovementSection.country(code, Locale.GERMANY))
        assertEquals("Niederlande", EnvironmentMovementSection.country("nl", Locale.GERMANY))
    }

    @Test
    fun `the title is the day of the server`() {
        val title = EnvironmentMovementSection.dayTitle("2026-11-03", Locale.GERMANY)
        assertTrue(title, listOf("Dienstag", "3", "November").all { it in title })
        assertEquals("garbage", EnvironmentMovementSection.dayTitle("garbage", Locale.GERMANY))
    }

    @Test
    fun `every text of the section is there`() {
        val names = listOf(
            "section", "previousDay", "nextDay", "distance.total", "distance.driving", "distance.train", "places", "away", "travelDay", "travelDay.yes", "dayEmpty",
            "noData", "notConnected", "error",
        )
        for (key in names.map { "environment.movement.$it" } + "integration.dawarich.webOnly") assertNotEquals(key, localized(key))
    }
}
