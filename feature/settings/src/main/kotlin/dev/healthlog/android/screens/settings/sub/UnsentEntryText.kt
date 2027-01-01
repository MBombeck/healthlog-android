package dev.healthlog.android.screens.settings.sub

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.labs.LabReferenceUnit
import dev.healthlog.android.models.labs.LabValueDisplay
import dev.healthlog.android.models.primaryValue
import dev.healthlog.android.repositories.OutboxHoldReason
import dev.healthlog.android.repositories.UnsentEntry
import dev.healthlog.android.repositories.UnsentRecord
import dev.healthlog.android.repositories.UnsentRecord.Change
import dev.healthlog.android.repositories.UnsentRecord.Subject
import dev.healthlog.android.repositories.UnsentRecord.Value
import dev.healthlog.android.screens.charts.MetricDurationFormat
import dev.healthlog.android.screens.glp1.SideEffectKind
import dev.healthlog.android.screens.labs.LabsDateFormat
import dev.healthlog.android.screens.mood.MoodCopy
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.customMetricsStore
import dev.healthlog.android.stores.labsStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized

/** What the app holds under the id an unsent entry names. */
internal data class KnownRecord(val name: String?, val unit: String? = null, /** The server sent this lab value without one. */ val lacksUnit: Boolean = false)

/** The words of one unsent entry: what it is about, then its value, its time and why it is not saved. */
internal class UnsentEntryText(private val units: UnitPreferences, private val known: (Subject, String) -> KnownRecord?) {
    /** The name, else what kind of entry it is, never an id. */
    fun title(record: UnsentRecord): String {
        record.metric?.let { return it.descriptor.title }
        if (record.subject == Subject.questionnaire && record.name != null) return localized("mentalHealth.instrument.${record.name}")
        return (record.name ?: holder(record)?.name)?.ifBlank { null } ?: noun(record.subject)
    }

    fun detail(entry: UnsentEntry): String? {
        val record = entry.record
        return HLRowDetail.joined(value(record) + listOf(change(record.change), time(record), reason(entry.reason)))
    }

    private fun holder(record: UnsentRecord): KnownRecord? = record.reference?.let { known(record.subject, it) }

    private fun value(record: UnsentRecord): List<String?> = when (val value = record.value) {
        null -> emptyList()
        is Value.Number -> {
            val held = holder(record)
            val text = LabValueDisplay.text(value.number, valueText = null, unit = value.unit ?: held?.unit.orEmpty())
            listOf(text, if (value.unit == null && held?.lacksUnit == true) localized("labs.unit.missing") else null)
        }
        is Value.Words -> listOf(value.text)
        is Value.Reading -> listOf(reading(value.reading))
        is Value.Mood -> listOf(MoodCopy.levelLabel(value.score))
        is Value.Dose -> listOf(localized(if (value.skipped) "med.dose.state.skipped" else "med.dose.state.taken"))
        is Value.Illness -> listOf(localized("illness.type.${value.type.name}"))
        is Value.Relationship -> listOf(localized("family.relationship.${value.relationship.name}"))
        is Value.Intensity -> listOf(localized("symptoms.intensity.pill %lld", value.outOfTen))
        is Value.SideEffect -> listOf(sideEffect(value.entry))
        is Value.Supply -> listOf(listOfNotNull(localized("Supply"), value.units?.let { HLNumberFormat.decimal(it, if (it % 1.0 == 0.0) 0 else 1) }).joinToString(" "))
        is Value.Flow -> listOf(localized("cycle.flow.${value.level.name}"))
        is Value.Period -> listOf(localized(if (value.begins) "cycle.capture.period.start" else "cycle.capture.period.end"))
        is Value.Count -> listOf(HLNumberFormat.decimal(value.records.toDouble(), 0))
    }

