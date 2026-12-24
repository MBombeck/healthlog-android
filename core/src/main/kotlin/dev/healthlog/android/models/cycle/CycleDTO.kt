package dev.healthlog.android.models.cycle

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

// Every answer is read field by field: a missing one never costs the calendar.
// The words of the server stay text, with a typed value beside them.

typealias CycleFlowLevel = CyclePredictionEngine.FlowLevel
typealias CycleOvulationTest = CyclePredictionEngine.OvulationTest
typealias CycleCervicalMucus = CyclePredictionEngine.CervicalMucus
typealias CyclePhaseValue = CyclePredictionEngine.CyclePhase
typealias CyclePredictionMethod = CyclePredictionEngine.PredictionMethod
typealias CycleGoal = CyclePredictionEngine.CycleTrackingGoal

enum class CycleTestResult(override val rawValue: String) : RawRepresentable {
    negative("NEGATIVE"),
    positive("POSITIVE"),
    indeterminate("INDETERMINATE"),
}

enum class CycleContraceptiveKind(override val rawValue: String) : RawRepresentable {
    none("NONE"),
    unspecified("UNSPECIFIED"),
    implant("IMPLANT"),
    injection("INJECTION"),
    iud("IUD"),
    intravaginalRing("INTRAVAGINAL_RING"),
    oral("ORAL"),
    patch("PATCH"),
    emergency("EMERGENCY"),
}

enum class CycleRegularity(override val rawValue: String) : RawRepresentable {
    regular("REGULAR"),
    irregular("IRREGULAR"),
    learning("LEARNING"),
}

// MARK: - Cervix, by hand only

enum class CycleCervixPosition(override val rawValue: String) : RawRepresentable {
    low("LOW"),
    high("HIGH"),
}

enum class CycleCervixFirmness(override val rawValue: String) : RawRepresentable {
    firm("FIRM"),
    soft("SOFT"),
}

enum class CycleCervixOpening(override val rawValue: String) : RawRepresentable {
    closed("CLOSED"),
    `open`("OPEN"),
}

/** The second sign beside the temperature. */
enum class CycleSecondarySymptom(override val rawValue: String) : RawRepresentable {
    mucus("MUCUS"),
    cervix("CERVIX"),
}

@Serializable(with = CycleSymptomDTO.Serializer::class)
data class CycleSymptomDTO(
    val key: String,
    /** 1 to 4. */
    val severity: Int? = null,
) {
    internal object Serializer : HandWrittenCodable<CycleSymptomDTO>("CycleSymptomDTO") {
        override fun init(c: KeyedDecodingContainer) =
            CycleSymptomDTO(key = c.decodeIfPresent<String>("key").orEmpty(), severity = c.decodeIfPresent<Int>("severity"))

        override fun encode(value: CycleSymptomDTO, c: KeyedEncodingContainer) {
            c.encode(value.key, "key")
            c.encodeIfPresent(value.severity, "severity")
        }
    }
}

