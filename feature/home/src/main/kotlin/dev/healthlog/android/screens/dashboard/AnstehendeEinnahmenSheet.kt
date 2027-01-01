package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLHaptic
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.hlMinimumHitTarget
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.isServerFlaggedOverdueSlot
import dev.healthlog.android.models.shownDose
import dev.healthlog.android.models.symbolName
import dev.healthlog.android.repositories.MedicationTakenNote
import dev.healthlog.android.repositories.medication
import dev.healthlog.android.services.MedicationServerResolvedSlots
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.stores.asksBeforeTaking
import dev.healthlog.android.stores.derivedTodayIntakes
import dev.healthlog.android.stores.doseStateAsOfLabel
import dev.healthlog.android.stores.isDoseStateUnconfirmed
import dev.healthlog.android.stores.markIntakeQuickUndoable
import dev.healthlog.android.stores.openDosesOverMidnight
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationDoseGlyph
import dev.healthlog.android.widgetshared.MedicationDoseLook
import dev.healthlog.android.widgetshared.MedicationDosePhase
import dev.healthlog.android.widgetshared.MedicationDoseWords
import java.time.Instant

/** The injection whose site is asked before it is marked. */
data class QuickSiteCapture(val intakeId: String, val medication: Medication)

/** The doses of the day as a sheet: each with its name, its amount and its time, and the ring that marks it taken. */
@Composable
fun AnstehendeEinnahmenSheet(store: MedicationsStore, doors: DashboardDoors = DashboardDoors(), now: () -> Instant = { HLClock.now() }) {
    val haptics = LocalHapticFeedback.current
    var siteCaptureTarget by remember { mutableStateOf<QuickSiteCapture?>(null) }
    var askedAbout by remember { mutableStateOf<MedicationIntake?>(null) }
    val snapshot = AnstehendeEinnahmenSheet.makeSnapshot(store.derivedTodayIntakes, store.medications, now = now(), earlier = store.openDosesOverMidnight(now()))
    var refusal by remember { mutableStateOf<HLError?>(null) }
    val markTaken = { intakeId: String, site: InjectionSite? ->
        refusal = null
        Task {
            val outcome = store.markIntakeQuickUndoable(intakeId, IntakeStatus.taken, injectionSite = site)
            // iOS says nothing here, and the ring just goes back.
            if (outcome is WriteOutcome.Failed) refusal = outcome.error else haptics.performHapticFeedback(HLHaptic.success)
        }
        Unit
    }
    // It only shows something: a cross, nothing to confirm; every row records its own dose.
    HLSheetScaffold(localizedString("dashboard.intakesSheet.title"), size = HLSheetSize.Standard) {
        HlErrorBannerOverlay(refusal) {
            HLPage {
                if (snapshot.rows.isEmpty()) {
                    HLEmptyState(
                        "pills.fill", localizedString("dashboard.intakesSheet.empty.title"), Modifier.testTag("dashboard.intakesSheet.empty"),
                        message = localizedString("dashboard.intakesSheet.empty.subtitle"),
                    )
                } else {
                    Text(
                        when {
                            // Before the doses of today are confirmed only how many are planned.
                            store.isDoseStateUnconfirmed -> localizedString("dashboard.compliance.dosesToday %lld", snapshot.rows.size)
                            else -> store.doseStateAsOfLabel ?: snapshot.subtitle
                        },
                        HLTextRole.factLabel,
                        Modifier.fillMaxWidth().testTag("dashboard.intakesSheet.subtitle"),
                    )
                    TodayDosesCard(snapshot.rows, store) { row ->
                        when {
                            store.asksBeforeTaking(row.intake, now()) -> askedAbout = row.intake
                            row.medication.injectionSiteCaptureEnabled && doors.siteCapture != null -> siteCaptureTarget = QuickSiteCapture(row.intake.id, row.medication)
                            else -> markTaken(row.intake.id, null)
                        }
                    }
                }
            }
        }
        Sheet(siteCaptureTarget, { siteCaptureTarget = null }) { target ->
            doors.siteCapture?.invoke(target.medication) { site ->
                siteCaptureTarget = null
                markTaken(target.intakeId, site)
            }
        }
        Sheet(askedAbout, { askedAbout = null }) { doors.intakeForm(it) }
    }
}

/** The rows of the day in one card. */
@Composable
fun TodayDosesCard(rows: List<AnstehendeEinnahmenSheet.SheetRow>, store: MedicationsStore, modifier: Modifier = Modifier, onMark: (AnstehendeEinnahmenSheet.SheetRow) -> Unit) =
    HLCard(modifier = modifier, layout = HLCardLayout.rows) {
        for (row in rows) {
            key(row.id) { IntakeRow(row, unconfirmed = store.isDoseStateUnconfirmed, stale = store.doseStateAsOfLabel != null) { onMark(row) } }
        }
    }

