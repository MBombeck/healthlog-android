package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ButtonRole
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLComplianceBar
import dev.healthlog.android.designsystem.HLConfirmGlyph
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLObjectCard
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTileActionItem
import dev.healthlog.android.designsystem.HLTileActions
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.MenuContent
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.hlBorderBeam
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ComplianceNotApplicableReason
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationNextDose
import dev.healthlog.android.models.MedicationSettledDose
import dev.healthlog.android.models.MedicationTapDose
import dev.healthlog.android.models.MedicationWindowStatus
import dev.healthlog.android.models.SlotDoseAnswer
import dev.healthlog.android.models.allowsManualDoseLogging
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.isAppleHealthMirrored
import dev.healthlog.android.models.needsScheduleFromAppleHealth
import dev.healthlog.android.models.plannedDose
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationDoseLook
import dev.healthlog.android.widgetshared.MedicationDosePhase
import dev.healthlog.android.widgetshared.MedicationDoseTone
import dev.healthlog.android.widgetshared.MedicationDoseWords
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/**
 * One medication as a card: its name and dose, what kind it is, when it was
 * taken last and when it is due next, the adherence the server counted, and the
 * two buttons that log the dose.
 *
 * The card opens the page of the medication. History, edit, hide and archive
 * are on the long press. The rate is the server's; without an answer the place
 * stays empty, nothing is computed here.
 */
