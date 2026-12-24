package dev.healthlog.android.screens.cycle

import dev.healthlog.android.models.cycle.CycleCervicalMucus
import dev.healthlog.android.models.cycle.CycleCervixFirmness
import dev.healthlog.android.models.cycle.CycleCervixOpening
import dev.healthlog.android.models.cycle.CycleCervixPosition
import dev.healthlog.android.models.cycle.CycleContraceptiveKind
import dev.healthlog.android.models.cycle.CycleDayLogWrite
import dev.healthlog.android.models.cycle.CycleFlowLevel
import dev.healthlog.android.models.cycle.CycleOvulationTest
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.models.cycle.CyclePeriodRequest
import dev.healthlog.android.models.cycle.CycleSymptomDTO
import dev.healthlog.android.models.cycle.CycleTestResult
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** The body of the form as the server takes it: what was not said is left out. */
@Suppress("LongParameterList")
internal fun CycleCaptureSheet.buildWrite(
    date: Instant,
    flow: CycleFlowLevel,
    selectedSymptoms: Set<String>,
    symptomSeverity: Map<String, Int>,
    hasBBT: Boolean,
    bbt: Double,
    temperatureExcluded: Boolean = false,
    ovulationTest: CycleOvulationTest?,
    cervicalMucus: CycleCervicalMucus?,
    cervixPosition: CycleCervixPosition? = null,
    cervixFirmness: CycleCervixFirmness? = null,
    cervixOpening: CycleCervixOpening? = null,
    intermenstrualBleeding: Boolean = false,
    pregnancyTest: CycleTestResult? = null,
    progesteroneTest: CycleTestResult? = null,
    contraceptive: CycleContraceptiveKind? = null,
    sexualActivity: Boolean,
    protectedSex: Boolean,
    note: String,
): CycleDayLogWrite {
    val key = dayKey(date)
    return CycleDayLogWrite(
        date = key,
        flow = flow,
        intermenstrualBleeding = intermenstrualBleeding,
        basalBodyTempC = if (hasBBT) hundredths(bbt) else null,
        // Says something about a reading, so never without one.
        temperatureExcluded = true.takeIf { hasBBT && temperatureExcluded },
        ovulationTest = ovulationTest,
        cervicalMucus = cervicalMucus,
        cervixPosition = cervixPosition,
        cervixFirmness = cervixFirmness,
        cervixOpening = cervixOpening,
        sexualActivity = true.takeIf { sexualActivity },
        protectedSex = protectedSex.takeIf { sexualActivity },
        pregnancyTest = pregnancyTest,
        progesteroneTest = progesteroneTest,
        contraceptive = contraceptive,
        symptoms = selectedSymptoms.sorted().map { CycleSymptomDTO(key = it, severity = symptomSeverity[it]) }.ifEmpty { null },
        note = note.trimmingWhitespacesAndNewlines().ifEmpty { null },
        loggedAt = iso(date),
        source = "MANUAL",
        externalId = "cycle-manual:$key",
    )
}

/** Null where nothing was said about a period. */
internal fun CycleCaptureSheet.buildPeriodRequest(action: CyclePeriodAction?, date: Instant): CyclePeriodRequest? {
    if (action == null) return null
    val key = dayKey(date)
    return CyclePeriodRequest(action = action, date = key, loggedAt = iso(date), externalId = "cycle-period:${action.rawValue}:$key")
}

/** The day in the zone of the account. */
internal fun CycleCaptureSheet.dayKey(date: Instant, timeZone: ZoneId = ProfileDay.timeZone): String = ProfileDay.key(date, timeZone)

/** "2026-12-24T08:41:00Z" */
internal fun CycleCaptureSheet.iso(date: Instant): String = date.truncatedTo(ChronoUnit.SECONDS).toString()

// inlined: isoFormatter: `iso`
