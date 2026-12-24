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
import dev.healthlog.android.designsystem.HLSettingsRow
import dev.healthlog.android.designsystem.HLStatusPill
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ConnectionHealth
import dev.healthlog.android.models.DawarichIntegrationPayload
import dev.healthlog.android.models.FitbitRetirement
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.WhoopStatus
import dev.healthlog.android.models.WithingsStatus
import dev.healthlog.android.repositories.IntegrationOverviewRepository
import dev.healthlog.android.screens.settings.ConnectionHealthPresentation
import dev.healthlog.android.screens.settings.FitbitRetirementNotice
import dev.healthlog.android.screens.settings.LoadOnReturn
import dev.healthlog.android.screens.settings.NightscoutIntegrationScreen
import dev.healthlog.android.screens.settings.OAuthIntegrationScreen
import dev.healthlog.android.screens.settings.SettingsRefresh
import dev.healthlog.android.screens.settings.WhoopIntegrationScreen
import dev.healthlog.android.screens.settings.WithingsIntegrationScreen
import dev.healthlog.android.screens.settings.follow
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.IntegrationOverviewModel
import dev.healthlog.android.stores.IntegrationRoute
import dev.healthlog.android.stores.OAuthIntegrationCore
import dev.healthlog.android.stores.SettingsIntegrationRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.onboardingIncludesHealthKitStep
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.observed
import dev.healthlog.android.util.tryOrNull

object IntegrationConnectedState {
    fun withings(status: WithingsStatus?): Boolean? = status?.connected

    /** A connection without an app behind it is none. */
    fun whoop(status: WhoopStatus?): Boolean? = status?.let { (it.configured ?: false) && it.connected }
}

/** Everything the account is connected to. A newer server hands out the whole list; before that each service is asked for itself. */
@Composable
fun SettingsIntegrationsScreen(container: AppContainer, onBack: () -> Unit) {
    val path = LocalNavigationPath.current
    val openURL = LocalUriHandler.current
    val model = rememberPageStore("integrations") { IntegrationOverviewModel() }
    val fitbit = container.fitbitIntegrationStore
    val overviewIsOpen = ServerFeatureKeys.isOpen(ServerFeatureKey.integrationsOverview, stored = ServerFeatureKeys.observed.value)
    var dawarich by remember { mutableStateOf<DawarichIntegrationPayload.Entry?>(null) }

    suspend fun loadServerStatuses() {
        model.load(container.api, isOpen = overviewIsOpen)
        fitbit.loadStatus()
        if (model.overview != null) return
        container.withingsIntegrationStore.loadStatus()
        container.whoopIntegrationStore.loadStatus()
        container.ouraIntegrationStore.loadStatus()
        container.polarIntegrationStore.loadStatus()
        container.stravaIntegrationStore.loadStatus()
        container.nightscoutIntegrationStore.loadStatus()
        dawarich = tryOrNull { IntegrationOverviewRepository(container.api).integrationEntry() } ?: dawarich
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
                    ServicesCard(container, dawarich) { path?.add(SettingsIntegrationRoute(it)) }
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

@Composable
private fun ServicesCard(container: AppContainer, dawarich: DawarichIntegrationPayload.Entry?, open: (IntegrationRoute) -> Unit) =
    HLCard(localizedString("settings.integrations.services")) {
        val withings = container.withingsIntegrationStore
        ServiceRow("Withings", "scalemass.fill", IntegrationRoute.withings, open) {
            ConnectedPill(IntegrationConnectedState.withings(withings.status), withings.status?.health, failed = withings.error != null)
        }
        val whoop = container.whoopIntegrationStore
        ServiceRow("WHOOP", "bolt.heart.fill", IntegrationRoute.whoop, open) {
            ConnectedPill(IntegrationConnectedState.whoop(whoop.status), whoop.status?.health, failed = whoop.error != null)
        }
        ServiceRow("Oura", "moon.fill", IntegrationRoute.oura, open) { ConnectedPill(container.ouraIntegrationStore) }
        ServiceRow("Polar", "stopwatch.fill", IntegrationRoute.polar, open) { ConnectedPill(container.polarIntegrationStore) }
        val fitbit = container.fitbitIntegrationStore
        if (fitbit.isOffered) {
            ServiceRow("Fitbit", "figure.walk", IntegrationRoute.fitbit, open) {
                if (fitbit.isRetired) {
                    HLStatusPill(HLStatusPill.State.Disconnected(localizedString("integration.fitbit.retired.pill")), form = HLBadge.Form.text)
                } else {
                    ConnectedPill(fitbit)
                }
            }
        }
        ServiceRow("Strava", "figure.outdoor.cycle", IntegrationRoute.strava, open) { ConnectedPill(container.stravaIntegrationStore) }
        val nightscout = container.nightscoutIntegrationStore
        ServiceRow("Nightscout", "drop.circle.fill", IntegrationRoute.nightscout, open) {
            ConnectedPill(nightscout.isConnected, nightscout.status?.health, failed = nightscout.error != null)
        }
        if (dawarich != null) {
            HLSettingsRow(
                "location.circle.fill", "Dawarich", Modifier.testTag("settings.integrations.dawarichRow"),
                subtitle = if (dawarich.connected) null else localizedString("integration.dawarich.webOnly"),
                trailing = { ConnectedPill(dawarich.connected, dawarich.health) },
            )
        }
    }

@Composable
private fun ServiceRow(name: String, icon: String, route: IntegrationRoute, open: (IntegrationRoute) -> Unit, pill: @Composable () -> Unit) = HLSettingsActionRow(
    name, HLSettingsActionRow.Presents.push, Modifier.testTag("settings.integrations.${route.rawValue}Row"), icon = icon, trailing = pill,
) { open(route) }

@Composable
private fun ConnectedPill(store: OAuthIntegrationCore) = ConnectedPill(store.isConnected, store.status?.health, failed = store.error != null)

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
fun IntegrationRouteDestination(route: IntegrationRoute, container: AppContainer, onBack: () -> Unit) = when (route) {
    IntegrationRoute.withings -> WithingsIntegrationScreen(container, onBack)
    IntegrationRoute.whoop -> WhoopIntegrationScreen(container, onBack)
    IntegrationRoute.oura -> OAuthIntegrationScreen("Oura", container.ouraIntegrationStore, container, onBack)
    IntegrationRoute.polar -> OAuthIntegrationScreen("Polar", container.polarIntegrationStore, container, onBack)
    IntegrationRoute.fitbit -> OAuthIntegrationScreen("Fitbit", container.fitbitIntegrationStore, container, onBack)
    IntegrationRoute.strava -> OAuthIntegrationScreen("Strava", container.stravaIntegrationStore, container, onBack)
    IntegrationRoute.nightscout -> NightscoutIntegrationScreen(container, onBack)
}

// inlined: providerCards, servicesCard, fitbitRemovalCard, dawarichRow, withingsConnected, whoopConnected, featureKeys, overviewIsOpen: the parts above
// inlined: refresh, haptic, hlRefresh: SettingsRefresh
// inlined: appleHealthPill, appleHealthRow, HealthKitStatusPill, hkReadiness, deviceConnectsAppleHealth: AppleHealthCard above
// omitted: sheetAnswered, authorizationSheetAnswered, HealthKitAvailabilityPolicy, offersAuthorization, apple_health, t_apple_health_4f0e, t_apple_health_a2ea, health_padnotice_row: Health Connect says itself what it allows, and a phone without it has no row
