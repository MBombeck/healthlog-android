package dev.healthlog.android.repositories

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.cycle.CycleFlowLevel
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.models.records.FamilyRelationship
import dev.healthlog.android.repositories.UnsentRecord.Change
import dev.healthlog.android.repositories.UnsentRecord.Subject
import dev.healthlog.android.repositories.UnsentRecord.Value
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.util.UUID
import okio.ByteString

/** Something a person entered, changed or deleted that is not on the server and that the app no longer sends by itself. */
data class UnsentEntry(
    /** The row of the outbox. */
    val id: UUID,
    val record: UnsentRecord,
    val reason: OutboxHoldReason,
)

/** What a row is about, as far as the row itself says. A name only a store knows is looked up under [reference] when it is shown. */
data class UnsentRecord(
    val subject: Subject,
    val change: Change,
    val name: String? = null,
    /** The record that has the name: the marker of a lab value, the medication of a dose, the record a change is about. */
    val reference: String? = null,
    val metric: MetricKind? = null,
    val value: Value? = null,
    /** The time of the entry, or null when it names none. */
    val at: Instant? = null,
    /** The time is a day. */
    val isDay: Boolean = false,
) {
    enum class Subject {
        reading, mood, dose, lab, marker, illness, symptom, allergy, familyHistory, medication, cycleDay, period,
        customMetric, water, questionnaire, visitQuestion, aboutMe, targets,
    }

    enum class Change { entered, corrected, removed, restored, takenBack }

    sealed interface Value {
        data class Number(val number: Double, val unit: String?) : Value
        data class Words(val text: String) : Value
        data class Reading(val reading: Measurement) : Value
        data class Mood(val score: Int?) : Value
        data class Dose(val skipped: Boolean) : Value
        data class Illness(val type: IllnessType) : Value
        data class Relationship(val relationship: FamilyRelationship) : Value
        data class Intensity(val outOfTen: Int) : Value
        data class SideEffect(val entry: String?) : Value
        data class Supply(val units: Double?) : Value
        data class Flow(val level: CycleFlowLevel) : Value
        data class Period(val begins: Boolean) : Value

        /** How many records one row deletes or brings back. */
        data class Count(val records: Int) : Value
    }

    /** With a later correction of it. What the correction leaves out stays, a unit as well. */
    internal fun corrected(by: UnsentRecord): UnsentRecord {
        val newer = by.value
        val older = value
        return copy(
            name = by.name ?: name,
            value = when {
                newer is Value.Number && newer.unit == null && older is Value.Number -> newer.copy(unit = older.unit)
                else -> newer ?: older
            },
            at = by.at ?: at,
            isDay = if (by.at != null) by.isDay else isDay,
        )
    }
}

/** Why a kind of row is not listed: nobody typed it. Null for every other one. */
internal val OutboxKind.notListedBecause: String?
    get() = when (this) {
        OutboxKind.syncHealthKitSample, OutboxKind.uploadWorkoutBatch, OutboxKind.uploadAppleHealthSymptoms -> "read from the health store"
        OutboxKind.deleteHealthKitSamples, OutboxKind.deleteAppleHealthRecords -> "deleted in the health store"
        OutboxKind.updateInsightsLayout -> "the order of the tiles"
        OutboxKind.coachAboutMeDismissQuestion -> "a question put away"
        OutboxKind.unrecognized -> "a row of a later version, kept and never sent"
        else -> null
    }

/** Whether a row of this kind stands among the entries a person can look at one by one. */
val OutboxKind.isListedWhenUnsent: Boolean
    get() = notListedBecause == null

/** What this row says. Null for what nobody typed and for "later", which records no dose. A row that cannot be read keeps its kind. */
internal val OutboxQueue.Operation.unsentRecord: UnsentRecord?
    get() {
        if (!kind.isListedWhenUnsent) return null
        if (kind in takeKinds) {
            // A row that names only the id of its dose is a "later".
            val mark = intakeMark ?: return if (isLater) null else UnsentRecord(Subject.dose, Change.entered)
            return UnsentRecord(Subject.dose, Change.entered, reference = mark.medicationId, value = Value.Dose(mark.skipped), at = mark.slotAt ?: mark.takenAt)
        }
        return tryOrNull { read() } ?: unreadable
    }

private val OutboxQueue.Operation.isLater: Boolean
    get() = tryOrNull { OutboxQueue.Payloads.decode<MedicationsRepository.IntakeUpdate>(payload) } != null

