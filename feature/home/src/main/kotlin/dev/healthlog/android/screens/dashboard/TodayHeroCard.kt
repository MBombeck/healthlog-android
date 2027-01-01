package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLScoreRingLockup
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.healthScore
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DailyDigestStore
import dev.healthlog.android.stores.MedicationDigestFilter
import dev.healthlog.android.stores.MedicationTodayState
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.activeToDoHolds
import dev.healthlog.android.stores.markIntakeQuickUndoable
import dev.healthlog.android.stores.snoozeToDo
import dev.healthlog.android.stores.todayState
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded

/**
 * The read of the day at the top of the start page, on a server without the
 * asks: the sentence, the facts beside the ring of the health score, and under
 * the card the hints "worth a look". On a server with the morning read its
 * cards stand in this place. Nothing here is worked out on the phone.
 */
@Composable
fun TodayHeroHost(
    container: AppContainer,
    doors: DashboardDoors,
    onShowIntakes: () -> Unit,
    modifier: Modifier = Modifier,
    /** Why the dose taken from a card was not recorded, null with every new try. */
    onDoseRefused: (HLError?) -> Unit = {},
) {
    val store = container.overview.dailyDigestStore
    when (TodayFirstRead.of(store, isOnline = container.backendAvailability.isOnline)) {
        // On its way, or about to start: the outline from the first frame on.
        TodayFirstRead.waits -> return TodayHeroSkeleton(modifier)
        TodayFirstRead.failed -> return TodayHeroHost.RetryCard(modifier, isLoading = store.isLoading && container.backendAvailability.isOnline) { Task { store.refresh() } }
        TodayFirstRead.here -> Unit
    }
    val openScore = { score: TodayScoreTile.Score -> TodayScoreDetail.open(score, container, doors) }
    val performer = { TodayHeroActionPerformer(container, doors, onShowIntakes) }
    val perform = { action: DailyPriorityItem.Action, railKind: String ->
        performer().perform(TodayHeroActionRoute.resolve(action.intent, action.href), railKind)
    }
    when (val shown = store.presentation) {
        DailyDigestStore.Presentation.Loading -> TodayHeroSkeleton(modifier)
        is DailyDigestStore.Presentation.Error -> TodayHeroHost.RetryCard(modifier, isLoading = store.isLoading) { Task { store.refresh() } }
        DailyDigestStore.Presentation.Hidden -> Unit
        is DailyDigestStore.Presentation.Data -> HlContainerGap(HLLayout.cardGap) {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                val medicationState = container.medicationsStore.todayState
                TodayHeroCard(
                    shown.digest,
                    onRingTap = { openScore(TodayScoreTile.Score.health) },
                    onLeadTap = { TodayMorningPresentation.openBriefing(container.appRouter) },
                    medicationState = medicationState,
                )
                TodayHeroWorthALookSection(
                    MedicationDigestFilter.visible(shown.digest.rail, state = medicationState),
                    coachActionInFlight = store.coachActionInFlight,
                    onAction = { item, action -> perform(action, item.kind) },
                    onDismiss = { itemKey -> Task { store.dismiss(itemKey) } },
                )
            }
        }
        is DailyDigestStore.Presentation.Morning -> HlContainerGap(HLLayout.cardGap) {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                TodayMorningLeadCard(
                    shown.morning.lead, shown.digest,
                    onRingTap = { openScore(TodayScoreTile.Score.health) },
                    onLeadTap = { TodayMorningPresentation.openBriefing(container.appRouter) },
                )
                TodayMorningCards(shown.morning.cards, onOpen = { target ->
                    when (target) {
                        is TodayMorningTarget.Score -> openScore(target.score)
                        is TodayMorningTarget.Route -> TodayMorningPresentation.open(target.route, container.appRouter)
                        TodayMorningTarget.None -> Unit
                    }
                })
                val medications = container.medicationsStore
                val line = medications.todayMedicationLine()
                TodayMorningToDoCard(
                    title = TodayMorningPresentation.toDoTitle(shown.morning),
                    entries = TodayToDoSnooze.visible(
                        TodayMorningPresentation.toDoEntries(shown.digest, medicationState = medications.todayState, medicationLine = line),
                        holds = store.activeToDoHolds(),
                        now = HLClock.now(),
                    ),
                    coachActionInFlight = store.coachActionInFlight,
                    canTakeDose = TodayHeroHost.canTakeDose(line),
                    onCommand = { command ->
                        when (command) {
                            is TodayToDoCommand.Open -> when (val tap = command.tap) {
                                TodayToDoTap.ShowIntakes -> onShowIntakes()
                                is TodayToDoTap.Perform -> perform(tap.action, TodayMorningPresentation.railKind(command.entry))
                            }
                            is TodayToDoCommand.Main -> when (val main = command.main) {
                                TodayToDoMain.TakeNextDose -> takeNextDose(medications, onShowIntakes, onDoseRefused)
                                is TodayToDoMain.Perform -> perform(main.action, TodayMorningPresentation.railKind(command.entry))
                                is TodayToDoMain.Hide -> Task { store.dismiss(main.itemKey) }
                            }
                            is TodayToDoCommand.Later -> store.snoozeToDo(command.entry.baseID, TodayToDoSnooze.until(command.span, HLClock.now()))
                            is TodayToDoCommand.Answer -> perform(command.action, command.item.kind)
                        }
                    },
                )
            }
        }
    }
}

