package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.weekday
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.BloodPressureWeekEnvelope
import dev.healthlog.android.models.BloodPressureWeekStart
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.repositories.BloodPressureWeekServing
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekModel
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekStartResult
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekWording
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The week against the examples of the server, and what the app makes of each refusal. */
class BloodPressureWeekContractTests : ScreensTest() {
    private class Service(private val answer: BloodPressureWeek?, private val failure: HLError? = null) : BloodPressureWeekServing {
        var reads = 0
            private set

        override suspend fun current(): BloodPressureWeek? {
            reads += 1
            return answer
        }

        override suspend fun start(start: BloodPressureWeekStart, idempotencyKey: IdempotencyKey): BloodPressureWeek? = failure?.let { throw it } ?: answer

        override suspend fun end(id: String) {
            failure?.let { throw it }
        }
    }

    private fun text(name: String) = checkNotNull(javaClass.getResource("/bpweek/$name.json")) { name }.readText()
    private fun envelope(name: String) = hlJson.decodeFromJsonElement(BloodPressureWeekEnvelope.serializer(), hlJson.parseToJsonElement(text("$name.response")).jsonObject.getValue("data"))
    private fun week(name: String) = checkNotNull(envelope("$ROUTE.$name").week)

    private fun refusal(name: String, status: Int): HLError {
        val body = hlJson.parseToJsonElement(text("$ROUTE.$name.response")).jsonObject
        return HLError.Server(status, code = body.getValue("meta").jsonObject.getValue("errorCode").jsonPrimitive.content, message = "refused")
    }

    @Test
    fun `the third morning, a cuff in the morning and values typed in the evening count together, a second one is to come`() {
        val week = week("get-active-one")
        assertEquals(BloodPressureWeek.Status.active, week.status)
        assertEquals(3, week.currentDay)
        assertEquals((1..7).toList(), week.days.map { it.dayIndex })
        val mixed = week.days[1].morning.readings + week.days[1].evening.readings
        assertEquals(listOf(true, true, true, true), mixed.map { it.counted })
        assertTrue(mixed.all { BloodPressureWeekWording.reason(it) == null })
        assertEquals(6, week.summary.minPartReadings)
        assertEquals(BloodPressureWeek.Part.morning, week.nextStep?.slot)
        assertEquals(localized("bpWeek.reason.waiting"), BloodPressureWeekWording.reason(week.days[2].morning.readings.first()))
    }

    @Test
    fun `a finished week with enough readings carries its means and the cited value`() {
        val week = week("get-completed-with-means")
        assertEquals(BloodPressureWeek.Status.completed, week.status)
        assertNull(week.currentDay)
        assertNotNull(BloodPressureWeekWording.pair(week.summary.overall, UnitPreferences.standard))
        assertEquals(135, BloodPressureWeekWording.citedReference(week.summary.reference)?.value?.systolic)
    }

    @Test
    fun `too few readings have counts without means and no value beside them`() {
        val week = week("get-completed-without-means")
        assertNull(week.currentDay)
        assertNull(week.summary.overall.systolic)
        assertEquals(week.progress.countedReadings, week.summary.overall.count)
        assertNull(week.summary.pulse)
        assertNull(week.summary.reference)
        assertNull(BloodPressureWeekWording.pair(week.summary.overall, UnitPreferences.standard))
    }

    @Test
    fun `a week that begins tomorrow runs on no day yet, and no week is null`() {
        assertNull(checkNotNull(envelope("home-week-planned").week).currentDay)
        assertNull(envelope("$ROUTE.get-none").week)
    }

    @Test
    fun `the start goes out with the server's own fields`() {
        val sent = hlJson.encodeToJsonElement(BloodPressureWeekStart.serializer(), BloodPressureWeekStart(eveningHour = 20))
        assertEquals(hlJson.parseToJsonElement(text("$ROUTE.post.request")), sent)
        assertEquals(1, week("post").currentDay)
        assertFalse(week("id-cancel.post").isShown)
    }