/** Only the kind is left. */
private val OutboxQueue.Operation.unreadable: UnsentRecord
    get() {
        val name = kind.rawValue
        val change = when {
            kind == OutboxKind.undoUnansweredIntake || kind == OutboxKind.deleteIntake -> Change.takenBack
            name.startsWith("delete") || name.startsWith("bulkDelete") -> Change.removed
            name.startsWith("restore") -> Change.restored
            name.startsWith("update") || name.startsWith("resolve") || name.startsWith("tick") -> Change.corrected
            else -> Change.entered
        }
        return UnsentRecord(subject, change)
    }

private val OutboxQueue.Operation.subject: Subject
    get() = when (kind) {
        OutboxKind.createMeasurement, OutboxKind.updateMeasurement, OutboxKind.deleteMeasurement, OutboxKind.bulkDeleteMeasurements -> Subject.reading
        OutboxKind.logMood, OutboxKind.updateMood, OutboxKind.deleteMood -> Subject.mood
        OutboxKind.takeMedication, OutboxKind.logMedicationIntake, OutboxKind.updateIntake, OutboxKind.deleteIntake, OutboxKind.undoUnansweredIntake -> Subject.dose
        OutboxKind.createMedication, OutboxKind.updateMedication, OutboxKind.deleteMedication, OutboxKind.createMedicationSideEffect,
        OutboxKind.deleteMedicationSideEffect, OutboxKind.createMedicationInventory, OutboxKind.updateMedicationInventory,
        OutboxKind.deleteMedicationInventory,
        -> Subject.medication
        OutboxKind.logCycleDayLog, OutboxKind.updateCycleDayLog, OutboxKind.deleteCycleDayLog -> Subject.cycleDay
        OutboxKind.cyclePeriod -> Subject.period
        OutboxKind.createLab, OutboxKind.updateLab, OutboxKind.deleteLab, OutboxKind.restoreLabs -> Subject.lab
        OutboxKind.createBiomarker, OutboxKind.updateBiomarker, OutboxKind.deleteBiomarker -> Subject.marker
        OutboxKind.createIllnessEpisode, OutboxKind.updateIllnessEpisode, OutboxKind.deleteIllnessEpisode, OutboxKind.restoreIllnessEpisode,
        OutboxKind.resolveIllnessEpisode, OutboxKind.upsertIllnessDayLog,
        -> Subject.illness
        OutboxKind.createSymptomEvent -> Subject.symptom
        OutboxKind.createAllergy, OutboxKind.updateAllergy, OutboxKind.deleteAllergy -> Subject.allergy
        OutboxKind.createFamilyHistory, OutboxKind.updateFamilyHistory, OutboxKind.deleteFamilyHistory -> Subject.familyHistory
        OutboxKind.createMentalHealthAssessment -> Subject.questionnaire
        OutboxKind.createCustomMetric, OutboxKind.updateCustomMetric, OutboxKind.deleteCustomMetric, OutboxKind.createCustomMetricEntry,
        OutboxKind.updateCustomMetricEntry, OutboxKind.deleteCustomMetricEntry,
        -> Subject.customMetric
        OutboxKind.logNutrientWater -> Subject.water
        OutboxKind.addVisitQuestion, OutboxKind.tickVisitQuestion -> Subject.visitQuestion
        OutboxKind.coachAboutMeAdopt -> Subject.aboutMe
        OutboxKind.updateThresholds -> Subject.targets
        OutboxKind.syncHealthKitSample, OutboxKind.uploadWorkoutBatch, OutboxKind.uploadAppleHealthSymptoms, OutboxKind.deleteHealthKitSamples,
        OutboxKind.deleteAppleHealthRecords, OutboxKind.updateInsightsLayout, OutboxKind.coachAboutMeDismissQuestion, OutboxKind.unrecognized,
        -> error("${kind.rawValue} is not listed: ${kind.notListedBecause}")
    }

