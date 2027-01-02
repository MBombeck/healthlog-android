package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Alert
import dev.healthlog.android.designsystem.AlertButton
import dev.healthlog.android.designsystem.ButtonRole
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.isProvisionalEntityID
import dev.healthlog.android.screens.HealthRecordRoutes
import dev.healthlog.android.screens.shared.RelatedRecordsLoadedSection
import dev.healthlog.android.screens.shared.RelatedRecordsModel
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.IllnessDayLogTimelineState
import dev.healthlog.android.stores.IllnessStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/** The `@State` of [IllnessEpisodeDetailScreen]. It stays while a page lies over this one. */
class IllnessEpisodeDetailScreenState(episode: IllnessEpisodeDTO, private val store: IllnessStore) {
    var current by mutableStateOf(episode)
    var actionError: String? by mutableStateOf(null)
        private set

    /** The row of the list does not carry them, the read of the one episode does. */
    val related = RelatedRecordsModel()

    suspend fun resolve() {
        actionError = null
        val ok = store.resolveEpisode(current.id)
        val updated = store.selectedEpisode
        if (ok && updated != null) {
            current = updated
        } else if (store.lastErrorWasChronicNoResolve) {
            actionError = localized("illness.resolve.chronicError")
        } else {
            actionError = store.lastError ?: localized("illness.resolve.failed")
        }
    }
}

/** One episode: what it is, its note, a button for today, the days, the symptoms, what the server found, what is related. */
@Composable
fun IllnessEpisodeDetailScreen(container: AppContainer, store: IllnessStore, episode: IllnessEpisodeDTO, routes: HealthRecordRoutes, onBack: () -> Unit) {
    val state = rememberPageStore("illness.episode") { IllnessEpisodeDetailScreenState(episode, store) }
    val current = state.current
    val units = container.settingsStore.unitPreferences
    val dismiss = LocalDismiss.current
    var showEdit by rememberSaveable { mutableStateOf(false) }
    var showLogDay by rememberSaveable { mutableStateOf(false) }
    var showResolveConfirm by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { store.select(state.current) }
    LaunchedEffect(current.id) { if (!OutboxQueue.isProvisionalEntityID(current.id)) state.related.load { container.illnessRepo.episode(current.id).related?.items } }

    // The delete in the menu of the bar asks here.
    HlDeleteConfirmation {
        HLNavigationPage(
            onBack,
            title = current.label,
            actions = pageActions(
                current, edit = { showEdit = true }, resolve = { showResolveConfirm = true },
                delete = {
                    store.deleteEpisode(state.current, undoMessage = localized("illness.delete.undo"))
                    dismiss()
                },
            ),
        ) {
            HLPage {
                HeaderCard(current)
                current.note?.ifEmpty { null }?.let { NoteCard(it) }
                HLButton(
                    localizedString("illness.daylog.add"), Modifier.testTag("illness.detail.logDay"), systemImage = "square.and.pencil",
                    variant = HLButton.Variant.secondary,
                ) { showLogDay = true }
                // Without a logged day there is no heading over an empty line either.
                if (store.dayLogTimelineState != IllnessDayLogTimelineState.Empty) {
                    HLSectionHeader(localizedString("illness.daylog.timeline.title"), rank = HLSectionRank.area)
                    IllnessDayLogTimeline(store.dayLogTimelineState, units) { Task { store.loadDayLogs(episodeId = state.current.id) } }
                }
                EpisodeSymptomsSection(container, store, current) {
                    IllnessCorrelationSection(store.correlation, store.isLoadingCorrelation, units)
                    routes.episodeDocuments(current.id)
                    val path = LocalNavigationPath.current
                    RelatedRecordsLoadedSection(state.related) { link -> routes.openRelated(link, container, path) }
                }
                state.actionError?.let { HLFormErrorText(it) }
                HLSyncStatusFooter(screenLoading = store.isLoading)
            }
        }
    }

    Sheet(showEdit, { showEdit = false }) { EditEpisodeSheet(store, state.current, onSaved = { state.current = it }) }
    Sheet(showLogDay, { showLogDay = false }) { LogDaySheet(store, episodeId = state.current.id, units = units) }
    Alert(
        localizedString("illness.resolve.confirm.title"),
        showResolveConfirm,
        { showResolveConfirm = false },
        listOf(
            AlertButton(localizedString("illness.resolve.action")) { Task { state.resolve() } },
            AlertButton(HLControlWord.cancel.text, ButtonRole.cancel),
        ),
    )
}

@Composable
private fun pageActions(current: IllnessEpisodeDTO, edit: () -> Unit, resolve: () -> Unit, delete: suspend () -> Unit): HLTabHeaderActions {
    val editTitle = localizedString("illness.edit.action")
    val resolveTitle = localizedString("illness.resolve.action")
    val deleteEntry = rememberDeleteMenuEntry(HLDeleteAction.confirmed(title = localizedString("illness.delete.confirm.title"), perform = delete))
    return HLTabHeaderActions(
        HLTabHeaderAction.more(identifier = "illness.detail.menu") {
            Button(editTitle, systemImage = "pencil", action = edit)
            if (current.isActive && current.lifecycle.isResolvable) Button(resolveTitle, systemImage = "checkmark.circle", action = resolve)
            HLDeleteMenuItem(deleteEntry)
        },
    )
}

@Composable
private fun HeaderCard(current: IllnessEpisodeDTO) = HLCard {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        // At the accessibility sizes the badges stand below each other instead of one letter in a line.
        BadgeLayout {
            IllnessNeutralBadge(current.type.localizedLabel, icon = current.type.icon)
            IllnessNeutralBadge(current.lifecycle.localizedLabel, tone = HLBadge.Tone.info)
            if (!current.isActive) IllnessNeutralBadge(localizedString("illness.status.resolved"), icon = "checkmark")
        }
        FactLabel(localizedString("illness.detail.onsetAt", IllnessDateFormat.mediumDate(current.onsetAt)), "calendar")
        current.resolvedAt?.ifEmpty { null }?.let {
            FactLabel(localizedString("illness.detail.resolvedAt", IllnessDateFormat.mediumDate(it)), "checkmark.seal")
        }
    }
}

@Composable
private fun BadgeLayout(badges: @Composable () -> Unit) = if (LocalDynamicTypeSize.current.isAccessibilitySize) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) { badges() }
} else {
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) { badges() }
}

@Composable
private fun FactLabel(text: String, systemImage: String) =
    Label(text, systemImage, font = HLTextRole.factLabel.font, foregroundStyle = HLTextRole.factLabel.color)

@Composable
private fun NoteCard(note: String) = HLCard {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        HLCardLabel(localizedString("illness.detail.note"))
        Text(note, HLTextRole.prose)
    }
}

// omitted: listMenu: the menu of the list beside the page, on a window wide enough for two
// inlined: EpisodeDocumentsCard: HealthRecordRoutes.episodeDocuments, the card stands in another module
// inlined: hlSubpageTitle: the title of the page
