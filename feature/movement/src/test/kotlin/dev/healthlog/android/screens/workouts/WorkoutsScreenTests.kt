package dev.healthlog.android.screens.workouts

import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.WorkoutListEntryDTO
import dev.healthlog.android.screens.RuleTest
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `WorkoutsScreenTests.swift`, `LocalizedNameFallbackTests.swift` and the words of `WorkoutEnrichmentDecodeTests.swift`. */
class WorkoutsScreenTests : RuleTest(Locale.GERMANY) {
    private fun assertTitle(title: String, vararg raw: String?) = raw.forEach { assertEquals("$it", title, WorkoutFormatter.sportTitle(it)) }

    @Test
    fun `a sport has one name, however a provider writes it`() {
        assertTitle("Laufen", "HKWorkoutActivityTypeRunning", "running", "RUNNING", "Running")
        assertTitle("Radfahren", "cycling", "Cycling")
        assertTitle("Gehen", "walking")
        assertTitle("Yoga", "yoga")
        assertTitle("HIIT", "highIntensityIntervalTraining", "hiit")
        assertTitle("Krafttraining", "strength")
        assertTitle("Geist & Körper", "mindAndBody")
        assertTitle("Treppen", "stairClimber")
        assertTitle("Crosstraining", "crossTraining")
        assertTitle("Tanzen", "dance")
        assertTitle("Fußball", "soccer")
    }

    @Test
    fun `an id is no name, and a word nobody translated stays readable`() {
        assertTitle("Training", "whoop_sport_1", "whoop_sport_44", null, "", "other", "sport:44")
        assertTitle("Weightlifting", "Weightlifting")
        assertTitle("Kayaking", "kayaking")
        assertTitle("Underwater basket weaving", "underwater_basket_weaving")
        assertEquals("figure.mixed.cardio", WorkoutFormatter.sportSymbol("whoop_sport_1"))
        assertEquals("figure.badminton", WorkoutFormatter.sportSymbol("HKWorkoutActivityTypeBadminton"))
    }

    @Test
    fun `every sport the server can send has a name of its own`() {
        val tokens = listOf(
            "walking", "running", "cycling", "hiking", "swimming", "rowing", "elliptical", "stairClimber", "yoga", "mindAndBody", "strength", "hiit", "dance", "golf",
            "badminton", "tennis", "basketball", "soccer", "crossTraining", "mixedCardio",
        )
        for (token in tokens) assertNotEquals(token, "Training", WorkoutFormatter.sportTitle(token))
    }

    @Test
    fun `the length reads like a stopwatch`() {
        assertNull(WorkoutFormatter.duration(0))
        assertNull(WorkoutFormatter.duration(null))
        assertEquals("2:05", WorkoutFormatter.duration(125))
        assertEquals("2:02:02", WorkoutFormatter.duration(7322))
    }

    @Test
    fun `a distance is in metres below a kilometre, and in miles for an imperial account`() {
        fun label(metres: Double, system: HLUnitPreference = HLUnitPreference.metric) = WorkoutFormatter.distanceLabel(metres, Locale.US, system)
        assertEquals("820 m", label(820.0))
        assertEquals("1.5 km", label(1500.0))
        assertEquals("12.3 km", label(12345.0))
        assertEquals("5.0 km", label(5000.0))
        assertEquals("3.11 mi", label(5000.0, HLUnitPreference.imperial))
        assertEquals("12,3 km", WorkoutFormatter.distanceLabel(12345.0, Locale.GERMANY, HLUnitPreference.metric))
    }

    @Test
    fun `the pace follows the units of the account`() {
        assertEquals("5:30 /km", WorkoutFormatter.paceLabel(330.0, HLUnitPreference.metric))
        assertEquals("8:51 /mi", WorkoutFormatter.paceLabel(330.0, HLUnitPreference.imperial))
        assertNull(WorkoutFormatter.paceLabel(0.0, HLUnitPreference.metric))
        assertNull(WorkoutFormatter.paceLabel(-5.0, HLUnitPreference.metric))
        assertEquals("5:00 /km", WorkoutFormatter.paceLabel(metres = 5000.0, durationSec = 1500, system = HLUnitPreference.metric))
        assertNull(WorkoutFormatter.paceLabel(metres = 0.0, durationSec = 1500, system = HLUnitPreference.metric))
        assertNull(WorkoutFormatter.paceLabel(metres = 5000.0, durationSec = 0, system = HLUnitPreference.metric))
    }

    @Test
    fun `the second line has what the workout has`() {
        val workout = WorkoutListEntryDTO(id = "w1", sportType = "running", startedAt = Instant.ofEpochSecond(1_716_000_000), distanceM = 5000.0, activeEnergyKcal = 350.0, source = "APPLE_HEALTH")
        val line = WorkoutFormatter.subtitle(workout, Locale.US, HLUnitPreference.metric)
        assertTrue(line, "5.0 km" in line && "350 kcal" in line)
        assertEquals("", WorkoutFormatter.subtitle(WorkoutListEntryDTO(id = "w2", sportType = "yoga", activeEnergyKcal = 0.0, source = "APPLE_HEALTH")))
    }

    @Test
    fun `the source has the name of its brand, and an unknown one says so`() {
        val labels = mapOf(
            "APPLE_HEALTH" to "Apple Health", "apple_health" to "Apple Health", "HEALTH_CONNECT" to "Health Connect", "WITHINGS" to "Withings", "MANUAL" to "Manuell", "IMPORT" to "Import",
            "WHOOP" to "WHOOP", "FITBIT" to "Fitbit", "STRAVA" to "Strava", "GOOGLE_HEALTH" to "Google Health", "GARMIN" to "Garmin", "OURA" to "Oura", "POLAR" to "Polar",
            "NIGHTSCOUT" to "Nightscout", "EXTERNAL" to "Extern", "SOME_NEW_SOURCE" to "Unbekannte Quelle",
        )
        for ((raw, label) in labels) assertEquals(raw, label, WorkoutDetailView.sourceLabel(raw))
    }
}