/** What was noted on one day. */
@Serializable(with = CycleDayLogDTO.Serializer::class)
data class CycleDayLogDTO(
    val id: String,
    /** `YYYY-MM-DD` */
    val date: String,
    val cycleId: String?,
    val flow: String?,
    val intermenstrualBleeding: Boolean,
    val basalBodyTempC: Double?,
    /** Measured with fever or too late: drawn, not counted. */
    val temperatureExcluded: Boolean,
    val ovulationTest: String?,
    val cervicalMucus: String?,
    val cervixPosition: String?,
    val cervixFirmness: String?,
    val cervixOpening: String?,
    val sexualActivity: Boolean,
    val protectedSex: Boolean?,
    val pregnancyTest: String?,
    val progesteroneTest: String?,
    val contraceptive: String?,
    val symptoms: List<CycleSymptomDTO>,
    val note: String?,
    val source: String,
    val externalId: String?,
    val syncVersion: Int,
    val updatedAt: Instant?,
    val deletedAt: Instant?,
) {
    val flowLevel: CycleFlowLevel?
        get() = CyclePredictionEngine.FlowLevel.entries.fromRawValue(flow)
    val ovulationTestValue: CycleOvulationTest?
        get() = CyclePredictionEngine.OvulationTest.entries.fromRawValue(ovulationTest)
    val cervicalMucusValue: CycleCervicalMucus?
        get() = CyclePredictionEngine.CervicalMucus.entries.fromRawValue(cervicalMucus)
    val cervixPositionValue: CycleCervixPosition?
        get() = CycleCervixPosition.entries.fromRawValue(cervixPosition)
    val cervixFirmnessValue: CycleCervixFirmness?
        get() = CycleCervixFirmness.entries.fromRawValue(cervixFirmness)
    val cervixOpeningValue: CycleCervixOpening?
        get() = CycleCervixOpening.entries.fromRawValue(cervixOpening)
    val contraceptiveKind: CycleContraceptiveKind?
        get() = CycleContraceptiveKind.entries.fromRawValue(contraceptive)

    internal object Serializer : HandWrittenCodable<CycleDayLogDTO>("CycleDayLogDTO") {
        public override fun init(c: KeyedDecodingContainer) = CycleDayLogDTO(
            id = c.decodeIfPresent<String>("id").orEmpty(),
            date = c.decodeIfPresent<String>("date").orEmpty(),
            cycleId = c.decodeIfPresent<String>("cycleId"),
            flow = c.decodeIfPresent<String>("flow"),
            intermenstrualBleeding = c.decodeIfPresent<Boolean>("intermenstrualBleeding") ?: false,
            basalBodyTempC = c.decodeIfPresent<Double>("basalBodyTempC"),
            temperatureExcluded = c.decodeIfPresent<Boolean>("temperatureExcluded") ?: false,
            ovulationTest = c.decodeIfPresent<String>("ovulationTest"),
            cervicalMucus = c.decodeIfPresent<String>("cervicalMucus"),
            cervixPosition = c.decodeIfPresent<String>("cervixPosition"),
            cervixFirmness = c.decodeIfPresent<String>("cervixFirmness"),
            cervixOpening = c.decodeIfPresent<String>("cervixOpening"),
            sexualActivity = c.decodeIfPresent<Boolean>("sexualActivity") ?: false,
            protectedSex = c.decodeIfPresent<Boolean>("protectedSex"),
            pregnancyTest = c.decodeIfPresent<String>("pregnancyTest"),
            progesteroneTest = c.decodeIfPresent<String>("progesteroneTest"),
            contraceptive = c.decodeIfPresent<String>("contraceptive"),
            symptoms = c.decodeIfPresent<List<CycleSymptomDTO>>("symptoms").orEmpty(),
            note = c.decodeIfPresent<String>("note"),
            source = c.decodeIfPresent<String>("source") ?: "MANUAL",
            externalId = c.decodeIfPresent<String>("externalId"),
            syncVersion = c.decodeIfPresent<Int>("syncVersion") ?: 0,
            updatedAt = c.decodeDateIfPresent("updatedAt"),
            deletedAt = c.decodeDateIfPresent("deletedAt"),
        )
    }
}