@Composable
fun MedicationCard(
    medication: Medication,
    displayState: ActiveMedicationDisplayState,
    scheduleSummary: String,
    /** Null while the server is still asked: the place shows a skeleton. */
    compliance: MedicationsStore.ComplianceCardSnapshot?,
    lastTakenAt: Instant?,
    onOpen: () -> Unit,
    onHistory: () -> Unit,
    onComplianceTap: () -> Unit,
    onMarkTaken: () -> Unit,
    onMarkSkipped: () -> Unit,
    onArchive: () -> Unit,
    modifier: Modifier = Modifier,
    /** Null leaves "Edit" out of the menu: the form that edits is not here yet. */
    onEdit: (() -> Unit)? = null,
    onHide: () -> Unit = {},
    /** The long press on the buttons. */
    onDeviatingDose: ((MedicationCardActions.DeviatingDose) -> Unit)? = null,
    /** A dose of this card is on its way to the server: the buttons rest. */
    isMarking: Boolean = false,
    takenToday: Boolean = false,
    snoozedUntil: Instant? = null,
    serverWindowStatus: ActiveMedicationsSection.ServerWindow? = null,
    /** The state of today's doses is not confirmed: the time without a pill, the buttons rest. */
    doseStateUnconfirmed: Boolean = false,
    /** "As of 18:12", when no answer came: no pill either, the buttons work. */
    doseStateAsOfLabel: String? = null,
    /** What is known to be taken or skipped, see [MedicationNextDose]. */
    settledDoses: List<MedicationSettledDose> = emptyList(),
    /** The dose the buttons are about, see [MedicationTapDose]. Null when none is known. */
    tapSlot: Instant? = null,
    /** How much that dose is, as the server says it. */
    tapDose: SlotDoseAnswer = SlotDoseAnswer.unsaid,
    /** False: the buttons open the form. Then they name no dose as theirs, and nothing on the card says that one was logged. */
    tapRecords: Boolean = true,
    profileTimeZone: ZoneId = HLClock.zone(),
    now: Instant = HLClock.now(),
) {
    val state = remember { MedicationCardState() }
    val named = tapSlot?.takeIf { tapRecords }
    // Once per pass: both ask the recurrence engine.
    val status = when {
        doseStateUnconfirmed || doseStateAsOfLabel != null -> null
        serverWindowStatus != null -> serverWindowStatus.status
        else -> MedicationCard.resolveWindowStatus(medication, profileTimeZone, now)
    }
    val nextDose = MedicationNextDose.next(medication, compliance?.currentDose, settledDoses, profileTimeZone, now)
    val slot = named ?: nextDose
    val current = compliance?.currentDose?.takeIf { dose -> slot != null && dose.targetAt?.let { abs(it.timeIntervalSince(slot)) < 60 } == true }
    val said = tapDose.takeIf { named != null && it.isSaid } ?: current?.slotDose ?: SlotDoseAnswer.unsaid
    val title = MedicationCard.titleLine(medication, slot, profileTimeZone, said)
    val cardActions = MedicationCardActions.resolve(medication, now)
    val categoryLabel = MedicationCard.categoryPillLabel(medication.category, medication.categoryLabel)
    val isActionable = medication.countsAsActive && medication.allowsManualDoseLogging
    val spoken = MedicationCard.accessibilityCardLabel(title, medication, displayState, scheduleSummary, compliance, categoryLabel, status, doseStateAsOfLabel)
    val hint = localizedString("medications.row.detail_hint")
    val menu = cardMenu(cardActions.contextMenu, onHistory, onEdit, onHide, onArchive)

    // Marked elsewhere and the list read again: the light runs as well.
    OnChange(takenToday) { wasTaken, isTaken -> if (isTaken && !wasTaken) state.beamTrigger += 1 }

    ContextMenu(menu, modifier) {
        Button(
            onOpen,
            Modifier.testTag("medications.card.${medication.id}").semantics {
                contentDescription = spoken
                onClick(label = hint) {
                    onOpen()
                    true
                }
            },
            style = hlPressable(HLPressableButtonStyle.Hover.highlight),
            containsChildren = true,
        ) {
            HLObjectCard(
                title,
                Modifier
                    .alpha(if (medication.countsAsActive) 1f else 0.6f)
                    // One sweep of light around the card: silver for taken, dark orange for skipped.
                    .hlBorderBeam(state.skipBeamTrigger, HLRadius.card, tint = HLColor.skipBeam)
                    .hlBorderBeam(state.beamTrigger, HLRadius.card),
                // Bound to the dose the store holds as taken, never to the tap alone.
                trailing = { HLConfirmGlyph(takenToday, font = Font.hlIcon(HLIconSize.lg), foregroundStyle = HLColor.statusOK) },
            ) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                    Marks(medication)
                    MedicationCategoryStatusRow(categoryLabel, status, doseStateAsOfLabel)
                    ScheduleBlock(MedicationCardSchedule.resolve(medication, lastTakenAt, scheduleSummary, status, nextDose, now, profileTimeZone), status, snoozedUntil, now, profileTimeZone)
                    ComplianceSlot(medication, compliance, onComplianceTap)
                    if (isActionable) {
                        // Where the strip above does not say it already.
                        if (named != null && (named != nextDose || status == MedicationWindowStatus.inWindow)) {
                            Text(MedicationTapDose.words(named, now, profileTimeZone), HLTextRole.note, Modifier.testTag("medications.action.dose"))
                        }
                        ActionButtons(
                            state,
                            medication,
                            subject = listOfNotNull(title, named?.let { MedicationTapDose.words(it, now, profileTimeZone) }).joinToString(", "),
                            records = tapRecords,
                            isResting = isMarking || doseStateUnconfirmed,
                            deviatingDose = cardActions.deviatingDose,
                            onDeviatingDose = onDeviatingDose,
                            onMarkTaken = onMarkTaken,
                            onMarkSkipped = onMarkSkipped,
                        )
                    }
                }
            }
        }
    }
}

/** The `@State` of the card. */
private class MedicationCardState {
    var takenPulse by mutableIntStateOf(0)
    var skippedPulse by mutableIntStateOf(0)
    var beamTrigger by mutableIntStateOf(0)
    var skipBeamTrigger by mutableIntStateOf(0)
}

// MARK: - Card menu