@Composable
private fun IntakeRow(row: AnstehendeEinnahmenSheet.SheetRow, unconfirmed: Boolean, stale: Boolean, onMark: () -> Unit) {
    val look = AnstehendeEinnahmenSheet.TrailingPresentation.resolve(
        status = row.intake.status,
        isFutureScheduled = row.isFutureTaken,
        takenLate = row.intake.doseState?.takenLate == true,
        isOverdue = row.isOverdue && !unconfirmed && !stale,
    )
    val font = Font.hlIcon(HLIconSize.lg, Font.Weight.regular)
    val action = localizedString(look.accessibilityLabelKey)
    val markTaken = localizedString("Mark as taken")
    val detail = AnstehendeEinnahmenSheet.detail(row, look)
    // One stop for a screen reader: whose dose, when, its state and what a tap does. A finger needs the ring.
    // The name of a sign alone would hide the texts beside it. Where the line has the word, once is enough.
    val spoken = Modifier.semantics(mergeDescendants = true) {
        contentDescription = listOfNotNull(row.medication.name, detail.text, action.takeIf { look.word == null || look.isActionable }).joinToString(", ")
        if (!look.isActionable) return@semantics
        role = Role.Button
        if (unconfirmed) disabled() else onClick(label = markTaken) { onMark(); true }
    }
    HLRowLayout(
        row.medication.name,
        Modifier.testTag("dashboard.intakesSheet.row.${row.intake.id}").then(spoken),
        subtitle = detail,
        leading = { HLRowGlyph("pills.fill", tint = HLText.primary) },
        trailing = {
            if (look.isActionable) {
                Button(
                    onMark,
                    Modifier.alpha(if (unconfirmed) 0.5f else 1f)
                        .clearAndSetSemantics { testTag = "dashboard.intakesSheet.action.${row.intake.id}" },
                    enabled = !unconfirmed,
                    style = hlPressable(),
                ) { Box(Modifier.hlMinimumHitTarget(), Alignment.Center) { Image(look.symbolName, font = font, foregroundStyle = look.tint.color) } }
            } else {
                // No button: the state keeps the column of the ring above.
                Box(Modifier.size(HLHitTarget.minimum), Alignment.Center) { Image(look.symbolName, font = font, foregroundStyle = look.tint.color) }
            }
        },
    )
}

object AnstehendeEinnahmenSheet {
    data class SheetRow(
        val intake: MedicationIntake,
        val medication: Medication,
        val scheduledLabel: String,
        /** The verdict of the server, never a comparison with the clock. */
        val isOverdue: Boolean,
        val takenNote: String? = null,
        /** Taken, but planned for later than now: shown as a dose to come. */
        val isFutureTaken: Boolean,
    ) {
        val id: String get() = intake.id
    }

    data class Snapshot(val rows: List<SheetRow>, val pendingCount: Int, val totalCount: Int) {
        val subtitle: String get() = localized("dashboard.intakesSheet.subtitle.count", pendingCount, totalCount)
    }

    enum class HLTrailingTint {
        statusOK, statusWarn, statusBad, secondary, tertiary,
        ;

        val color: Color
            get() = when (this) {
                statusOK -> HLColor.statusOK
                statusWarn -> HLColor.statusWarn
                statusBad -> HLColor.statusBad
                secondary -> HLText.secondary
                tertiary -> HLText.tertiary
            }
    }

    /** The sign at the end of a row. A dose still to take never carries a check. */
    data class TrailingPresentation(
        val symbolName: String,
        val tint: HLTrailingTint,
        val accessibilityLabelKey: String,
        /** What the line under the name says besides the time. */
        val word: MedicationDosePhase? = null,
        val isActionable: Boolean = false,
    ) {
        val isOverdue: Boolean get() = word == MedicationDosePhase.overdue

        companion object {
            fun resolve(status: IntakeStatus, isFutureScheduled: Boolean = false, takenLate: Boolean = false, isOverdue: Boolean = false): TrailingPresentation = when {
                status == IntakeStatus.taken && isFutureScheduled -> TrailingPresentation("circle", HLTrailingTint.tertiary, "med.dose.state.pending")
                status == IntakeStatus.pending -> TrailingPresentation(
                    "circle", if (isOverdue) HLTrailingTint.statusWarn else HLTrailingTint.tertiary, "dashboard.intakesSheet.action.markTaken",
                    word = MedicationDosePhase.overdue.takeIf { isOverdue }, isActionable = true,
                )
                status == IntakeStatus.taken -> TrailingPresentation(
                    MedicationDoseLook(if (takenLate) MedicationDosePhase.takenLate else MedicationDosePhase.taken).glyph.systemName,
                    if (takenLate) HLTrailingTint.statusWarn else HLTrailingTint.statusOK,
                    if (takenLate) "med.dose.state.taken_late" else "med.dose.state.taken",
                    word = MedicationDosePhase.takenLate.takeIf { takenLate },
                )
                status == IntakeStatus.skipped -> TrailingPresentation(MedicationDoseGlyph.skipForward.systemName, HLTrailingTint.secondary, "med.dose.state.skipped")
                // Only the reminder moved. The line says until when.
                status == IntakeStatus.snoozed -> TrailingPresentation("circle", HLTrailingTint.tertiary, "dashboard.intakesSheet.action.markTaken", isActionable = true)
                status == IntakeStatus.missed -> TrailingPresentation(MedicationDoseGlyph.triangle.systemName, HLTrailingTint.statusBad, "med.dose.state.missed")
                // A word of a later server: the row stays and claims nothing.
                else -> TrailingPresentation("questionmark.circle", HLTrailingTint.tertiary, "dashboard.intakesSheet.status.unknown")
            }
        }
    }

