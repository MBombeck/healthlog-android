package dev.healthlog.android.screens.settings.sub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLObjectCard
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLStatusPill
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ConnectionHealth
import dev.healthlog.android.models.ConnectionProvider
import dev.healthlog.android.models.FitbitRetirement
import dev.healthlog.android.models.ListedConnections
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.WhoopStatus
import dev.healthlog.android.repositories.IntegrationOverviewRepository
import dev.healthlog.android.screens.settings.ConnectionHealthPresentation
import dev.healthlog.android.screens.settings.ConnectionPill
import dev.healthlog.android.screens.settings.ConnectionScreen
import dev.healthlog.android.screens.settings.FitbitRetirementNotice
import dev.healthlog.android.screens.settings.IntegrationOverviewPresentation
import dev.healthlog.android.screens.settings.LoadOnReturn
import dev.healthlog.android.screens.settings.SettingsRefresh
import dev.healthlog.android.screens.settings.WhoopIntegrationScreen
import dev.healthlog.android.screens.settings.follow
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.IntegrationOverviewModel
import dev.healthlog.android.stores.IntegrationRoute
import dev.healthlog.android.stores.SettingsIntegrationRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.onboardingIncludesHealthKitStep
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.observed
import dev.healthlog.android.util.tryOrNull

object IntegrationConnectedState {
    /** A connection without an app behind it is none. */
    fun whoop(status: WhoopStatus?): Boolean? = status?.let { (it.configured ?: false) && it.connected }
}

/** Everything the account is connected to. A newer server hands out the whole list; before that each service is asked for itself. */
@Composable
fun SettingsIntegrationsScreen(container: AppContainer, onBack: () -> Unit) {
    val path = LocalNavigationPath.current
    val openURL = LocalUriHandler.current
    val model = rememberPageStore("integrations") { IntegrationOverviewModel() }
    val connections = container.connectionStores
    val fitbit = connections[ConnectionProvider.fitbit]
    val overviewIsOpen = ServerFeatureKeys.isOpen(ServerFeatureKey.integrationsOverview, stored = ServerFeatureKeys.observed.value)
    /** For the sources an older server may not have. Null until read: their rows then stay away. */
    var listed by remember { mutableStateOf<ListedConnections?>(null) }

    suspend fun loadServerStatuses() {
        model.load(container.api, isOpen = overviewIsOpen)
        if (model.overview != null) {
            fitbit.loadStatus()
            return
        }
        container.whoopIntegrationStore.loadStatus()
        for (provider in alwaysThere) connections[provider].loadStatus()
        listed = tryOrNull { IntegrationOverviewRepository(container.api).listedConnections() } ?: listed
    }

    LoadOnReturn(overviewIsOpen) { loadServerStatuses() }
    HLNavigationPage(onBack, title = localizedString("Integrations")) {
        SettingsRefresh({ loadServerStatuses() }) {
            HLPage {
                val overview = model.overview
                if (overview != null) {
                    IntegrationOverviewList(overview, container.onboardingIncludesHealthKitStep) { it.follow(path, openURL, container.configuredServer) }
                } else if (!overviewIsOpen || model.hasSettled) {
                    container.healthSync?.takeIf { container.onboardingIncludesHealthKitStep }?.let { AppleHealthCard(it) { path?.add(SettingsRoute.appleHealthDetail) } }
                    ServicesCard(container, listed) { path?.add(SettingsIntegrationRoute(it)) }
                }
                if (container.healthSync != null && container.onboardingIncludesHealthKitStep) {
                    HLCard {
                        HLSettingsActionRow(
                            localizedString("devices.vendorApp.row.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.integrations.vendorMonitorRow"),
                            icon = "heart.text.square", subtitle = localizedString("devices.vendorApp.row.subtitle"),
                        ) { path?.add(SettingsRoute.vendorMonitor) }
                    }
                }
                if (fitbit.showsRemovalNotice) {
                    HLObjectCard(
                        "Fitbit", Modifier.testTag("settings.integrations.fitbitRemovalNotice"),
                        trailing = {
                            HLDismissButton(Modifier.testTag("integration.fitbit.removalNotice.dismiss")) { Task { fitbit.dismissRemovalNotice() } }
                        },
                    ) { FitbitRetirementNotice(FitbitRetirement.retiredByRefusal) }
                }
            }
        }
    }
}