/** The dose the line names is taken the way every other is, with its undo. Where that takes more than a step the sheet opens. */
private fun takeNextDose(store: MedicationsStore, onShowIntakes: () -> Unit, onRefused: (HLError?) -> Unit) {
    val dose = store.nextTakeableDose() ?: return onShowIntakes()
    onRefused(null)
    Task { onRefused((store.markIntakeQuickUndoable(dose.id, IntakeStatus.taken) as? MedicationsStore.WriteOutcome.Failed)?.error) }
}

/** What stands at the top of the page until its two reads are here. */
internal enum class TodayFirstRead {
    waits, failed, here;

    companion object {
        /**
         * Without a connection nothing is on its way, so no outline promises it:
         * what was read stands, or the card that says it could not be. A read
         * that is tried again keeps that card, or it would flash every minute.
         */
        fun of(store: DailyDigestStore, isOnline: Boolean): TodayFirstRead = when {
            store.digest != null -> if (store.hasLoadedOnce || !isOnline) here else waits
            store.error != null || !isOnline -> failed
            store.isLoading || !store.hasLoadedOnce -> waits
            else -> here
        }
    }
}

object TodayHeroHost {
    /** "Taken" stands where the line names an open dose. */
    fun canTakeDose(line: TodayMedicationLine): Boolean = line is TodayMedicationLine.Due || line is TodayMedicationLine.Overdue

    /** The read of the top block failed while the rest of the page stands: one line and the way to try again. */
    @Composable
    fun RetryCard(modifier: Modifier = Modifier, isLoading: Boolean = false, onRetry: () -> Unit) = HLCard(modifier = modifier.testTag("dashboard.todayHero.error")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Text(TodayHeroCopy.errorTitle, HLTextRole.rowTitle)
            HLButton(TodayHeroCopy.retry, variant = HLButton.Variant.secondary, isLoading = isLoading, action = onRetry)
        }
    }
}

object TodayHeroCard {
    /** Beside the facts the ring keeps one width, so a word under it wraps instead of pushing the facts. */
    val ringColumnWidth: Dp = 128.dp

    /** The hero's ring stands alone and is a little larger than the three of the row. */
    val ringDiameter: Dp = 96.dp

    /** A digest without a score has nothing to count: no ring, no empty face. */
    fun availableScore(digest: DailyDigest): DailyDigest.Score? = digest.score
}

@Composable
fun TodayHeroCard(
    digest: DailyDigest,
    onRingTap: () -> Unit,
    modifier: Modifier = Modifier,
    onLeadTap: () -> Unit = {},
    /** The outline draws this card with a circle in the ring's place, so both have one height. */
    isPlaceholder: Boolean = false,
    medicationState: MedicationTodayState = MedicationTodayState.Unknown,
) {
    val typeSize = LocalDynamicTypeSize.current
    val stacked = TodayLayout.stacksRead(typeSize)
    val layout = TodayHeroReadLayout.resolve(
        hasScore = TodayHeroCard.availableScore(digest) != null,
        hasLeftContent = TodayHeroFacts.hasContent(digest),
        stacked = stacked,
    )
    val facts = @Composable { facts: Modifier ->
        TodayHeroFacts(
            digest, facts,
            columns = layout.factColumns(TodayHeroFacts.facts(digest).size, stacked),
            wrapsValues = typeSize.isAccessibilitySize,
            medicationState = medicationState,
        )
    }
    val ring = @Composable { place: Modifier ->
        Box(place, contentAlignment = Alignment.Center) { TodayHeroScoreRing(digest, onRingTap, isPlaceholder = isPlaceholder) }
    }
    HLCard(modifier = modifier) {
        Column(Modifier.widthIn(max = TodayLayout.heroReadMaximumWidth), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            TodayLeadSentence(
                digest.lead,
                lineLimit = if (isPlaceholder) TodayLayout.standardLeadLines else TodayLayout.leadLineLimit(typeSize.isAccessibilitySize),
                onOpenBriefing = onLeadTap,
                accessibilityIdentifier = "dashboard.todayHero.lead",
            )
            when (layout) {
                TodayHeroReadLayout.columnBesideRing ->
                    Row(horizontalArrangement = Arrangement.spacedBy(HLLayout.cardGap), verticalAlignment = Alignment.CenterVertically) {
                        facts(Modifier.weight(1f))
                        ring(Modifier.width(TodayHeroCard.ringColumnWidth))
                    }
                TodayHeroReadLayout.columnAboveRing -> Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                    facts(Modifier.fillMaxWidth())
                    ring(Modifier.fillMaxWidth())
                }
                TodayHeroReadLayout.ringCentred -> ring(Modifier.fillMaxWidth())
                TodayHeroReadLayout.columnFullWidth -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                    facts(Modifier.fillMaxWidth())
                    for (line in TodayHeroFacts.footnotes(digest)) TodayHeroFootnote(line, alignment = TextAlign.Start)
                }
                TodayHeroReadLayout.none -> Unit
            }
        }
    }
}

