package dev.healthlog.android.screens.medications

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDrillRow
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLLoadMoreRow
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.Glp1InventoryDTO
import dev.healthlog.android.models.InventorySanity
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationNextDose
import dev.healthlog.android.models.MedicationSettledDose
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.displaySchedule
import dev.healthlog.android.models.needsScheduleFromAppleHealth
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.takenAtMaxAge
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationDosePhase
import java.time.Instant
import java.time.ZoneId

// MARK: - Hero

/**
 * The medication itself at the top of its page: name and dose, its kind, the
 * plan with the last and the next dose, and what else there is to say about it.
 * The same for every medication; only the sign and the values differ.
 */
@Composable
fun MedicationHeroSection(
    medication: Medication,
    /** What the catalogue knows about a GLP-1 medication. */
    drug: GLP1DrugCatalog.DrugRecord? = null,
    profileTimeZone: ZoneId = HLClock.zone(),
    /** The newest dose the history on this page shows. The medication's own can lag behind it. */
    latestHistoryTake: Instant? = null,
    /** What is known to be taken or skipped, see [MedicationNextDose]. */
    settledDoses: List<MedicationSettledDose> = emptyList(),
    currentDose: ComplianceCurrentDose? = null,
    /** Opens the editor at the plan. Null shows the note without the way. */
    onSetUpSchedule: (() -> Unit)? = null,
) = HLCard {
    val now = HLClock.now()
    val unset = localizedString("med.card.schedule.value.unset")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        // At the largest sizes the sign stands over the name, so the name keeps the width of the card.
        if (LocalDynamicTypeSize.current.isAccessibilitySize) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                Medallion(medication)
                Identity(medication, Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
                Medallion(medication)
                Identity(medication, Modifier.weight(1f))
            }
        }
        MedicationCard.categoryPillLabel(medication.category, medication.categoryLabel)?.let { HLBadge(it) }
        HLFactGroup {
            medication.note?.let { HLFactRow(localizedString("med.note.label"), it) }
            MedicationPlanText.line(medication)?.let { HLFactRow(localizedString("Plan"), it) }
            MedicationPlanText.doseWindows(medication.displaySchedule)?.let { HLFactRow(localizedString("med.hero.doseWindows.label"), it) }
            val last = MedicationHeroSection.lastTaken(medication.lastTakenAt, latestHistoryTake)
            HLFactRow(localizedString("med.card.schedule.daily.last.label"), last?.let { MedicationCard.relativeDateTime(it, now, profileTimeZone) } ?: unset)
            if (medication.tracksIntake) {
                val next = MedicationNextDose.next(medication, currentDose, settledDoses, profileTimeZone, now)
                val line = next?.let {
                    MedicationHeroSection.nextLine(it, MedicationHeroSection.nextWording(it, medication, currentDose, now), now, Calendar(profileTimeZone))
                }
                HLFactRow(localizedString("med.card.schedule.daily.next.label"), line ?: unset)
            }
        }
        if (medication.needsScheduleFromAppleHealth) AppleHealthScheduleHint(medication.id, setUp = onSetUpSchedule)
        val treatmentClass = MedicationTreatmentClassOption.visibleName(forWireValue = medication.treatmentClass)
        val course = MedicationCourseBadge.resolve(medication)
        if (drug != null || treatmentClass != null || medication.countsAsActive || !medication.tracksIntake || course != null) {
            // Whole badges wrap, so large type never breaks one apart.
            HLFlowLayout(spacing = HLSpace.sm) {
                if (drug != null) {
                    HLBadge(innLabel(drug.inn), tone = HLBadge.Tone.neutral)
                    HLBadge(frequencyLabel(drug.standardInjectionFrequency), tone = HLBadge.Tone.neutral)
                } else if (treatmentClass != null) HLBadge(treatmentClass, tone = HLBadge.Tone.neutral)
                if (medication.countsAsActive) HLBadge(localizedString("Active"), icon = "checkmark", tone = HLBadge.Tone.success)
                if (!medication.tracksIntake) {
                    HLBadge(localizedString("medications.recordOnly.badge"), Modifier.testTag("medications.recordOnly.badge"), icon = "doc.text")
                }
                if (course != null) MedicationCourseStatusBadge(course)
            }
        }
    }
}

