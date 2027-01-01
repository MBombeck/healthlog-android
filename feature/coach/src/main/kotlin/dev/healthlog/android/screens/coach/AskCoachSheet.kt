package dev.healthlog.android.screens.coach

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardStyle
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLIconButtonStyle
import dev.healthlog.android.designsystem.HLIconMenuButton
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.HlZoomTransition
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.strokeBorder
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.AIUnavailableReason
import dev.healthlog.android.screens.settings.sub.CoachConversationsScreen
import dev.healthlog.android.services.ai.CoachComposer
import dev.healthlog.android.services.ai.CoachConversationStore
import dev.healthlog.android.services.ai.serverFallbackNeedsConsent
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.Task

/**
 * The conversation with the coach over whatever page is open. [launch] brings
 * what the page asked: a question for the field and what the first answer is
 * about. Without a consent it asks for one, without a provider it says so.
 */
@Composable
fun AskCoachSheet(container: AppContainer, launch: CoachLaunch, openAssistantSettings: () -> Unit) {
    HlZoomTransition(HLTabHeaderAction.Role.coach)
    val store = container.overview.coachConversationStore
    var asks by remember { mutableStateOf<CoachConsentStep?>(null) }
    LaunchedEffect(store) { store.hydrate() }
    LaunchedEffect(launch.id) {
        store.launchScope = launch.scope
        // Whoever opens the coach has seen what it wanted.
        container.overview.coachNudgeStore.markSeenOptimistically()
    }
    // An answer nobody waits for any more is not worth the health data it goes out with.
    DisposableEffect(store) {
        onDispose {
            store.cancelInFlightTurn()
            store.composer = CoachComposer()
        }
    }
    HLSheetScaffold(localizedString("Ask the coach"), trailing = { OverflowMenu(container, store) }) {
        val refusal = AskCoachSheet.coachEntryRefusal(container.aiCapabilityGate)
        when {
            // Somebody decided that there is no coach here: say who, offer nothing to send.
            refusal != null -> UnavailableSurface(localizedString("Coach unavailable"), AskCoachSheet.coachRefusalCopy(refusal))
            store.serverFallbackNeedsConsent || AskCoachSheet.waitsForSetup(container.aiCapabilityGate) -> {
                val hasProvider = container.aiProviderStore.config?.isServerAIAvailable == true && container.aiCapabilityGate.state(AICapabilityKey.coach).reason != AIUnavailableReason.noProvider
                CoachSourceChoiceView(hasProvider) { asks = if (hasProvider) CoachConsentStep.consent else CoachConsentStep.provider }
            }
            else -> ConversationSurface(container, store, launch)
        }
    }
    val dismiss = LocalDismiss.current
    // Over this sheet and not from the shell, which cannot reach over it.
    Sheet(asks, { asks = null }) { step ->
        when (step) {
            CoachConsentStep.consent -> CoachConsentSheet(container, onDone = { asks = null }, onNeedsProvider = { asks = CoachConsentStep.provider })
            CoachConsentStep.provider -> CoachProviderNeededSheet {
                asks = null
                dismiss()
                openAssistantSettings()
            }
        }
    }
}

object AskCoachSheet

internal enum class CoachConsentStep { consent, provider }

@Composable
private fun OverflowMenu(container: AppContainer, store: CoachConversationStore) {
    val stack = LocalHlSheetStack.current
    val again = localizedString("New conversation")
    val past = localizedString("coach.toolbar.pastConversations")
    HLIconMenuButton(
        "ellipsis", localizedString("Coach options"),
        {
            Button(again, "arrow.counterclockwise") { Task { store.reset() } }
            Button(past, "clock.arrow.circlepath") {
                stack?.push(past) { CompositionLocalProvider(LocalDismiss provides stack::pop) { CoachConversationsScreen(container) } }
            }
        },
        style = HLIconButtonStyle.bar,
    )
}

@Composable
private fun ConversationSurface(container: AppContainer, store: CoachConversationStore, launch: CoachLaunch) = Box {
    CoachTranscriptView(container, store, launch) { EmptyStateHeader(store) }
    store.lastError?.let { ErrorBanner(AskCoachSheet.errorCopy(it, container.aiCapabilityGate)) }
}

