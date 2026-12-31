package dev.healthlog.android.screens.coach

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardStyle
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.scrollDismissesKeyboard
import dev.healthlog.android.designsystem.strokeBorder
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.CoachChatRole
import dev.healthlog.android.services.ai.CoachChatEntry
import dev.healthlog.android.services.ai.CoachConversationStore
import dev.healthlog.android.services.ai.CoachLiveTrail
import dev.healthlog.android.services.ai.CoachServerService
import dev.healthlog.android.services.ai.loadTrail
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** The turns, what belongs to the last one, and the field below. The newest stands at the foot, whatever is added there. */
@Composable
internal fun CoachTranscriptView(container: AppContainer, store: CoachConversationStore, launch: CoachLaunch, emptyHeader: @Composable () -> Unit) {
    val insets = LocalSafeAreaInsets.current
    val scroll = rememberScrollState(if (store.chat.isEmpty()) 0 else Int.MAX_VALUE)
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var isAlreadyOpen by remember { mutableStateOf(false) }
    var rememberNote by remember { mutableStateOf<RememberNote?>(null) }
    LaunchedEffect(launch.id) {
        val before = store.composer
        store.composer = before.offer(if (isAlreadyOpen || store.chat.isEmpty()) launch.seed else null, launch.id)
        isAlreadyOpen = true
        if (store.composer.text.isNotEmpty() && store.composer.text != before.text) focus.requestFocus()
    }
    var crisisTop by remember { mutableIntStateOf(0) }
    FollowsTheTail(scroll, store) { crisisTop }

    fun rememberStatement(statement: String) {
        scope.launch {
            rememberNote = RememberNote(isKept = container.coachAboutMeStore.remember(statement) != null)
            delay(2000)
            rememberNote = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(bottom = insets.calculateBottomPadding())) {
            Column(
                Modifier.weight(1f).coachTranscriptFade().verticalScroll(scroll).scrollDismissesKeyboard()
                    .padding(top = insets.calculateTopPadding()).padding(horizontal = HLSpace.lg, vertical = HLSpace.md),
                Arrangement.spacedBy(HLSpace.md),
            ) {
                if (store.chat.isEmpty()) {
                    emptyHeader()
                    CoachAIGeneratedNote()
                }
                for (entry in store.chat) key(entry.id) { Turn(store, entry, ::rememberStatement) }
                val suggestion = store.pendingSuggestion
                if (suggestion != null) {
                    CoachSuggestionCard(suggestion) { action -> Task { store.actOnSuggestion(action) } }
                } else if (store.lastSuggestionAction == CoachServerService.SuggestionAction.accept) {
                    QuietNote(localizedString("coach.reminderSuggestion.accepted"), "checkmark.circle")
                }
                store.crisisNotice?.let { Box(Modifier.onGloballyPositioned { card -> crisisTop = card.positionInParent().y.toDouble().rounded().toInt() }) { CoachCrisisCard(it) } }
                if (store.isResponding) CoachTypingBubble()
                store.live.statusLine?.let { CoachLiveStatusLine(it) }
            }
            CoachInputRow(store.composer.text, { store.composer = store.composer.typing(it) }, focus, isResponding = store.isResponding) {
                val said = store.composer.text.trimmingWhitespacesAndNewlines()
                if (said.isNotEmpty() && !store.isResponding) {
                    store.composer = store.composer.typing("")
                    Task { store.send(said) }
                }
            }
        }
        RememberToast(rememberNote, Modifier.align(Alignment.BottomCenter).padding(bottom = insets.calculateBottomPadding() + HLSpace.xxxl))
    }
}

private data class RememberNote(val isKept: Boolean, val id: UUID = UUID.randomUUID())

/**
 * Every change of the conversation brings its foot into view: a turn, a word
 * that arrives, a card below the answer. The card for an emergency shows its
 * head instead: at a large text size its foot is the last of the addresses, and
 * the number to call was gone above it.
 */
