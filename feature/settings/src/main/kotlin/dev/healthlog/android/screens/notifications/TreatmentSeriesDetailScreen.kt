package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.EncounterDTO
import dev.healthlog.android.models.TreatmentSeriesDTO
import dev.healthlog.android.models.TreatmentSeriesDraft
import dev.healthlog.android.models.displayName
import dev.healthlog.android.repositories.TreatmentSeriesRepository
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.screens.settings.SettingsRefresh
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.update
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.coroutines.CancellationException

object TreatmentSeriesDetailScreen {
    /** Only a session that did not take place needs a word. */
    fun statusLine(visit: EncounterDTO): String? = if (visit.status == "CANCELLED" || visit.status == "NO_SHOW") TreatmentSeriesWording.visitStatus(visit.status) else null
}

/** The `@State` of the page, and what it asks of the server. */
class TreatmentSeriesDetailState(private val id: String, private val repository: TreatmentSeriesRepository) {
    var series: TreatmentSeriesDTO? by mutableStateOf(null)
        internal set
    var phase: HLLoadPhase by mutableStateOf(HLLoadPhase.Loading)
        private set
    var actionError: String? by mutableStateOf(null)

    suspend fun load() {
        try {
            series = repository.series(id)
            phase = HLLoadPhase.Loaded
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (error is HLError.Server && error.refuses(404)) {
                series = null
                phase = HLLoadPhase.Empty
            } else if (series == null) {
                phase = HLLoadPhase.Error { load() }
            }
        }
    }

    suspend fun setEnded(ended: Boolean): Boolean = write("series.saveFailed") { series = repository.update(id, TreatmentSeriesDraft.endBody(ended)) }

    suspend fun delete(): Boolean = write("series.deleteFailed") { repository.delete(id) }

    private suspend fun write(failure: String, work: suspend () -> Unit): Boolean = try {
        work()
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        actionError = localized(failure)
        false
    }
}

/** One series: how far it is, who orders and gives it, and its sessions. */
@Composable
fun TreatmentSeriesDetailScreen(id: String, container: AppContainer, onChanged: () -> Unit, onBack: () -> Unit) {
    val state = rememberPageStore(id) { TreatmentSeriesDetailState(id, container.bodyData.treatmentSeriesRepo) }
    var editing: TreatmentSeriesDTO? by remember { mutableStateOf(null) }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(state, revision) { state.load() }
    HLNavigationPage(
        onBack,
        title = TreatmentSeriesWording.title(state.series?.title),
        actions = actions(state, edit = { editing = it }, onChanged = {
            revision += 1
            onChanged()
        }, onDeleted = {
            onChanged()
            onBack()
        }),
    ) {
        SettingsRefresh({ state.load() }) {
            HLPage {
                HLStateContainer(
                    state.phase,
                    skeleton = { HLSkeleton(HLSkeleton.Shape.rect, Modifier.fillMaxWidth(), height = 160.dp, cornerRadius = HLRadius.card) },
                    empty = { HLEmptyState("repeat", localizedString("series.gone"), Modifier.testTag("series.detail.gone")) },
                ) {
                    state.series?.let {
                        SummaryCard(it)
                        Sessions(it)
                    }
                }
            }
        }
    }
    Sheet(editing, {
        editing = null
        revision += 1
    }) { series ->
        TreatmentSeriesSheet(container.bodyData.treatmentSeriesRepo, editing = series, episodes = { container.illnessRepo.episodes() }) {
            state.series = it
            onChanged()
        }
    }
    HlAcknowledgeAlert(localizedString("Error"), state.actionError, { state.actionError = null }) { it }
}

@Composable
private fun actions(state: TreatmentSeriesDetailState, edit: (TreatmentSeriesDTO) -> Unit, onChanged: () -> Unit, onDeleted: () -> Unit): HLTabHeaderActions {
    val series = state.series ?: return HLTabHeaderActions.none
    val editWord = HLControlWord.edit.text
    val isOpen = series.endedOn == null
    val endWord = localizedString(if (isOpen) "series.end" else "series.reopen")
    val delete = rememberDeleteMenuEntry(
        HLDeleteAction.confirmed(localizedString("series.deleteTitle"), localizedString("series.deleteDescription")) { if (state.delete()) onDeleted() },
    )
    return HLTabHeaderActions(
        HLTabHeaderAction.more(identifier = "series.detail.menu") {
            Button(editWord, "pencil") { edit(series) }
            Button(endWord, if (isOpen) "checkmark.circle" else "arrow.uturn.backward.circle") { Task { if (state.setEnded(isOpen)) onChanged() } }
            HLDeleteMenuItem(delete)
        },
    )
}

@Composable
private fun SummaryCard(series: TreatmentSeriesDTO) = HLCard(modifier = Modifier.testTag("series.detail.summary")) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
            TreatmentSeriesProgress(series, Modifier.weight(1f))
            TreatmentSeriesStatusBadge(series.status)
        }
        TreatmentSeriesWording.summary(series)?.let { Text(it, HLTextRole.rowSubtitle) }
        HLFactGroup {
            fun count(value: Int) = HLValueFormat.number(value.toDouble(), fractionDigits = 0..0)
            series.sessions?.let { sessions ->
                HLFactRow(localizedString("visit.status.done"), count(sessions.done))
                HLFactRow(localizedString("visit.status.planned"), count(sessions.booked))
                HLFactRow(localizedString("visit.status.cancelled"), count(sessions.cancelled))
                sessions.remaining?.let { HLFactRow(localizedString("series.facts.remaining"), count(it)) }
            }
            series.prescriber?.displayName?.let { HLFactRow(localizedString("series.prescriber"), it) }
            val labels = series.conditions.mapNotNull { it.visibleLabel }
            if (labels.isNotEmpty()) HLFactRow(localizedString(if (labels.size == 1) "series.condition" else "Conditions"), LocaleFormats.current.list(labels, LocalLocale.current.platformLocale))
        }
        series.note?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }?.let { Text(it, HLTextRole.prose) }
    }
}

@Composable
private fun Sessions(series: TreatmentSeriesDTO) {
    if (series.visits.isEmpty()) return
    HLSectionHeader(localizedString("series.sessionsHeading"), rank = HLSectionRank.area)
    HLCard(modifier = Modifier.testTag("series.detail.sessions"), layout = HLCardLayout.rows) {
        for (visit in series.visits) {
            key(visit.id) {
                HLRow(
                    HLDateFormat.dateTime(visit.occurredAt), Modifier.testTag("series.detail.session.${visit.id}"),
                    detail = TreatmentSeriesDetailScreen.statusLine(visit), value = visit.series?.let { TreatmentSeriesWording.session(it) },
                )
            }
        }
    }
}

// omitted: Sheet, sheetContent, newSession, session, series.addSession: a session is a visit, and its form comes with the visits
// inlined: repository, content, summaryCard, sessions: in the page
// inlined: refresh, hlRefresh: SettingsRefresh
// omitted: HLLinkButton, HLRowButton, series.detail.addSession, series_addsession: a session is added and opened in the form of a visit, which comes with the visits
// inlined: hlDeleteConfirmation: rememberDeleteMenuEntry asks
// inlined: t_edit_464c: HLControlWord.edit
