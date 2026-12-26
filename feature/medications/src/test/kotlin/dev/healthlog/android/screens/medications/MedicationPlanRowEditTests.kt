package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.MedicationDoseText
import dev.healthlog.android.models.MedicationPlanHistory
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.ScheduleType
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.repositories.MedicationPlanReplaceBody
import dev.healthlog.android.repositories.MedicationPlanRows
import dev.healthlog.android.screens.shared.ClockTimeText
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One schedule of several is edited, the others go back as they came. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationPlanRowEditTests {
    @get:Rule
    val words = AppWords()

    private val json = """{"id":"m","name":"Test","dose":"50 µg","treatmentClass":"GENERIC","active":true,"notificationsEnabled":true,
        "oneShot":false,"asNeeded":false,"trackIntake":true,"schedules":[
        {"id":"a","windowStart":"07:00","windowEnd":"09:00","label":"Werktags","dose":"1 Tablette","unitsPerDose":1,"resolvedUnitsPerDose":1,"daysOfWeek":null,
        "timesOfDay":["08:00"],"reminderGraceMinutes":45,"rrule":"FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR","rollingIntervalDays":null,"scheduleType":"SCHEDULED",
        "cyclicOnWeeks":null,"cyclicOffWeeks":null,"doseWindows":[{"timeOfDay":"08:00","start":"07:00","end":"09:00"}]},
        {"id":"b","windowStart":"10:00","windowEnd":"10:00","label":"Wochenende","dose":"0.5 Tablette","unitsPerDose":0.5,"resolvedUnitsPerDose":0.5,
        "daysOfWeek":"i2;0,6","timesOfDay":["10:00"],"reminderGraceMinutes":null,"rrule":null,"rollingIntervalDays":null,"scheduleType":"SCHEDULED"},
        {"id":"c","windowStart":"20:00","windowEnd":"20:00","label":null,"dose":null,"unitsPerDose":null,"resolvedUnitsPerDose":1,"daysOfWeek":null,
        "timesOfDay":["20:00"],"reminderGraceMinutes":null,"rrule":"FREQ=MONTHLY;BYMONTHDAY=1,15","rollingIntervalDays":null,"scheduleType":"SCHEDULED"}]}"""

    private fun plan(json: String = this.json) = MedicationPlanRows.of(hlJson.decodeFromString<MedicationWireDTO>(json))
    private fun body(plan: MedicationPlanRows): JsonObject = hlJson.encodeToJsonElement(MedicationPlanReplaceBody.serializer(), MedicationPlanReplaceBody.of(plan)).jsonObject
    private fun time(hour: Int, minute: Int = 0) = TimeOfDay(hour = hour, minute = minute)
    private fun opened(plan: MedicationPlanRows, index: Int) = checkNotNull(MedicationPlanRowEdit.of(plan.rows[index]))
    private fun MedicationPlanRows.edited(index: Int, edit: MedicationPlanRowEdit) = applying(MedicationPlanChange.Edit(index, edit))
    private fun refusal(work: () -> Unit) = runCatching(work).exceptionOrNull().let { (it as? MedicationPlanRefusal)?.reason }

    private fun ruled(rule: String) = plan().let { plan ->
        plan.copy(rows = plan.rows.dropLast(1) + MedicationScheduleDTO(windowStart = "20:00", windowEnd = "20:00", timesOfDay = listOf("20:00"), rrule = rule, scheduleType = ScheduleType.scheduled))
    }

    @Test
    fun `a moved time changes that time only`() {
        val plan = plan()
        val next = plan.edited(0, opened(plan, 0).copy(times = listOf(time(8, 30))))
        assertEquals(plan.rows.drop(1), next.rows.drop(1))
        assertEquals(plan.rows[0].copy(timesOfDay = listOf("08:30"), doseWindows = null), next.rows[0].copy(doseWindows = next.rows[0].doseWindows?.ifEmpty { null }))
    }

    @Test
    fun `a rule read only in part goes back whole while just the time moves`() {
        val plan = plan()
        val edit = opened(plan, 2)
        assertTrue(edit.kind == CadenceKind.monthly && edit.sub.dayOfMonth == 1)
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=1,15", plan.edited(2, edit.copy(times = listOf(time(21)))).rows[2].rrule)
    }

    @Test
    fun `a rule read only in part takes no new rhythm`() {
        val rules = listOf(
            "FREQ=MONTHLY;BYMONTHDAY=1,15", "FREQ=MONTHLY;BYMONTHDAY=1;UNTIL=20270630T215959Z", "FREQ=MONTHLY;BYMONTHDAY=-1", "FREQ=DAILY;INTERVAL=3", "FREQ=DAILY;COUNT=10",
            "FREQ=DAILY;BYDAY=MO,WE", "FREQ=WEEKLY", "FREQ=YEARLY;INTERVAL=2;BYMONTH=3;BYMONTHDAY=1", "FREQ=MONTHLY;INTERVAL=18;BYMONTHDAY=1", "FREQ=WEEKLY;INTERVAL=2",
        )
        for (rule in rules) {
            val plan = ruled(rule)
            val opened = opened(plan, 2)
            val day = opened.copy(
                sub = opened.sub.copy(dayOfMonth = 5, weekdays = setOf(Weekday.fri), intervalWeeks = 7, intervalMonths = 5, yearlyDate = Instant.EPOCH),
            )
            if (day.changes(opened)) assertEquals(rule, MedicationPlanRefusal.Reason.incomplete, refusal { plan.edited(2, day) })
            assertEquals(rule, MedicationPlanRefusal.Reason.incomplete, refusal { plan.edited(2, opened.copy(kind = CadenceKind.rolling)) })
            val row = plan.edited(2, opened.copy(times = listOf(time(21)))).rows[2]
            assertEquals(rule to listOf("21:00"), row.rrule to row.timesOfDay)
            assertNotNull("$rule is said instead of offering the picker", MedicationPlanRowEdit.fixedRhythm(plan.rows[2]))
        }
    }

    @Test
    fun `a rule the picker holds whole stays changeable, however it is spelled`() {
        val rules = listOf(
            "FREQ=DAILY", "FREQ=DAILY;INTERVAL=1", "FREQ=WEEKLY;BYDAY=FR,MO", "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO", "FREQ=MONTHLY;BYMONTHDAY=01",
            "FREQ=MONTHLY;INTERVAL=3;BYMONTHDAY=1", "FREQ=YEARLY;BYMONTHDAY=1;BYMONTH=3",
        )
        for (rule in rules) {
            val plan = ruled(rule)
            assertNull(rule, MedicationPlanRowEdit.fixedRhythm(plan.rows[2]))
            assertNull(rule, plan.edited(2, opened(plan, 2).copy(kind = CadenceKind.rolling)).rows[2].rrule)
        }
    }

    @Test
    fun `another rhythm replaces the old one and leaves nothing of it`() {
        val plan = plan()
        val opened = opened(plan, 1)
        assertTrue(opened.kind == CadenceKind.everyNWeeks && opened.sub.intervalWeeks == 2)
        val row = plan.edited(1, opened.copy(kind = CadenceKind.rolling, sub = opened.sub.copy(rollingDays = 10))).rows[1]
        assertEquals(10, row.rollingIntervalDays)
        assertTrue(row.rrule == null && row.daysOfWeek == null && row.cyclicOnWeeks == null)
        assertTrue(row.timesOfDay == listOf("10:00") && row.dose == "0.5 Tablette" && row.unitsPerDose == 0.5)
    }

    @Test
    fun `a cycle takes new counts, but not where days inside it would go unsaid`() {
        fun cycle(rule: String) = plan().let { plan ->
            val row = MedicationScheduleDTO(
                windowStart = "08:00", windowEnd = "08:00", timesOfDay = listOf("08:00"), rrule = rule, cyclicOnWeeks = 3, cyclicOffWeeks = 1, scheduleType = ScheduleType.cyclic,
            )
            plan.copy(rows = listOf(row, plan.rows[2]))
        }
        val whole = cycle("FREQ=DAILY")
        val edit = opened(whole, 0).let { it.copy(sub = it.sub.copy(cyclicOffWeeks = 2)) }
        val row = whole.edited(0, edit).rows[0]
        assertTrue(row.rrule == "FREQ=DAILY" && row.scheduleType == ScheduleType.cyclic && row.cyclicOnWeeks == 3 && row.cyclicOffWeeks == 2)
        val mondays = cycle("FREQ=WEEKLY;BYDAY=MO")
        assertEquals(MedicationPlanRefusal.Reason.incomplete, refusal { mondays.edited(0, edit) })
        assertTrue("the Monday is said", "Mon" in checkNotNull(MedicationPlanRowEdit.fixedRhythm(mondays.rows[0])))
    }

    @Test
    fun `the body has weekdays as numbers, no read-only field and every row`() {
        val body = body(plan())
        assertEquals(setOf("schedules"), body.keys)
        val rows = body.getValue("schedules").jsonArray.map { it.jsonObject }
        assertEquals(3, rows.size)
        assertEquals("[0,6]" to "2", "${rows[1]["daysOfWeek"]}" to "${rows[1]["intervalWeeks"]}")
        assertTrue("daysOfWeek" !in rows[0] && "intervalWeeks" !in rows[0])
        assertEquals("\"FREQ=MONTHLY;BYMONTHDAY=1,15\"", "${rows[2]["rrule"]}")
        assertTrue(rows.all { "resolvedUnitsPerDose" !in it && "id" !in it && "windowEnd" in it })
    }

    @Test
    fun `a record keeps its rows elsewhere and says so in the write`() {
        val plan = plan(json.replace("\"trackIntake\":true,\"schedules\":", "\"trackIntake\":false,\"schedules\":[],\"recordedSchedules\":"))
        assertTrue(plan.isRecord && plan.rows.size == 3)
        assertEquals("false", "${body(plan)["trackIntake"]}")
    }

    @Test
    fun `two rows never dose in the same minute of the same day`() {
        val plan = plan()
        val weekend = opened(plan, 1).copy(times = listOf(time(8)))
        assertNull("the weekend may share 08:00 with the week", refusal { plan.edited(1, weekend) })
        assertEquals(MedicationPlanRefusal.Reason.clash, refusal { plan.edited(1, weekend.copy(kind = CadenceKind.daily)) })
        assertEquals(MedicationPlanRefusal.Reason.clash, refusal { plan.edited(1, weekend.copy(times = listOf(time(20)))) })
        val another = MedicationPlanRowEdit(CadenceKind.daily, CadenceSubControls.makeDefault(), listOf(time(10)))
        assertEquals(MedicationPlanRefusal.Reason.clash, refusal { plan.applying(MedicationPlanChange.Add(another)) })
    }

    @Test
    fun `nothing to write is no write`() {
        val plan = plan()
        val edit = opened(plan, 0)
        val refused = listOf(edit, edit.copy(times = emptyList()), edit.copy(times = listOf(time(9), time(9))), edit.copy(kind = CadenceKind.rolling, times = listOf(time(9), time(12))))
        for (one in refused) assertEquals("$one", MedicationPlanRefusal.Reason.incomplete, refusal { plan.edited(0, one) })
        assertEquals(MedicationPlanRefusal.Reason.incomplete, refusal { plan.edited(7, edit) })
    }

    @Test
    fun `adding appends one, removing takes one, the last planned one stays`() {
        val plan = plan()
        val added = plan.applying(MedicationPlanChange.Add(MedicationPlanRowEdit.new()))
        assertEquals(plan.rows, added.rows.take(3))
        assertEquals(Triple(listOf("12:00"), "FREQ=DAILY", ScheduleType.scheduled), added.rows[3].let { Triple(it.timesOfDay, it.rrule, it.scheduleType) })
        assertEquals(listOf(plan.rows[0], plan.rows[2]), plan.applying(MedicationPlanChange.Remove(1)).rows)
        val single = plan.copy(rows = listOf(plan.rows[0], MedicationScheduleDTO(windowStart = "08:00", scheduleType = ScheduleType.prn)))
        assertTrue(!single.canRemove(0) && single.canRemove(1))
        assertEquals(MedicationPlanRefusal.Reason.lastRow, refusal { single.applying(MedicationPlanChange.Remove(0)) })
    }

    @Test
    fun `a row of a type this app cannot name keeps the whole plan read-only`() {
        val plan = plan()
        assertTrue(plan.canBeReplaced)
        assertFalse(plan.copy(rows = plan.rows + MedicationScheduleDTO(windowStart = "08:00", scheduleType = ScheduleType.unknown)).canBeReplaced)
    }

    @Test
    fun `mixed rows each keep their line, and the 15th is not left out`() {
        val entries = plan().rows.map { ScheduleEntry.fromDTO(it, oneShot = false) }
        assertNotEquals(MedicationPlanText.line(MedicationSchedule(listOf(time(20)))), MedicationRhythmText.line(entries[2]))
        assertEquals(3, checkNotNull(MedicationPlanText.line(MedicationSchedule(entries = entries))).lines().size)
        val monthly = checkNotNull(MedicationPlanText.line(MedicationSchedule(entries = listOf(entries[2]))))
        assertTrue(monthly, MedicationRhythmText.words("FREQ=MONTHLY;BYMONTHDAY=1,15") in monthly)
        assertFalse(monthly, monthly.startsWith(checkNotNull(MedicationRhythmText.own(Cadence.Monthly(day = 1))) + ","))
    }

    @Test
    fun `a stored rule reads whole or says that it is its own`() {
        val custom = MedicationRhythmText.words("FREQ=MONTHLY;BYMONTHDAY=-1")
        assertEquals(custom, MedicationRhythmText.words("FREQ=DAILY;COUNT=10"))
        assertEquals(custom, MedicationRhythmText.words("FREQ=DAILY;UNTIL=soon"))
        assertTrue("15" in MedicationRhythmText.words("FREQ=MONTHLY;BYMONTHDAY=15,1"))
        assertTrue("3" in MedicationRhythmText.words("FREQ=DAILY;INTERVAL=3"))
        assertTrue("2027" in MedicationRhythmText.words("FREQ=DAILY;UNTIL=20270630T120000Z"))
    }

    @Test
    fun `closed plans have their times with the dose, each once, and a stretch without a plan says so`() {
        val history = hlJson.decodeFromString<MedicationPlanHistory>(
            """{"currentSince":"2026-12-01T08:00:00.000Z","revisions":[
            {"id":"r2","validFrom":"2026-10-01T08:00:00.000Z","validUntil":"2026-12-01T08:00:00.000Z","source":"ARCHIVED","entries":[
            {"timesOfDay":["20:00"],"label":null,"dose":"2 tablets","scheduleType":"SCHEDULED"},{"timesOfDay":["08:00"],"label":null,"dose":null,"scheduleType":"SCHEDULED"},
            {"timesOfDay":["08:00"],"label":"Weekend","dose":null,"scheduleType":"SCHEDULED"}]},
            {"id":"r1","validFrom":"2026-09-01T08:00:00.000Z","validUntil":"2026-10-01T08:00:00.000Z","source":"MANUAL","entries":[]}]}""",
        )
        assertEquals("${ClockTimeText.wire("08:00")}, ${ClockTimeText.wire("20:00")} ${MedicationDoseText.shown("2 tablets")}", MedicationPlanHistoryText.times(history.revisions[0]))
        assertTrue(MedicationPlanHistoryText.times(history.revisions[1]).isNotEmpty())
        assertNotEquals(MedicationPlanHistoryText.span(history.revisions[0]), MedicationPlanHistoryText.span(history.revisions[1]))
    }
}