/** The active ingredient in the reader's language; a name without a translation stays as the catalogue spells it. */
private fun innLabel(inn: String): String = when (inn) {
    "Tirzepatide" -> localized("glp1.inn.tirzepatide")
    "Semaglutide" -> localized("glp1.inn.semaglutide")
    "Liraglutide" -> localized("glp1.inn.liraglutide")
    "Dulaglutide" -> localized("glp1.inn.dulaglutide")
    "Exenatide" -> localized("glp1.inn.exenatide")
    else -> inn
}

private fun frequencyLabel(frequency: GLP1DrugCatalog.InjectionFrequency): String = localized(
    when (frequency) {
        GLP1DrugCatalog.InjectionFrequency.daily -> "Daily"
        GLP1DrugCatalog.InjectionFrequency.twiceDaily -> "2× daily"
        GLP1DrugCatalog.InjectionFrequency.weekly -> "Weekly"
    },
)

/** A syringe for an injection, a pill for everything else. It grows with the name beside it. */
@Composable
private fun Medallion(medication: Medication) = Box(
    Modifier.size(scaledMetric(44.dp, relativeTo = Font.TextStyle.title2)).background(HLSurface.tertiary, Circle),
    contentAlignment = Alignment.Center,
) { Image(if (medication.isInjection) "syringe.fill" else "pills.fill", font = Font.hlIcon(HLIconSize.hero), foregroundStyle = HLText.primary) }

@Composable
private fun Identity(medication: Medication, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
    Text(medication.name, HLTextRole.objectName)
    Text(MedicationHeroSection.subtitle(medication), HLTextRole.factLabel)
}

/** "today, 20:00", "Due, 08:00", "Overdue, yesterday, 22:00". Due and overdue today name the time alone. */
fun MedicationHeroSection.nextLine(
    slot: Instant,
    wording: MedicationHeroSection.NextWording,
    now: Instant,
    calendar: Calendar = Calendar.current,
): String {
    val isPlain = wording == MedicationHeroSection.NextWording.plain
    val `when` = if (!isPlain && calendar.isDate(slot, inSameDayAs = now)) {
        HLTimeFormat.time(slot, UserDefaults.standard, calendar.timeZone)
    } else {
        MedicationCard.relativeDateTime(slot, now, calendar.timeZone)
    }
    return when (wording) {
        MedicationHeroSection.NextWording.plain -> `when`
        MedicationHeroSection.NextWording.due -> "${MedicationDosePhase.due.title}, ${`when`}"
        MedicationHeroSection.NextWording.overdue -> "${MedicationDosePhase.overdue.title}, ${`when`}"
    }
}

// MARK: - Intake history

object IntakeHistorySection {
    /** How many entries the full page shows until it is unfolded. */
    const val collapsedCount = 7

    /** The link under the full history. */
    enum class HistoryLink { showMore, showFewer, loadMore, none }

    /** Folded it shows what is loaded already, unfolded it asks for more while there is more, then folds back. Filtered it only asks. */
    fun historyLink(filtersMissed: Boolean, isExpanded: Boolean, hasOlderLoadedRows: Boolean, hasMore: Boolean): HistoryLink = when {
        filtersMissed -> if (hasMore) HistoryLink.loadMore else HistoryLink.none
        !isExpanded -> if (hasOlderLoadedRows || hasMore) HistoryLink.showMore else HistoryLink.none
        else -> if (hasMore) HistoryLink.loadMore else HistoryLink.showFewer
    }

