package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalHlContainerGap
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monthYear
import dev.healthlog.android.models.DayNotableWindow
import dev.healthlog.android.models.EncounterDTO
import dev.healthlog.android.models.EncounterPreparation
import dev.healthlog.android.models.EncounterSeriesRef
import dev.healthlog.android.models.ServerMeasurementType
import dev.healthlog.android.models.TreatmentSeriesDraft
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.stores.NextVisitModel
import dev.healthlog.android.stores.NotableWording
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** The next visit over the check-ups, only while one is booked. [pulls] counts the pulls on the page. */
@Composable
fun NextVisitSection(model: NextVisitModel, pulls: Int) {
    var attempt by remember { mutableIntStateOf(0) }
    HlFreshTask(id = pulls to attempt) { model.load(focus = null) }
    when (val phase = model.phase) {
        NextVisitModel.Phase.Loading, NextVisitModel.Phase.Hidden -> Unit
        is NextVisitModel.Phase.Loaded -> NextVisitCard(phase.visit)
        is NextVisitModel.Phase.Disabled -> Column(Modifier.testTag("visit.next.disabled"), Arrangement.spacedBy(HLLayout.cardGap)) {
            HLSectionHeader(localizedString("visit.next.title"))
            FeatureDisabledCard(variant = FeatureDisabledCard.Variant.inline, reason = phase.reason)
        }
        NextVisitModel.Phase.Failed -> HLCard(localizedString("visit.next.title"), Modifier.testTag("visit.next.failed")) {
            HLBlockFailure(message = localizedString("visit.next.loadFailed"), retryIdentifier = "visit.next.retry") { attempt += 1 }
        }
    }
}

/** When, where, and what happened since the last one. */
@Composable
fun NextVisitCard(next: NextVisitModel.NextVisit) {
    val visit = next.visit
    HLCard(localizedString("visit.next.title"), Modifier.testTag("visit.next")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLRow(HLDateFormat.dateTime(visit.occurredAt), Modifier.testTag("visit.next.when"), detail = NextVisitFormat.practiceLine(visit.practitioner))
            NextVisitFormat.seriesLine(visit.series)?.let { Text(it, HLTextRole.rowSubtitle, Modifier.testTag("visit.next.series")) }
            visit.preparation?.let { Text(NextVisitFormat.sinceLine(it), HLTextRole.rowSubtitle, Modifier.testTag("visit.next.since")) }
            if (next.notable.isNotEmpty()) {
                Column(Modifier.padding(top = HLSpace.xxs).testTag("visit.next.notable")) {
                    // The rows follow without a gap of their own, the header brings it.
                    CompositionLocalProvider(LocalHlContainerGap provides LocalHlContainerGap.current.copy(after = 0.dp)) { HLSectionHeader(localizedString("visit.next.notable.title")) }
                    for (row in next.notable) {
                        key(row.id) {
                            val date = NextVisitFormat.day(row.date)
                            HLRow(row.text, Modifier.clearAndSetSemantics { contentDescription = "$date, ${row.text}" }, detail = date, wraps = true)
                        }
                    }
                }
            }
        }
    }
}

/** The lines of the card. */
object NextVisitFormat {
    fun seriesLine(series: EncounterSeriesRef?): String? =
        series?.let { HLRowDetail.text(TreatmentSeriesWording.title(it.title), TreatmentSeriesWording.session(it)) }

    /** A day of the record's calendar. What is no day stands as it came. */
    fun day(key: String): String = TreatmentSeriesWording.day(key) ?: key

    /** The practice before the name, and the specialty. */
    fun practiceLine(practitioner: EncounterDTO.Practitioner?): String? =
        practitioner?.let { HLRowDetail.text(nonEmpty(it.practice) ?: nonEmpty(it.name), it.specialty) }

    fun sinceLine(preparation: EncounterPreparation): String {
        if (preparation.capped == true) return localized("visit.next.since.capped")
        val date = day(preparation.from)
        val since = preparation.since
        val line = when (preparation.basis) {
            EncounterPreparation.Basis.Practitioner -> nonEmpty(since?.practitionerName)?.let { localized("visit.next.since.practitioner %@ %@", it, date) }
            EncounterPreparation.Basis.Specialty -> nonEmpty(since?.specialty)?.let { localized("visit.next.since.specialty %@ %@", it, date) }
            EncounterPreparation.Basis.Kind -> localized("visit.next.since.kind %@ %@", kindName(since?.kind), date)
            EncounterPreparation.Basis.Default -> localized("visit.next.since.default")
            is EncounterPreparation.Basis.Unknown -> null
        }
        return line ?: localized("visit.next.since.date %@", date)
    }

    fun kindName(kind: String?): String = when (kind) {
        "ROUTINE" -> localized("visit.kind.routine")
        "PREVENTIVE" -> localized("visit.kind.preventive")
        "THERAPY" -> localized("visit.kind.therapy")
        else -> localized("visit.kind.other")
    }

    private fun nonEmpty(value: String?): String? = value?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }
}

/** `NotableWording.app` */
val NotableWording.Companion.app: NotableWording
    get() = NotableWording(change = ::notableChange, observation = ::notableObservation)

private fun notableChange(change: DayNotableWindow.Change): String {
    val label = change.title
    fun named(key: String): String = if (label.isEmpty()) localized("$key.unnamed") else localized("$key %@", label)
    return when (change.kind) {
        "medicationStart", "courseStart" -> localized("visit.notable.started %@", label)
        "medicationEnd", "courseEnd" -> localized("visit.notable.ended %@", label)
        "pauseStart" -> localized("visit.notable.paused %@", label)
        "pauseEnd" -> localized("visit.notable.resumed %@", label)
        "illnessOnset" -> localized("visit.notable.illnessBegan %@", label)
        "illnessResolved" -> localized("visit.notable.illnessResolved %@", label)
        "doseChange" -> named("visit.notable.doseChanged")
        "vaccination" -> named("visit.notable.vaccination")
        "procedure" -> named("visit.notable.procedure")
        "labResult" -> named("visit.notable.labResult")
        else -> label
    }
}

/** Null for a type or a kind this app cannot name. */
private fun notableObservation(observation: DayNotableWindow.Observation): String? {
    val metric = ServerMeasurementType.entries.fromRawValue(observation.type)?.metricKind?.let { localized(it.descriptor.title) } ?: return null
    val since = observation.since?.let { TreatmentSeriesDraft.date(it) }?.let { HLDateFormat.monthYear(it) }
    return when (observation.kind) {
        "extremeHigh" -> since?.let { localized("visit.notable.extremeHigh %@ %@", metric, it) }
        "extremeLow" -> since?.let { localized("visit.notable.extremeLow %@ %@", metric, it) }
        "gap" -> observation.days?.let { localized("visit.notable.gap %@ %lld", metric, it) }
        else -> null
    }
}

// omitted: seriesRow, editingSeries, seriesCapability: they open the form of a visit, which comes with the visits
// omitted: reportLink, windowLine: they open the page for sharing with these days, which comes with the reports
// omitted: LoadKey, focus: no notification names a visit yet
// inlined: resolvedModel: the page keeps the model
// inlined: monthYear: notableObservation
// omitted: onChanged, sheet, VisitSheet: the form of a visit comes with the visits
// inlined: pageContent, HLLayout.cardGap 1 of 2: the page draws what follows, with its own gap
// inlined: t_visit_notable_dosechanged_4128, t_visit_notable_vaccination_c151, t_visit_notable_procedure_dfa2, t_visit_notable_labresult_375d: named adds the name to the key
