package dev.healthlog.android.screens.environment

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `EnvironmentDayKeyTests.swift`: the day of the server stays its day, wherever the device is. */
class EnvironmentDayKeyTests {
    @Test
    fun `a day is the same day in every zone`() {
        for (zone in listOf("America/Los_Angeles", "Pacific/Honolulu", "Europe/Berlin", "Asia/Tokyo").map { ZoneId.of(it) }) {
            assertEquals("$zone", LocalDate.of(2026, 11, 24), EnvironmentScreen.dayKeyDate("2026-11-24", zone)?.atZone(zone)?.toLocalDate())
        }
    }

    @Test
    fun `what is no day has no date`() {
        assertNull(EnvironmentScreen.dayKeyDate("2026-02-30"))
        assertNull(EnvironmentScreen.dayKeyDate("soon"))
    }
}
