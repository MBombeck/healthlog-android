package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.SymptomDefinition
import dev.healthlog.android.models.SymptomDefinitionCreate
import dev.healthlog.android.models.canManageSymptoms
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.repositories.SymptomEventsRepository
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.SymptomDefinitionsStore
import dev.healthlog.android.util.Task
import kotlinx.coroutines.CancellationException

/** "Note a symptom" from outside of an episode: the same page, without one it was opened from. */
@Composable
fun SymptomQuickEntryPage(container: AppContainer, onBack: () -> Unit) {
    var state by rememberPageStore("symptoms.quick") { mutableStateOf<SymptomQuickEntryState>(SymptomQuickEntryState.Loading) }

    suspend fun load() {
        try {
            val definitions = SymptomEventsRepository(api = container.api).definitions()
            // The episodes only offer a link; without them the page works too.
            container.illnessStore.load()
            state = SymptomQuickEntryState.loaded(definitions = definitions, episodes = container.illnessStore.linkableEpisodes)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            state = SymptomQuickEntryState.after(error, offReason = container.moduleGate.offReason(ModuleKey.illness)) ?: state
        }
    }

    var showAddSymptom by remember { mutableStateOf(false) }
    // The one added from the empty page, picked when the form opens.
    var created by rememberSaveable { mutableStateOf<String?>(null) }

    // Also runs on the way back from another tab. A form that stands there half filled is not asked for again.
    LaunchedEffect(Unit) { if (state !is SymptomQuickEntryState.Ready) load() }
    when (val now = state) {
        is SymptomQuickEntryState.Ready -> SymptomEventSheet(
            mode = SymptomEventSheet.Mode.Create(now.definitions), episode = null, episodes = now.episodes,
            repository = SymptomEventsRepository(api = container.api, outbox = container.outbox), onBack = onBack, onDone = {}, picked = created,
        )
        else -> HLNavigationPage(onBack, title = localizedString("symptoms.add")) {
            HLPage { Status(now, onAdd = { showAddSymptom = true }.takeIf { container.canManageSymptoms }) { load() } }
        }
    }
    Sheet(
        showAddSymptom,
        onDismiss = {
            showAddSymptom = false
            if (created != null) Task { load() }
        },
    ) {
        SymptomDefinitionSheet(definition = null) { label, icon ->
            try {
                created = SymptomEventsRepository(api = container.api).createDefinition(SymptomDefinitionCreate(label = label, icon = icon)).id
                null
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                SymptomDefinitionsStore.sentence(error)
            }
        }
    }
}

/** Whether the person may change the list of symptoms of the record on screen. */
private val AppContainer.canManageSymptoms: Boolean
    get() = (authStore.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess?.canManageSymptoms == true

@Composable
private fun Status(state: SymptomQuickEntryState, onAdd: (() -> Unit)?, retry: suspend () -> Unit) {
    if (state is SymptomQuickEntryState.Disabled) {
        FeatureDisabledCard(Modifier.testTag("symptoms.quick.disabled"), variant = FeatureDisabledCard.Variant.inline, reason = state.reason)
        return
    }
    HLStateContainer(
        state.loadPhase(retry = retry),
        skeleton = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { HLInlineProgress() } },
        empty = {
            HLEmptyState(
                "heart.text.square", localizedString("symptoms.quick.none.title"), Modifier.testTag("symptoms.quick.none"),
                message = localizedString("symptoms.quick.none.message"),
                actions = onAdd?.let { add ->
                    {
                        HLButton(
                            localizedString("symptoms.manage.new"), Modifier.testTag("symptoms.quick.none.add"), systemImage = "plus",
                            variant = HLButton.Variant.secondary, action = add,
                        )
                    }
                },
            )
        },
    ) {}
}

/** What the page shows. */
sealed interface SymptomQuickEntryState {
    data object Loading : SymptomQuickEntryState
    data class Ready(val definitions: List<SymptomDefinition>, val episodes: List<IllnessEpisodeDTO>) : SymptomQuickEntryState

    /** There is no symptom to note yet. The first one is added from the page. */
    data object NoSymptoms : SymptomQuickEntryState
    data class Disabled(val reason: String?) : SymptomQuickEntryState
    data object Failed : SymptomQuickEntryState

    fun loadPhase(retry: suspend () -> Unit): HLLoadPhase = when (this) {
        Loading -> HLLoadPhase.Loading
        NoSymptoms -> HLLoadPhase.Empty
        Failed -> HLLoadPhase.Error(retry)
        is Ready, is Disabled -> HLLoadPhase.Loaded
    }

    companion object {
        fun loaded(definitions: List<SymptomDefinition>, episodes: List<IllnessEpisodeDTO>): SymptomQuickEntryState {
            val active = definitions.filter { it.isActive }
            return if (active.isEmpty()) NoSymptoms else Ready(active, episodes)
        }

        /** Null keeps what is there. A refusal reads as on the page of an episode. */
        fun after(error: Exception, offReason: String?): SymptomQuickEntryState? = when (val state = EpisodeSymptomsModel.stateAfter(error, offReason = offReason)) {
            null -> null
            is EpisodeSymptomsModel.State.Disabled -> Disabled(state.reason)
            else -> Failed
        }

        /** The module is on, and the server files a symptom under an episode. */
        fun isOffered(illnessEnabled: Boolean, serverVersion: String?): Boolean = illnessEnabled && EpisodeSymptomsSection.isAvailable(serverVersion)
    }
}
