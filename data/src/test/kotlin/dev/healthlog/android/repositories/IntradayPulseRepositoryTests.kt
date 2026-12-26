package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.IntradayPulseDTO
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The pulse of a day on the wire: its shape, what hides the card, and which day is asked for again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntradayPulseRepositoryTests {
    @get:Rule
    val server = TestServer()
    private val repo by lazy { IntradayPulseRepository(World(server).api) }

    private fun answer(
        series: String, baseline: String, source: String, resolution: String, minutes: Int = 10, tension: String = "null",
    ) {
        server.answer = {
            Answer.data(
                """{"dateKey":"2026-07-24","timezone":"Europe/Berlin","bucketMinutes":$minutes,"series":[$series],"baseline":$baseline,
                    "baselineSource":"$source","tension":$tension,"resolution":"$resolution"}""",
            )
        }
    }

    private fun usual() = answer(
        """{"startMinute":540,"mean":87,"count":2,"min":85,"max":89},{"startMinute":550,"mean":82,"count":4,"min":78,"max":90},
           {"startMinute":720,"mean":91,"count":3,"min":88,"max":95},{"startMinute":730,"mean":76,"count":1}""",
        baseline = "76", source = "resting", resolution = "tenMin",
    )

    private fun fetch(day: String? = null): IntradayPulseDTO? = runBlocking { repo.fetch(day, todayKey = "2026-07-24") }

    @Test
    fun `the answer is read as the server sends it`() {
        usual()
        val day = checkNotNull(fetch())
        assertEquals(listOf("2026-07-24", "Europe/Berlin", 10), listOf(day.dateKey, day.timezone, day.bucketMinutes))
        assertEquals(listOf(540, 550, 720, 730), day.series.map { it.startMinute })
        assertEquals(IntradayPulseDTO.Bucket(540, 87.0, 2, 85.0, 89.0), day.series.first())
        assertNull(day.series.last().min)
        assertNull(day.series.last().max)
        assertEquals(IntradayPulseDTO.BaselineSource.resting to 76.0, day.source to day.drawableBaseline)
        assertNull(day.tension)
        assertEquals(IntradayPulseDTO.Resolution.tenMin, day.grain)
        assertTrue(day.hasContent)
    }

    @Test
    fun `a raised stretch comes with its part of the day`() {
        answer(
            """{"startMinute":1200,"mean":94,"count":5}""", "72", "proxy", "tenMin",
            tension = """{"startMinute":1200,"endMinute":1240,"partOfDay":"evening","meanHr":94,"baseline":72,"hrvConfirmed":true}""",
        )
        val day = checkNotNull(fetch("2026-07-23"))
        val tension = checkNotNull(day.tension)
        assertEquals(1200 to 1240, tension.startMinute to tension.endMinute)
        assertEquals(IntradayPulseDTO.PartOfDay.evening, tension.part)
        assertTrue(tension.hrvConfirmed)
        assertEquals(IntradayPulseDTO.BaselineSource.proxy, day.source)
    }

    @Test
    fun `an older day comes by the hour and without a line at rest`() {
        answer("""{"startMinute":480,"mean":70,"count":42}""", "null", "none", "hourly", minutes = 60)
        val day = checkNotNull(fetch("2026-01-02"))
        assertEquals(60 to IntradayPulseDTO.Resolution.hourly, day.bucketMinutes to day.grain)
        assertEquals(IntradayPulseDTO.BaselineSource.none, day.source)
        assertNull(day.drawableBaseline)
    }

    @Test
    fun `a word of a newer server is unknown, and its line is not drawn`() {
        answer("""{"startMinute":0,"mean":60,"count":9}""", "61", "future", "fiveMin", minutes = 5)
        val day = checkNotNull(fetch("2026-07-24"))
        assertEquals(IntradayPulseDTO.Resolution.unknown to IntradayPulseDTO.BaselineSource.unknown, day.grain to day.source)
        assertNull(day.drawableBaseline)
    }

    @Test
    fun `a closed module, a missing route and a refused day are no card and no error`() {
        val closed = Answer.refusal(403, "MODULE_DISABLED")
        for (refused in listOf(closed, Answer(404), Answer(422, """{"data":null,"error":"invalid day"}"""))) {
            server.answer = { refused }
            repo.invalidateCache()
            assertNull("${refused.status}", fetch("nonsense"))
        }
        assertEquals(3, server.asked.size)
    }

    @Test
    fun `the day stands in the query, today sends none`() {
        usual()
        fetch("2026-07-20")
        fetch()
        assertEquals(listOf("date=2026-07-20", null), server.requests.map { it.url.encodedQuery })
    }

    @Test
    fun `a day that is over is asked for once, today every time`() {
        usual()
        repeat(2) { fetch("2026-07-20") }
        assertEquals(1, server.asked.size)
        repeat(2) { fetch("2026-07-24") }
        assertEquals(3, server.asked.size)
    }
}