@Composable
private fun cardMenu(
    items: List<MedicationCardActions.ContextMenuItem>,
    onHistory: () -> Unit,
    onEdit: (() -> Unit)?,
    onHide: () -> Unit,
    onArchive: () -> Unit,
): MenuContent.() -> Unit {
    val history = localizedString("med.card.action.history_a11y")
    val edit = localizedString("medications.row.action.edit")
    val hide = localizedString("medications.row.action.hide")
    val archive = localizedString("medications.row.action.archive")
    return {
        for (item in items) {
            when (item) {
                MedicationCardActions.ContextMenuItem.history -> Button(history, "clock.arrow.circlepath", action = onHistory)
                MedicationCardActions.ContextMenuItem.edit -> if (onEdit != null) Button(edit, "pencil", action = onEdit)
                MedicationCardActions.ContextMenuItem.hide -> Button(hide, "eye.slash", action = onHide)
                MedicationCardActions.ContextMenuItem.archive -> Button(archive, "archivebox", ButtonRole.destructive, action = onArchive)
            }
        }
    }
}

// MARK: - Marks

/** Under the name: where the doses come from, why there are no buttons, a course that ended or has not begun. */
@Composable
private fun Marks(medication: Medication) {
    val course = MedicationCourseBadge.resolve(medication)
    if (!medication.isAppleHealthMirrored && medication.tracksIntake && course == null) return
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
        if (medication.isAppleHealthMirrored) AppleHealthProvenanceBadge()
        if (!medication.tracksIntake) {
            HLBadge(localizedString("medications.recordOnly.badge"), Modifier.testTag("medications.recordOnly.badge"), icon = "doc.text")
        }
        if (course != null) MedicationCourseStatusBadge(course)
    }
}

/** Name and dose as one title: that of [slot], the dose the card is about, else that of the medication. */
internal fun MedicationCard.titleLine(medication: Medication, slot: Instant? = null, zone: ZoneId = HLClock.zone(), said: SlotDoseAnswer = SlotDoseAnswer.unsaid): String =
    said.or { medication.plannedDose(slot, zone) }.behind(medication.name)

// MARK: - Schedule block

/** What the strip says is resolved by [MedicationCardSchedule]; this only draws it. */
@Composable
private fun ScheduleBlock(strip: MedicationCardSchedule, windowStatus: MedicationWindowStatus?, snoozedUntil: Instant?, now: Instant, zone: ZoneId) = HLFactGroup {
    ScheduleLine(strip.last)
    if (strip.next != null) ScheduleLine(strip.next, MedicationCard.nextValueTint(windowStatus))
    if (snoozedUntil != null && snoozedUntil > now) {
        Text(
            MedicationDoseWords.snoozedUntil(HLTimeFormat.time(snoozedUntil, UserDefaults.standard, zone)),
            HLTextRole.note,
            Modifier.testTag("MedicationCard.snoozedUntil"),
        )
    }
}

/** One colour per state on every card: green only while the dose is due. Overdue is the pill's to say. */
fun MedicationCard.nextValueTint(windowStatus: MedicationWindowStatus?): Color =
    if (windowStatus == MedicationWindowStatus.inWindow) HLColor.statusOK else HLText.primary

// MARK: - Compliance block

/**
 * The bar of the last thirty days, a skeleton while the server is asked, a line
 * for a medication taken as needed. A record has no place for it, and without
 * an answer it stays empty: a line saying so on every card told nothing.
 */
@Composable
private fun ComplianceSlot(medication: Medication, compliance: MedicationsStore.ComplianceCardSnapshot?, onComplianceTap: () -> Unit) {
    when {
        !medication.tracksIntake || compliance?.notApplicableReason == ComplianceNotApplicableReason.intakeNotTracked -> Unit
        // No plan came with it. The place says so instead of "As needed".
        medication.needsScheduleFromAppleHealth -> AppleHealthScheduleHint(medication.id)
        compliance == null -> ComplianceSkeleton(medication.id)
        compliance.rate30 != null -> ComplianceBlock(medication.id, compliance, onComplianceTap)
        !compliance.serverUnavailable -> ComplianceSlotNote(medication.id)
    }
}

/** A button of its own on the card: it opens the page with the history unfolded. */
@Composable
private fun ComplianceBlock(medicationId: String, compliance: MedicationsStore.ComplianceCardSnapshot, onTap: () -> Unit) {
    val hint = localizedString("med.card.compliance.tap_hint")
    Button(
        onTap,
        Modifier.fillMaxWidth().testTag("medications.card.compliance.$medicationId").semantics {
            onClick(label = hint) {
                onTap()
                true
            }
        },
        style = HLPressableButtonStyle.hlRow,
    ) {
        val row = compliance.listRow
        if (row != null) HLComplianceBar(localizedString("med.card.compliance.window.label", row.days), row.rate)
    }
}