/** Throws for a payload of another shape. */
private fun OutboxQueue.Operation.read(): UnsentRecord {
    fun entered(name: String? = null, reference: String? = null, value: Value? = null, time: String? = null) =
        UnsentRecord(subject, Change.entered, name, reference, value = value).at(time)

    fun corrected(reference: String?, name: String? = null, value: Value? = null, time: String? = null) =
        UnsentRecord(subject, Change.corrected, name, reference, value = value).at(time)

    fun removed(reference: String?, value: Value? = null) = UnsentRecord(subject, Change.removed, reference = reference, value = value)

    fun restored(reference: String?, value: Value? = null) = UnsentRecord(subject, Change.restored, reference = reference, value = value)

    return when (kind) {
        OutboxKind.createMeasurement -> payload.holds<Measurement>().let {
            UnsentRecord(subject, Change.entered, metric = it.kind, value = Value.Reading(it), at = it.recordedAt)
        }
        OutboxKind.updateMeasurement -> payload.holds<MeasurementOutboxPayloads.UpdateMeasurement>().let { edit ->
            val reading = edit.newValue?.let { Measurement(edit.id, edit.kind, edit.patch.measuredAt ?: createdAt, it) }
            UnsentRecord(subject, Change.corrected, reference = edit.id, metric = edit.kind, value = reading?.let(Value::Reading), at = edit.patch.measuredAt)
        }
        OutboxKind.deleteMeasurement -> removed(payload.holds<MeasurementOutboxPayloads.DeleteMeasurement>().id)
        OutboxKind.bulkDeleteMeasurements -> removed(null, Value.Count(payload.holds<MeasurementOutboxPayloads.BulkDeleteMeasurements>().ids.size))
        OutboxKind.logMood -> payload.holds<MoodEntry>().let { UnsentRecord(subject, Change.entered, value = Value.Mood(it.score), at = it.moodLoggedAt) }
        OutboxKind.updateMood -> payload.holds<OutboxQueue.Payloads.UpdateMood>().let { edit ->
            UnsentRecord(subject, Change.corrected, reference = edit.id, value = edit.patch.mood?.let { Value.Mood(it.score) }, at = edit.patch.moodLoggedAt)
        }
        OutboxKind.deleteMood -> removed(payload.holds<OutboxQueue.Payloads.DeleteMood>().id)

        OutboxKind.updateIntake -> payload.holds<OutboxQueue.Payloads.UpdateIntake>().let {
            UnsentRecord(subject, Change.corrected, reference = it.medicationId, at = it.seen?.scheduledFor ?: it.patch.scheduledFor)
        }
        OutboxKind.deleteIntake -> payload.holds<OutboxQueue.Payloads.DeleteIntake>().let {
            UnsentRecord(subject, Change.takenBack, reference = it.medicationId, at = it.seen?.scheduledFor)
        }
        OutboxKind.undoUnansweredIntake -> payload.holds<UnansweredIntake>().let {
            UnsentRecord(subject, Change.takenBack, reference = it.medicationId, at = it.slotAt ?: it.takenAt)
        }

        OutboxKind.createMedication -> payload.holds<OutboxQueue.Payloads.CreateMedication>().body.let { entered(it.name, value = Value.Words(it.dose)) }
        OutboxKind.updateMedication -> payload.holds<OutboxQueue.Payloads.UpdateMedication>().let { edit ->
            corrected(edit.id, edit.patch.name, edit.patch.dose?.let(Value::Words))
        }
        OutboxKind.deleteMedication -> removed(payload.holds<OutboxQueue.Payloads.DeleteMedication>().id)
        OutboxKind.createMedicationSideEffect -> payload.holds<TherapyLogOutboxPayloads.CreateMedicationSideEffect>().let {
            entered(reference = it.medicationId, value = Value.SideEffect(it.body.entry)).copy(at = it.body.occurredAt)
        }
        OutboxKind.deleteMedicationSideEffect ->
            removed(payload.holds<TherapyLogOutboxPayloads.DeleteMedicationSideEffect>().medicationId, Value.SideEffect(null))
        OutboxKind.createMedicationInventory -> payload.holds<TherapyLogOutboxPayloads.CreateMedicationInventory>().let {
            entered(reference = it.medicationId, value = Value.Supply(it.body.unitsTotal))
        }
        OutboxKind.updateMedicationInventory -> payload.holds<TherapyLogOutboxPayloads.UpdateMedicationInventory>().let {
            corrected(it.medicationId, value = Value.Supply(it.patch.unitsRemaining))
        }
        OutboxKind.deleteMedicationInventory -> removed(payload.holds<TherapyLogOutboxPayloads.DeleteMedicationInventory>().medicationId, Value.Supply(null))

        // Only how strong the bleeding is. What else a day holds is nobody's business on a list.
        OutboxKind.logCycleDayLog -> payload.holds<OutboxQueue.Payloads.LogCycleDayLog>().write.let {
            entered(value = it.flow?.let(Value::Flow), time = it.date)
        }
        OutboxKind.updateCycleDayLog -> payload.holds<OutboxQueue.Payloads.UpdateCycleDayLog>().let { corrected(it.id, value = it.patch.flow.value?.let(Value::Flow)) }
        OutboxKind.deleteCycleDayLog -> removed(payload.holds<OutboxQueue.Payloads.DeleteCycleDayLog>().id)
        OutboxKind.cyclePeriod -> payload.holds<OutboxQueue.Payloads.CyclePeriod>().request.let {
            entered(value = Value.Period(begins = it.action == CyclePeriodAction.start), time = it.date)
        }

        OutboxKind.createLab -> payload.holds<LabsOutboxPayloads.CreateLab>().body.let {
            entered(it.analyte, it.biomarkerId, labValue(it.value, it.valueText, it.unit), it.takenAt)
        }
        OutboxKind.updateLab -> payload.holds<LabsOutboxPayloads.UpdateLab>().let { (id, patch) ->
            corrected(id, patch.analyte, labValue(patch.value, patch.valueText, patch.unit), patch.takenAt)
        }
        OutboxKind.deleteLab -> removed(payload.holds<LabsOutboxPayloads.DeleteLab>().id)
        OutboxKind.restoreLabs -> payload.holds<LabsOutboxPayloads.RestoreLabs>().ids.let { ids ->
            restored(ids.singleOrNull(), if (ids.size > 1) Value.Count(ids.size) else null)
        }
        OutboxKind.createBiomarker -> payload.holds<LabsOutboxPayloads.CreateBiomarker>().body.let { entered(it.name, value = Value.Words(it.unit)) }
        OutboxKind.updateBiomarker -> payload.holds<LabsOutboxPayloads.UpdateBiomarker>().let { (id, patch) -> corrected(id, patch.name, patch.unit?.let(Value::Words)) }
        OutboxKind.deleteBiomarker -> removed(payload.holds<LabsOutboxPayloads.DeleteBiomarker>().id)

        OutboxKind.createIllnessEpisode -> payload.holds<IllnessOutboxPayloads.CreateIllnessEpisode>().body.let {
            entered(it.label, value = Value.Illness(it.type), time = it.onsetAt)
        }
        OutboxKind.updateIllnessEpisode -> payload.holds<IllnessOutboxPayloads.UpdateIllnessEpisode>().let { (id, patch) ->
            corrected(id, patch.label, patch.type?.let(Value::Illness), patch.onsetAt)
        }
        OutboxKind.deleteIllnessEpisode -> removed(payload.holds<IllnessOutboxPayloads.DeleteIllnessEpisode>().id)
        OutboxKind.restoreIllnessEpisode -> restored(payload.holds<IllnessOutboxPayloads.RestoreIllnessEpisode>().id)
        OutboxKind.resolveIllnessEpisode -> payload.holds<IllnessOutboxPayloads.ResolveIllnessEpisode>().let { corrected(it.id, time = it.resolvedAt) }
        OutboxKind.upsertIllnessDayLog -> payload.holds<IllnessOutboxPayloads.UpsertIllnessDayLog>().let { (episode, day) ->
            // As a reading, so it is shown in the unit of the person.
            val fever = day.feverC?.let { Value.Reading(Measurement(episode, MetricKind.bodyTemperature, createdAt, MeasurementValue.Scalar(it))) }
            entered(reference = episode, value = fever ?: day.note?.let(Value::Words), time = day.date)
        }
        OutboxKind.createSymptomEvent -> payload.holds<IllnessOutboxPayloads.CreateSymptomEvent>().body.let {
            entered(reference = it.definitionId, value = Value.Intensity(it.intensity), time = it.occurredAt)
        }

        OutboxKind.createAllergy -> payload.holds<RecordsPayloads.CreateAllergy>().body.let { entered(it.substance, value = it.reaction?.let(Value::Words), time = it.onsetAt) }
        OutboxKind.updateAllergy -> payload.holds<RecordsPayloads.UpdateAllergy>().let { (id, patch) -> corrected(id, patch.substance.value, patch.reaction.value?.let(Value::Words)) }
        OutboxKind.deleteAllergy -> removed(payload.holds<RecordsPayloads.DeleteAllergy>().id)
        OutboxKind.createFamilyHistory -> payload.holds<RecordsPayloads.CreateFamilyHistory>().body.let { entered(it.condition, value = Value.Relationship(it.relationship)) }
        OutboxKind.updateFamilyHistory -> payload.holds<RecordsPayloads.UpdateFamilyHistory>().let { (id, patch) ->
            corrected(id, patch.condition.value, patch.relationship.value?.let(Value::Relationship))
        }
        OutboxKind.deleteFamilyHistory -> removed(payload.holds<RecordsPayloads.DeleteFamilyHistory>().id)
        // Neither the answers nor their sum.
        OutboxKind.createMentalHealthAssessment -> entered(payload.holds<CreateMentalHealthAssessment>().body.instrument.keySegment)

        OutboxKind.createCustomMetric -> payload.holds<CustomMetricOutboxPayloads.CreateCustomMetric>().body.let { entered(it.name, value = Value.Words(it.unit)) }
        OutboxKind.updateCustomMetric -> payload.holds<CustomMetricOutboxPayloads.UpdateCustomMetric>().let { (id, patch) -> corrected(id, patch.name, patch.unit?.let(Value::Words)) }
        OutboxKind.deleteCustomMetric -> removed(payload.holds<CustomMetricOutboxPayloads.DeleteCustomMetric>().id)
        OutboxKind.createCustomMetricEntry -> payload.holds<CustomMetricOutboxPayloads.CreateCustomMetricEntry>().let {
            entered(reference = it.metricID, value = Value.Number(it.body.value, unit = null), time = it.body.measuredAt)
        }
        OutboxKind.updateCustomMetricEntry -> payload.holds<CustomMetricOutboxPayloads.UpdateCustomMetricEntry>().let { edit ->
            corrected(edit.metricID, value = edit.patch.value?.let { Value.Number(it, unit = null) }, time = edit.patch.measuredAt)
        }
        OutboxKind.deleteCustomMetricEntry -> removed(payload.holds<CustomMetricOutboxPayloads.DeleteCustomMetricEntry>().metricID)

        OutboxKind.logNutrientWater -> payload.holds<NutrientOutboxPayloads.LogNutrientWater>().body.let { entered(value = Value.Number(it.amountMl, "ml"), time = it.day) }
        OutboxKind.addVisitQuestion -> payload.holds<VisitQuestionPayloads.AddVisitQuestion>().let { entered(it.text, it.visitId) }
        OutboxKind.tickVisitQuestion -> corrected(payload.holds<VisitQuestionPayloads.TickVisitQuestion>().questionId)
        OutboxKind.coachAboutMeAdopt -> entered(value = Value.Words(payload.holds<OverviewPayloads.CoachAboutMeAdopt>().write.answer))
        OutboxKind.updateThresholds -> corrected(null)
        else -> unreadable
    }
}

