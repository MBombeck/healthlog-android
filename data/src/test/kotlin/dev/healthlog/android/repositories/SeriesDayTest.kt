package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.MeasurementSeries
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A value of a day stays on its day, wherever the phone is. The account is in Berlin. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SeriesDayTest {
    @get:Rule
    val server = TestServer()

    private val berlin = ZoneId.of("Europe/Berlin")
    private val before = ProfileTimeZoneBox.shared

    @Before
    fun accountInBerlin() {
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults()).apply { update(berlin) }
    }

    @After
    fun letGo() {
        ProfileTimeZoneBox.shared = before
        HLClock.release()
    }

    private fun midnight(day: String): Instant = LocalDate.parse(day).atStartOfDay(berlin).toInstant()

    private fun read(kind: MetricKind, device: String, vararg points: Pair<String, Instant>): MeasurementSeries = runBlocking {
        HLClock.hold(Instant.parse("2026-12-24T20:00:00Z"), ZoneId.of(device))
        val rows = points.joinToString(",") { (id, at) -> """{"id":"$id","at":"$at","value":8000}""" }
        server.answer = {
            Answer.data("""{"kind":"${kind.seriesKindKey}","unit":"","points":[$rows],"stats":{"mean":8000,"min":8000,"max":8000,"stdDev":0,"count":${points.size}}}""")
        }
        MeasurementsRepository(World(server).api).series(kind, days = 30)
    }

    private fun MeasurementSeries.days(device: String) = points.map { it.at.atZone(ZoneId.of(device)).toLocalDate().toString() }
    private val places = listOf("Atlantic/Canary", "America/New_York", "Asia/Tokyo", "Europe/Berlin", "Pacific/Kiritimati")

    @Test
    fun `the steps of a day stay on that day`() {
        for (device in places) {
            val series = read(MetricKind.steps, device, "a" to midnight("2026-12-23"), "b" to midnight("2026-12-24"))
            assertEquals(device, listOf("2026-12-23", "2026-12-24"), series.days(device))
        }
    }

    @Test
    fun `a day the server names keeps its name`() {
        for (device in places) {
            val series = read(MetricKind.pulse, device, "day:2026-12-23" to midnight("2026-12-23"), "day:2026-12-24" to midnight("2026-12-24"))
            assertEquals(device, listOf("2026-12-23", "2026-12-24"), series.days(device))
        }
    }

    @Test
    fun `the days the clocks change are days like any other`() {
        for (day in listOf("2026-03-29", "2026-10-25")) {
            val series = read(MetricKind.steps, "Atlantic/Canary", "a" to midnight(day))
            assertEquals(listOf(day), series.days("Atlantic/Canary"))
        }
    }

    @Test
    fun `a reading with a time of its own stays where it is`() {
        val late = Instant.parse("2026-12-23T22:30:00Z")
        assertEquals(late, read(MetricKind.pulse, "Atlantic/Canary", "p" to late).points.single().at)
        assertEquals(late, read(MetricKind.steps, "Atlantic/Canary", "p" to late).points.single().at)
        // At midnight sharp, but a reading and no sum.
        assertEquals(midnight("2026-12-24"), read(MetricKind.pulse, "Atlantic/Canary", "p" to midnight("2026-12-24")).points.single().at)
    }
}