@Serializable(with = MenstrualCycleDTO.Serializer::class)
data class MenstrualCycleDTO(
    val id: String,
    val startDate: String,
    val endDate: String?,
    val periodEndDate: String?,
    val lengthDays: Int?,
    val ovulationDate: String?,
    val ovulationConfirmed: Boolean,
    val isPredicted: Boolean,
    val syncVersion: Int,
    val updatedAt: Instant?,
) {
    internal object Serializer : HandWrittenCodable<MenstrualCycleDTO>("MenstrualCycleDTO") {
        override fun init(c: KeyedDecodingContainer) = MenstrualCycleDTO(
            id = c.decodeIfPresent<String>("id").orEmpty(),
            startDate = c.decodeIfPresent<String>("startDate").orEmpty(),
            endDate = c.decodeIfPresent<String>("endDate"),
            periodEndDate = c.decodeIfPresent<String>("periodEndDate"),
            lengthDays = c.decodeIfPresent<Int>("lengthDays"),
            ovulationDate = c.decodeIfPresent<String>("ovulationDate"),
            ovulationConfirmed = c.decodeIfPresent<Boolean>("ovulationConfirmed") ?: false,
            isPredicted = c.decodeIfPresent<Boolean>("isPredicted") ?: false,
            syncVersion = c.decodeIfPresent<Int>("syncVersion") ?: 0,
            updatedAt = c.decodeDateIfPresent("updatedAt"),
        )

        override fun encode(value: MenstrualCycleDTO, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.startDate, "startDate")
            c.encodeIfPresent(value.endDate, "endDate")
            c.encodeIfPresent(value.periodEndDate, "periodEndDate")
            c.encodeIfPresent(value.lengthDays, "lengthDays")
            c.encodeIfPresent(value.ovulationDate, "ovulationDate")
            c.encode(value.ovulationConfirmed, "ovulationConfirmed")
            c.encode(value.isPredicted, "isPredicted")
            c.encode(value.syncVersion, "syncVersion")
            value.updatedAt?.let { c.encodeDate(it, "updatedAt") }
        }
    }
}

/** The forecast: the likely first day with its band, and the fertile days where the person wants to know them. */
@Serializable(with = CyclePredictionDTO.Serializer::class)
data class CyclePredictionDTO(
    val method: String,
    val nextPeriodStart: String,
    val nextPeriodStartLow: String,
    val nextPeriodStartHigh: String,
    val fertileWindowStart: String?,
    val fertileWindowEnd: String?,
    val predictedOvulation: String?,
    val ovulationConfirmed: Boolean,
    val confidence: Double,
    val cyclesObserved: Int,
    val stillLearning: Boolean,
    val disclaimer: String,
) {
    val methodValue: CyclePredictionMethod?
        get() = CyclePredictionEngine.PredictionMethod.entries.fromRawValue(method)

    internal object Serializer : HandWrittenCodable<CyclePredictionDTO>("CyclePredictionDTO") {
        override fun init(c: KeyedDecodingContainer) = CyclePredictionDTO(
            method = c.decodeIfPresent<String>("method") ?: "CALENDAR",
            nextPeriodStart = c.decodeIfPresent<String>("nextPeriodStart").orEmpty(),
            nextPeriodStartLow = c.decodeIfPresent<String>("nextPeriodStartLow").orEmpty(),
            nextPeriodStartHigh = c.decodeIfPresent<String>("nextPeriodStartHigh").orEmpty(),
            fertileWindowStart = c.decodeIfPresent<String>("fertileWindowStart"),
            fertileWindowEnd = c.decodeIfPresent<String>("fertileWindowEnd"),
            predictedOvulation = c.decodeIfPresent<String>("predictedOvulation"),
            ovulationConfirmed = c.decodeIfPresent<Boolean>("ovulationConfirmed") ?: false,
            confidence = c.decodeIfPresent<Double>("confidence") ?: 0.0,
            cyclesObserved = c.decodeIfPresent<Int>("cyclesObserved") ?: 0,
            stillLearning = c.decodeIfPresent<Boolean>("stillLearning") ?: true,
            disclaimer = c.decodeIfPresent<String>("disclaimer").orEmpty(),
        )

        override fun encode(value: CyclePredictionDTO, c: KeyedEncodingContainer) {
            c.encode(value.method, "method")
            c.encode(value.nextPeriodStart, "nextPeriodStart")
            c.encode(value.nextPeriodStartLow, "nextPeriodStartLow")
            c.encode(value.nextPeriodStartHigh, "nextPeriodStartHigh")
            c.encodeIfPresent(value.fertileWindowStart, "fertileWindowStart")
            c.encodeIfPresent(value.fertileWindowEnd, "fertileWindowEnd")
            c.encodeIfPresent(value.predictedOvulation, "predictedOvulation")
            c.encode(value.ovulationConfirmed, "ovulationConfirmed")
            c.encode(value.confidence, "confidence")
            c.encode(value.cyclesObserved, "cyclesObserved")
            c.encode(value.stillLearning, "stillLearning")
            c.encode(value.disclaimer, "disclaimer")
        }
    }
}