/** `.redacted(reason: .placeholder)`: the bar gives the room, so nothing moves when it comes, and no number is shown. */
@Composable
private fun ComplianceSkeleton(medicationId: String) {
    val loading = localizedString("med.compliance.loading")
    Box(Modifier.fillMaxWidth().testTag("medications.card.compliance.skeleton.$medicationId").clearAndSetSemantics { contentDescription = loading }) {
        HLComplianceBar(localizedString("med.card.compliance.window.label", 30), 0, Modifier.alpha(0f))
        Column(Modifier.matchParentSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                HLSkeleton(HLSkeleton.Shape.capsule, width = 180.dp, height = 18.dp)
                HLSkeleton(HLSkeleton.Shape.capsule, width = 32.dp, height = 18.dp)
            }
            HLSkeleton(HLSkeleton.Shape.capsule, height = 6.dp)
        }
    }
}

// MARK: - Action buttons

/**
 * Taken and Skipped, side by side while both words fit their half. A long press
 * on the pair offers the dose that differs; the tap is untouched by it.
 */
@Composable
private fun ActionButtons(
    state: MedicationCardState,
    medication: Medication,
    /** Which medication and which dose the buttons are about, for somebody who hears them. */
    subject: String,
    records: Boolean,
    isResting: Boolean,
    deviatingDose: MedicationCardActions.DeviatingDose?,
    onDeviatingDose: ((MedicationCardActions.DeviatingDose) -> Unit)?,
    onMarkTaken: () -> Unit,
    onMarkSkipped: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    OnChange(state.takenPulse) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    // iOS plays a light impact and the selection tick at once; Android has one motor and plays the tick.
    OnChange(state.skippedPulse) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    val take = HLTileActionItem(localizedString("med.dose.action.take"), icon = "checkmark") {
        if (records) {
            state.takenPulse += 1
            state.beamTrigger += 1
        }
        onMarkTaken()
    }
    val skip = HLTileActionItem(localizedString("med.dose.action.skip"), icon = "forward.end") {
        if (records) {
            state.skippedPulse += 1
            state.skipBeamTrigger += 1
        }
        onMarkSkipped()
    }
    DeviatingDoseAffordance(deviatingDose.takeUnless { isResting }, onDeviatingDose, Modifier.padding(top = HLSpace.xs).alpha(if (isResting) 0.5f else 1f)) {
        Disabled(isResting) { HLTileActions(if (MedicationCard.offersSkip(medication)) listOf(take, skip) else listOf(take), subject = subject, spacing = HLSpace.sm) }
    }
}

// MARK: - Accessibility

private fun MedicationCard.accessibilityCardLabel(
    title: String,
    medication: Medication,
    displayState: ActiveMedicationDisplayState,
    scheduleSummary: String,
    compliance: MedicationsStore.ComplianceCardSnapshot?,
    categoryLabel: String?,
    windowStatus: MedicationWindowStatus?,
    asOfLabel: String?,
): String = buildList {
    add(title)
    add(accessibilityCategoryStatusLabel(categoryLabel, windowStatus, asOfLabel))
    if (!medication.tracksIntake) add(localized("medications.recordOnly.badge"))
    MedicationCourseBadge.resolve(medication)?.let { add(it.title) }
    add(scheduleSummary)
    val row = compliance?.listRow
    if (medication.tracksIntake && row != null) {
        add(localized("med.card.compliance.a11y", localized("med.card.compliance.window.label", row.days), row.rate))
    }
    displayState.badgeTitle?.let { add(it) }
}.filter { it.isNotEmpty() }.joinToString(". ")

// MARK: - Static helpers

