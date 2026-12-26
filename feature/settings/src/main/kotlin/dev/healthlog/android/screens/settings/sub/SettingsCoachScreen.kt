package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DismissedHint
import dev.healthlog.android.models.InsightsPrivacyMode
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.stores.AICoachSettingsStore
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task

/** Everything about the coach in one place: its switch, what it gets to see, and what it keeps. */
@Composable
fun SettingsCoachScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.overview.aiCoachSettingsStore
    // The store takes back what the server refuses. Without this the switch only moved twice.
    var writeError by remember { mutableStateOf<HLError?>(null) }
    val report = { stuck: Boolean, error: HLError? -> writeError = if (stuck) null else error }
    LaunchedEffect(store) { store.load() }
    val title = localizedString("Coach")
    HLNavigationPage(onBack, title = title, actions = HLTabHeaderActions(listOf(HLTabHeaderAction.info(info(container), "settings.coach.info")))) {
        HlErrorBannerOverlay(writeError) {
            HLPage {
                CoachCard(container, store, report)
                DataCard(store, report)
                HistoryCard(container)
            }
        }
    }
}

/** The switch of the coach and the suggestions. Neither stands here before its value arrived, so a guess of the device never goes up. */
@Composable
private fun CoachCard(container: AppContainer, store: AICoachSettingsStore, report: (Boolean, HLError?) -> Unit) {
    val disabled = store.coachDisabled
    val suggestions = store.reminderSuggestionsEnabled.takeIf { container.overview.offersCoach }
    if (disabled == null && suggestions == null) return
    HLCard(localizedString("Coach"), layout = HLCardLayout.rows) {
        if (disabled != null) {
            HLSettingsToggleRow(
                localizedString("settings.coach.enable.title"), localizedString("settings.coach.enable.description"), isOn = !disabled,
                { on -> Task { store.setCoachDisabled(!on); report(store.coachDisabled == !on, store.error) } },
                isBusy = store.isCoachWriteInFlight, isEnabled = !store.isCoachWriteInFlight, accessibilityID = "settings.coach.serverEnableToggle",
            )
        }
        if (suggestions != null) {
            HLSettingsToggleRow(
                localizedString("Cadence suggestions"), localizedString("settings.coach.cadenceSuggestions.description"), isOn = suggestions,
                { on -> Task { store.setReminderSuggestionsEnabled(on); report(store.reminderSuggestionsEnabled == on, store.error) } },
                isBusy = store.isReminderWriteInFlight, isEnabled = !store.isReminderWriteInFlight, accessibilityID = "settings.coach.cadenceSuggestionsToggle",
            )
        }
    }
}

@Composable
private fun DataCard(store: AICoachSettingsStore, report: (Boolean, HLError?) -> Unit) = HLCard(localizedString("settings.coach.group.data")) {
    val path = LocalNavigationPath.current
    Column(verticalArrangement = Arrangement.spacedBy(HLLayout.rowSpacing)) {
        HLSettingsActionRow(localizedString("coachContext.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.coach.aboutMeRow")) {
            path?.add(SettingsRoute.aboutMe)
        }
        HLSettingsToggleRow(
            localizedString("settings.coach.docsAutoAi.toggle"), localizedString("settings.coach.docsAutoAi.description"), isOn = store.documentsAutoAiRead,
            { on -> Task { store.setDocumentsAutoAiRead(on); report(store.documentsAutoAiRead == on, store.error) } },
            isBusy = store.isDocumentsWriteInFlight, isEnabled = store.didLoad && !store.isDocumentsWriteInFlight, accessibilityID = "settings.coach.docsAutoAiToggle",
        )
        CoachInsightsPrivacyRow(store, report)
        CoachWindowRow(store, report)
    }
}

/** Summaries only, or the single readings as well. */
@Composable
private fun CoachInsightsPrivacyRow(store: AICoachSettingsStore, report: (Boolean, HLError?) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
    HLFormPicker(
        localizedString("settings.coach.insightsPrivacy.pickerLabel"), store.insightsPrivacyMode,
        { mode -> Task { store.setInsightsPrivacyMode(mode); report(store.insightsPrivacyMode == mode, store.error) } },
        InsightsPrivacyMode.entries, Modifier.testTag("settings.coach.insightsPrivacyPicker"), enabled = store.didLoad && !store.isInsightsWriteInFlight,
    ) { localizedString(it.labelKey) }
    Text(localizedString("settings.coach.insightsPrivacy.description"), HLTextRole.rowSubtitle)
}

@Composable
private fun HistoryCard(container: AppContainer) = HLCard(localizedString("settings.coach.group.history"), layout = HLCardLayout.rows) {
    val path = LocalNavigationPath.current
    val hints = container.overview.dismissedHintsStore
    val request = DismissedHint(DismissedHint.Family.aiConsentRequest)
    if (hints.isDismissed(request)) {
        HLSettingsActionRow(
            localizedString("settings.coach.heroCard.restore"), HLSettingsActionRow.Presents.confirm, Modifier.testTag("settings.coach.restoreHeroRow"),
            icon = "arrow.uturn.backward.circle",
        ) { Task { hints.restore(request) } }
    }
    HLSettingsActionRow(localizedString("What the assistant knows"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.coach.memoryRow")) {
        path?.add(SettingsRoute.coachMemory)
    }
    HLSettingsActionRow(localizedString("Past conversations"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.coach.conversationsRow")) {
        path?.add(SettingsRoute.coachConversations)
    }
    HLDeleteButton(
        HLDeleteButton.Form.row,
        HLDeleteAction.confirmed(
            localizedString("Clear coach history?"),
            localizedString("This clears the transcript on this iPhone. Conversations kept on your server stay — delete them under “Past conversations”."),
        ) { container.overview.coachConversationStore.reset() },
        Modifier.testTag("settings.coach.clearHistoryRow"), title = localizedString("Clear history"),
    )
}

/** What the suggestions are, and where a conversation is kept. */
@Composable
private fun info(container: AppContainer): HLInfoContent {
    val storage = HLInfoContent.Section(localizedString("settings.coach.info.storage.title"), listOf(localizedString("settings.coach.info.storage")))
    val cadence = HLInfoContent.Section(localizedString("Cadence suggestions"), listOf(localizedString("settings.coach.info.cadence")))
    return HLInfoContent(localizedString("Coach"), "settings.coach.info.sheet", sections = if (container.overview.offersCoach) listOf(cadence, storage) else listOf(storage))
}

// inlined: aboutMeRow, memoryRow, conversationsRow, heroVisibilityRow, cadenceSuggestionsRow, serverCoachToggleRow, serverToggleStore, cadenceStore, CoachDocumentsAutoAIRow, reportWrite, consentRequestDismissed: the cards
// inlined: ProgressView, HLAdaptiveStack, HLRowTitle: HLFormPicker
// omitted: miniCoachEnabled, miniCoachBinding, presentMiniCoachOnboarding, MiniCoachOnboardingSheet, isOnDeviceMode, coachToggleRow, killSwitchText, settings.coach.killswitch, settings.coach.enableToggle: no assistant answers on the phone itself
// omitted: coachHeroDismissed: nothing sets it any more, not on iOS either
// omitted: sheet, hlSheetPresentation, HLLayout.rowSpacing 1 of 2, role factLabel 0 of 1: the switch of the model on the phone
// inlined: SettingsAboutMeScreen, CoachMemoryScreen, CoachConversationsScreen: SettingsRoute, the rows push
// inlined: HLSpace.md 0 of 1: HLFormPicker
