package dev.healthlog.android.screens.medications

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.ScrollViewProxy
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlCardMark
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scrollAnchor
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationTapDose
import dev.healthlog.android.models.SlotDoseAnswer
import dev.healthlog.android.models.displaySchedule
import dev.healthlog.android.models.slotAt
import dev.healthlog.android.stores.MedicationReminderLanding
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.cardComplianceSnapshot
import dev.healthlog.android.stores.doseStateAsOfLabel
import dev.healthlog.android.stores.isDoseStateUnconfirmed
import dev.healthlog.android.stores.openDosesOverMidnight
import dev.healthlog.android.stores.settledDoses
import dev.healthlog.android.stores.settlingNextDose
import dev.healthlog.android.stores.tapDose
import dev.healthlog.android.util.HLClock
import java.time.Instant

/** One card per active medication, with what the store knows about each handed to it. */
@Composable
fun ActiveMedicationsSection(
    store: MedicationsStore,
    medications: List<Medication>,
    todayIntakes: List<MedicationIntake>,
    onOpen: (Medication) -> Unit,
    onArchive: (Medication) -> Unit,
    /** A dose with an open row of today: its id, what became of it, its medication. */
    onMark: (intakeId: String, status: IntakeStatus, medication: Medication) -> Unit,
    /** The same without a row: taken as needed, or on a day the plan leaves out. */
    onMarkAdHoc: (medication: Medication, status: IntakeStatus) -> Unit,
    /** Only a dose hours ahead is open: the page opens the form. */
    onAsk: (medication: Medication, status: IntakeStatus, slot: Instant?) -> Unit,
    onHistory: (Medication) -> Unit,
    onComplianceTap: (Medication) -> Unit,
    onDeviatingDose: (MedicationCardActions.DeviatingDose) -> Unit,
    scroll: ScrollViewProxy,
    onEdit: ((Medication) -> Unit)? = null,
    onHide: (Medication) -> Unit = {},
    /** With every active medication hidden the section steps aside instead of claiming there are none. */
    hiddenCount: Int = 0,
    /** The dose a reminder is about. Its card and every one with a dose in the same slot is marked. */
    landing: MedicationReminderLanding? = null,
) {
    val now = HLClock.now()
    when (ActiveMedicationsSection.content(visibleCount = medications.size, hiddenCount = hiddenCount)) {
        ActiveMedicationsSection.Content.omitted -> Unit
        ActiveMedicationsSection.Content.empty -> {
            HLSectionHeader(localizedString("medications.section.active.title"))
            HLEmptyState(icon = "pills", title = localizedString("medications.section.active.empty.title"))
        }
        ActiveMedicationsSection.Content.cards -> {
            HLSectionHeader(localizedString("medications.section.active.title"))
            val marked = if (landing == null) {
                emptyList()
            } else {
                MedicationReminderLanding.markedIDs(landing.medicationId, landing.slot, todayIntakes, medications.map { it.id }, now)
            }
            val settled by remember(store) { derivedStateOf { store.settledDoses() } }
            val earlier = store.openDosesOverMidnight(now)
            CardStack(store.settlingNextDose(medications, settled, now)) { medication ->
                // What the buttons name is what they record.
                val tap = store.tapDose(medication, now, earlier)
                fun mark(status: IntakeStatus) = when (tap) {
                    is MedicationTapDose.Dose -> onMark(tap.intake.id, status, medication)
                    is MedicationTapDose.Ask -> onAsk(medication, status, tap.intake.slotAt)
                    MedicationTapDose.None -> onMarkAdHoc(medication, status)
                }
                MedicationCard(
                    medication = medication,
                    displayState = ActiveMedicationDisplayState.from(medication),
                    scheduleSummary = ActiveMedicationsSection.scheduleSummary(medication.displaySchedule),
                    compliance = store.cardComplianceSnapshot(medication),
                    lastTakenAt = ActiveMedicationsSection.lastTakenAt(medication, todayIntakes),
                    onOpen = { onOpen(medication) },
                    onHistory = { onHistory(medication) },
                    onComplianceTap = { onComplianceTap(medication) },
                    onMarkTaken = { mark(IntakeStatus.taken) },
                    onMarkSkipped = { mark(IntakeStatus.skipped) },
                    onArchive = { onArchive(medication) },
                    modifier = Modifier.scrollAnchor(scroll, medication.id).hlCardMark(medication.id in marked),
                    onEdit = onEdit?.let { edit -> { edit(medication) } },
                    onHide = { onHide(medication) },
                    onDeviatingDose = onDeviatingDose,
                    isMarking = isMarking(store, medication, todayIntakes + earlier),
                    takenToday = MedicationDueRule.allDosesSettled(medication.id, todayIntakes),
                    snoozedUntil = ActiveMedicationsSection.snoozedUntil(medication.id, todayIntakes),
                    serverWindowStatus = ActiveMedicationsSection.serverWindowStatus(medication.id, todayIntakes, now),
                    doseStateUnconfirmed = store.isDoseStateUnconfirmed,
                    doseStateAsOfLabel = store.doseStateAsOfLabel,
                    settledDoses = settled,
                    tapSlot = tap.named?.slotAt,
                    tapDose = tap.named?.slotDose ?: SlotDoseAnswer.unsaid,
                    tapRecords = tap !is MedicationTapDose.Ask,
                    profileTimeZone = store.profileTimeZone,
                    now = now,
                )
            }
            MedicationLandingScroll(scroll, cardID = marked.firstOrNull(), sequence = landing?.sequence)
        }
    }
}