/** "For the 23:30 dose", with the day when it is not one of today. [zone] is the one of the account, whose plan it is. */
fun MedicationTapDose.Companion.words(`for`: Instant, now: Instant = HLClock.now(), zone: ZoneId = HLClock.zone()): String {
    val calendar = Calendar(zone)
    val time = HLTimeFormat.time(`for`, UserDefaults.standard, zone)
    return if (calendar.isDate(`for`, inSameDayAs = now)) {
        localized("med.ledger.for_dose", time)
    } else {
        localized("glp1.site.offer.detail", "${HLDateFormat.dayMonth(`for`, now, calendar = calendar)}, $time")
    }
}

/** "today, 08:00", "yesterday, 08:00", "Wed 24 May, 08:00". */
fun MedicationCard.relativeDateTime(date: Instant, now: Instant = HLClock.now(), zone: ZoneId = HLClock.zone()): String {
    val calendar = Calendar(zone)
    val day = calendar.day(date)
    val today = calendar.day(now)
    val time = HLTimeFormat.time(date, UserDefaults.standard, zone)
    val label = when (day) {
        today -> localized("medications.today")
        today.minusDays(1) -> localized("medications.yesterday")
        today.plusDays(1) -> localized("medications.tomorrow")
        else -> HLDateFormat.appendingYearIfNeeded(date, base = "EEEMMMd", calendar = calendar)
    }
    return "$label, $time"
}

// MARK: - As-needed compliance note subview

/** The place of the bar on a card taken as needed: no plan, so no rate. */
@Composable
fun ComplianceSlotNote(medicationId: String) = Row(
    Modifier.fillMaxWidth().testTag("medications.card.compliance.asneeded.$medicationId").semantics(mergeDescendants = true) {},
    horizontalArrangement = Arrangement.spacedBy(HLSpace.sm),
) {
    Image("hand.tap", Modifier.alignByBaseline().clearAndSetSemantics {}, Font.hlIcon(HLIconSize.sm), HLText.tertiary)
    Text(localizedString("med.card.compliance.as_needed"), HLTextRole.factLabel, Modifier.alignByBaseline().weight(1f))
}

// MARK: - Category/status row

/** The kind and, while it lasts, overdue. Side by side where both fit, else one under the other. The card says both in its own label. */
@Composable
private fun MedicationCategoryStatusRow(categoryLabel: String?, windowStatus: MedicationWindowStatus?, asOfLabel: String?) {
    val overdue = windowStatus?.takeIf { it != MedicationWindowStatus.inWindow }
    if (categoryLabel == null && overdue == null && asOfLabel == null) return
    val parts = buildList<@Composable (Modifier) -> Unit> {
        if (categoryLabel != null) add { modifier -> HLBadge(categoryLabel, modifier) }
        if (overdue != null) add { modifier -> MedicationStatusPill(overdue, modifier) }
        if (asOfLabel != null) add { modifier -> Text(asOfLabel, HLTextRole.rowSubtitle, modifier) }
    }
    ViewThatFits(
        Modifier.clearAndSetSemantics {},
        listOf(
            { Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) { for (part in parts) part(Modifier.alignByBaseline()) } },
            { Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) { for (part in parts) part(Modifier) } },
        ),
    )
}

/** With the age of the state: iOS 1.7 shows it and says nothing of it, so an old state sounded like the one of now. */
private fun accessibilityCategoryStatusLabel(category: String?, windowStatus: MedicationWindowStatus?, asOfLabel: String?): String {
    val status = when (windowStatus) {
        MedicationWindowStatus.late, MedicationWindowStatus.veryLate -> MedicationDosePhase.overdue.title
        MedicationWindowStatus.inWindow, null -> null
    }
    return listOfNotNull(category, status, asOfLabel).joinToString(". ")
}

// MARK: - Schedule line subview

/** Label and value, one under the other at the largest sizes, so the time of the dose is never cut. */
@Composable
private fun ScheduleLine(line: MedicationCardSchedule.Line, valueTint: Color = HLText.primary) =
    HLFactRow(line.label, line.value, Modifier.clearAndSetSemantics { contentDescription = "${line.label}: ${line.value}" }, valueTint = valueTint)

// MARK: - Window-status pill subview