/** The welcome and three questions to begin with. It scrolls with the conversation, so the field stays above the keyboard at every text size. */
@Composable
private fun EmptyStateHeader(store: CoachConversationStore) = Column(Modifier.padding(top = HLSpace.sm, bottom = HLSpace.xs), Arrangement.spacedBy(HLSpace.xl)) {
    WelcomeLockup()
    HlContainerGap(HLSpace.sm) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLSectionHeader(localizedString("Suggestions"))
            for (suggestion in AskCoachSuggestion.defaults) {
                val text = localizedString(suggestion.text)
                AskCoachSuggestionChip(text, suggestion.icon) { Task { store.send(text) } }
            }
        }
    }
}

@Composable
internal fun WelcomeLockup() =
    HLEmptyState("sparkles", localizedString("Hi! What would you like to know today?"), Modifier.semantics(mergeDescendants = true) {})

/** Why the last answer did not come, over the conversation. */
@Composable
private fun ErrorBanner(message: String) {
    val shape = RoundedRectangle(HLRadius.button)
    Row(
        Modifier
            .padding(start = HLSpace.lg, top = coachTopInset() + HLSpace.sm, end = HLSpace.lg)
            .background(HLColor.backgroundEleva, shape)
            .strokeBorder(HLColor.statusBad.opacity(0.25), 1.dp, shape)
            .padding(horizontal = HLSpace.md, vertical = HLSpace.sm)
            .readAloudWhenItAppears(),
        Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically,
    ) {
        Image("exclamationmark.triangle.fill", font = Font.hlIcon(HLIconSize.sm), foregroundStyle = HLColor.statusBad)
        Text(message, Modifier.weight(1f, fill = false), Font.hlFootnote, HLText.primary)
    }
}

/** There is no coach here, and why. */
@Composable
private fun UnavailableSurface(title: String, message: String) = HLPage {
    WelcomeLockup()
    HLCard(title, Modifier.fillMaxWidth(), style = HLCardStyle.outline) { Text(message, font = Font.hlSubhead, foregroundStyle = HLText.secondary) }
}

/** A question to begin with. [text] is its key in the catalogue. */
internal class AskCoachSuggestion(val text: String, val icon: String) {
    companion object {
        val defaults = listOf(
            AskCoachSuggestion("What does my blood pressure mean?", "waveform.path.ecg"),
            AskCoachSuggestion("How is my sleep?", "moon.zzz.fill"),
            AskCoachSuggestion("Am I active enough today?", "figure.walk"),
        )
    }
}

// inlined: metricSeed, moodSeed: the pages that ask
// inlined: content, chatView, suggestionChipsSection, emptyStateHeader, welcomeLockupReadOnly, isTranscriptEmpty, dismissCoachSheet, overflowMenu, showPastConversations, showCoachConsentSheet, showCoachProviderNeeded: the parts above
// omitted: besideName, closeBeside, besideMenu, HLBesideMenu, standsInColumn, stillShows: a column beside the page, on an iPad only
// omitted: prewarm, seedIntendedArm, privateNote, showsOnDevicePrivacyNote, onDeviceUnavailableSurface, coach_noassistant_title: no assistant answers on the phone itself
// omitted: shouldUseBYO: a key of one's own, see CoachConversationStore
// omitted: previewFallback: there is a container
// omitted: lineLimit 2 on the error: at large text sizes the reason was cut off
// inlined: hlPageActions, t_past_conversations_93b8: OverflowMenu, whose row and page have the same words
// inlined: sheet 1 of 3: the past conversations are a page of the same sheet
// inlined: HLMaterialBackground, font hlHeadline 0 of 1, HLSpace.xl 1 of 2, HLSpace.lg 2 of 3, HLSpace.md 1 of 2: HLPage, HLCard and HlBottomBar
// inlined: appRouter: openAssistantSettings, the shell goes there
// omitted: ai_ondeviceretired_note, t_answered_privately_on_your_iphone_your_d_203d, t_coach_requires_apple_intelligence_232a: no assistant answers on the phone itself
// inlined: t_what_does_my_trend_tell_me_a9b8, t_what_does_my_mood_pattern_tell_me_043f: the pages that ask