    /** "Not taken" is everything but a dose taken; one to come has not had its chance. */
    internal fun visibleIntakes(
        intakes: List<PaginatedIntakeEvent>,
        mode: LedgerHistorySection.Mode,
        isExpanded: Boolean,
        filter: LedgerFilter,
        now: Instant,
    ): List<PaginatedIntakeEvent> {
        val sorted = intakes.sortedByDescending { it.scheduledFor }
        if (mode == LedgerHistorySection.Mode.preview) return sorted.take(LedgerHistorySection.previewCount)
        val windowed = if (isExpanded) sorted else sorted.take(collapsedCount)
        return when (filter) {
            LedgerFilter.alle -> windowed
            LedgerFilter.nichtGenommen -> windowed.filter { (it.takenAt == null || it.skipped) && it.scheduledFor <= now }
        }
    }
}

/** What the section shows and does. Asked again whenever it is drawn, so the pushed page follows the store too. */
class IntakeHistorySource(
    val intakes: () -> List<PaginatedIntakeEvent>,
    val hasMore: () -> Boolean,
    /** The server's count of all, null when it sent none. */
    val totalCount: () -> Int?,
    val isLoading: () -> Boolean,
    val onLoadMore: () -> Unit,
    val onMarkTaken: (PaginatedIntakeEvent) -> Unit,
    val onMarkSkipped: (PaginatedIntakeEvent) -> Unit,
    val onDelete: (PaginatedIntakeEvent) -> Unit,
    val onEditTime: (PaginatedIntakeEvent, Instant) -> Unit,
)

/** The history of a server without a ledger, from the pages of intakes. */
@Composable
fun IntakeHistorySection(source: IntakeHistorySource) {
    val path = LocalNavigationPath.current
    IntakeRows(source, LedgerHistorySection.Mode.preview, LedgerFilter.alle) { path?.add(PushedPage { FullPage(source) }) }
}

@Composable
private fun FullPage(source: IntakeHistorySource) {
    var filter by rememberSaveable { mutableStateOf(LedgerFilter.alle) }
    HistoryPage(filter, { filter = it }) { IntakeRows(source, LedgerHistorySection.Mode.full, filter, onShowAll = {}) }
}

@Composable
private fun IntakeRows(source: IntakeHistorySource, mode: LedgerHistorySection.Mode, filter: LedgerFilter, onShowAll: () -> Unit) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    // The one entry whose time is being corrected, in its place in the list.
    var timeEditTarget by remember { mutableStateOf<String?>(null) }
    var draftTime by remember { mutableStateOf(HLClock.now()) }
    val now = HLClock.now()
    val intakes = source.intakes()
    val rows = IntakeHistorySection.visibleIntakes(intakes, mode, isExpanded, filter, now)
    HLSectionHeader(localizedString("History"), rank = HLSectionRank.area)
    if (rows.isEmpty()) {
        HLCard { HLEmptyNote(historyEmptyLabel(filter)) }
        return
    }
    HLCard(layout = HLCardLayout.rows) {
        for (event in rows) {
            key(event.id) {
                IntakeHistoryRow(
                    event,
                    canRetroMark = event.scheduledFor < now && !event.waits,
                    onMarkTaken = { source.onMarkTaken(event) },
                    onMarkSkipped = { source.onMarkSkipped(event) },
                    onDelete = { source.onDelete(event) },
                    now = now,
                    onEditTime = {
                        // From the time it claims: a value is corrected, not a new one entered.
                        draftTime = event.takenAt ?: event.scheduledFor
                        timeEditTarget = event.id
                    }.takeUnless { event.waits },
                )
                if (timeEditTarget == event.id) {
                    TimeEditor(
                        draftTime,
                        event.takenAt,
                        { draftTime = it },
                        onSave = {
                            timeEditTarget = null
                            source.onEditTime(event, draftTime)
                        },
                        onCancel = { timeEditTarget = null },
                    )
                }
            }
        }
        if (mode == LedgerHistorySection.Mode.preview) {
            HlRowLink(onShowAll, Modifier.testTag("med.history.showAll")) {
                HLDrillRow(localizedString("med.history.show_all"), count = if (source.hasMore()) source.totalCount() else intakes.size)
            }
        } else {
            HistoryToggle(
                IntakeHistorySection.historyLink(
                    filtersMissed = filter == LedgerFilter.nichtGenommen,
                    isExpanded = isExpanded,
                    hasOlderLoadedRows = intakes.size > IntakeHistorySection.collapsedCount,
                    hasMore = source.hasMore(),
                ),
                onExpand = { isExpanded = it },
                source = source,
            )
        }
    }
}