    /** The amount, the time, what is said of it, and until when a reminder waits or where it was recorded. */
    fun detail(row: SheetRow, look: TrailingPresentation): AnnotatedString {
        val snoozedUntil = row.intake.snoozedUntil?.takeIf { row.intake.status == IntakeStatus.snoozed }
        fun colored(text: String, color: Color) = AnnotatedString(text, SpanStyle(color = color))
        return listOfNotNull(
            row.medication.shownDose.trim().ifEmpty { null },
            // An overdue dose says so here and turns amber.
            if (look.isOverdue) colored(row.scheduledLabel, HLColor.statusWarn) else row.scheduledLabel,
            look.word?.let { colored(it.title, look.tint.color) },
            when {
                snoozedUntil != null -> MedicationDoseWords.snoozedUntil(HLTimeFormat.time(snoozedUntil, UserDefaults.standard))
                row.isFutureTaken -> null
                else -> row.takenNote
            },
        ).joinTo(AnnotatedString.Builder(), ", ").toAnnotatedString()
    }

    /** The time of a dose, with the day when it is not one of today. */
    fun time(at: Instant, now: Instant, calendar: Calendar = Calendar.current): String {
        val time = HLTimeFormat.time(at, UserDefaults.standard, calendar.timeZone)
        return if (calendar.isDate(at, inSameDayAs = now)) time else "${HLDateFormat.dayMonth(at, relativeTo = now, calendar = calendar)}, $time"
    }

    /** The doses of today and those of [earlier] that can still be taken, the overdue first, then those to come, then the settled ones. */
    fun makeSnapshot(
        todayIntakes: List<MedicationIntake>,
        medications: List<Medication>,
        now: Instant,
        calendar: Calendar = Calendar.current,
        serverDoseState: Boolean = MedicationServerResolvedSlots.isAvailable(),
        earlier: List<MedicationIntake> = emptyList(),
    ): Snapshot {
        val medicationById = medications.associateBy { it.id }
        val rows = (earlier + todayIntakes.filter { calendar.isDate(it.scheduledAt, inSameDayAs = now) }).mapNotNull { intake ->
            val medication = medicationById[intake.medicationId]?.takeIf { it.countsAsActive } ?: return@mapNotNull null
            SheetRow(
                intake, medication,
                scheduledLabel = time(intake.scheduledAt, now, calendar),
                // The state of the row where the server resolves it, else the mark on the medication.
                isOverdue = intake.status == IntakeStatus.pending &&
                    (intake.doseState?.takeIf { serverDoseState }?.isOverdue ?: medication.isServerFlaggedOverdueSlot(intake.scheduledAt)),
                takenNote = MedicationTakenNote.text(intake),
                isFutureTaken = intake.status == IntakeStatus.taken && intake.scheduledAt > now,
            )
        }
        val rank = { row: SheetRow ->
            when {
                row.intake.status == IntakeStatus.pending && row.isOverdue -> 0
                row.intake.status == IntakeStatus.pending || row.isFutureTaken -> 1
                else -> 2
            }
        }
        return Snapshot(
            rows.sortedWith(compareBy({ rank(it) }, { it.intake.scheduledAt })),
            pendingCount = rows.count { it.intake.status == IntakeStatus.pending },
            totalCount = rows.size,
        )
    }

    fun overdueCount(
        todayIntakes: List<MedicationIntake>,
        medications: List<Medication>,
        now: Instant,
        calendar: Calendar = Calendar.current,
        earlier: List<MedicationIntake> = emptyList(),
    ): Int = makeSnapshot(todayIntakes, medications, now, calendar, earlier = earlier).rows.count { it.isOverdue }
}
// inlined: DoseStateAgeLine, subtitle, emptyState, rows, handleMarkTaken, markTaken: inside the sheet
// inlined: tintColor: HLTrailingTint.color
// inlined: dashboard.intakesSheet.row.hint, accessibilityHint: the label of the click, "Mark as taken"; TalkBack says "double-tap" itself
// omitted: pulseTick, changeEffect: the spray of check marks of the Pow library; the haptic and the check stay
// inlined: subtitleKey: the line under the title
// inlined: haptic 1 of 2: iOS answers twice for one tap, in the sheet and in the row; once is enough
// omitted: IntakeSiteCaptureSheet: the question for the place of an injection belongs to the page of the medications, a dose is taken without it as there
// inlined: HLHitTarget.minimum 1 of 2: the button brings its own
