package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.HLAfter
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.DayDoseOffset
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomEvent
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.SymptomEventsRepository
import dev.healthlog.android.repositories.isProvisionalEntityID
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.IllnessStore
import dev.healthlog.android.stores.canManageSymptoms
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observed
import kotlinx.coroutines.CancellationException

object EpisodeSymptomsSection {
    /** An unknown server has none: the filter by episode would answer with everything. */
    fun isAvailable(serverVersion: String?): Boolean =
        serverVersion != null && ServerVersionInfo(serverVersion).isAtLeast(SymptomEventsRepository.minimumServerVersion)
}

/** The symptoms filed under an episode, and the way to note one more while it runs. */
@Composable
fun EpisodeSymptomsSection(container: AppContainer, store: IllnessStore, episode: IllnessEpisodeDTO, below: @Composable () -> Unit) {
    if (!EpisodeSymptomsSection.isAvailable(serverVersion = KnownServerVersion.observed.value)) return below()
    // Nothing can be filed under an episode the server does not know yet.
    if (OutboxQueue.isProvisionalEntityID(episode.id)) return below()
    val model = rememberPageStore("illness.symptoms") { EpisodeSymptomsModel() }
    LaunchedEffect(episode.id) {
        val repo = SymptomEventsRepository(api = container.api)
        model.load(
            events = { repo.events(episodeId = episode.id) },
            definitions = { repo.definitions() },
            offReason = { container.moduleGate.offReason(ModuleKey.illness) },
        )
    }
    val path = LocalNavigationPath.current
    val openEditor = { mode: SymptomEventSheet.Mode ->
        path?.add(
            PushedPage {
                SymptomEventSheet(
                    mode = mode, episode = episode, episodes = store.linkableEpisodes,
                    repository = SymptomEventsRepository(api = container.api, outbox = container.outbox),
                    canAddSymptoms = container.canManageSymptoms,
                ) { model.reload() }
            },
        )
        Unit
    }
    // Something to log, or the right to add the first symptom there.
    Content(model, episode, canLog = model.canLog || container.canManageSymptoms, openEditor)
    HLAfter(model.state != EpisodeSymptomsModel.State.Idle, below)
}

@Composable
private fun Content(model: EpisodeSymptomsModel, episode: IllnessEpisodeDTO, canLog: Boolean, openEditor: (SymptomEventSheet.Mode) -> Unit) {
    when (val state = model.state) {
        EpisodeSymptomsModel.State.Idle -> Unit
        is EpisodeSymptomsModel.State.Loaded ->
            if (EpisodeSymptomsModel.isVisible(rows = state.rows, episodeIsActive = episode.isActive, canLog = canLog)) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                    SymptomsCard(state.rows, openEditor)
                    if (episode.isActive && canLog) {
                        HLLinkButton(localizedString("symptoms.add"), Modifier.testTag("symptoms.add"), systemImage = "plus") {
                            openEditor(SymptomEventSheet.Mode.Create(model.activeDefinitions))
                        }
                    }
                }
            }
        is EpisodeSymptomsModel.State.Disabled ->
            FeatureDisabledCard(Modifier.testTag("symptoms.disabled"), variant = FeatureDisabledCard.Variant.inline, reason = state.reason)
        EpisodeSymptomsModel.State.Failed -> HLCard(localizedString("symptoms.episode.title")) {
            HLBlockFailure(message = localizedString("symptoms.loadFailed"), retryIdentifier = "symptoms.retry") { model.reload() }
        }
    }
}

@Composable
private fun SymptomsCard(rows: List<EpisodeSymptomsModel.Row>, openEditor: (SymptomEventSheet.Mode) -> Unit) = HLCard(
    localizedString("symptoms.episode.title"), Modifier.testTag("symptoms.section"), layout = if (rows.isEmpty()) HLCardLayout.free else HLCardLayout.rows,
) {
    if (rows.isEmpty()) HLEmptyNote(localizedString("symptoms.episode.empty"))
    val featureKeys = ServerFeatureKeys.observed.value
    for (row in rows) {
        key(row.id) {
            val offset = EpisodeSymptomsModel.doseOffset(of = row, featureKeys = featureKeys)
            val spoken = SymptomEventFormat.spokenLabel(row, doseOffset = offset)
            HlRowLink({ openEditor(SymptomEventSheet.Mode.Edit(row.event, label = row.label)) }, Modifier.testTag("symptoms.row.${row.event.id}")) {
                SymptomEventRow(row, Modifier.clearAndSetSemantics { contentDescription = spoken }, doseOffset = offset)
            }
        }
    }
}

