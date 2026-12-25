package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.MedicationUnitsPerDose
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.testing.MainDispatcherRule
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.fromRawValue
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What a person does in the form, against the Swift form: the same steps have
 * to leave the same values and send the same body. The answers come from the
 * lines of `AddMedicationSheet.swift` itself, see tools/vectors.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AddMedicationSheetVectorTest {
    @get:Rule
    val main = MainDispatcherRule(UnconfinedTestDispatcher())

    private val file = Json.parseToJsonElement(File(System.getProperty("healthlog.vectors.cores"), "form.json").readText()).jsonObject
    private val zoneBox = ProfileTimeZoneBox.shared

    @After
    fun release() {
        HLClock.release()
        ProfileTimeZoneBox.shared = zoneBox
    }

    private fun rows(group: String): List<JsonObject> = file.getValue(group).jsonArray.map { it.jsonObject }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun AddMedicationSheetState.perform(step: JsonArray) {
        fun text(i: Int) = step[i].jsonPrimitive.content
        fun int(i: Int) = step[i].jsonPrimitive.int
        fun flag(i: Int) = step[i].jsonPrimitive.boolean
        fun date(i: Int) = Instant.ofEpochMilli(step[i].jsonPrimitive.long)
        when (text(0)) {
            "name" -> name = text(1)
            "dose" -> dose = text(1)
            "pack" -> dosesPerUnitText = text(1)
            "kind" -> onCadenceKind(checkNotNull(CadenceKind.entries.fromRawValue(text(1))))
            "day" -> cadenceSub = cadenceSub.copy(weekdays = CadenceWeekdayChips.toggled(cadenceSub.weekdays, Weekday.entries.first { it.rawValue == int(1) }))
            "intervalWeeks" -> cadenceSub = cadenceSub.copy(intervalWeeks = int(1))
            "dayOfMonth" -> cadenceSub = cadenceSub.copy(dayOfMonth = int(1))
            "intervalMonths" -> cadenceSub = cadenceSub.copy(intervalMonths = int(1))
            "rollingDays" -> cadenceSub = cadenceSub.copy(rollingDays = int(1))
            "cyclicOnWeeks" -> cadenceSub = cadenceSub.copy(cyclicOnWeeks = int(1))
            "cyclicOffWeeks" -> cadenceSub = cadenceSub.copy(cyclicOffWeeks = int(1))
            "yearly" -> cadenceSub = cadenceSub.copy(yearlyDate = date(1))
            // The two lines of the row's picker.
            "start" -> {
                startsOn = CourseWindowRow.normalized(date(1))
                if (isOneShot) endsOn = startsOn
            }
            "end" -> endsOn = CourseWindowRow.normalized(date(1))
            "noEnd" -> endsOn = CourseWindowRow.endsOn(noEnd = flag(1), startsOn = startsOn)
            "addTime" -> if (times.size < MedicationCadenceLogic.maxTimes(cadenceKind)) times = times + ScheduleTimeRow(time = TimeOfDay(hour = 12, minute = 0))
            "removeTime" -> if (times.size > 1 && int(1) < times.size) times = times - times[int(1)]
            "time" -> if (int(1) < times.size) {
                val row = times[int(1)].id
                times = ScheduleTimeRow.setting(times, row, ScheduleTimeRow.date(times, row).atZone(HLClock.zone()).withHour(int(2)).withMinute(int(3)).toInstant())
            }
            "grace" -> graceEnabled = flag(1)
            "graceMinutes" -> graceMinutes = int(1)
            "delivery" -> deliveryForm = checkNotNull(MedicationDeliveryFormOption.entries.fromRawValue(text(1)))
            "sites" -> trackInjectionSites = flag(1)
            "site" -> allowedInjectionSites =
                InjectionSiteTrackingSection.allowed(allowedInjectionSites, checkNotNull(InjectionSite.entries.fromRawValue(text(1))), isOn = flag(2))
            "category" -> category = MedicationCategoryPick(checkNotNull(MedicationCategoryOption.entries.fromRawValue(text(1))))
            "class" -> treatmentClass = checkNotNull(MedicationTreatmentClassOption.entries.fromRawValue(text(1)))
            "units" -> unitsPerDose = MedicationUnitsPerDose.from(decimal = step[1].jsonPrimitive.double)
            "notify" -> notificationsEnabled = flag(1)
            "track" -> trackIntake = flag(1)
            else -> error("no step $step")
        }
    }

    @Test
    fun `the same steps send the same body`() = runBlocking {
        val rows = rows("sheets")
        check(rows.size > 200)
        val servers = rows.map { it.text("served") }.distinct().associateWith { FormServer(it) }
        val stores = servers.mapValues { (_, server) -> server.store().apply { load() } }
        val differences = rows.flatMap { row ->
            HLClock.hold(Instant.ofEpochMilli(row.getValue("now").jsonPrimitive.long), ZoneId.of(row.text("device")))
            ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults()).apply { update(ZoneId.of(row.text("account"))) }
            val server = servers.getValue(row.text("served"))
            val store = stores.getValue(row.text("served"))
            server.created.clear()
            val state = AddMedicationSheetState().apply { onAppear() }
            for (step in row.getValue("steps").jsonArray.map { it.jsonArray }) {
                if (step[0].jsonPrimitive.content == "save") state.save(store) {} else state.perform(step)
            }
            val valid = state.isValid
            val dirty = state.isDirty
            var told = 0
            val saved = state.save(store) { told += 1 }
            check(told == if (saved) 1 else 0) { "the page around the sheet hears of a save once" }
            val here = mapOf(
                "valid" to JsonPrimitive(valid),
                "dirty" to JsonPrimitive(dirty),
                "saved" to JsonPrimitive(saved),
                "times" to JsonArray(state.times.map { JsonPrimitive(MedicationFormLogic.formatTime(it.time)) }),
                "startsOn" to JsonPrimitive(state.startsOn?.toEpochMilli()),
                "endsOn" to JsonPrimitive(state.endsOn?.toEpochMilli()),
                "grace" to JsonPrimitive(state.graceEnabled),
                "sites" to JsonArray(state.allowedInjectionSites.map { it.rawValue }.sorted().map(::JsonPrimitive)),
                "bodies" to JsonArray(server.created.toList()),
            )
            val names = setOf("name", "steps", "device", "account", "served", "now")
            assertEquals("a key of the row is compared with nothing", names + here.keys, row.keys)
            // The day of the year is read in the zone it was picked in, the one of the account. iOS reads it on the clock of the phone.
            val isAway = row.text("device") != row.text("account")
            val day = state.cadenceSub.yearlyDate.atZone(ZoneId.of(row.text("account")))
            val yearly = "BYMONTH=${day.monthValue};BYMONTHDAY=${day.dayOfMonth}"
            check(yearlyDay.findAll(canonical(here.getValue("bodies"))).all { it.value == yearly }) { "${row.text("name")}: picked $yearly" }
            fun compared(value: JsonElement) = canonical(value).let { if (isAway) yearlyDay.replace(it, "") else it }
            here.filter { (key, value) -> compared(value) != compared(row.getValue(key)) }
                .map { (key, value) -> "${row.text("name")}, $key: iOS ${canonical(row.getValue(key))}, here ${canonical(value)}   after ${row["steps"]}" }
        }
        assertEquals("${differences.size} differ", "", differences.take(8).joinToString("\n"))
    }

    @Test
    fun `the focus goes where it goes on iOS`() {
        for (row in rows("focus")) {
            val event = when (row.text("event")) {
                "sheetSettled" -> MedicationEditorFocus.Event.SheetSettled
                "submitted name" -> MedicationEditorFocus.Event.Submitted(MedicationEditorFocus.Field.Name)
                "submitted dose" -> MedicationEditorFocus.Event.Submitted(MedicationEditorFocus.Field.Dose)
                else -> MedicationEditorFocus.Event.ScheduleEditorEngaged
            }
            val from = row.getValue("from").jsonPrimitive.contentOrNull?.let { MedicationEditorFocus.Field.valueOf(it.replaceFirstChar(Char::uppercase)) }
            assertEquals("$row", row.getValue("to").jsonPrimitive.contentOrNull, MedicationEditorFocus.resolve(event, from = from)?.name?.lowercase())
        }
    }

    /** One text for equal contents: keys in order, 1 and 1.0 the same, and a key with null as a missing one. */
    private val yearlyDay = Regex("BYMONTH=\\d+;BYMONTHDAY=\\d+")

    private fun canonical(element: JsonElement): String = when (element) {
        is JsonObject -> element.filterValues { it !is JsonNull }.toSortedMap().entries.joinToString(",", "{", "}") { "${it.key}:${canonical(it.value)}" }
        is JsonArray -> element.joinToString(",", "[", "]") { canonical(it) }
        is JsonNull -> "null"
        is JsonPrimitive -> if (element.isString) "\"${element.content}\"" else element.doubleOrNull?.toString() ?: element.content
    }
}