/** What the person set for the cycle. */
@Serializable(with = CycleProfileDTO.Serializer::class)
data class CycleProfileDTO(
    val goal: String,
    val cycleTrackingEnabled: Boolean,
    val rawChartMode: Boolean,
    val predictionEnabled: Boolean,
    /** The server then words its notifications so that nobody beside the phone learns what they are about. */
    val discreetNotifications: Boolean,
    val sensitiveCategoryEncryption: Boolean,
    val typicalCycleLength: Int?,
    val typicalPeriodLength: Int?,
    val lutealPhaseLength: Int?,
    val secondarySymptom: String,
    val updatedAt: Instant?,
    val pregnancy: CyclePregnancyDTO?,
) {
    val goalValue: CycleGoal?
        get() = CyclePredictionEngine.CycleTrackingGoal.entries.fromRawValue(goal)
    val secondarySymptomValue: CycleSecondarySymptom
        get() = CycleSecondarySymptom.entries.fromRawValue(secondarySymptom) ?: CycleSecondarySymptom.mucus

    /** At once, while the server is asked. */
    fun withSecondarySymptom(raw: String): CycleProfileDTO = copy(secondarySymptom = raw)

    internal object Serializer : HandWrittenCodable<CycleProfileDTO>("CycleProfileDTO") {
        override fun init(c: KeyedDecodingContainer) = CycleProfileDTO(
            goal = c.decodeIfPresent<String>("goal") ?: "GENERAL_HEALTH",
            cycleTrackingEnabled = c.decodeIfPresent<Boolean>("cycleTrackingEnabled") ?: false,
            rawChartMode = c.decodeIfPresent<Boolean>("rawChartMode") ?: false,
            predictionEnabled = c.decodeIfPresent<Boolean>("predictionEnabled") ?: true,
            discreetNotifications = c.decodeIfPresent<Boolean>("discreetNotifications") ?: false,
            sensitiveCategoryEncryption = c.decodeIfPresent<Boolean>("sensitiveCategoryEncryption") ?: false,
            typicalCycleLength = c.decodeIfPresent<Int>("typicalCycleLength"),
            typicalPeriodLength = c.decodeIfPresent<Int>("typicalPeriodLength"),
            lutealPhaseLength = c.decodeIfPresent<Int>("lutealPhaseLength"),
            secondarySymptom = c.decodeIfPresent<String>("secondarySymptom") ?: "MUCUS",
            updatedAt = c.decodeDateIfPresent("updatedAt"),
            pregnancy = tryOrNull { c.decodeIfPresent<CyclePregnancyDTO>("pregnancy") },
        )

        override fun encode(value: CycleProfileDTO, c: KeyedEncodingContainer) {
            c.encode(value.goal, "goal")
            c.encode(value.cycleTrackingEnabled, "cycleTrackingEnabled")
            c.encode(value.rawChartMode, "rawChartMode")
            c.encode(value.predictionEnabled, "predictionEnabled")
            c.encode(value.discreetNotifications, "discreetNotifications")
            c.encode(value.sensitiveCategoryEncryption, "sensitiveCategoryEncryption")
            c.encodeIfPresent(value.typicalCycleLength, "typicalCycleLength")
            c.encodeIfPresent(value.typicalPeriodLength, "typicalPeriodLength")
            c.encodeIfPresent(value.lutealPhaseLength, "lutealPhaseLength")
            c.encode(value.secondarySymptom, "secondarySymptom")
            value.updatedAt?.let { c.encodeDate(it, "updatedAt") }
            c.encodeIfPresent(value.pregnancy, "pregnancy")
        }
    }
}

// MARK: - Envelopes