    /** The day of the week moves at 04:00, as its windows do. */
    @Test
    fun `between midnight and four the start sheet names the day the week begins on`() {
        val berlin = ProfileDay.calendar(ZoneId.of("Europe/Berlin"))
        val today = BloodPressureWeekStart.FirstDay.today
        val tomorrow = BloodPressureWeekStart.FirstDay.tomorrow
        for ((now, first, day) in listOf(
            Triple("2027-01-06T00:30:00Z", today, "2027-01-05"), Triple("2027-01-06T00:30:00Z", tomorrow, "2027-01-06"), Triple("2027-01-06T02:59:00Z", today, "2027-01-05"),
            Triple("2027-01-06T03:00:00Z", today, null), Triple("2027-01-06T12:00:00Z", tomorrow, null), Triple("2027-01-05T23:30:00Z", tomorrow, "2027-01-06"),
        )) {
            val expected = day?.let { localized("bpWeek.startsOn %@", HLDateFormat.weekday(checkNotNull(CalendarDate.localDay(it)))) }
            assertEquals(now, expected, BloodPressureWeekWording.startAtNight(first, Instant.parse(now), berlin))
        }
    }

    @Test
    fun `a start is read again, because a repeated answer is an old one`() = runBlocking {
        val service = Service(week("get-active-one"))
        assertEquals(BloodPressureWeekStartResult.runs, BloodPressureWeekModel().start(BloodPressureWeekStart(), IdempotencyKey(), service))
        assertEquals(1, service.reads)
    }

    @Test
    fun `a judged start asks for a new key, a lost one keeps it`() = runBlocking {
        suspend fun result(failure: HLError, week: BloodPressureWeek? = null) = BloodPressureWeekModel().start(BloodPressureWeekStart(), IdempotencyKey(), Service(week, failure))
        val running = refusal("post-already-active", 409)
        assertEquals(BloodPressureWeekStartResult.runs, result(running, week("get-active-one")))
        assertEquals(BloodPressureWeekStartResult.refused, result(running))
        assertEquals(BloodPressureWeekStartResult.refused, result(refusal("post-invalid", 422)))
        assertEquals(BloodPressureWeekStartResult.failed, result(HLError.Network(HLError.Underlying.Timeout)))
    }

    @Test
    fun `ending a week that is over or gone reads it again and shows no error`() = runBlocking {
        for ((name, status) in listOf("id-cancel.post-not-active" to 409, "id-cancel.post-not-found" to 404)) {
            val model = BloodPressureWeekModel()
            model.load(Service(week("get-active-one")))
            model.end(Service(week("get-completed-without-means"), refusal(name, status)))
            assertEquals(BloodPressureWeek.Status.completed, model.week?.status)
            assertFalse(name, model.endFailed)
        }
    }

    @Test
    fun `a delegate who may only log neither starts nor ends the week`() {
        fun grant(level: String) = hlJson.decodeFromString<AccountAccessEntry>(
            """{"accountId":"a","username":"b","level":"$level","recordKind":"shared","sections":["measurements"],"canWrite":${level != "read"}}""",
        )
        assertTrue(BloodPressureWeekGate.mayChange(null))
        assertTrue(BloodPressureWeekGate.mayLog(grant("write")))
        assertFalse(BloodPressureWeekGate.mayChange(grant("write")))
        assertTrue(BloodPressureWeekGate.mayChange(grant("manage")))
        assertFalse(BloodPressureWeekGate.mayLog(grant("read")))
    }

    @Test
    fun `the second reading entered for the same minute follows the first by a second`() {
        val first = Instant.ofEpochSecond(1_800_000_000)
        val later = first.plusSeconds(3600)
        val other = first.plusSeconds(60)
        assertEquals(first.plusSeconds(1), BloodPressureWeekFollowUp.recordedAt(chosen = first, prefilled = later, first = first, now = later))
        assertEquals(other, BloodPressureWeekFollowUp.recordedAt(chosen = other, prefilled = later, first = first, now = later))
        assertEquals(later, BloodPressureWeekFollowUp.recordedAt(chosen = later, prefilled = later, first = first, now = later))
    }

    private companion object {
        const val ROUTE = "measurements-blood-pressure-home-week"
    }
}

// omitted: offerHeader: tested with the digest, NewNamesForOlderAppsTests
// omitted: offer: tested with the asks of the start page in feature/home
// omitted: reminder: the relay does not speak to this app
// omitted: timeTaken: tested with the form that logs
