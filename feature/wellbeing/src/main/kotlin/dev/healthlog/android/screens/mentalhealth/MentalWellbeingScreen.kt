package dev.healthlog.android.screens.mentalhealth

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPageClose
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLRowIndicator
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTileActionItem
import dev.healthlog.android.designsystem.HLTileActions
import dev.healthlog.android.designsystem.HlConfirmDestructive
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.mentalhealth.MentalHealthAssessmentDTO
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.screens.shared.OnForeground
import dev.healthlog.android.stores.MentalHealthStore
import dev.healthlog.android.stores.activeWording
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.time.Instant

object MentalWellbeingScreen {
    /** The name of a questionnaire. */
    fun instrumentTitleKey(instrument: MentalHealthInstrument): String = "mentalHealth.instrument.${instrument.keySegment}"

    /** What fills the page. */
    internal data class Step(val phase: MentalHealthStore.Phase, val isOnIntro: Boolean) {
        /** The questions fade in over the page before them. Every other step takes its place at once. */
        fun fades(to: Step): Boolean = isOnIntro && to.phase == phase && !to.isOnIntro
    }
}

/** The pages behind [MentalWellbeingScreen], for the stack it lies on. */
data class MentalHealthHistoryRoute(val instrument: MentalHealthInstrument)

/**
 * The self-checks: four questionnaires with what they last said. One is
 * answered question by question on this page, and its result takes the place of
 * the questions. A cross leaves it, and asks first where answers would be lost.
 */
@Composable
fun MentalWellbeingScreen(
    store: MentalHealthStore,
    onBack: () -> Unit,
    onOpenHistory: (MentalHealthHistoryRoute) -> Unit,
    /** For a server that does not hand out its questions: it has them in the browser. */
    onFillInBrowser: () -> Unit,
) {
    var showAbortConfirm by remember { mutableStateOf(false) }
    val phase = store.phase
    val leave: () -> Unit = {
        if (phase == MentalHealthStore.Phase.form && store.hasAnswers) showAbortConfirm = true else store.backToChoose()
    }
    val openHistory = { instrument: MentalHealthInstrument ->
        store.beginDetail(instrument)
        onOpenHistory(MentalHealthHistoryRoute(instrument))
    }
    // The check-in was in the browser: what is kept here does not know it.
    var wasInBrowser by rememberSaveable { mutableStateOf(false) }
    suspend fun load() {
        val asksAgain = wasInBrowser
        wasInBrowser = false
        if (asksAgain) store.reload() else store.load()
    }
    LaunchedEffect(Unit) { load() }
    OnForeground { if (wasInBrowser) Task { load() } }
    val fillInBrowser = {
        wasInBrowser = true
        onFillInBrowser()
    }
    // Back leaves the step the page is in, like the cross.
    BackHandler(enabled = phase != MentalHealthStore.Phase.choose) { leave() }
    HLNavigationPage(
        onBack,
        title = localizedString(if (phase == MentalHealthStore.Phase.choose) "more.mentalWellbeing.title" else MentalWellbeingScreen.instrumentTitleKey(store.activeInstrument)),
        close = when (phase) {
            MentalHealthStore.Phase.choose -> null
            MentalHealthStore.Phase.form -> HLPageClose(HLControlWord.cancel.text, "mentalHealth.abort", action = leave)
            MentalHealthStore.Phase.result -> HLPageClose(HLControlWord.close.text, "mentalHealth.result.done", action = leave)
        },
    ) {
        HlPullToRefresh({ store.load() }) {
            val fade = hlAnimation(tween<Float>(250, easing = EaseInOut))
            // Each step begins at its top.
            AnimatedContent(
                MentalWellbeingScreen.Step(phase, store.isOnIntro),
                transitionSpec = {
                    if (initialState.fades(to = targetState)) fadeIn(fade) togetherWith fadeOut(fade) using null else EnterTransition.None togetherWith ExitTransition.None using null
                },
                label = "step",
            ) { step ->
                HLPage {
                    when (step.phase) {
                        MentalHealthStore.Phase.choose -> {
                            ChooseSection(store, openHistory, fillInBrowser)
                            HLSyncStatusFooter(screenLoading = store.isLoading)
                        }
                        MentalHealthStore.Phase.form -> WithWording(store) { if (step.isOnIntro) MentalWellbeingIntro(store) else MentalWellbeingForm(store) }
                        MentalHealthStore.Phase.result -> MentalWellbeingResult(store, openHistory)
                    }
                }
            }
        }
    }
    HlConfirmDestructive(
        localizedString("mentalHealth.abort.confirm.title"),
        isPresented = showAbortConfirm,
        onDismiss = { showAbortConfirm = false },
        confirm = localizedString("mentalHealth.abort.confirm.discard"),
        message = localizedString("mentalHealth.abort.confirm.message"),
        cancel = localizedString("mentalHealth.abort.confirm.keep"),
        action = { store.backToChoose() },
    )
}

/** The questions are read from the server when the first check-in needs them, and kept. */
@Composable
private fun WithWording(store: MentalHealthStore, content: @Composable () -> Unit) {
    if (store.activeWording != null) return content()
    var failed by remember { mutableStateOf(false) }
    val language = store.language
    LaunchedEffect(language) { failed = !store.loadWording() }
    if (failed) {
        HLErrorState(retry = {
            failed = false
            failed = !store.loadWording()
        })
    } else {
        val loading = localizedString("Loading")
        Box(Modifier.fillMaxWidth().heightIn(min = 160.dp), Alignment.Center) { ProgressView(Modifier.semantics { contentDescription = loading }) }
    }
}

