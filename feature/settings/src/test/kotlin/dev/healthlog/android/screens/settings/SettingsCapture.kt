package dev.healthlog.android.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.IntegrationOverview
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.screens.personalsettings.EditProfileSheet
import dev.healthlog.android.screens.settings.sub.AppleHealthCards
import dev.healthlog.android.screens.settings.sub.AppleHealthIntegrationDetailScreen
import dev.healthlog.android.screens.settings.sub.HeroItemKindSelectionSheet
import dev.healthlog.android.screens.settings.sub.IntegrationOverviewList
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.services.HealthSyncProgress
import dev.healthlog.android.stores.IntegrationRoute
import dev.healthlog.android.stores.SettingsIntegrationRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.CapturedScreen
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The settings of an account that has something on every page. */
class SettingsCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    /** What the server of the account can do. */
    private var features: List<String> = emptyList()
    private val world by lazy {
        val version = """{"version":"1.51.0","buildSha":"d06ce36","builtAt":"2026-12-19T09:00:00Z","features":[${features.joinToString(",") { "\"$it\"" }}]}"""
        SettingsWorld(SettingsWorld.account + ("GET /api/version" to version)).also { ServerFeatureKeys.record(features) }
    }

    /** The stores answer on the main thread, which only runs while the test lets it. */
    private fun ComposeContentTestRule.waitForTag(tag: String) = waitUntil(TIMEOUT) {
        waitForIdle()
        onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    /** The page behind [route], once [tag] stands on it. */
    private fun page(name: String, route: Any, tag: String, then: ComposeContentTestRule.() -> Unit = {}): CapturedScreen =
        capture(name, before = { waitForTag(tag); then() }) { world.Stack(route) }

    private fun sheet(name: String, tag: String, then: ComposeContentTestRule.() -> Unit = {}, content: @Composable () -> Unit): CapturedScreen =
        capture(name, before = { waitForTag(tag); then() }) { Sheet(isPresented = true, onDismiss = {}, content = content) }

    @Test
    fun security() {
        page("security", SettingsRoute.security, "settings.security.twoFactorManageRow")
    }

    @Test
    fun changePassword() {
        sheet("change-password", "hl.sheet.confirm", then = {
            onNodeWithTag("hl.sheet.confirm").performClick()
            waitForTag("security.password.error")
        }) { ChangePasswordSheet(world.container) }
    }

    @Test
    fun twoFactor() {
        page("two-factor", SettingsRoute.twoFactor, "settings.security.twoFactor.disableRow")
    }

    @Test
    fun stepUp() {
        sheet("step-up", "stepUp.record.sheet") { StepUpConfirmSheet(world.container, onConfirmed = {}) }
    }

    @Test
    fun recoveryCodes() {
        capture("two-factor-recovery") { HLPage { RecoveryCodesView(listOf("7KQ4-MX2P", "R8VD-19TA", "ZP5H-6CWE", "L2NB-Y7GF")) } }
    }

    @Test
    fun passkeys() {
        page("passkeys", SettingsRoute.passkeys, "settings.passkeys.webLink") {
            waitUntil(TIMEOUT) {
                waitForIdle()
                world.container.passkeyManagementStore.passkeys.isNotEmpty()
            }
        }
    }

    @Test
    fun sessions() {
        page("sessions", SettingsRoute.sessions, "sessions.row")
    }

    @Test
    fun deleteAccount() {
        sheet("delete-account", DeleteAccountScreen.continueButtonIdentifier) { DeleteAccountScreen(world.container) }
    }

    @Test
    fun deleteAccountForGood() {
        sheet("delete-account-confirm", DeleteAccountScreen.consentToggleIdentifier, then = {
            onNodeWithTag(DeleteAccountScreen.consentToggleIdentifier).performScrollTo().performClick()
            onNodeWithTag(DeleteAccountScreen.continueButtonIdentifier).performScrollTo().performClick()
            waitForTag(DeleteAccountScreen.confirmFieldIdentifier)
        }) { DeleteAccountScreen(world.container) }
    }

    @Test
    fun resetData() {
        sheet("reset-data", ResetDataScreen.continueButtonIdentifier) { ResetDataScreen(world.container) }
    }

    @Test
    fun server() {
        page("settings-server", SettingsRoute.serverSync, "settings.server.commitRow")
    }

    @Test
    fun changeServer() {
        page("settings-server-change", SettingsRoute.serverSync, "settings.server.changeServerButton") {
            onNodeWithTag("settings.server.changeServerButton").performScrollTo().performClick()
            waitForTag("settings.server.changeSheet.urlField")
        }
    }

    @Test
    fun appearance() {
        page("settings-dashboard", SettingsRoute.dashboard, "settings.dashboard.appearancePicker")
    }

    /** A sheet of the page above, on a server of today or on one from before the asks. */
    private fun appearanceSheet(name: String, row: String, tag: String, vararg keys: String) {
        features = keys.toList()
        page(name, SettingsRoute.dashboard, row) {
            onNodeWithTag(row).performScrollTo().performClick()
            waitForTag(tag)
        }
    }

    @Test
    fun scoreRings() {
        appearanceSheet("settings-score-rings", "settings.dashboard.heroRingsRow", "settings.dashboard.heroRings.list", "daily.asks", "dashboard.hero-rings")
    }

    @Test
    fun asks() {
        appearanceSheet("settings-asks", "settings.dashboard.heroItemsRow", "settings.heroItems.alwaysShownNote", "daily.asks", "daily.ask-emergency-wallet")
    }

    @Test
    fun highlights() {
        appearanceSheet("settings-highlights", "settings.dashboard.heroItemsRow", "settings.heroItems.milestone")
    }

    /** An account that switched every highlight off. */
    @Test
    fun noHighlights() {
        capture("settings-highlights-none", before = {
            waitForIdle()
            onNodeWithTag("settings.heroItems.emptyNote").performScrollTo()
        }) { Sheet(true, {}) { HeroItemKindSelectionSheet(emptyList()) {} } }
    }

    @Test
    fun dashboardTiles() {
        page("dashboard-customize", SettingsRoute.dashboardCustomization, "dashboard.customize.medications") {
            // The saved choice hides some; the one from before the answer does not.
            waitUntil(10_000L) {
                waitForIdle()
                onAllNodesWithText(localized("Hidden")).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun privacyAndSecurity() {
        page("settings-advanced", SettingsRoute.advanced, "settings.advanced.biometricLockToggle")
    }

    @Test
    fun modules() {
        page("settings-modules", SettingsRoute.modules, "settings.modules.toggle.mood")
    }

    @Test
    fun healthScore() {
        page("settings-health-score", SettingsRoute.healthScore, "settings.healthScore.pillar.SLEEP") {
            onNodeWithTag("settings.healthScore.pillar.SLEEP").performScrollTo().performClick()
            waitForTag("settings.healthScore.comparability")
        }
    }

    @Test
    fun export() {
        page("settings-export", SettingsRoute.export, "export.create.button")
    }

    @Test
    fun importData() {
        page("import-data", SettingsRoute.importData, "import.pick.button")
    }

    @Test
    fun apiTokens() {
        page("api-tokens", SettingsRoute.apiTokens, "settings.apiTokens.toggleInactive") {
            onNodeWithTag("settings.apiTokens.toggleInactive").performScrollTo().performClick()
        }
    }

    @Test
    fun mcp() {
        page("mcp", SettingsRoute.mcp, "settings.mcp.connections.revoke")
    }

    @Test
    fun integrations() {
        page("integrations", SettingsRoute.integrations, "settings.integrations.dawarichRow")
    }

    @Test
    fun integrationOverview() {
        val overview = decodeJSON<IntegrationOverview>(OVERVIEW.encodeToByteArray())
        val screen = capture("integrations-overview") { HLPage { IntegrationOverviewList(overview) {} } }
        assertTrue("Apple Health is nothing of this phone", screen.texts.none { "Apple Health" in it.text } && screen.elements.none { "apple-health" in it.id.orEmpty() })
    }

    @Test
    fun integrationOverviewOfThisPhone() {
        val overview = decodeJSON<IntegrationOverview>(OVERVIEW.encodeToByteArray())
        val screen = capture("integrations-overview-phone") { HLPage { IntegrationOverviewList(overview, deviceConnectsAppleHealth = true) {} } }
        assertTrue("the phone is the one that sends", screen.texts.any { AppleHealthIntegrationDetailScreen.name in it.text })
    }

    private fun healthConnect(
        name: String, progress: HealthSyncProgress?, groups: List<HealthSync.Group>? = emptyList(), groupsFailed: Boolean = false,
        isHistoryLimited: Boolean = false, handsOver: Boolean = false, isRequesting: Boolean = false, hasFailed: Boolean = false,
    ) = capture(name) {
        AppleHealthCards(
            progress, groups, groupsFailed, isHistoryLimited, handsOver, isRequesting, hasFailed,
            onConnect = {}, onSyncNow = {}, onStop = {}, onSwitch = { _, _ -> }, onAccess = {},
        )
    }

    @Test
    fun healthConnectNotConnected() {
        healthConnect("health-connect-off", HealthSyncProgress(), handsOver = true)
    }

    @Test
    fun healthConnectImporting() {
        healthConnect(
            "health-connect-importing-loading", HealthSyncProgress(isConnected = true, isRunning = true, isFirstImport = true, done = 7, total = 19),
            HealthSync.Group.Kind.entries.map { HealthSync.Group(it, isOn = it != HealthSync.Group.Kind.cycle, isAllowed = it != HealthSync.Group.Kind.sleep) },
            isHistoryLimited = true,
        )
    }

    /** The key is there and Health Connect was told no: the way on is still "Connect", and the browser is not spoken of any more. */
    @Test
    fun healthConnectNothingAllowed() {
        val screen = healthConnect("health-connect-not-allowed", HealthSyncProgress(isPaired = true), hasFailed = true)
        for (id in listOf("settings.integrations.connectAppleHealth", "settings.integrations.appleHealth.failed", "settings.integrations.healthAccessRow")) {
            assertTrue(id, screen.elements.any { it.id == id })
        }
        val texts = screen.texts.map { it.text }
        assertTrue(localized("Not connected") in texts)
        assertTrue(localized("android.health.browser.text") !in texts)
    }

    /** The history waits for the server, and the groups are still being read. */
    @Test
    fun healthConnectHeldUp() {
        val screen = healthConnect(
            "health-connect-held-up-loading",
            HealthSyncProgress(isConnected = true, isFirstImport = true, done = 7, total = 19, lastSuccessAt = MOMENT.addingTimeInterval(-7200.0), isHeldUp = true), groups = null,
        )
        val texts = screen.texts.map { it.text }
        assertTrue(localized("settings.applehealth.history.stalled") in texts && localized("Apple Health data types") in texts)
    }

    @Test
    fun healthConnectGroupsRefused() {
        val screen = healthConnect(
            "health-connect-groups-refused", HealthSyncProgress(isConnected = true, lastSuccessAt = MOMENT.addingTimeInterval(-60.0)), groups = null, groupsFailed = true,
        )
        assertTrue(screen.elements.any { it.id == "settings.integrations.appleHealth.dataTypes.failed" })
    }

    @Test
    fun healthConnectStopped() {
        healthConnect("health-connect-problem", HealthSyncProgress(isConnected = true, lastSuccessAt = MOMENT.addingTimeInterval(-7200.0), problem = HealthSyncProgress.Problem.notAllowed))
    }

    /** Signed in with an app of one's own, and the plan leaves something out. */
    @Test
    fun connectionLimited() {
        page("connection-oura", SettingsIntegrationRoute(IntegrationRoute.oura), "integration.test.button") {
            onNodeWithTag("connection.advanced").performScrollTo().performClick()
            waitForTag("integration.byo.remove")
        }
    }

    /** The server has an app for everybody. */
    @Test
    fun connectionSignIn() {
        page("connection-polar", SettingsIntegrationRoute(IntegrationRoute.polar), "connection.signIn")
    }

    @Test
    fun connectionReconnect() {
        page("connection-withings", SettingsIntegrationRoute(IntegrationRoute.withings), "integration.health.action")
    }

    @Test
    fun connectionNeedsOwnApp() {
        page("connection-google-health", SettingsIntegrationRoute(IntegrationRoute.googleHealth), "integration.byo.clientId")
    }

    @Test
    fun whoop() {
        page("integration-whoop", SettingsIntegrationRoute(IntegrationRoute.whoop), "settings.whoop.clientIdField")
    }

    @Test
    fun connectionWithAddress() {
        page("connection-nightscout", SettingsIntegrationRoute(IntegrationRoute.nightscout), "connection.details.save")
    }

    /** The key ends within days, so the form for a new one is open. */
    @Test
    fun connectionKeyEnds() {
        page("connection-garmin", SettingsIntegrationRoute(IntegrationRoute.garmin), "connection.field.validity")
    }

    @Test
    fun connectionHomePlace() {
        page("connection-dawarich", SettingsIntegrationRoute(IntegrationRoute.dawarich), "connection.home.place")
    }

    @Test
    fun vendorMonitor() {
        page("settings-vendor-monitor", SettingsRoute.vendorMonitor, "settings.vendorMonitor.healthLink")
    }

    @Test
    fun coach() {
        page("settings-coach", SettingsRoute.coach, "settings.coach.memoryRow") {
            waitUntil(TIMEOUT) {
                waitForIdle()
                world.container.overview.aiCoachSettingsStore.didLoad
            }
        }
    }

    @Test
    fun coachMemory() {
        page("settings-coach-memory", SettingsRoute.coachMemory, "coachMemory.fact.f1")
    }

    @Test
    fun coachConversations() {
        page("settings-coach-conversations", SettingsRoute.coachConversations, "coachConversations.row.v1")
    }

    @Test
    fun aboutMe() {
        page("settings-about-me", SettingsRoute.aboutMe, "settings.aboutMe.question.answer")
    }

    @Test
    fun sources() {
        page("sources", SettingsRoute.sources, "settings.sources.priority.edit")
    }

    @Test
    fun sourcePriorityEditor() {
        page("source-priority-editor", SettingsRoute.sourcePriorityEditor, "BackButton") {
            waitUntil(TIMEOUT) {
                waitForIdle()
                world.container.sourcePriorityStore.ladder != null
            }
        }
    }

    /** The start of the app reads what the account may use; here the test does. */
    @Test
    fun assistant() {
        capture("settings-ai", before = {
            waitForTag("settings.ai.usage.card")
            waitForTag("aiProvider.status.configured")
        }) {
            LaunchedEffect(Unit) { world.container.moduleGate.load() }
            world.Stack(SettingsRoute.assistant)
        }
    }

    @Test
    fun assistantProvider() {
        page("settings-ai-provider", SettingsRoute.assistant, "aiProvider.consentToggle") {
            onNodeWithTag("aiProvider.consentToggle").performScrollTo()
        }
    }

    @Test
    fun assistantConsent() {
        sheet("ai-consent", "hl.sheet.close") { AIConsentSheet(listOf("OpenAI"), onAccept = {}, onDecline = {}) }
    }

    @Test
    fun licenses() {
        page("licenses", SettingsRoute.licenses, "settings.licenses.package.okhttp")
    }

    @Test
    fun license() {
        page("license-detail", SettingsRoute.licenses, "settings.licenses.package.haze") {
            onNodeWithTag("settings.licenses.package.haze").performScrollTo().performClick()
            waitForTag("settings.licenses.detail.text")
        }
    }

    @Test
    fun aboutSupport() {
        page("settings-about-support", SettingsRoute.about, "settings.about.copySupportInfo") {
            onNodeWithTag("settings.about.copySupportInfo").performScrollTo().performClick()
            waitForTag("settings.about.supportInfoCopied")
        }
    }

    @Test
    fun editProfile() {
        sheet("edit-profile", "editProfile.displayName") { ProfileSheet() }
    }

    @Test
    fun editProfileEnd() {
        sheet("edit-profile-end", "editProfile.timeZoneRow", then = { onNodeWithTag("editProfile.timeZoneRow").performScrollTo() }) { ProfileSheet() }
    }

    @Composable
    private fun ProfileSheet() {
        val container = remember { world.container }
        LaunchedEffect(Unit) { container.settingsStore.load() }
        EditProfileSheet(container)
    }

    @Test
    fun `what the profile sends is only what changed`() {
        assumeTrue(variant == CaptureVariant.englishDark)
        // No picture: the page is on its way to the next state.
        drive({ Sheet(isPresented = true, onDismiss = {}) { ProfileSheet() } }) {
            waitUntil(TIMEOUT) {
                waitForIdle()
                world.container.settingsStore.profile != null
            }
            onNodeWithTag("editProfile.displayName").performTextInput("Kim ")
            waitUntil(TIMEOUT) {
                waitForIdle()
                world.asked.any { it.method == "PATCH" }
            }
        }
        val write = world.asked.single { it.method == "PATCH" }
        assertEquals("/api/user/profile", write.path)
        assertTrue(write.body, write.body.startsWith("""{"displayName":""") && "heightCm" !in write.body)
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val OVERVIEW = """{"items":[
            {"key":"apple-health","group":"source","setUp":true,"status":"active","lastAt":"2026-11-30T08:10:00.000Z","offered":true},
            {"key":"withings","group":"source","setUp":true,"status":"error","reason":"reauth_required","lastAt":"2026-11-29T08:10:00.000Z","offered":true},
            {"key":"oura","group":"source","setUp":true,"status":"active","lastAt":"2026-11-29T20:10:00.000Z","offered":true},
            {"key":"telegram","group":"channel","setUp":true,"status":"off","reason":"switched_off","offered":true},
            {"key":"polar","group":"source","setUp":false,"offered":true,"setupNote":"own_credentials"},
            {"key":"garmin","group":"source","setUp":false,"offered":true},
            {"key":"health-connect-app","group":"source","setUp":false,"offered":true}]}"""
    }
}
