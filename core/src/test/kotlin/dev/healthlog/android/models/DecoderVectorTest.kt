package dev.healthlog.android.models

import dev.healthlog.android.CoreVectors.compare
import dev.healthlog.android.VectorRow
import dev.healthlog.android.cache.BerlinDayKey
import dev.healthlog.android.screens.medications.MedicationFormLogic
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import java.time.ZoneId
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.Test

/** The same text into both apps, the same values out, and the same refusals. */
class DecoderVectorTest {
    private inline fun <reified T : Any> VectorRow.decode(): T? = tryOrNull { hlJson.decodeFromString<T>(text("text")) }

    private inline fun <reified T : Any> roundTrip(file: String) = compare("decoders", file) { row ->
        mapOf("encoded" to row.decode<T>()?.let { hlJson.encodeToJsonElement(it) })
    }

    @Test
    fun medications() = compare("decoders", "medications") { row ->
        mapOf("medication" to row.decode<MedicationWireDTO>()?.toDomain()?.let { fields(it) })
    }

    @Test
    fun intakes() = roundTrip<MedicationIntake>("intakes")

    @Test
    fun `answers to an intake`() = roundTrip<MedicationIntakeWireDTO>("answers")

    @Test
    fun schedules() = roundTrip<MedicationScheduleDTO>("schedules")

    @Test
    fun measurements() = compare("decoders", "measurements") { row ->
        val rows = row.decode<List<MeasurementWireDTO>>()
        mapOf("measurements" to rows?.let { MeasurementAggregator.mergeBloodPressure(it) }?.map { fields(it) })
    }

    @Test
    fun series() = roundTrip<MeasurementSeries>("series")

    @Test
    fun `rows of the card`() = roundTrip<ComplianceDisplay>("displays")

    @Test
    fun courses() = compare("decoders", "courses") { row ->
        val list = row.decode<MedicationCourseList>()
        mapOf(
            "courses" to list?.newestFirst?.map { listOf(it.id, it.startDay, it.endDay, it.status?.rawValue ?: "none", it.isCorrectable) },
            "canStart" to list?.canStartCourse,
        )
    }

    @Test
    fun `dates without a time`() = compare("decoders", "dates") { row ->
        val raw = row.text("text")
        mapOf(
            "course" to MedicationWireDTO.parseCourseDate(raw),
            "next" to MedicationWireDTO.parseNextDueAt(raw),
            "anchor" to ProfileDay.anchor(forKey = raw),
            "localDay" to CalendarDate.localDay(raw, calendar = Calendar(ZoneId.of("Pacific/Auckland"))),
            "startOfDay" to ProfileDay.startOfDay(forKey = raw, timeZone = ZoneId.of("America/New_York")),
            "later" to ProfileDay.key(raw, addingDays = -1),
        )
    }

    @Test
    fun `days of an account`() = compare("decoders", "dayKeys") { row ->
        val at = row.instant("at")
        mapOf(
            "key" to ProfileDay.key(at, timeZone = row.zone()),
            "start" to ProfileDay.startOfDay(at, timeZone = row.zone()),
            "left" to BerlinDayKey.secondsUntilNextMidnight(from = at, timeZone = row.zone()),
            "born" to CalendarDate.birthDay(ofStored = at, accountTimeZone = row.zone(), calendar = Calendar(ZoneId.of("Asia/Kolkata"))),
        )
    }

    @Test
    fun `units per dose`() = compare("decoders", "units") { row ->
        val found = MedicationUnitsPerDose.from(decimal = row.number("value"))
        mapOf("decimal" to found.decimalValue, "kind" to found::class.simpleName?.lowercase())
    }

    @Test
    fun `injection sites`() = compare("decoders", "sites") { row ->
        val site = InjectionSite.entries.fromRawValue(row.text("site"))!!
        mapOf(
            "server" to site.serverRawValue,
            "parsed" to InjectionSite.parse(site.serverRawValue)?.rawValue,
            "own" to InjectionSite.parse(site.rawValue)?.rawValue,
        )
    }

    @Test
    fun `every type of the server`() = compare("decoders", "kinds") { row ->
        val kind = ServerMeasurementType.entries.fromRawValue(row.text("type"))!!.metricKind
        mapOf("kind" to kind.rawValue, "unit" to kind.unit, "family" to kind.unitFamily?.name, "event" to kind.isCategoricalEvent)
    }

    @Test
    fun `pulse pressure`() = compare("decoders", "pressures") { row ->
        val found = BPDerivedReadout.derive(systolic = row.number("systolic"), diastolic = row.number("diastolic"))
        mapOf("pulse" to found?.pulsePressure, "mean" to found?.meanArterialPressure)
    }

    @Test
    fun `feet and inches`() = compare("decoders", "heights") { row ->
        val found = UnitPreferences.feetAndInches(fromCentimetres = row.number("cm"))
        mapOf("feet" to found?.feet, "inches" to found?.inches)
    }

    private fun fields(m: Medication) = mapOf(
        "cadences" to m.schedule.entries.map { describe(it.cadence) },
        "times" to m.schedule.times.map { MedicationFormLogic.formatTime(it) },
        "weekdays" to describe(m.schedule.weekdays),
        "weeks" to m.schedule.intervalWeeks,
        "windows" to m.schedule.entries.map { MedicationFormLogic.formatTime(it.windowStart) },
        "recorded" to m.recordedSchedule?.times?.map { MedicationFormLogic.formatTime(it) },
        "startsOn" to m.startsOn,
        "endsOn" to m.endsOn,
        "note" to m.note,
        "units" to m.effectiveUnitsPerDose,
        "nextDueAt" to m.nextDueAt,
        "overdue" to m.hasOpenOverdueDose,
        "remindersActive" to m.remindersActive,
        "tracks" to m.tracksIntake,
        "injection" to m.isInjection,
        "asksForSite" to m.injectionSiteCaptureEnabled,
        "sites" to m.allowedInjectionSites.map { it.rawValue },
        "courseStatus" to m.courseStatus?.rawValue,
        "endsCourse" to m.offersEndCourse,
        "stock" to m.stockDosesRemaining,
        "runway" to m.runwayDays,
        "related" to m.related?.items?.map { it.id },
        "ingredients" to m.ingredients?.items?.map { it.nutrient },
        "composition" to m.expectsComposition,
        "silent" to m.saysNoReminders,
        "active" to m.active,
        "notifications" to m.notificationsEnabled,
        "lowStock" to m.lowStockTriggerDays,
    )

    private fun fields(m: Measurement) = mapOf(
        "id" to m.id,
        "kind" to m.kind.rawValue,
        "at" to m.recordedAt,
        "value" to when (m.value) {
            is MeasurementValue.Scalar -> listOf(m.value.value)
            is MeasurementValue.BloodPressure -> listOf(m.value.systolic, m.value.diastolic)
        },
        "note" to m.note,
        "source" to m.source.rawValue,
        "diastolicId" to m.bloodPressureDiastolicId,
        "context" to m.glucoseContext?.rawValue,
        "main" to m.sleepSplit?.mainAsleepMinutes,
        "naps" to m.sleepSplit?.napCount,
        "mirror" to m.appleHealthMirror,
        "zone" to m.timeZone,
        "readOnly" to m.isServerDerivedReadOnly,
    )
}
