package dev.healthlog.android.models.cycle

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.Serializable

/** `POST /api/cycle/day-logs`. What is missing stays as it is: the route takes no null. */
@Serializable(with = CycleDayLogWrite.Serializer::class)
data class CycleDayLogWrite(
    val date: String,
    val flow: CycleFlowLevel? = null,
    val intermenstrualBleeding: Boolean? = null,
    val basalBodyTempC: Double? = null,
    val temperatureExcluded: Boolean? = null,
    val ovulationTest: CycleOvulationTest? = null,
    val cervicalMucus: CycleCervicalMucus? = null,
    val cervixPosition: CycleCervixPosition? = null,
    val cervixFirmness: CycleCervixFirmness? = null,
    val cervixOpening: CycleCervixOpening? = null,
    val sexualActivity: Boolean? = null,
    val protectedSex: Boolean? = null,
    val pregnancyTest: CycleTestResult? = null,
    val progesteroneTest: CycleTestResult? = null,
    val contraceptive: CycleContraceptiveKind? = null,
    val symptoms: List<CycleSymptomDTO>? = null,
    val note: String? = null,
    /** ISO 8601. The later one wins. */
    val loggedAt: String,
    val source: String = "MANUAL",
    /** The same day is the same row. */
    val externalId: String? = null,
) {
    internal object Serializer : HandWrittenCodable<CycleDayLogWrite>("CycleDayLogWrite") {
        override fun init(c: KeyedDecodingContainer) = CycleDayLogWrite(
            date = c.decode<String>("date"),
            flow = CyclePredictionEngine.FlowLevel.entries.fromRawValue(c.decodeIfPresent<String>("flow")),
            intermenstrualBleeding = c.decodeIfPresent<Boolean>("intermenstrualBleeding"),
            basalBodyTempC = c.decodeIfPresent<Double>("basalBodyTempC"),
            temperatureExcluded = c.decodeIfPresent<Boolean>("temperatureExcluded"),
            ovulationTest = CyclePredictionEngine.OvulationTest.entries.fromRawValue(c.decodeIfPresent<String>("ovulationTest")),
            cervicalMucus = CyclePredictionEngine.CervicalMucus.entries.fromRawValue(c.decodeIfPresent<String>("cervicalMucus")),
            cervixPosition = CycleCervixPosition.entries.fromRawValue(c.decodeIfPresent<String>("cervixPosition")),
            cervixFirmness = CycleCervixFirmness.entries.fromRawValue(c.decodeIfPresent<String>("cervixFirmness")),
            cervixOpening = CycleCervixOpening.entries.fromRawValue(c.decodeIfPresent<String>("cervixOpening")),
            sexualActivity = c.decodeIfPresent<Boolean>("sexualActivity"),
            protectedSex = c.decodeIfPresent<Boolean>("protectedSex"),
            pregnancyTest = CycleTestResult.entries.fromRawValue(c.decodeIfPresent<String>("pregnancyTest")),
            progesteroneTest = CycleTestResult.entries.fromRawValue(c.decodeIfPresent<String>("progesteroneTest")),
            contraceptive = CycleContraceptiveKind.entries.fromRawValue(c.decodeIfPresent<String>("contraceptive")),
            symptoms = c.decodeIfPresent<List<CycleSymptomDTO>>("symptoms"),
            note = c.decodeIfPresent<String>("note"),
            loggedAt = c.decode<String>("loggedAt"),
            source = c.decode<String>("source"),
            externalId = c.decodeIfPresent<String>("externalId"),
        )

        override fun encode(value: CycleDayLogWrite, c: KeyedEncodingContainer) {
            c.encode(value.date, "date")
            c.encodeIfPresent(value.flow?.rawValue, "flow")
            c.encodeIfPresent(value.intermenstrualBleeding, "intermenstrualBleeding")
            c.encodeIfPresent(value.basalBodyTempC, "basalBodyTempC")
            c.encodeIfPresent(value.temperatureExcluded, "temperatureExcluded")
            c.encodeIfPresent(value.ovulationTest?.rawValue, "ovulationTest")
            c.encodeIfPresent(value.cervicalMucus?.rawValue, "cervicalMucus")
            c.encodeIfPresent(value.cervixPosition?.rawValue, "cervixPosition")
            c.encodeIfPresent(value.cervixFirmness?.rawValue, "cervixFirmness")
            c.encodeIfPresent(value.cervixOpening?.rawValue, "cervixOpening")
            c.encodeIfPresent(value.sexualActivity, "sexualActivity")
            c.encodeIfPresent(value.protectedSex, "protectedSex")
            c.encodeIfPresent(value.pregnancyTest?.rawValue, "pregnancyTest")
            c.encodeIfPresent(value.progesteroneTest?.rawValue, "progesteroneTest")
            c.encodeIfPresent(value.contraceptive?.rawValue, "contraceptive")
            c.encodeIfPresent(value.symptoms, "symptoms")
            c.encodeIfPresent(value.note, "note")
            c.encode(value.loggedAt, "loggedAt")
            c.encode(value.source, "source")
            c.encodeIfPresent(value.externalId, "externalId")
        }
    }
}