/** Overdue in amber, and in red once it is late in its window. Only the sign and the word carry the colour. */
@Composable
private fun MedicationStatusPill(status: MedicationWindowStatus, modifier: Modifier = Modifier) {
    val look = when (status) {
        MedicationWindowStatus.inWindow -> MedicationDoseLook(MedicationDosePhase.due)
        MedicationWindowStatus.late -> MedicationDoseLook(MedicationDosePhase.overdue)
        MedicationWindowStatus.veryLate -> MedicationDoseLook(MedicationDosePhase.overdue, lateInWindow = true)
    }
    HLBadge(
        look.title,
        if (status == MedicationWindowStatus.inWindow) modifier else modifier.semantics { heading() },
        icon = look.glyph.systemName,
        tone = when (look.tone) {
            MedicationDoseTone.warning, MedicationDoseTone.late -> HLBadge.Tone.warning
            MedicationDoseTone.critical -> HLBadge.Tone.critical
            MedicationDoseTone.quiet, MedicationDoseTone.due, MedicationDoseTone.success, MedicationDoseTone.muted -> HLBadge.Tone.neutral
        },
    )
}

// MARK: - The card's schedule strip, resolved

/** The two lines of the strip as values: what the card says about the last dose and the next. */
data class MedicationCardSchedule(
    val last: Line,
    /** Null where there is no next dose to speak of: as needed, or only kept as a record. */
    val next: Line?,
) {
    data class Line(val label: String, val value: String)

    companion object {
        fun resolve(
            medication: Medication,
            lastTakenAt: Instant?,
            scheduleSummary: String,
            windowStatus: MedicationWindowStatus?,
            nextDose: Instant?,
            now: Instant,
            zone: ZoneId = HLClock.zone(),
        ): MedicationCardSchedule {
            val isAsNeeded = medication.asNeeded
            return MedicationCardSchedule(
                last = Line(localized("med.card.schedule.daily.last.label"), lastValue(lastTakenAt, isAsNeeded, now, zone)),
                next = if (isAsNeeded || !medication.tracksIntake) {
                    null
                } else {
                    Line(localized("med.card.schedule.daily.next.label"), nextValue(windowStatus, nextDose, scheduleSummary, now, zone))
                },
            )
        }

        /** With a plan the dash reads "not yet"; without one the missing dose is all there is to say, so it is said. */
        private fun lastValue(lastTakenAt: Instant?, isAsNeeded: Boolean, now: Instant, zone: ZoneId): String = when {
            lastTakenAt != null -> MedicationCard.relativeDateTime(lastTakenAt, now, zone)
            isAsNeeded -> localized("med.card.schedule.last.none")
            else -> localized("med.card.schedule.value.unset")
        }

        private fun nextValue(
            windowStatus: MedicationWindowStatus?,
            nextDose: Instant?,
            scheduleSummary: String,
            now: Instant,
            zone: ZoneId,
        ): String = when {
            windowStatus == MedicationWindowStatus.inWindow -> MedicationDosePhase.due.title
            nextDose != null -> MedicationCard.relativeDateTime(nextDose, now, zone)
            else -> scheduleSummary.ifEmpty { localized("med.card.schedule.value.unset") }
        }
    }
}

// MARK: - The fast path's second gesture

/** The long press on the buttons. Without a dose to deviate from there is no menu, so nothing empty opens. */
@Composable
private fun DeviatingDoseAffordance(
    target: MedicationCardActions.DeviatingDose?,
    onSelect: ((MedicationCardActions.DeviatingDose) -> Unit)?,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val title = localizedString("med.card.action.deviating_dose")
    ContextMenu(
        { if (target != null && onSelect != null) Button(title, "square.and.pencil") { onSelect(target) } },
        modifier,
        isEnabled = target != null && onSelect != null,
        content,
    )
}

// omitted: nextDoseDate: computed in the card, once per pass
// omitted: med_card_action_edit_a11y: "Edit" comes with the form that edits
// inlined: haptic 2 of 3: a skipped dose gives one tick, iOS plays two signals at once
// inlined: HLCard: the card is the row itself here, with its context menu around it
// omitted: HLSpace.sm 2 of 4: gaps around the one bar the card has