/**
 * While any dose of the medication is on its way. iOS asks only about the
 * earliest open one; but the tap has just settled that, so the buttons already
 * stand for the next dose, and a second tap would take it.
 */
private fun isMarking(store: MedicationsStore, medication: Medication, todayIntakes: List<MedicationIntake>): Boolean =
    todayIntakes.any { it.medicationId == medication.id && store.isMarking(it.id) }

/** One medication in the stack, also while it leaves it. */
private class CardSlot(var medication: Medication, isShown: Boolean) {
    val visible = MutableTransitionState(isShown)
}

/**
 * The cards. One that is added slides in from the leading edge (Pow's `skid`),
 * one that is archived slides out there, and the rest close up. Cards that are
 * there from the start stand still.
 */
@Composable
private fun CardStack(medications: List<Medication>, card: @Composable (Medication) -> Unit) {
    val stack = remember { mutableListOf<CardSlot>() }
    val isFirst = stack.isEmpty()
    val ids = medications.map { it.id }
    val next = medications.map { medication ->
        stack.firstOrNull { it.medication.id == medication.id }?.also { it.medication = medication } ?: CardSlot(medication, isShown = isFirst)
    }.toMutableList()
    // What leaves keeps its place until it is gone.
    stack.forEachIndexed { index, slot ->
        if (slot.medication.id in ids || (slot.visible.isIdle && !slot.visible.currentState)) return@forEachIndexed
        next.add(index.coerceAtMost(next.size), slot)
    }
    for (slot in next) slot.visible.targetState = slot.medication.id in ids
    stack.clear()
    stack += next

    val reduceMotion = LocalAccessibilityReduceMotion.current
    Column(Modifier.fillMaxWidth()) {
        next.forEachIndexed { index, slot ->
            key(slot.medication.id) {
                AnimatedVisibility(
                    slot.visible,
                    enter = (if (reduceMotion) fadeIn(stackAnimation()) else slideInHorizontally(stackAnimation()) { -it }) +
                        expandVertically(stackAnimation(), Alignment.Top, clip = false),
                    exit = (if (reduceMotion) fadeOut(stackAnimation()) else slideOutHorizontally(stackAnimation()) { -it }) +
                        shrinkVertically(stackAnimation(), Alignment.Top, clip = false),
                ) {
                    Column(Modifier.padding(top = if (index == 0) 0.dp else HLLayout.cardGap)) { card(slot.medication) }
                }
            }
        }
    }
}

/** `.hlAnimation(.smooth(duration: 0.3), value: medications.map(\.id))` */
@Composable
private fun <T> stackAnimation(): FiniteAnimationSpec<T> = hlAnimation(swiftUISmooth(0.3))
// omitted: grid: cards stand beside each other on an iPad
// inlined: resolveDispatchDose: MedicationsStore.tapDose, which also asks instead of guessing between two doses
