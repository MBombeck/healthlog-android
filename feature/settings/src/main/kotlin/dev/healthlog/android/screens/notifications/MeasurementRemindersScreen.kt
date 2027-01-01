package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.HLAfter
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLBlockLoading
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTileActionItem
import dev.healthlog.android.designsystem.HLTileActions
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.primaryValue
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.screens.settings.SettingsRefresh
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MeasurementRemindersStore
import dev.healthlog.android.stores.NextVisitModel
import dev.healthlog.android.stores.NotableWording
import dev.healthlog.android.stores.TreatmentSeriesListModel
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.stores.load
import dev.healthlog.android.stores.measurementRemindersStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.text.Normalizer

/** Preventive care: the next visit, the check-ups and the series of treatments. */
@Composable
fun MeasurementRemindersScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.measurementRemindersStore
    val router = container.appRouter
    val path = LocalNavigationPath.current
    val series = rememberPageStore("series") { TreatmentSeriesListModel(container.bodyData.treatmentSeriesRepo) }
    val visit = rememberPageStore("nextVisit") { NextVisitModel(container.bodyData.encountersRepo, NotableWording.app) }
    val measure: (MetricKind) -> Unit = { router.requestMeasure(prefill = it) }
    val checkIn: () -> Unit = { path?.add(WellbeingRoute.mentalWellbeing) }
    var isCreating by remember { mutableStateOf(false) }
    var editing: MeasurementReminderRow? by remember { mutableStateOf(null) }
    var detail: MeasurementReminderRow? by remember { mutableStateOf(null) }
    var pulls by remember { mutableIntStateOf(0) }
    LaunchedEffect(store) { store.load() }
    HLNavigationPage(
        onBack,
        title = localizedString("reminders.manage.title"),
        actions = HLTabHeaderActions(HLTabHeaderAction.add(localizedString("reminders.create.action"), "MeasurementRemindersScreen.create") { isCreating = true }),
    ) {
        SettingsRefresh({
            pulls += 1
            store.load(force = true)
        }) {
            HlDeleteConfirmation {
                HLPage {
                    NextVisitSection(visit, pulls)
                    HLAfter(visit.phase != NextVisitModel.Phase.Loading) {
                        if (VorsorgeCard.shouldShowEmptyState(store.reminders)) {
                            if (store.isLoading) HLCard { HLBlockLoading(rows = 2) } else EmptyCard { isCreating = true }
                        } else {
                            for (row in store.reminders) {
                                key(row.id) {
                                    VorsorgeReminderCardView(
                                        row, store,
                                        recent = { kind -> container.measurementsRepo.recent(kind, 7).map { it.primaryValue }.reversed() },
                                        onMeasure = measure, onCheckIn = checkIn, onEdit = { editing = row }, onOpenDetail = { detail = row },
                                    )
                                }
                            }
                        }
                        if (VorsorgeCard.showsSources(store.reminders)) HLSourcesLink(MedicalSourceTopic.Vorsorge)
                        TreatmentSeriesSection(series, pulls, container)
                    }
                    HLSyncStatusFooter(screenLoading = store.isLoading)
                }
            }
        }
    }
    Sheet(isCreating, { isCreating = false }) { MeasurementReminderCreateSheet(store) }
    Sheet(editing, { editing = null }) { MeasurementReminderCreateSheet(store, editing = it) }
    Sheet(detail, { detail = null }) { row ->
        VorsorgeReminderDetailSheet(
            row, store, container.settingsStore.unitPreferences,
            makeModel = { VorsorgeDetailModel(row, container.measurementsRepo, container.mentalHealthStore) },
            onMeasure = measure, onCheckIn = checkIn, onMarkDone = { Task { store.complete(row.id) } },
        )
    }
    // The form shows its own refusal in the form.
    HlAcknowledgeAlert(localizedString("Error"), store.error.takeIf { !isCreating && editing == null }, { store.error = null }) { it.userFacingDescription }
}

@Composable
private fun EmptyCard(onCreate: () -> Unit) = HLEmptyState("calendar.badge.clock", localizedString("reminders.empty.title"), Modifier.testTag("MeasurementRemindersScreen.empty")) {
    HLButton(localizedString("reminders.create.action"), Modifier.testTag("MeasurementRemindersScreen.empty.create"), "plus", HLButton.Variant.secondary, action = onCreate)
}