object TodayHeroScoreRing {
    /** The band of the number, neutral without a band this app knows. */
    fun ringTone(score: DailyDigest.Score): HLScoreRingTone = HLScoreRingTone.healthScore(score.ringBand)

    /** "Health score 62 of 100, fair. Provisional": everything the ring says, once. */
    fun ringAccessibilityLabel(score: DailyDigest.Score, digest: DailyDigest): String =
        HLScoreRingLockup.spokenLabel(ringAccessibilityBase(score), tone = ringTone(score), isLoad = false, detail = ringAccessibilityDetail(score, digest))

    fun ringAccessibilityBase(score: DailyDigest.Score): String =
        localized("%@ %@ of 100", TodayHeroCopy.scoreLabel, score.value.rounded().toInt().toString())

    /** What follows the band: "provisional", the footnotes that are not drawn under the ring, and the choice of the person. */
    fun ringAccessibilityDetail(score: DailyDigest.Score, digest: DailyDigest): String? = buildList {
        if (digest.sleepPending) add(TodayHeroCopy.provisional)
        addAll(TodayHeroFacts.footnotes(digest))
        if (score.runsOnChosenComposition) add(HealthScorePresentation.chosenCompositionA11y)
    }.joinToString(". ").ifEmpty { null }
}

/** The ring of the health score with its number, the way into its page. Draws nothing for a digest without a score. */
@Composable
fun TodayHeroScoreRing(digest: DailyDigest, onTap: () -> Unit, modifier: Modifier = Modifier, isPlaceholder: Boolean = false) {
    val score = TodayHeroCard.availableScore(digest) ?: return
    if (isPlaceholder) return HLSkeleton(HLSkeleton.Shape.circle, modifier, width = TodayHeroCard.ringDiameter)
    val spoken = TodayHeroScoreRing.ringAccessibilityLabel(score, digest)
    val hint = TodayHeroCopy.ringLink(TodayHeroCopy.scoreLabel)
    Button(
        onTap,
        modifier.clearAndSetSemantics {
            contentDescription = spoken
            role = Role.Button
            testTag = "dashboard.todayHero.scoreRing"
            onClick(label = hint) { onTap(); true }
        },
        style = hlPressable(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm), horizontalAlignment = Alignment.CenterHorizontally) {
            HLScoreRingLockup(
                fraction = (score.value / 100).coerceIn(0.0, 1.0),
                value = score.value.rounded().toInt().toString(),
                tone = TodayHeroScoreRing.ringTone(score),
                diameter = TodayHeroCard.ringDiameter,
                accessibilityLabel = TodayHeroScoreRing.ringAccessibilityBase(score),
            )
            if (digest.sleepPending) Text(TodayHeroCopy.provisional, HLTextRole.footnote)
        }
    }
}
// inlined: TodayHeroCard.leadText, readRow, readLayout, stacked, ring: inside TodayHeroCard
// inlined: ringLockup, ringGraphic: inside TodayHeroScoreRing
// inlined: morningBlock, handleAction, handleToDo, performToDo, openMorningTarget, openScore: inside TodayHeroHost
// omitted: isShortWindow: the folded iPhone Duo and the windows of the iPad
// inlined: onOpenVorsorge, sheet, InsightsScoreDetailRoute: openCheckups and openScore of the doors