/** `PATCH /api/cycle/day-logs/{id}`: an emptied field sends null, one nobody touched sends nothing. */
@Serializable(with = CycleDayLogPatch.Serializer::class)
data class CycleDayLogPatch(
    val flow: RecordPatchField<CycleFlowLevel> = RecordPatchField.Unchanged,
    val intermenstrualBleeding: Boolean? = null,
    val basalBodyTempC: RecordPatchField<Double> = RecordPatchField.Unchanged,
    val temperatureExcluded: Boolean? = null,
    val ovulationTest: RecordPatchField<CycleOvulationTest> = RecordPatchField.Unchanged,
    val cervicalMucus: RecordPatchField<CycleCervicalMucus> = RecordPatchField.Unchanged,
    val cervixPosition: RecordPatchField<CycleCervixPosition> = RecordPatchField.Unchanged,
    val cervixFirmness: RecordPatchField<CycleCervixFirmness> = RecordPatchField.Unchanged,
    val cervixOpening: RecordPatchField<CycleCervixOpening> = RecordPatchField.Unchanged,
    val sexualActivity: Boolean? = null,
    val protectedSex: RecordPatchField<Boolean> = RecordPatchField.Unchanged,
    val pregnancyTest: RecordPatchField<CycleTestResult> = RecordPatchField.Unchanged,
    val progesteroneTest: RecordPatchField<CycleTestResult> = RecordPatchField.Unchanged,
    val contraceptive: RecordPatchField<CycleContraceptiveKind> = RecordPatchField.Unchanged,
    val symptoms: RecordPatchField<List<CycleSymptomDTO>> = RecordPatchField.Unchanged,
    val note: RecordPatchField<String> = RecordPatchField.Unchanged,
    val loggedAt: String? = null,
) {
    internal object Serializer : HandWrittenCodable<CycleDayLogPatch>("CycleDayLogPatch") {
        override fun init(c: KeyedDecodingContainer) = CycleDayLogPatch(
            flow = word(c, "flow", CyclePredictionEngine.FlowLevel.entries),
            intermenstrualBleeding = c.decodeIfPresent<Boolean>("intermenstrualBleeding"),
            basalBodyTempC = RecordPatchField.decode<Double>(c, "basalBodyTempC"),
            temperatureExcluded = c.decodeIfPresent<Boolean>("temperatureExcluded"),
            ovulationTest = word(c, "ovulationTest", CyclePredictionEngine.OvulationTest.entries),
            cervicalMucus = word(c, "cervicalMucus", CyclePredictionEngine.CervicalMucus.entries),
            cervixPosition = word(c, "cervixPosition", CycleCervixPosition.entries),
            cervixFirmness = word(c, "cervixFirmness", CycleCervixFirmness.entries),
            cervixOpening = word(c, "cervixOpening", CycleCervixOpening.entries),
            sexualActivity = c.decodeIfPresent<Boolean>("sexualActivity"),
            protectedSex = RecordPatchField.decode<Boolean>(c, "protectedSex"),
            pregnancyTest = word(c, "pregnancyTest", CycleTestResult.entries),
            progesteroneTest = word(c, "progesteroneTest", CycleTestResult.entries),
            contraceptive = word(c, "contraceptive", CycleContraceptiveKind.entries),
            symptoms = RecordPatchField.decode<List<CycleSymptomDTO>>(c, "symptoms"),
            note = RecordPatchField.decode<String>(c, "note"),
            loggedAt = c.decodeIfPresent<String>("loggedAt"),
        )

        override fun encode(value: CycleDayLogPatch, c: KeyedEncodingContainer) {
            value.flow.text().encode(c, "flow")
            c.encodeIfPresent(value.intermenstrualBleeding, "intermenstrualBleeding")
            value.basalBodyTempC.encode(c, "basalBodyTempC")
            c.encodeIfPresent(value.temperatureExcluded, "temperatureExcluded")
            value.ovulationTest.text().encode(c, "ovulationTest")
            value.cervicalMucus.text().encode(c, "cervicalMucus")
            value.cervixPosition.text().encode(c, "cervixPosition")
            value.cervixFirmness.text().encode(c, "cervixFirmness")
            value.cervixOpening.text().encode(c, "cervixOpening")
            c.encodeIfPresent(value.sexualActivity, "sexualActivity")
            value.protectedSex.encode(c, "protectedSex")
            value.pregnancyTest.text().encode(c, "pregnancyTest")
            value.progesteroneTest.text().encode(c, "progesteroneTest")
            value.contraceptive.text().encode(c, "contraceptive")
            value.symptoms.encode(c, "symptoms")
            value.note.encode(c, "note")
            c.encodeIfPresent(value.loggedAt, "loggedAt")
        }

        /** A word of a later version changes nothing. */
        private fun <T : RawRepresentable> word(c: KeyedDecodingContainer, forKey: String, cases: List<T>): RecordPatchField<T> =
            when (val field = RecordPatchField.decode<String>(c, forKey)) {
                is RecordPatchField.Set -> cases.fromRawValue(field.newValue)?.let { RecordPatchField.Set(it) } ?: RecordPatchField.Unchanged
                RecordPatchField.Clear -> RecordPatchField.Clear
                RecordPatchField.Unchanged -> RecordPatchField.Unchanged
            }

        private fun RecordPatchField<RawRepresentable>.text(): RecordPatchField<String> = when (this) {
            is RecordPatchField.Set -> RecordPatchField.Set(newValue.rawValue)
            RecordPatchField.Clear -> RecordPatchField.Clear
            RecordPatchField.Unchanged -> RecordPatchField.Unchanged
        }
    }
}