@Serializable(with = CycleCalendarProfile.Serializer::class)
data class CycleCalendarProfile(val goal: String, val rawChartMode: Boolean, val predictionEnabled: Boolean, val cyclesObserved: Int) {
    internal object Serializer : HandWrittenCodable<CycleCalendarProfile>("CycleCalendarProfile") {
        override fun init(c: KeyedDecodingContainer) = CycleCalendarProfile(
            goal = c.decodeIfPresent<String>("goal") ?: "GENERAL_HEALTH",
            rawChartMode = c.decodeIfPresent<Boolean>("rawChartMode") ?: false,
            predictionEnabled = c.decodeIfPresent<Boolean>("predictionEnabled") ?: true,
            cyclesObserved = c.decodeIfPresent<Int>("cyclesObserved") ?: 0,
        )

        override fun encode(value: CycleCalendarProfile, c: KeyedEncodingContainer) {
            c.encode(value.goal, "goal")
            c.encode(value.rawChartMode, "rawChartMode")
            c.encode(value.predictionEnabled, "predictionEnabled")
            c.encode(value.cyclesObserved, "cyclesObserved")
        }
    }
}

/** `GET /api/cycle/calendar` */
@Serializable(with = CycleCalendarResponse.Serializer::class)
data class CycleCalendarResponse(
    val profile: CycleCalendarProfile?,
    val pregnancy: CyclePregnancyDTO?,
    val prediction: CyclePredictionDTO?,
    /** Where the person stands in the cycle, as the server resolved it. */
    val verdict: CycleVerdictDTO?,
    val days: List<CalendarDayDTO>,
    /** The next cycles. Null from an older server. */
    val projection: List<CycleProjectedCycle>?,
    val projectionState: CycleProjectionState?,
    /** When the server said all this. */
    val generatedAt: Instant?,
) {
    internal object Serializer : HandWrittenCodable<CycleCalendarResponse>("CycleCalendarResponse") {
        override fun init(c: KeyedDecodingContainer) = CycleCalendarResponse(
            profile = c.decodeIfPresent<CycleCalendarProfile>("profile"),
            pregnancy = tryOrNull { c.decodeIfPresent<CyclePregnancyDTO>("pregnancy") },
            prediction = c.decodeIfPresent<CyclePredictionDTO>("prediction"),
            verdict = c.decodeIfPresent<CycleVerdictDTO>("verdict"),
            days = c.decodeIfPresent<List<CalendarDayDTO>>("days").orEmpty(),
            // One that cannot be read costs its card, not the calendar.
            projection = tryOrNull { c.decodeIfPresent<List<CycleProjectedCycle>>("projection") },
            projectionState = tryOrNull { c.decodeIfPresent<CycleProjectionState>("projectionState") },
            generatedAt = tryOrNull { c.nestedContainer("meta") }?.decodeDateIfPresent("generatedAt"),
        )

        override fun encode(value: CycleCalendarResponse, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.profile, "profile")
            c.encodeIfPresent(value.pregnancy, "pregnancy")
            c.encodeIfPresent(value.prediction, "prediction")
            c.encodeIfPresent(value.verdict, "verdict")
            c.encode(value.days, "days")
            c.encodeIfPresent(value.projection, "projection")
            c.encodeIfPresent(value.projectionState, "projectionState")
            value.generatedAt?.let { moment ->
                val meta = KeyedEncodingContainer(c.json)
                meta.encodeDate(moment, "generatedAt")
                c.encode(meta.finish(), "meta")
            }
        }
    }
}

@Serializable(with = CycleStatsDTO.Serializer::class)
data class CycleStatsDTO(val avgLengthDays: Int?, val lengthVariabilityDays: Double?, val avgPeriodLengthDays: Int?, val regularity: String) {
    val regularityValue: CycleRegularity?
        get() = CycleRegularity.entries.fromRawValue(regularity)

    internal object Serializer : HandWrittenCodable<CycleStatsDTO>("CycleStatsDTO") {
        override fun init(c: KeyedDecodingContainer) = CycleStatsDTO(
            avgLengthDays = c.decodeIfPresent<Int>("avgLengthDays"),
            lengthVariabilityDays = c.decodeIfPresent<Double>("lengthVariabilityDays"),
            avgPeriodLengthDays = c.decodeIfPresent<Int>("avgPeriodLengthDays"),
            regularity = c.decodeIfPresent<String>("regularity") ?: "LEARNING",
        )