private inline fun <reified T> ByteString.holds(): T = OutboxQueue.Payloads.decode(this)

private fun UnsentRecord.at(time: String?): UnsentRecord {
    if (time == null) return this
    val isDay = time.length == 10
    return copy(at = if (isDay) CalendarDate.localDay(time) else iso8601WithFractional(time), isDay = isDay)
}

private fun labValue(number: Double?, text: String?, unit: String?): Value? = number?.let { Value.Number(it, unit) } ?: text?.let(Value::Words)

private val MeasurementOutboxPayloads.UpdateMeasurement.newValue: MeasurementValue?
    get() {
        val number = patch.value ?: return null
        if (kind != MetricKind.bloodPressure) return MeasurementValue.Scalar(number)
        return (diastolicValue ?: patch.diastolic)?.let { MeasurementValue.BloodPressure(systolic = number, diastolic = it) }
    }

/** [entry] as it is after this change of it. */
internal fun OutboxQueue.Operation.correcting(entry: UnsentRecord): UnsentRecord {
    val value = entry.value
    if (kind == OutboxKind.updateMeasurement && value is Value.Reading) {
        val edit = tryOrNull { payload.holds<MeasurementOutboxPayloads.UpdateMeasurement>() } ?: return entry
        val changed = value.reading.applyingCreatePatch(edit.patch)
        val pressure = changed.value as? MeasurementValue.BloodPressure
        val whole = if (pressure == null) changed else changed.copy(value = pressure.copy(diastolic = edit.diastolicValue ?: pressure.diastolic))
        return entry.copy(value = Value.Reading(whole), at = whole.recordedAt)
    }
    val correction = unsentRecord?.takeIf { it.change == Change.corrected } ?: return entry
    return entry.corrected(by = correction)
}