/** `POST /api/cycle/day-logs/bulk` */
@Serializable
data class CycleBulkRequest(val entries: List<CycleDayLogWrite>)

enum class CyclePeriodAction(override val rawValue: String) : RawRepresentable {
    start("start"),
    end("end"),
}

/** `POST /api/cycle/period` */
@Serializable(with = CyclePeriodRequest.Serializer::class)
data class CyclePeriodRequest(val action: CyclePeriodAction, val date: String, val loggedAt: String, val externalId: String? = null) {
    internal object Serializer : HandWrittenCodable<CyclePeriodRequest>("CyclePeriodRequest") {
        override fun init(c: KeyedDecodingContainer) = CyclePeriodRequest(
            action = if (c.decode<String>("action") == CyclePeriodAction.end.rawValue) CyclePeriodAction.end else CyclePeriodAction.start,
            date = c.decode<String>("date"),
            loggedAt = c.decode<String>("loggedAt"),
            externalId = c.decodeIfPresent<String>("externalId"),
        )

        override fun encode(value: CyclePeriodRequest, c: KeyedEncodingContainer) {
            c.encode(value.action.rawValue, "action")
            c.encode(value.date, "date")
            c.encode(value.loggedAt, "loggedAt")
            c.encodeIfPresent(value.externalId, "externalId")
        }
    }
}

/** `PATCH /api/auth/me/cycle-prefs` */
@Serializable(with = CyclePrefsPatch.Serializer::class)
data class CyclePrefsPatch(
    /** Whether the cycle is on at all. */
    val enabled: Boolean? = null,
    val goal: CycleGoal? = null,
    val rawChartMode: Boolean? = null,
    val typicalCycleLength: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val typicalPeriodLength: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val lutealPhaseLength: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val predictionEnabled: Boolean? = null,
    val discreetNotifications: Boolean? = null,
    val sensitiveCategoryEncryption: Boolean? = null,
    val secondarySymptom: CycleSecondarySymptom? = null,
) {
    internal object Serializer : HandWrittenCodable<CyclePrefsPatch>("CyclePrefsPatch") {
        override fun init(c: KeyedDecodingContainer) = CyclePrefsPatch(
            enabled = c.decodeIfPresent<Boolean>("enabled"),
            goal = CyclePredictionEngine.CycleTrackingGoal.entries.fromRawValue(c.decodeIfPresent<String>("goal")),
            rawChartMode = c.decodeIfPresent<Boolean>("rawChartMode"),
            typicalCycleLength = RecordPatchField.decode<Int>(c, "typicalCycleLength"),
            typicalPeriodLength = RecordPatchField.decode<Int>(c, "typicalPeriodLength"),
            lutealPhaseLength = RecordPatchField.decode<Int>(c, "lutealPhaseLength"),
            predictionEnabled = c.decodeIfPresent<Boolean>("predictionEnabled"),
            discreetNotifications = c.decodeIfPresent<Boolean>("discreetNotifications"),
            sensitiveCategoryEncryption = c.decodeIfPresent<Boolean>("sensitiveCategoryEncryption"),
            secondarySymptom = CycleSecondarySymptom.entries.fromRawValue(c.decodeIfPresent<String>("secondarySymptom")),
        )

        override fun encode(value: CyclePrefsPatch, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.enabled, "enabled")
            c.encodeIfPresent(value.goal?.rawValue, "goal")
            c.encodeIfPresent(value.rawChartMode, "rawChartMode")
            value.typicalCycleLength.encode(c, "typicalCycleLength")
            value.typicalPeriodLength.encode(c, "typicalPeriodLength")
            value.lutealPhaseLength.encode(c, "lutealPhaseLength")
            c.encodeIfPresent(value.predictionEnabled, "predictionEnabled")
            c.encodeIfPresent(value.discreetNotifications, "discreetNotifications")
            c.encodeIfPresent(value.sensitiveCategoryEncryption, "sensitiveCategoryEncryption")
            c.encodeIfPresent(value.secondarySymptom?.rawValue, "secondarySymptom")
        }
    }
}