/** On iOS the way to the page of Apple Health. */
@Composable
private fun AppleHealthCard(sync: HealthSync, open: () -> Unit) = HLCard {
    val progress by remember(sync) { sync.progress }.collectAsStateWithLifecycle(null)
    HLSettingsActionRow(
        AppleHealthIntegrationDetailScreen.name, HLSettingsActionRow.Presents.push, Modifier.testTag("settings.integrations.appleHealthRow"), icon = "heart.fill",
        subtitle = localizedString("Read and write access to vitals"), trailing = { ConnectedPill(AppleHealthIntegrationDetailScreen.isConnected(progress)) }, action = open,
    )
}

/** The sources every server with an app has. Google Health, Garmin and Dawarich have a row only where the server lists them. */
private val alwaysThere = listOf(
    ConnectionProvider.withings, ConnectionProvider.oura, ConnectionProvider.polar, ConnectionProvider.fitbit, ConnectionProvider.strava, ConnectionProvider.nightscout,
)

@Composable
private fun ServicesCard(container: AppContainer, listed: ListedConnections?, open: (IntegrationRoute) -> Unit) =
    HLCard(localizedString("settings.integrations.services")) {
        for (route in IntegrationRoute.entries) {
            val provider = route.provider
            if (provider != null) {
                ConnectionRow(provider, route, container, listed, open)
            } else {
                val whoop = container.whoopIntegrationStore
                ServiceRow("WHOOP", route, open) { ConnectedPill(IntegrationConnectedState.whoop(whoop.status), whoop.status?.health, failed = whoop.error != null) }
            }
        }
    }

/** An account that never had Fitbit is not offered the row. */
@Composable
private fun ConnectionRow(provider: ConnectionProvider, route: IntegrationRoute, container: AppContainer, listed: ListedConnections?, open: (IntegrationRoute) -> Unit) {
    val store = container.connectionStores[provider]
    if (provider in alwaysThere) {
        if (store.isOffered) ServiceRow(provider.displayName, route, open) { ConnectionPill(store, form = HLBadge.Form.text) }
    } else {
        listed?.entry(provider)?.let { entry -> ServiceRow(provider.displayName, route, open) { ConnectedPill(entry.connected, entry.health) } }
    }
}

@Composable
private fun ServiceRow(name: String, route: IntegrationRoute, open: (IntegrationRoute) -> Unit, pill: @Composable () -> Unit) = HLSettingsActionRow(
    name, HLSettingsActionRow.Presents.push, Modifier.testTag("settings.integrations.${route.source}Row"), icon = IntegrationOverviewPresentation.icon(route.source), trailing = pill,
) { open(route) }

/** The state of a connection as a word. Nothing where the question failed: "checking" would never end. */
@Composable
internal fun ConnectedPill(isConnected: Boolean?, health: ConnectionHealth? = null, failed: Boolean = false, form: HLBadge.Form = HLBadge.Form.text) {
    val state = when {
        isConnected == true && health != null -> ConnectionHealthPresentation(health).pill
        isConnected == true -> HLStatusPill.State.Connected(localizedString("Connected"))
        isConnected == false -> HLStatusPill.State.Disconnected(localizedString("Not connected"))
        failed -> return
        else -> HLStatusPill.State.Unknown(localizedString("Checking"))
    }
    HLStatusPill(state, form = form)
}

@Composable
fun IntegrationRouteDestination(route: IntegrationRoute, container: AppContainer, onBack: () -> Unit) {
    val provider = route.provider
    if (provider != null) ConnectionScreen(provider, container, onBack) else WhoopIntegrationScreen(container, onBack)
}

// inlined: providerCards, servicesCard, connectionRow, fitbitRemovalCard, whoopConnected, featureKeys, overviewIsOpen: the parts above
// inlined: refresh, haptic, hlRefresh: SettingsRefresh
// inlined: appleHealthPill, appleHealthRow, HealthKitStatusPill, hkReadiness, deviceConnectsAppleHealth: AppleHealthCard above
// omitted: sheetAnswered, authorizationSheetAnswered, HealthKitAvailabilityPolicy, offersAuthorization, apple_health, t_apple_health_4f0e, t_apple_health_a2ea, health_padnotice_row: Health Connect says itself what it allows, and a phone without it has no row