    private fun reading(reading: Measurement): String {
        MetricDurationFormat.text(reading.primaryValue, kind = reading.kind)?.let { return it }
        return listOf(MetricValueFormatter.formattedValue(reading, units), MetricValueFormatter.unitSuffix(reading.kind, units)).filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun sideEffect(entry: String?): String {
        val kind = entry?.let { SideEffectKind.from(serverEntry = it) } ?: return localized("Side effects")
        return if (kind == SideEffectKind.unknown) localized("glp1.sideEffect.kind.unknown") else localized("glp1.sideEffect.entry.${kind.name}")
    }

    private fun change(change: Change): String? = when (change) {
        Change.entered -> null
        Change.corrected -> localized("sync.unsent.intakeChange")
        Change.removed -> localized("sync.unsent.removal")
        Change.restored -> localized("sync.unsent.restored")
        Change.takenBack -> localized("sync.unsent.intakeRemoval")
    }

    /** A day has no time of day, and a lab report may state only the day. */
    private fun time(record: UnsentRecord): String? {
        val at = record.at ?: return null
        return when {
            record.isDay -> HLDateFormat.date(at)
            record.subject == Subject.lab && LabsDateFormat.isDateOnly(at) -> HLDateFormat.date(LabsDateFormat.readingDate(at))
            else -> HLDateFormat.dateTime(at)
        }
    }

    companion object {
        fun reason(reason: OutboxHoldReason): String = when (reason) {
            is OutboxHoldReason.ServerRefused -> localized("settings.hkdiag.held_reason_refused %lld", reason.status)
            is OutboxHoldReason.ModuleDisabled -> localized("settings.hkdiag.held_reason_module %@", reason.module)
            is OutboxHoldReason.Unmappable -> localized("settings.hkdiag.held_reason_unmappable")
            is OutboxHoldReason.RefusalNotRecorded -> localized("settings.hkdiag.held_reason_not_recorded")
            is OutboxHoldReason.RetryBudgetExhausted -> localized("settings.hkdiag.held_reason_budget")
            is OutboxHoldReason.UnconfirmedTooLong -> localized("settings.hkdiag.held_reason_unconfirmed")
            is OutboxHoldReason.TimeTaken -> localized("sync.unsent.timeTaken")
            is OutboxHoldReason.TakenSince -> localized("sync.unsent.takenSince")
            is OutboxHoldReason.Unsendable -> localized("med.action_not_saved.title")
        }

        /** What the undo hint says. */
        fun discarded(record: UnsentRecord): String = localized(
            when {
                record.change != Change.entered -> "undo.medication.intake.changeDiscarded"
                record.subject == Subject.dose -> "undo.medication.intake.deleted"
                record.subject == Subject.reading -> "undo.measurement.removed"
                record.subject == Subject.mood -> "undo.mood.removed"
                else -> "sync.unsent.discarded"
            },
        )

        private fun noun(subject: Subject): String = localized(
            when (subject) {
                Subject.reading -> "Measurement"
                Subject.mood -> "Mood"
                Subject.dose, Subject.medication -> "Medication"
                Subject.lab -> "related.kind.labResult"
                Subject.marker -> "labs.add.biomarker.section"
                Subject.illness -> "illness.journal.title"
                Subject.symptom -> "timeline.symptoms.unnamed"
                Subject.allergy -> "allergies.add.section.about"
                Subject.familyHistory -> "familyHistory.list.title"
                Subject.cycleDay -> "cycle.home.title"
                Subject.period -> "cycle.legend.period"
                Subject.customMetric -> "Custom metric"
                Subject.water -> "nutrients.names.water"
                Subject.questionnaire -> "vorsorge.history.kind.unknown"
                Subject.visitQuestion -> "visits.questions.title"
                Subject.aboutMe -> "aboutMe.title"
                Subject.targets -> "customMetric.editor.target"
            },
        )
    }
}

/** What a store holds under [id]. Null when it has not got it. */
internal fun AppContainer.knownRecord(subject: Subject, id: String): KnownRecord? = when (subject) {
    Subject.dose, Subject.medication -> medicationsStore.medications.firstOrNull { it.id == id }?.let { KnownRecord(it.name) }
    Subject.lab, Subject.marker -> {
        val row = labsStore.labs.firstOrNull { it.id == id }
        val marker = labsStore.biomarkers.firstOrNull { it.id == (row?.biomarkerId ?: id) }
        if (row == null) {
            marker?.let { KnownRecord(it.name, it.unit) }
        } else {
            KnownRecord(row.analyte, row.unit, lacksUnit = LabReferenceUnit.of(marker, labsStore.labs.filter { it.analyte == row.analyte }).isMissing(row))
        }
    }
    Subject.customMetric -> customMetricsStore.metrics.firstOrNull { it.id == id }?.let { KnownRecord(it.name, it.unit) }
    Subject.illness -> illnessStore.episodes.firstOrNull { it.id == id }?.let { KnownRecord(it.label) }
    Subject.allergy -> allergiesStore.records.firstOrNull { it.id == id }?.let { KnownRecord(it.substance) }
    Subject.familyHistory -> familyHistoryStore.records.firstOrNull { it.id == id }?.let { KnownRecord(it.condition) }
    Subject.visitQuestion -> visitsStore.all.firstNotNullOfOrNull { visit -> visit.questions?.firstOrNull { it.id == id } }?.let { KnownRecord(it.text) }
    else -> null
}

/** The page may be opened before those of the entries were. */
internal suspend fun AppContainer.loadKnownRecords(of: Set<Subject>) {
    if ((Subject.lab in of || Subject.marker in of) && labsStore.biomarkers.isEmpty()) labsStore.load()
    if (Subject.customMetric in of && customMetricsStore.metrics.isEmpty()) customMetricsStore.load()
    if (Subject.illness in of && illnessStore.episodes.isEmpty()) illnessStore.load()
    if (Subject.allergy in of && allergiesStore.records.isEmpty()) allergiesStore.load()
    if (Subject.familyHistory in of && familyHistoryStore.records.isEmpty()) familyHistoryStore.load()
    if (Subject.visitQuestion in of && visitsStore.all.isEmpty()) visitsStore.load()
    if ((Subject.dose in of || Subject.medication in of) && medicationsStore.medications.isEmpty()) medicationsStore.load()
}