        override fun encode(value: CycleStatsDTO, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.avgLengthDays, "avgLengthDays")
            c.encodeIfPresent(value.lengthVariabilityDays, "lengthVariabilityDays")
            c.encodeIfPresent(value.avgPeriodLengthDays, "avgPeriodLengthDays")
            c.encode(value.regularity, "regularity")
        }
    }
}

/** `GET /api/cycle/cycles` */
@Serializable(with = CycleListResponse.Serializer::class)
data class CycleListResponse(val cycles: List<MenstrualCycleDTO>, val stats: CycleStatsDTO?) {
    internal object Serializer : HandWrittenCodable<CycleListResponse>("CycleListResponse") {
        override fun init(c: KeyedDecodingContainer) =
            CycleListResponse(cycles = c.decodeIfPresent<List<MenstrualCycleDTO>>("cycles").orEmpty(), stats = c.decodeIfPresent<CycleStatsDTO>("stats"))

        override fun encode(value: CycleListResponse, c: KeyedEncodingContainer) {
            c.encode(value.cycles, "cycles")
            c.encodeIfPresent(value.stats, "stats")
        }
    }
}

// MARK: - Bulk drain results

enum class CycleBulkEntryStatus(override val rawValue: String) : RawRepresentable {
    inserted("inserted"),
    duplicate("duplicate"),
    updated("updated"),
    skipped("skipped"),
}

@Serializable(with = CycleBulkEntryResult.Serializer::class)
data class CycleBulkEntryResult(val index: Int, val status: CycleBulkEntryStatus, val id: String?, val externalId: String?, val reason: String?) {
    internal object Serializer : HandWrittenCodable<CycleBulkEntryResult>("CycleBulkEntryResult") {
        override fun init(c: KeyedDecodingContainer) = CycleBulkEntryResult(
            index = c.decodeIfPresent<Int>("index") ?: 0,
            // A word this build does not know is no storing.
            status = CycleBulkEntryStatus.entries.fromRawValue(c.decodeIfPresent<String>("status")) ?: CycleBulkEntryStatus.skipped,
            id = c.decodeIfPresent<String>("id"),
            externalId = c.decodeIfPresent<String>("externalId"),
            reason = c.decodeIfPresent<String>("reason"),
        )
    }
}

/** `POST /api/cycle/day-logs/bulk` */
@Serializable(with = CycleBulkResponse.Serializer::class)
data class CycleBulkResponse(val entries: List<CycleBulkEntryResult>) {
    internal object Serializer : HandWrittenCodable<CycleBulkResponse>("CycleBulkResponse") {
        override fun init(c: KeyedDecodingContainer) = CycleBulkResponse(c.decodeIfPresent<List<CycleBulkEntryResult>>("entries").orEmpty())
    }
}

/** `DELETE /api/cycle/all` */
@Serializable(with = CyclePurgeResponse.Serializer::class)
data class CyclePurgeResponse(val purged: Boolean, val dayLogs: Int, val customSymptoms: Int, val predictions: Int, val cycles: Int) {
    internal object Serializer : HandWrittenCodable<CyclePurgeResponse>("CyclePurgeResponse") {
        override fun init(c: KeyedDecodingContainer) = CyclePurgeResponse(
            purged = c.decodeIfPresent<Boolean>("purged") ?: false,
            dayLogs = c.decodeIfPresent<Int>("dayLogs") ?: 0,
            customSymptoms = c.decodeIfPresent<Int>("customSymptoms") ?: 0,
            predictions = c.decodeIfPresent<Int>("predictions") ?: 0,
            cycles = c.decodeIfPresent<Int>("cycles") ?: 0,
        )
    }
}
// omitted: SecondarySymptomOverlay: a data class has `copy`
// omitted: MetaKeys: the name stands where it is read