@Composable
private fun FollowsTheTail(scroll: ScrollState, store: CoachConversationStore, crisisTop: () -> Int) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    LaunchedEffect(store, scroll) {
        snapshotFlow { listOf(store.chat, store.isResponding, store.live.settledRevision, store.crisisNotice, store.pendingSuggestion) }.drop(1).collectLatest {
            // What is new has to be measured first.
            repeat(2) { withFrameNanos {} }
            val target = if (store.crisisNotice != null) minOf(crisisTop(), scroll.maxValue) else scroll.maxValue
            if (reduceMotion) scroll.scrollTo(target) else scroll.animateScrollTo(target, tween(200, easing = EaseOut))
        }
    }
}

/** One turn. The person's own words offer "remember this" on a long press; an answer has its sources and how it came about below it. */
@Composable
private fun Turn(store: CoachConversationStore, entry: CoachChatEntry, onRemember: (String) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
    val isUser = entry.role == CoachChatRole.user
    val remember = localizedString("coach.remember.action")
    ContextMenu({ if (isUser) Button(remember, "brain.head.profile") { onRemember(entry.content) } }, isEnabled = isUser && entry.content.isNotBlank()) {
        CoachMessageBubble(entry, isUser, isArriving = !isUser && store.isResponding && entry.id == store.chat.last().id)
    }
    if (!isUser) {
        CoachReplyActions(store, entry.id)
        CoachAnswerExtras(store, entry.id)
    }
}

@Composable
private fun CoachMessageBubble(entry: CoachChatEntry, isUser: Boolean, isArriving: Boolean) {
    val spoken = if (isUser) localizedString("You: ") + entry.content else localizedString("coach.bubble.prefix") + CoachProse.spoken(entry.content)
    CoachBubble(entry.content, isUser, Modifier.clearAndSetSemantics { contentDescription = spoken }, isArriving)
}

/** Three dots, one of them lit after the other. They stand still under reduced motion. */
@Composable
private fun CoachTypingBubble() {
    var phase by remember { mutableIntStateOf(0) }
    val reduceMotion = LocalAccessibilityReduceMotion.current
    LaunchedEffect(reduceMotion) {
        while (!reduceMotion) {
            delay(350)
            phase = (phase + 1) % 3
        }
    }
    val spoken = localizedString("coach.typing.label")
    Row(
        Modifier
            .clearAndSetSemantics {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Polite
            }
            .background(HLColor.surfaceCanonicalDracula, RoundedRectangle(HLRadius.md)).padding(horizontal = HLSpace.md, vertical = HLSpace.sm),
        Arrangement.spacedBy(HLSpace.xs),
    ) {
        repeat(3) { index -> Box(Modifier.size(6.dp).background(HLColor.aiHeroInk.opacity(if (!reduceMotion && phase == index) 0.9 else 0.35), Circle)) }
    }
}

/** The sources and the way to how the answer came about, in one row where both fit. */
@Composable
private fun CoachReplyActions(store: CoachConversationStore, entry: UUID) {
    var expanded by remember { mutableStateOf(false) }
    val provenance = store.provenanceByEntity[entry]?.takeIf(CoachProvenanceBody::hasContent)
    val hasTrail = store.live.hasTrail(entry)
    val canExpand = provenance != null || hasTrail
    val disclosure = @Composable {
        CoachAnswerDisclosureToggle(expanded) {
            expanded = !expanded
            val trail = store.live.trails[entry]
            if (expanded && hasTrail && (trail == null || trail == CoachLiveTrail.TrailState.Failed)) Task { store.loadTrail(`for` = entry) }
        }
    }
    Column(Modifier.padding(start = HLSpace.md), Arrangement.spacedBy(HLSpace.xs)) {
        ViewThatFits(
            forms = listOf(
                {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md, Alignment.Start), Alignment.CenterVertically) {
                        HLSourcesLink(MedicalSourceTopic.AiAssistant)
                        if (canExpand) disclosure()
                    }
                },
                {
                    Column(Modifier.fillMaxWidth()) {
                        HLSourcesLink(MedicalSourceTopic.AiAssistant)
                        if (canExpand) disclosure()
                    }
                },
            ),
        )
        AnimatedVisibility(expanded && canExpand, enter = fadeIn(), exit = fadeOut()) { CoachAnswerDetails(store, entry, provenance, showsTrail = hasTrail) }
    }
}

