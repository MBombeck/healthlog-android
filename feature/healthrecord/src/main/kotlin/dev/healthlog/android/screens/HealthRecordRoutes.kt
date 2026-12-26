package dev.healthlog.android.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateList
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.VaccinationPermissions
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.screens.aboutme.AboutMeScreen
import dev.healthlog.android.screens.environment.EnvironmentScreen
import dev.healthlog.android.screens.illness.IllnessJournalScreen
import dev.healthlog.android.screens.lifecircumstances.LifeCircumstancesScreen
import dev.healthlog.android.screens.seizures.SeizureEventDetailScreen
import dev.healthlog.android.screens.seizures.SeizureEventRoute
import dev.healthlog.android.screens.seizures.SeizuresScreen
import dev.healthlog.android.screens.shared.RelatedRecordDestination
import dev.healthlog.android.screens.vaccinations.VaccinationsScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.MoreRoute

// Android only: where the record of a person leads into areas of other modules,
// and the pages it puts on the stack of the More tab.

/** A way out of the record. [leavesApp] while its area is only on the web. */
class HealthRecordDoor(val leavesApp: Boolean, val open: () -> Unit)

/** The app fills these in. */
class HealthRecordRoutes(
    /** The editor of the profile. */
    val editProfile: HealthRecordDoor,
    val injectionSites: HealthRecordDoor,
    // Three pages and a card of other modules.
    internal val labResult: @Composable (reading: LabResultDTO, openRelated: (RelatedLink) -> (() -> Unit)?, onBack: () -> Unit) -> Unit,
    internal val document: @Composable (document: InboundDocument, openRelated: (RelatedLink) -> (() -> Unit)?, onBack: () -> Unit) -> Unit,
    internal val visit: @Composable (id: String, openRelated: (RelatedLink) -> (() -> Unit)?, onBack: () -> Unit) -> Unit,
    internal val episodeDocuments: @Composable (episodeId: String) -> Unit,
) {
    /** What a row under "related" does. */
    fun openRelated(link: RelatedLink, container: AppContainer, path: SnapshotStateList<Any>?): () -> Unit {
        if (link.kind == RelatedLink.Kind.medication) return { path?.add(MedicationDetailRoute(link.recordID)) }
        val onBack: () -> Unit = { path?.pop() }
        val openRelated = { next: RelatedLink -> openRelated(next, container, path) }
        return { path?.add(PushedPage { RelatedRecordDestination(link, container, this, openRelated, onBack) }) }
    }
}

/** The page behind a route for which [isHealthRecordRoute] says yes. */
@Composable
fun HealthRecordDestinations(route: Any, container: AppContainer, routes: HealthRecordRoutes, onBack: () -> Unit) {
    when (route) {
        MoreRoute.aboutMe -> AboutMeScreen(container, routes, onBack)
        MoreRoute.lifeCircumstances -> LifeCircumstancesScreen(container, onBack)
        MoreRoute.illness -> IllnessJournalScreen(container, routes, onBack)
        MoreRoute.seizures -> SeizuresScreen(container.seizuresStore, container.medicationsStore, onBack)
        MoreRoute.vaccinations -> {
            val path = LocalNavigationPath.current
            VaccinationsScreen(container, VaccinationPermissions.owner, openRelated = { routes.openRelated(it, container, path) }, onBack)
        }
        MoreRoute.environment -> EnvironmentScreen(container, onBack)
        is SeizureEventRoute -> SeizureEventDetailScreen(container.seizuresStore, eventID = route.id, onBack = onBack, day = route.day)
        else -> error("no page for $route")
    }
}

/** Whether [HealthRecordDestinations] has a page for [route]. */
fun isHealthRecordRoute(route: Any): Boolean = route is SeizureEventRoute || route in healthRecordRoutes

private val healthRecordRoutes: Set<Any> = setOf(
    MoreRoute.aboutMe, MoreRoute.lifeCircumstances, MoreRoute.illness, MoreRoute.seizures, MoreRoute.vaccinations, MoreRoute.environment,
)
