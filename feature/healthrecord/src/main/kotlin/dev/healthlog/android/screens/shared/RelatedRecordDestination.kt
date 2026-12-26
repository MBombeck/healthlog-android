package dev.healthlog.android.screens.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.VaccinationPermissions
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.screens.HealthRecordRoutes
import dev.healthlog.android.screens.illness.IllnessEpisodeDetailScreen
import dev.healthlog.android.screens.vaccinations.VaccinationDetailScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.stores.labsStore
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/** What a link to a record has come to. */
sealed interface RelatedRecordPhase {
    /** There is a page for it. */
    val isFound: Boolean get() = this !is Disabled && this != Loading && this != NotFound && this != Failed

    data object Loading : RelatedRecordPhase
    data class Episode(val episode: IllnessEpisodeDTO) : RelatedRecordPhase
    data class Lab(val reading: LabResultDTO) : RelatedRecordPhase
    data class Document(val document: InboundDocument) : RelatedRecordPhase

    /** Their pages read them. */
    data class Visit(val id: String) : RelatedRecordPhase
    data class Vaccination(val id: String) : RelatedRecordPhase
    data class Disabled(val reason: String?) : RelatedRecordPhase
    data object NotFound : RelatedRecordPhase
    data object Failed : RelatedRecordPhase

    companion object {
        /** A refusal is explained with the server's reason, and what is gone is said to be gone. */
        fun after(error: Exception, kind: RelatedLink.Kind, offReason: (ModuleKey) -> String?): RelatedRecordPhase = when {
            error is HLError.ModuleDisabled -> Disabled(kind.moduleKey?.let(offReason))
            error is HLError.Server && error.status == 403 -> Disabled(kind.moduleKey?.let(offReason))
            error is HLError.Server && error.status == 404 -> NotFound
            else -> Failed
        }
    }
}

val RelatedLink.Kind.moduleKey: ModuleKey?
    get() = when (this) {
        RelatedLink.Kind.labResult -> ModuleKey.labs
        RelatedLink.Kind.document -> ModuleKey.inboundDocuments
        RelatedLink.Kind.conditionEpisode -> ModuleKey.illness
        RelatedLink.Kind.medication -> ModuleKey.medications
        RelatedLink.Kind.vaccination -> ModuleKey.vaccinations
        RelatedLink.Kind.encounter -> null
    }

/** Finds the record in what is loaded, else on the server. */
object RelatedRecordResolver {
    suspend fun resolve(link: RelatedLink, `in`: AppContainer): RelatedRecordPhase = when (link.kind) {
        RelatedLink.Kind.conditionEpisode ->
            RelatedRecordPhase.Episode(`in`.illnessStore.episodes.firstOrNull { it.id == link.recordID } ?: `in`.illnessRepo.episode(link.recordID))
        RelatedLink.Kind.labResult ->
            RelatedRecordPhase.Lab(`in`.labsStore.labs.firstOrNull { it.id == link.recordID } ?: LabResultDTO(`in`.labsStore.fetchDetail(link.recordID)))
        RelatedLink.Kind.document ->
            RelatedRecordPhase.Document(`in`.documentsStore.documents.firstOrNull { it.id == link.recordID } ?: `in`.documentsStore.detail(link.recordID).document)
        RelatedLink.Kind.encounter -> RelatedRecordPhase.Visit(link.recordID)
        RelatedLink.Kind.vaccination -> RelatedRecordPhase.Vaccination(link.recordID)
        // Its page is opened by the id and reads it.
        RelatedLink.Kind.medication -> RelatedRecordPhase.NotFound
    }
}

/** The record behind a row of "related". The link has no more than its id, so it is read first. */
@Composable
fun RelatedRecordDestination(
    link: RelatedLink,
    container: AppContainer,
    routes: HealthRecordRoutes,
    openRelated: (RelatedLink) -> (() -> Unit)?,
    onBack: () -> Unit,
) {
    // Both stay while another page lies over this one: an episode that was found is not looked for again, which without a network would lose it.
    var phase by rememberPageStore("related.phase") { mutableStateOf<RelatedRecordPhase>(RelatedRecordPhase.Loading) }
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        if (phase.isFound) return@LaunchedEffect
        if (attempt > 0) phase = RelatedRecordPhase.Loading
        phase = try {
            RelatedRecordResolver.resolve(link, `in` = container)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            RelatedRecordPhase.after(error, link.kind) { container.moduleGate.offReason(it) }
        }
    }
    val current = phase
    when (current) {
        is RelatedRecordPhase.Episode -> return IllnessEpisodeDetailScreen(container, container.illnessStore, current.episode, routes, onBack)
        is RelatedRecordPhase.Lab -> return routes.labResult(current.reading, openRelated, onBack)
        is RelatedRecordPhase.Document -> return routes.document(current.document, openRelated, onBack)
        is RelatedRecordPhase.Visit -> return routes.visit(current.id, openRelated, onBack)
        is RelatedRecordPhase.Vaccination -> return VaccinationDetailScreen(container.vaccinationsStore, container.practitionersStore, current.id, VaccinationPermissions.owner, onBack)
        else -> Unit
    }
    HLNavigationPage(onBack, title = link.label) {
        HLPage {
            when (current) {
                is RelatedRecordPhase.Disabled -> FeatureDisabledCard(variant = FeatureDisabledCard.Variant.hero, reason = current.reason)
                RelatedRecordPhase.NotFound -> HlStateFreeArea {
                    HLEmptyState("questionmark.folder", localizedString("related.open.notFound.title"), Modifier.testTag("related.open.notFound"))
                }
                RelatedRecordPhase.Failed -> HlStateFreeArea {
                    HLEmptyState("exclamationmark.triangle", localizedString("related.open.failed.title"), Modifier.testTag("related.open.failed")) {
                        HLButton(HLControlWord.retry.text, Modifier.testTag("related.open.retry"), variant = HLButton.Variant.secondary) { attempt += 1 }
                    }
                }
                else -> HlStateFreeArea { ProgressView() }
            }
        }
    }
}
// inlined: LabResultDetailScreen, DocumentDetailScreen, VisitDetailScreen: HealthRecordRoutes, their pages stand in another module
// inlined: medication, MedicationDetailScreen: HealthRecordRoutes opens its page by the id, and that page reads it
// omitted: HLSpace.lg 0 of 1: the page has a margin of its own