/** The coach proposes to measure something regularly. */
@Composable
private fun CoachSuggestionCard(suggestion: CoachServerService.CoachReminderSuggestion, answer: (CoachServerService.SuggestionAction) -> Unit) = HLCard(style = HLCardStyle.outline) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        Label(localizedString("coach.reminderSuggestion.title"), "bell.badge", font = Font.hlCaption, foregroundStyle = HLText.secondary)
        Text(localizedString(suggestion.label).takeIf { it != suggestion.label } ?: localizedString("coach.reminderSuggestion.generic"), font = Font.hlBody, foregroundStyle = HLText.primary)
        HLButtonPair(
            primary = { HLButton(localizedString("coach.reminderSuggestion.accept")) { answer(CoachServerService.SuggestionAction.accept) } },
            secondary = {
                HLButton(localizedString("coach.reminderSuggestion.dismiss"), variant = HLButton.Variant.secondary) { answer(CoachServerService.SuggestionAction.dismiss) }
            },
        )
        HLLinkButton(localizedString("coach.reminderSuggestion.stop")) { answer(CoachServerService.SuggestionAction.stop) }
    }
}

/** A line below a turn that says what was done. */
@Composable
internal fun QuietNote(text: String, icon: String) =
    Label(text, icon, Modifier.padding(horizontal = HLSpace.md), Font.hlCaption, HLText.secondary)

@Composable
private fun RememberToast(note: RememberNote?, modifier: Modifier) {
    var last by remember { mutableStateOf(note) }
    if (note != null) last = note
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val beat = tween<Float>(if (reduceMotion) 0 else 200, easing = EaseOut)
    AnimatedVisibility(
        note != null, modifier,
        enter = if (reduceMotion) fadeIn(beat) else fadeIn(beat) + slideInVertically { it },
        exit = if (reduceMotion) fadeOut(beat) else fadeOut(beat) + slideOutVertically { it },
    ) {
        val isKept = last?.isKept == true
        val shape = RoundedRectangle(HLRadius.button)
        Label(
            localizedString(if (isKept) "coach.remember.confirmation" else "coach.remember.failed"), if (isKept) "checkmark.circle.fill" else "exclamationmark.triangle.fill",
            Modifier
                .padding(horizontal = HLSpace.lg)
                .background(HLColor.backgroundEleva, shape)
                .strokeBorder((if (isKept) HLColor.statusOK else HLColor.statusBad).opacity(0.25), 1.dp, shape)
                .padding(horizontal = HLSpace.md, vertical = HLSpace.sm)
                .readAloudWhenItAppears(),
            Font.hlFootnote, HLText.primary,
        )
    }
}

/** `AccessibilityNotification.Announcement`: it comes without being asked for, so a screen reader says it. */
internal fun Modifier.readAloudWhenItAppears(): Modifier = semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }

/** The bar of the sheet, which a page draws under. */
@Composable
internal fun coachTopInset(): Dp = LocalSafeAreaInsets.current.calculateTopPadding()

// inlined: visibleEntries, isAssistant, canRemember, submit, offerSeed, rememberToast, accessibilityPrefix, dotOpacity, disclosure, loadTrailIfNeeded, cadenceLabel, CoachSuggestionAcceptedNote: the parts above
// inlined: markdownAttributed: CoachProse
// omitted: CoachGuardrailNotice, isShowingGuardrailNotice, canOfferExternalArm: the refusal of a model on the phone
// inlined: HLMaterialBackground: HLSheetScaffold draws the glass of its bar, and the field stands in HlBottomBar