object VorsorgeReminderCardView {
    /** What is measured, unless the name says just that already. */
    fun badge(typeLabel: String, title: String): String? {
        fun plain(text: String) = Normalizer.normalize(text.trim(), Normalizer.Form.NFD).replace(marks, "").lowercase()
        return typeLabel.takeIf { plain(it) != plain(title) }
    }

    private val marks = Regex("\\p{Mn}+")
}

/** A check-up: its name, how often, when next and when last, and what to do now. */
@Composable
fun VorsorgeReminderCardView(
    row: MeasurementReminderRow,
    store: MeasurementRemindersStore,
    recent: suspend (MetricKind) -> List<Double>,
    onMeasure: (MetricKind) -> Unit,
    onCheckIn: () -> Unit,
    onEdit: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    var trend: VorsorgeTrend? by remember { mutableStateOf(null) }
    VorsorgeTrendStripRead(row.measurementType, trend, { trend = it }, recent)
    val edit = localizedString("reminders.action.edit")
    val delete = rememberDeleteMenuEntry(
        HLDeleteAction.confirmed(localizedString("reminders.delete.confirm.title"), localizedString("reminders.delete.confirm.body")) { store.delete(row.id) },
    )
    ContextMenu({
        Button(edit, "pencil", action = onEdit)
        HLDeleteMenuItem(delete)
    }) {
        HLCard {
            val hint = localizedString("vorsorge.card.openDetail.hint")
            Button(onOpenDetail, Modifier.testTag("vorsorge.card.openDetail.${row.id}").semantics { onClick(hint, null) }) {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                    Text(VorsorgeCard.title(row), HLTextRole.objectName, status = if (row.enabled) HLText.primary else HLText.secondary, lineLimit = 2)
                    MetaRow(row)
                    HLFactGroup {
                        HLFactRow(localizedString("vorsorge.card.nextDue"), VorsorgeCard.dueDisplayText(row.nextDueAt))
                        HLFactRow(localizedString("vorsorge.card.lastDone"), VorsorgeCard.lastDoneDisplayText(row.lastSatisfiedAt))
                    }
                    trend?.takeIf { it.measurementType == row.measurementType }?.let { VorsorgeTrendStripView(it.heights) }
                    row.endsOn?.let { Text(localizedString("reminders.endsOn.label", HLDateFormat.date(it)), HLTextRole.footnote) }
                }
            }
            HLTileActions(listOf(primaryItem(row, onMeasure, onCheckIn) { Task { store.complete(row.id) } }), subject = VorsorgeCard.title(row))
            VorsorgeReminderLedgerActions(row, store, VorsorgeReminderLedgerActions.Placement.tile)
        }
    }
}

@Composable
private fun primaryItem(row: MeasurementReminderRow, onMeasure: (MetricKind) -> Unit, onCheckIn: () -> Unit, onMarkDone: () -> Unit): HLTileActionItem =
    when (val action = VorsorgeCard.primaryAction(row)) {
        is VorsorgeCard.PrimaryAction.Measure ->
            HLTileActionItem(localizedString("vorsorge.card.measureNow"), "plus", "vorsorge.card.measureNow") { onMeasure(action.kind) }
        VorsorgeCard.PrimaryAction.CheckIn -> HLTileActionItem(localizedString("vorsorge.card.checkIn"), "brain.head.profile", "vorsorge.card.checkIn", onCheckIn)
        VorsorgeCard.PrimaryAction.MarkDone -> HLTileActionItem(localizedString("vorsorge.card.markDone"), "checkmark", "vorsorge.card.markDone", onMarkDone)
    }