/** Nothing in the future and nothing older than the five years the server takes, so what cannot be saved cannot be chosen. */
@Composable
private fun TimeEditor(time: Instant, stored: Instant?, onChange: (Instant) -> Unit, onSave: () -> Unit, onCancel: () -> Unit) {
    val spoken = localizedString("med.history.edit_time.action")
    val now = HLClock.now()
    Column(
        Modifier.fillMaxWidth().padding(vertical = HLSpace.sm).semantics { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(HLSpace.sm),
    ) {
        DatePicker(time, onChange, earliest = now.addingTimeInterval(-MedicationsStore.takenAtMaxAge), latest = now, stored = stored) {
            HLRowTitle(localizedString("med.history.edit_time.label"))
        }
        HLButtonPair(
            primary = { HLButton(HLControlWord.save.text, action = onSave) },
            secondary = { HLButton(HLControlWord.cancel.text, variant = HLButton.Variant.secondary, action = onCancel) },
        )
    }
}

@Composable
private fun HistoryToggle(link: IntakeHistorySection.HistoryLink, onExpand: (Boolean) -> Unit, source: IntakeHistorySource) = when (link) {
    IntakeHistorySection.HistoryLink.showMore -> HLLinkButton(localizedString("med.verlauf.history.show_more"), isExpanded = false) { onExpand(true) }
    IntakeHistorySection.HistoryLink.showFewer -> HLLinkButton(localizedString("med.verlauf.history.show_less"), isExpanded = true) { onExpand(false) }
    IntakeHistorySection.HistoryLink.loadMore -> HLLoadMoreRow(hasMore = true, isLoading = source.isLoading(), load = source.onLoadMore)
    IntakeHistorySection.HistoryLink.none -> Unit
}

// MARK: - Inventory

/** The pens of a GLP-1 medication as an older server counts them. A count that cannot be is a dash. */
@Composable
fun InventorySection(inventory: Glp1InventoryDTO) {
    HLSectionHeader(localizedString("Supply"), rank = HLSectionRank.area)
    HLCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
                Image(
                    if (inventory.lowStock) "exclamationmark.triangle.fill" else "tray.full.fill",
                    font = Font.hlIcon(HLIconSize.lg),
                    foregroundStyle = if (inventory.lowStock) HLColor.statusWarn else HLText.secondary,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                    inventory.pensRemaining?.let { CountText(it, "%d Pens", HLTextRole.objectName) }
                    inventory.weeksOfSupply?.let { CountText(it, "≈ %d weeks of supply", HLTextRole.factLabel) }
                }
            }
            if (inventory.lowStock) Text(localizedString("Supply is running low."), font = Font.hlCaption, foregroundStyle = HLColor.statusWarn)
        }
    }
}

@Composable
private fun CountText(count: Int, key: String, role: HLTextRole) = Text(
    InventorySanity.validCount(count)?.let { localized(key, it) } ?: InventorySanity.placeholder,
    font = role.font.monospacedDigit(),
    foregroundStyle = role.color,
)

// MARK: - Notes

@Composable
fun NotesSection(text: String) {
    HLSectionHeader(localizedString("Notes"), rank = HLSectionRank.area)
    HLCard { Text(text, HLTextRole.factLabel) }
}

// omitted: RetroMutateQueuedBanner: another name for QuickMarkQueuedBanner
// omitted: VerlaufFilter: the two histories share LedgerFilter
// omitted: drug: the catalogue of the drug level, with its own package
// omitted: t_filter_history_68a1, t_all_a52a, t_not_taken_4b55, t_no_intakes_logged_yet_c038, t_no_missed_intakes_in_your_history_4d0f: HistoryPage and historyEmptyLabel say them for both histories
// inlined: HLPage, hlPageActions, hlDeleteConfirmation: the page of the whole history, its filter and its question are in LedgerHistorySection.kt
// inlined: nextDose: MedicationNextDose.next