/** The symptom, when, and how strong; below them how far it stood from the dose. */
@Composable
fun SymptomEventRow(row: EpisodeSymptomsModel.Row, modifier: Modifier = Modifier, doseOffset: DayDoseOffset? = null) =
    Column(modifier, Arrangement.spacedBy(HLSpace.xxs)) {
        HLRow(
            SymptomEventFormat.label(row.label), detail = SymptomEventFormat.time(row.event),
            value = localizedString("symptoms.intensity.pill %lld", row.event.intensity),
        )
        if (doseOffset != null) Text(DoseOffsetFormat.text(doseOffset), HLTextRole.rowStatus, Modifier.testTag("symptoms.row.doseOffset"))
    }

object SymptomEventFormat {
    /** As the person wrote it. One the server cannot open says so. */
    fun label(raw: String?): String = if (raw.isNullOrEmpty()) localized("symptoms.unreadableLabel") else raw

    fun time(event: SymptomEvent): String = IllnessDateFormat.mediumDateTime(event.occurredAt)

    /** The symptom, its intensity out of ten, when, and the distance to the dose. */
    fun spokenLabel(row: EpisodeSymptomsModel.Row, doseOffset: DayDoseOffset? = null): String {
        val base = localized("symptoms.row.a11y %@ %lld %@", label(row.label), row.event.intensity, time(row.event))
        return HLRowDetail.joined(listOf(base, doseOffset?.let { DoseOffsetFormat.text(it) })) ?: base
    }
}

/** What the section knows. */
class EpisodeSymptomsModel {
    /** [label] is null when the symptom is gone or cannot be opened. */
    data class Row(val event: SymptomEvent, val label: String?) {
        val id: String get() = event.id
    }

    sealed interface State {
        data object Idle : State
        data class Loaded(val rows: List<Row>) : State
        data class Disabled(val reason: String?) : State
        data object Failed : State
    }

    var state: State by mutableStateOf(State.Idle)
        private set

    /** The ones that can be noted, in the order of the server. */
    var activeDefinitions: List<SymptomDefinition> by mutableStateOf(emptyList())
        private set

    val canLog: Boolean get() = activeDefinitions.isNotEmpty()

    private var fetchEvents: (suspend () -> List<SymptomEvent>)? = null
    private var fetchDefinitions: (suspend () -> List<SymptomDefinition>)? = null
    private var offReason: (() -> String?)? = null

    suspend fun load(events: suspend () -> List<SymptomEvent>, definitions: suspend () -> List<SymptomDefinition>, offReason: () -> String? = { null }) {
        fetchEvents = events
        fetchDefinitions = definitions
        this.offReason = offReason
        reload()
    }

    suspend fun reload() {
        val fetchEvents = fetchEvents ?: return
        val fetchDefinitions = fetchDefinitions ?: return
        try {
            val events = fetchEvents()
            val definitions = fetchDefinitions()
            val labels = definitions.asReversed().associate { it.id to it.label }
            activeDefinitions = definitions.filter { it.isActive }
            state = State.Loaded(events.map { Row(it, labels[it.definitionId]) })
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            state = stateAfter(error, offReason = offReason?.invoke()) ?: state
        }
    }

    companion object {
        /** Straight from the server, and only from one that says it computes it. */
        fun doseOffset(of: Row, featureKeys: String?): DayDoseOffset? =
            if (ServerFeatureKeys.isOpen(ServerFeatureKey.dayDoseOffset, stored = featureKeys)) of.event.doseOffset else null

        /** Null keeps what is there. */
        fun stateAfter(error: Exception, offReason: String?): State? = when {
            error is HLError.Canceled -> null
            error is HLError.ModuleDisabled || error is HLError.Server && error.refuses(403) -> State.Disabled(offReason)
            else -> State.Failed
        }

        /** Something to show, or while the episode runs something to note. */
        fun isVisible(rows: List<Row>, episodeIsActive: Boolean, canLog: Boolean): Boolean = rows.isNotEmpty() || episodeIsActive && canLog
    }
}