/** They wrap: at large text three of them do not fit beside each other. */
@Composable
private fun MetaRow(row: MeasurementReminderRow) {
    val name = VorsorgeCard.resolvedLabel(row)
    val type = name?.takeIf { !row.measurementType.isNullOrEmpty() }?.let { VorsorgeReminderCardView.badge(MeasurementReminderType.label(row.measurementType, fallback = it), title = it) }
    val pills = listOfNotNull(type, VorsorgeCard.cadenceText(row))
    val isCoach = row.origin == MeasurementReminderRow.Origin.coach
    val states = listOfNotNull(
        row.snoozedUntil?.takeIf { VorsorgeCard.isSnoozed(row) }?.let { localizedString("vorsorge.card.snoozedUntil", HLDateFormat.dayMonth(it)) },
        if (VorsorgeCard.hasSkippedCurrentCycle(row)) localizedString("vorsorge.card.skippedCycle") else null,
        if (row.skipCount > 0) localizedString("vorsorge.card.skipCount", row.skipCount) else null,
        if (row.enabled) null else localizedString("vorsorge.card.disabled"),
    )
    if (pills.isEmpty() && states.isEmpty() && !isCoach) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        for (pill in pills) HLBadge(pill)
        if (isCoach) HLBadge(localizedString("reminder.origin.coach"), icon = "sparkles", tone = HLBadge.Tone.purple)
        for (state in states) HLBadge(state)
    }
}

/** The types a reminder can wait for, in words. */
object MeasurementReminderType {
    data class Entry(val wire: String, val label: String)

    /** In the order of the picker. */
    private val keysByWire = linkedMapOf(
        "WEIGHT" to "reminder.type.weight",
        "BLOOD_PRESSURE_SYS" to "reminder.type.bloodPressure",
        "PULSE" to "reminder.type.pulse",
        "BLOOD_GLUCOSE" to "reminder.type.bloodGlucose",
        "OXYGEN_SATURATION" to "reminder.type.oxygenSaturation",
        "BODY_TEMPERATURE" to "reminder.type.bodyTemperature",
        "BODY_FAT" to "reminder.type.bodyFat",
        "FAT_MASS" to "reminder.type.fatMass",
        "FAT_FREE_MASS" to "reminder.type.fatFreeMass",
        "MUSCLE_MASS" to "reminder.type.muscleMass",
        "LEAN_BODY_MASS" to "reminder.type.leanBodyMass",
        "BONE_MASS" to "reminder.type.boneMass",
        "TOTAL_BODY_WATER" to "reminder.type.totalBodyWater",
        "VISCERAL_FAT" to "reminder.type.visceralFat",
        "BODY_MASS_INDEX" to "reminder.type.bodyMassIndex",
        "PHQ9_SCORE" to "reminder.type.phq9Score",
        "GAD7_SCORE" to "reminder.type.gad7Score",
        "WHO5_SCORE" to "reminder.type.who5Score",
        "SCI_SCORE" to "reminder.type.sciScore",
        "WAIST_CIRCUMFERENCE" to "reminder.type.waistCircumference",
    )

    /** Named where the server sends one, and not offered: the app has no form that settles it. */
    private val displayOnlyKeysByWire = mapOf("BLOOD_KETONES" to "reminder.type.bloodKetones")

    fun isMentalHealthScreening(raw: String?): Boolean = VorsorgeCard.mentalHealthInstrument(forServerType = raw) != null

    /** Never the server's own word. */
    fun label(`for`: String?, fallback: String): String {
        if (`for`.isNullOrEmpty()) return fallback
        (keysByWire[`for`] ?: displayOnlyKeysByWire[`for`])?.let { return localized(it) }
        return fallback.trimmingWhitespacesAndNewlines().ifEmpty { localized("reminder.type.generic") }
    }

    val catalog: List<Entry>
        get() = keysByWire.keys.map { Entry(it, label(it, fallback = it)) }
}

// inlined: content, emptyCard, SectionRootHeader, hlSectionRootTitle: MeasurementRemindersScreen
// inlined: header, nextLastBlock, primaryButton, endsOnLine, dueText, lastDoneText: VorsorgeReminderCardView
// inlined: ledgerStatePills, metaPill, typeBadgeText, hasStateBadges, originBadge, cadenceChip: MetaRow
// inlined: mentalHealthScreeningWire: VorsorgeCard.mentalHealthInstrument names the same four
// inlined: hlAnchored: a phone shows the detail as a sheet
// inlined: refresh, hlRefresh: SettingsRefresh
// inlined: TreatmentSeriesDetailScreen: TreatmentSeriesSection pushes it
// inlined: HLSpace.md 1 of 3: HLPage and HLCard have the gaps of the column