@Composable
private fun ChooseSection(store: MentalHealthStore, onOpenHistory: (MentalHealthInstrument) -> Unit, onFillInBrowser: () -> Unit) {
    // The heading and the cards stand a little closer than those of other pages.
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        HLSectionHeader(localizedString("mentalHealth.choosePrompt"), rank = HLSectionRank.area)
        if (store.history.isEmpty() && store.isLoading) {
            val spoken = localizedString("mentalHealth.history.chartTitle")
            Box(Modifier.fillMaxWidth().heightIn(min = 160.dp), Alignment.Center) { ProgressView(Modifier.semantics { contentDescription = spoken }) }
        } else if (store.history.isEmpty() && store.lastError != null) {
            HLErrorState(retry = { store.load() }, message = localizedString("mentalHealth.historyLoadErrorHint"))
        } else {
            for (instrument in MentalHealthInstrument.entries) {
                key(instrument) {
                    MentalHealthInstrumentCard(
                        facts = MentalHealthStartFacts.of(instrument, last = store.history.firstOrNull { it.instrument == instrument }),
                        segment = instrument.keySegment,
                        leavesApp = !store.offersCheckIn,
                        onOpenHistory = { onOpenHistory(instrument) },
                        onStart = { if (store.offersCheckIn) store.begin(instrument) else onFillInBrowser() },
                    )
                }
            }
        }
    }
}

/** What stands on the card of a questionnaire before a new check-in. */
internal data class MentalHealthStartFacts(
    val titleKey: String,
    /** "Depression screening, 9 questions" */
    val purposeKey: String,
    /** "Today", "Yesterday" or the day. */
    val lastTaken: String?,
    val hasHistory: Boolean,
) {
    companion object {
        fun of(
            instrument: MentalHealthInstrument,
            last: MentalHealthAssessmentDTO?,
            now: Instant = HLClock.now(),
            calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone),
        ) = MentalHealthStartFacts(
            titleKey = MentalWellbeingScreen.instrumentTitleKey(instrument),
            purposeKey = MentalWellbeingIntro.purposeKey(instrument),
            lastTaken = last?.let { MentalHealthDateFormat.date(it.takenAt) }?.let { lastDone(it, now, calendar) },
            hasHistory = last != null,
        )

        /** `VorsorgeCard.lastDoneDisplayText` */
        private fun lastDone(date: Instant, now: Instant, calendar: Calendar): String = when (calendar.days(from = calendar.startOfDay(date), to = calendar.startOfDay(now))) {
            0 -> localized("medications.today")
            1 -> localized("medications.yesterday")
            else -> HLDateFormat.date(date, HLDateFormat.Style.abbreviated)
        }
    }
}

/** The name and what it last said open the history, the button below starts a new check-in. */
@Composable
private fun MentalHealthInstrumentCard(facts: MentalHealthStartFacts, segment: String, leavesApp: Boolean, onOpenHistory: () -> Unit, onStart: () -> Unit) = HLCard {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        val history = localizedString("mentalHealth.card.history")
        val head = Modifier.fillMaxWidth().testTag("mentalHealth.card.$segment")
        if (facts.hasHistory) {
            Button(onOpenHistory, head.semantics { onClick(history) { onOpenHistory(); true } }, style = HLPressableButtonStyle.hlRow) { Head(facts) }
        } else {
            Box(head.semantics(mergeDescendants = true) {}) { Head(facts) }
        }
        HLTileActions(
            listOfNotNull(
                HLTileActionItem(localizedString("mentalHealth.card.fill"), if (leavesApp) HLRowIndicator.externalSymbol else null, "mentalHealth.choose.$segment", onStart),
                if (facts.hasHistory) HLTileActionItem(history, identifier = "mentalHealth.history.$segment", action = onOpenHistory) else null,
            ),
            subject = localizedString(facts.titleKey),
        )
    }
}

@Composable
private fun Head(facts: MentalHealthStartFacts) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
        Text(localizedString(facts.titleKey), HLTextRole.objectName, Modifier.semantics { heading() })
        Text(localizedString(facts.purposeKey), HLTextRole.pageSubtitle)
    }
    if (facts.lastTaken != null) HLFactGroup { HLFactRow(localizedString("mentalHealth.card.lastTaken"), facts.lastTaken) }
}

// omitted: isFront, hlShellPlaceIsFront, SectionRootHeader, hlSectionRootTitle: the sidebar of a wide window; the first version has one column everywhere
// omitted: nextDue, nextDueDate, vorsorge_card_nextdue, reminders, measurementRemindersStore, VorsorgeCard: when a check-in is due again, with the reminders of the preventive care
// inlined: MentalHealthInstrumentHistoryPage, navigationTitle, flowToolbar, chooseSection, historyError, onAppear, historyInstrument, actions, head: in the page and its parts
// inlined: MentalHealthHistoryRowContent, band, detail, score, short, MentalHealthHistoryChart, MentalHealthDetailHistoryRow, HistoryLineChart, HLRowButton, MentalHealthCrisisCard, HLHistoryRow, hlSheetPresentation, sheet, size 180, mentalhealth_lastresult, mentalhealth_wording_historyunvalidated, mentalHealth.history.resources: MentalHealthHistoryPage.kt, where iOS 1.7.3 has them
// omitted: MentalHealthInstrumentDetail, showsCloseButton, size, HLButton, HLSheetScaffold, mentalhealth_lastscore, vorsorge_card_opendetail_hint, mentalhealth_start, mentalHealth.detail.start: gone in iOS 1.7.3, the history is a page of its own there
// inlined: hlRefresh: HlPullToRefresh
// omitted: HLLayout.actionMaxWidth 0 of 1: gone in iOS 1.7.3
