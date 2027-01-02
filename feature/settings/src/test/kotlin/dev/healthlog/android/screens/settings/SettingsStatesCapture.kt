package dev.healthlog.android.screens.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.ApiTokenMintResponse
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SetupFeature
import dev.healthlog.android.models.auth.MfaStatus
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.screens.personalsettings.EditProfileSheet
import dev.healthlog.android.screens.settings.sub.McpTokenRevealSheet
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.stores.AccountSecurityStore
import dev.healthlog.android.stores.IntegrationRoute
import dev.healthlog.android.stores.SettingsIntegrationRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.localized
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The settings when there is nothing to show, when the server refuses or has
 * not answered yet, and the steps behind their buttons. The pages of an account
 * that has something everywhere are in [SettingsCapture].
 */
class SettingsStatesCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    /** The stores answer on the main thread, which only runs while the test lets it. */
    private fun ComposeContentTestRule.until(condition: () -> Boolean) = waitUntil(TIMEOUT) {
        waitForIdle()
        condition()
    }

    private fun ComposeContentTestRule.waitForTag(tag: String) =
        until { onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeContentTestRule.tapTag(tag: String) {
        waitForTag(tag)
        settle()
        onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun ComposeContentTestRule.waitFor(what: SemanticsMatcher) = until { onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }

    /** A button without an identifier, known by its word as on iOS. */
    private fun button(word: String): SemanticsMatcher = hasClickAction() and (hasText(localized(word)) or hasContentDescription(localized(word)))

    private fun ComposeContentTestRule.tap(word: String) {
        waitFor(button(word))
        settle()
        onNode(button(word)).performScrollTo().performClick()
    }

    /** The same word may stand on the page as well: the question lies above it. */
    private fun ComposeContentTestRule.answer(word: String) {
        waitFor(button(word))
        settle()
        onAllNodes(button(word)).onLast().performClick()
    }

    private fun page(name: String, route: Any, world: SettingsWorld, before: ComposeContentTestRule.() -> Unit) {
        capture(name, before = before) { world.Stack(route) }
    }

    private fun sheet(name: String, before: ComposeContentTestRule.() -> Unit, content: @Composable () -> Unit) {
        capture(name, before = before) { Sheet(isPresented = true, onDismiss = {}, content = content) }
    }

    private fun world(vararg answers: Pair<String, String>) = SettingsWorld(SettingsWorld.account + answers)

    private fun worldWithout(vararg requests: String) = SettingsWorld(SettingsWorld.account - requests.toSet())

    // MARK: - Root and profile

    @Test
    fun profileRefused() = page("settings-refused", SettingsRoute.root, worldWithout("GET /api/user/profile")) { waitForTag("hl.errorBanner") }

    /** Hidden in the browser while the app was running: the way back is there without a new start, and what the last try left is gone. */
    @Test
    fun `the account page asks how the setup card stands each time it opens`() {
        val setup = "GET /api/setup" to
            """{"person":{"status":"pending","currentStep":"units","segments":[],"planned":true,"cardShown":false,"cardDismissed":true,"tasks":[{"id":"source","status":"todo"}]}}"""
        val world = world(setup)
        KnownServerVersion.record(ServerVersionInfo("1.51.0", features = listOf(SetupFeature.key)), world.container.defaults)
        drive({ world.Stack(SettingsRoute.account) }) { waitForTag("settings.account.showSetupCardRow") }
        assertEquals(1, world.asked.count { it.path == "/api/setup" })
    }

    // MARK: - Entries held back

    private val weighed = Measurement("optimistic-1", MetricKind.weight, Instant.parse("2026-12-24T08:00:00Z"), MeasurementValue.Scalar(80.5))

    private fun SettingsWorld.holds(kind: OutboxKind, payload: ByteString, note: String, createdAt: Instant = Instant.parse("2026-12-24T08:00:00Z")) = runBlocking {
        container.outbox.enqueue(OutboxQueue.Operation(kind = kind, payload = payload, ownerUserID = "user-1", lastError = note, createdAt = createdAt))
    }

    /** What a person typed stands there entry by entry, what the health store handed over as a number. */
    @Test
    fun heldWrites() {
        val world = world()
        world.holds(OutboxKind.createMeasurement, OutboxQueue.Payloads.encode(weighed), "parked:not_stored status=422")
        world.holds(
            OutboxKind.createLab, """{"body":{"analyte":"Ferritin","value":99,"unit":"ng/mL","takenAt":"2026-12-23T07:30:00Z"}}""".encodeUtf8(),
            "parked:refused",
        )
        world.holds(
            OutboxKind.takeMedication,
            """{"entry":{"medicationId":"med-9","scheduledFor":"2026-12-22T07:00:00Z","takenAt":"2026-12-22T07:05:00Z","skipped":false}}""".encodeUtf8(),
            "unclear: an extra dose stands near this one",
        )
        repeat(2) { world.holds(OutboxKind.syncHealthKitSample, "{}".encodeUtf8(), "parked:unmappable_identifier") }
        page("settings-server-held", SettingsRoute.serverSync, world) {
            until { onAllNodes(hasTestTag("sync.unsent.row")).fetchSemanticsNodes().size == 3 }
            waitForTag("settings.server.commitRow")
        }
    }

    @Test
    fun `an entry is discarded from its menu and comes back with undo`() {
        val world = world()
        world.holds(OutboxKind.createMeasurement, OutboxQueue.Payloads.encode(weighed), "parked:not_stored status=422")
        drive({ world.Stack(SettingsRoute.serverSync) }) {
            waitForTag("sync.unsent.row")
            assertEquals("one entry needs no row for all", 0, onAllNodes(hasTestTag("settings.hkdiag.heldResend")).fetchSemanticsNodes().size)
            tapTag("sync.unsent.row")
            tapTag("sync.unsent.discard")
            until { onAllNodes(hasTestTag("sync.unsent.row")).fetchSemanticsNodes().isEmpty() }
            until { world.container.undoCoordinator.current != null }
            runBlocking { world.container.undoCoordinator.performUndo() }
            waitForTag("sync.unsent.row")
        }
        assertEquals("nothing was sent", 0, world.asked.count { it.method == "POST" && it.path == "/api/measurements" })
    }

    /** One question with two answers, and neither needs the server. */
    @Test
    fun `a dose that may be the one already recorded asks which it is`() {
        val world = world()
        world.holds(
            OutboxKind.logMedicationIntake, """{"medicationId":"med-9","body":{"takenAt":"2026-12-22T07:05:00Z","skipped":false}}""".encodeUtf8(),
            "unclear: an extra dose stands near this one",
        )
        drive({ world.Stack(SettingsRoute.serverSync) }) {
            waitForTag("sync.unsent.row")
            onNode(hasText(localized("sync.unsent.takenSince"), substring = true)).assertExists()
            tapTag("sync.unsent.row")
            onNode(hasText(localized("sync.unsent.anotherOne"))).assertExists()
            onNode(hasText(localized("sync.unsent.sameOne"))).assertExists()
            tapTag("sync.unsent.discard")
            until { onAllNodes(hasTestTag("sync.unsent.row")).fetchSemanticsNodes().isEmpty() }
        }
        assertEquals("nothing was sent", 0, world.asked.count { it.method == "POST" && it.path.startsWith("/api/medications") })
    }

    /** The (i) of the page says why they wait, and is there only while something does. */
    @Test
    fun heldWritesInfo() {
        val world = world()
        world.holds(OutboxKind.syncHealthKitSample, "{}".encodeUtf8(), "parked:refused")
        page("settings-server-held-info", SettingsRoute.serverSync, world) {
            waitForTag("settings.server.commitRow")
            waitForTag("settings.hkdiag.info")
            onNodeWithTag("settings.hkdiag.info").performClick()
            waitForTag("settings.hkdiag.info.sheet")
        }
    }

    @Test
    fun `without held entries the page of the server explains nothing`() {
        val world = world()
        drive({ world.Stack(SettingsRoute.serverSync) }) {
            waitForTag("settings.server.commitRow")
            assertEquals(0, onAllNodes(hasTestTag("settings.hkdiag.info")).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun `a held entry goes out once when the person says so`() = sendsHeld(1) {
        tapTag("sync.unsent.row")
        tapTag("sync.unsent.resend")
    }

    @Test
    fun `all held entries go out once when the person says so`() = sendsHeld(2) {
        tapTag("settings.hkdiag.heldResend")
        waitFor(hasText(localized("settings.hkdiag.held_resend_result %lld", 2)))
    }

    private fun sendsHeld(count: Int, tap: ComposeContentTestRule.() -> Unit) {
        val world = world()
        repeat(count) {
            val reading = weighed.copy(id = "optimistic-$it", recordedAt = weighed.recordedAt.plusSeconds(it * 86_400L))
            world.holds(OutboxKind.createMeasurement, OutboxQueue.Payloads.encode(reading), "parked:not_stored status=422")
        }
        fun sent() = world.asked.count { it.method == "POST" && it.path == "/api/measurements" }
        drive({ world.Stack(SettingsRoute.serverSync) }) {
            tap()
            until { sent() == count }
        }
        assertEquals("each once, by the tap", count, sent())
    }

    @Composable
    private fun ProfileSheet(world: SettingsWorld) {
        LaunchedEffect(Unit) { world.container.settingsStore.load() }
        EditProfileSheet(world.container)
    }

    @Test
    fun editProfileInvalid() {
        val world = world()
        sheet("edit-profile-invalid", before = {
            until { world.container.settingsStore.profile != null }
            onNodeWithTag("editProfile.heightCm").performScrollTo().performTextReplacement("900")
        }) { ProfileSheet(world) }
        assertEquals("a value the form refuses is not sent", emptyList<Asked>(), world.asked.filter { it.method == "PATCH" })
    }

    /** The server kept the old height. The page says which field, and why. */
    @Test
    fun editProfileRejected() {
        val world = world("PATCH /api/user/profile" to REJECTED)
        sheet("edit-profile-rejected", before = {
            until { world.container.settingsStore.profile != null }
            onNodeWithTag("editProfile.heightCm").performScrollTo().performTextReplacement("240")
            waitForTag("profile.rejectedFields")
            settle()
            onNodeWithTag("profile.rejectedFields").performScrollTo()
        }) { ProfileSheet(world) }
    }

    /** The word in the bar once the server has taken the change. */
    @Test
    fun editProfileSaved() {
        val world = world("PATCH /api/user/profile" to SettingsWorld.account.getValue("GET /api/user/profile"))
        sheet("edit-profile-saved", before = {
            until { world.container.settingsStore.profile != null }
            onNodeWithTag("editProfile.displayName").performTextReplacement("Robin")
            waitForTag("editProfile.savedCue")
        }) { ProfileSheet(world) }
    }

    @Test
    fun timeZonePicker() {
        val world = world()
        sheet("edit-profile-time-zone", before = {
            until { world.container.settingsStore.profile != null }
            tapTag("editProfile.timeZoneRow")
            waitForTag("editProfile.timeZonePicker")
        }) { ProfileSheet(world) }
    }

    // MARK: - Deleting

    /** The server deleted nothing, so the person is still signed in and is told so. */
    @Test
    fun deleteAccountRefused() {
        val world = world()
        sheet("delete-account-refused", before = {
            confirmDeletion(DeleteAccountScreen.consentToggleIdentifier, DeleteAccountScreen.continueButtonIdentifier, DeleteAccountScreen.confirmFieldIdentifier)
            tapTag(DeleteAccountScreen.deleteButtonIdentifier)
            until { world.container.authStore.lastError != null }
        }) { DeleteAccountScreen(world.container) }
    }

    @Test
    fun resetDataDone() {
        val world = world("DELETE /api/settings/data" to """{"deleted":true,"restorableUntil":"2026-12-30T09:00:00.000Z"}""")
        sheet("reset-data-done", before = {
            confirmDeletion(ResetDataScreen.consentToggleIdentifier, ResetDataScreen.continueButtonIdentifier, ResetDataScreen.confirmFieldIdentifier)
            tapTag(ResetDataScreen.resetButtonIdentifier)
            waitForTag(ResetDataScreen.doneButtonIdentifier)
        }) { ResetDataScreen(world.container) }
    }

    private fun ComposeContentTestRule.confirmDeletion(consent: String, proceed: String, field: String) {
        tapTag(consent)
        tapTag(proceed)
        waitForTag(field)
        onNodeWithTag(field).performTextInput(localized("DELETE"))
    }

    // MARK: - Security

    @Test
    fun securityLoading() = page("security-loading", SettingsRoute.security, SettingsWorld(silent = setOf(MFA))) { waitForTag("settings.security.twoFactorNote") }

    @Test
    fun securityRefused() {
        val world = worldWithout(MFA)
        page("security-refused", SettingsRoute.security, world) { until { world.container.accountSecurityStore.twoFactor is AccountSecurityStore.TwoFactorState.Failed } }
    }

    @Test
    fun changePasswordDone() {
        val world = world("POST /api/auth/password" to "{}")
        sheet("change-password-done", before = {
            waitFor(hasSetTextAction())
            for ((index, typed) in listOf("the old words", "the new words", "the new words").withIndex()) onAllNodes(hasSetTextAction())[index].performTextInput(typed)
            onNodeWithTag("hl.sheet.confirm").performClick()
            waitForTag("security.password.success")
        }) { ChangePasswordSheet(world.container) }
    }

    @Test
    fun twoFactorOff() {
        val world = world(MFA to NO_FACTOR)
        page("two-factor-off", SettingsRoute.twoFactor, world) { until { world.container.accountSecurityStore.twoFactor is AccountSecurityStore.TwoFactorState.Loaded } }
    }

    /** An account that signs in with a passkey alone has nothing the app can ask for: the way leads to the browser, not to a password it does not have. */
    @Test
    fun twoFactorWithoutPassword() {
        val world = world(MFA to NO_PASSWORD)
        sheet("two-factor-no-password", before = {
            waitForTag("settings.security.twoFactor.stepUp.webLink")
            assertEquals("no field that cannot be filled", 0, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        }) {
            LaunchedEffect(Unit) { world.container.accountSecurityStore.loadTwoFactor() }
            if (world.container.accountSecurityStore.twoFactor is AccountSecurityStore.TwoFactorState.Loaded) TotpEnableSheet(world.container)
        }
    }

    @Test
    fun securityKeyRenameWithoutPassword() {
        val world = world(MFA to NO_PASSWORD)
        sheet("security-key-rename-no-password", before = {
            waitForTag("settings.security.twoFactor.stepUp.webLink")
            assertEquals("the name is the only field", 1, onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        }) {
            LaunchedEffect(Unit) { world.container.accountSecurityStore.loadTwoFactor() }
            if (world.container.accountSecurityStore.twoFactor is AccountSecurityStore.TwoFactorState.Loaded) SecurityKeyRenameSheet(world.container, securityKey)
        }
    }

    @Test
    fun twoFactorScan() {
        val world = enrolling()
        sheet("two-factor-scan", before = {
            prove()
            until { world.container.accountSecurityStore.pendingTotpSetup != null }
        }) { TotpEnableSheet(world.container) }
    }

    /** The proof for the first step is spent by it, so the second one asks again. */
    @Test
    fun `an authenticator is set up with one proof for each step`() {
        assumeTrue(variant == CaptureVariant.englishDark)
        val world = enrolling()
        sheet("two-factor-on", before = {
            prove()
            waitFor(button("settings.security.twoFactor.enrol.continue"))
            onNode(hasSetTextAction()).performTextInput("123456")
            tap("settings.security.twoFactor.enrol.continue")
            prove()
            waitFor(button("settings.security.twoFactor.done"))
        }) { TotpEnableSheet(world.container) }
        assertEquals(listOf(STEP_UP, TOTP_SETUP, STEP_UP, TOTP_CONFIRM), world.asked.filter { it.method == "POST" }.map { it.path })
        assertEquals("""{"code":"123456"}""", world.asked.last { it.path == TOTP_CONFIRM }.body)
    }

    private fun enrolling() = world(
        MFA to NO_FACTOR,
        "POST $STEP_UP" to """{"elevation":"proof-1","expiresAt":"2026-11-30T09:46:00.000Z","expiresInSeconds":300,"method":"totp","satisfiesFreshFactor":false}""",
        "POST $TOTP_SETUP" to """{"otpauthUri":"otpauth://totp/HealthLog:robin?issuer=HealthLog","totpSecret":"EXAM PLEE XAMP LE"}""",
        "POST $TOTP_CONFIRM" to """{"enabled":true,"recoveryCodes":["7KQ4-MX2P","R8VD-19TA"],"recoveryCodesRemaining":2}""",
    )

    /** An account without a second factor proves itself with its password. */
    private fun ComposeContentTestRule.prove() {
        waitFor(hasContentDescription(localized("settings.security.twoFactor.stepUp.passwordLabel")))
        onNode(hasSetTextAction()).performTextInput("the old words")
        tap("settings.security.twoFactor.stepUp.passwordSubmit")
    }

    @Test
    fun twoFactorDisable() = securitySheet("two-factor-disable") { DisableTotpSheet(it.container) }

    @Test
    fun securityKeyRename() = securitySheet("security-key-rename") { SecurityKeyRenameSheet(it.container, securityKey) }

    @Test
    fun securityKeyRemove() = securitySheet("security-key-remove") { DeleteSecurityKeySheet(it.container, securityKey) }

    private fun securitySheet(name: String, content: @Composable (SettingsWorld) -> Unit) {
        val world = world()
        sheet(name, before = { until { world.container.accountSecurityStore.isTotpEnabled } }) {
            LaunchedEffect(Unit) { world.container.accountSecurityStore.loadTwoFactor() }
            content(world)
        }
    }

    @Test
    fun passkeysEmpty() {
        val world = world("GET /api/auth/passkeys" to "[]")
        page("passkeys-empty", SettingsRoute.passkeys, world) {
            until { world.asked.any { it.path == "/api/auth/passkeys" } && !world.container.passkeyManagementStore.isLoading }
        }
    }

    @Test
    fun sessionsEmpty() = page("sessions-empty", SettingsRoute.sessions, world("GET /api/auth/me/sessions" to """{"sessions":[]}""")) { waitForTag("sessions.emptyState") }

    @Test
    fun sessionsRefused() {
        val world = worldWithout("GET /api/auth/me/sessions")
        page("sessions-refused", SettingsRoute.sessions, world) { until { world.container.sessionsStore.error != null } }
    }

    @Test
    fun sessionsEnded() {
        val world = world("DELETE /api/auth/me/sessions" to """{"sessionsRevoked":2,"accessTokensRevoked":1,"connectorsRevoked":0,"shareLinksRevoked":0}""")
        page("sessions-ended", SettingsRoute.sessions, world) {
            tapTag("sessions.signOutAllButton")
            answer("sessions.signOutAll.confirmAction")
            until { world.container.sessionsStore.lastRevokedOthersCount != null }
        }
        assertEquals(1, world.asked.count { it.method == "DELETE" })
    }

    // MARK: - Tokens and assistants

    @Test
    fun apiTokensEmpty() = page("api-tokens-empty", SettingsRoute.apiTokens, world("GET /api/tokens" to "[]")) { waitForTag("settings.apiTokens.empty") }

    @Test
    fun apiTokensRefused() = page("api-tokens-refused", SettingsRoute.apiTokens, worldWithout("GET /api/tokens")) { waitForTag("settings.apiTokens.error") }

    @Test
    fun mcpEmpty() = page("mcp-empty", SettingsRoute.mcp, world("GET /api/mcp/connections" to "[]", "GET /api/mcp/tokens" to "[]")) { waitForTag("settings.mcp.tokens.empty") }

    @Test
    fun mcpCreate() = page("mcp-create", SettingsRoute.mcp, world()) {
        tapTag("settings.mcp.tokens.create")
        waitForTag("settings.mcp.mint.name")
        onNodeWithTag("settings.mcp.mint.name").performTextInput("Kitchen display")
    }

    @Test
    fun mcpToken() = sheet("mcp-token", before = { waitForTag("settings.mcp.reveal.token") }) {
        McpTokenRevealSheet(ApiTokenMintResponse("example-only-shown-once", "Kitchen display", Instant.parse("2027-01-01T00:00:00Z")))
    }

    // MARK: - Data

    @Test
    fun importPreview() = importPage("import-preview", world(IMPORT)) { waitForTag("import.commit.button") }

    @Test
    fun importDone() = importPage("import-done", world(IMPORT)) {
        tapTag("import.commit.button")
        waitForTag("import.another.button")
    }

    @Test
    fun importRefused() = importPage("import-refused", world()) { waitForTag("import.pick.button") }

    private fun importPage(name: String, world: SettingsWorld, then: ComposeContentTestRule.() -> Unit) {
        capture(name, before = {
            tapTag("import.pick.button")
            until { world.asked.any { it.path == "/api/import/csv" } }
            then()
        }) { PickedFile { world.Stack(SettingsRoute.importData) } }
    }

    /** In the place of the file picker of the system: it gives back a file at once. */
    @Composable
    private fun PickedFile(content: @Composable () -> Unit) {
        val owner = remember {
            val file = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "readings.csv").apply { writeText("type,value,unit,measuredAt\n") }
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                        dispatchResult(requestCode, Uri.fromFile(file))
                    }
                }
            }
        }
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner, content = content)
    }

    @Test
    fun exportReady() = page("settings-export-ready", SettingsRoute.export, world("GET /api/export" to "{}")) {
        tapTag("export.create.button")
        waitForTag("settings.export.full.share")
    }

    @Test
    fun exportPassphrase() = page("settings-export-passphrase", SettingsRoute.export, world()) {
        waitForTag("export.encrypted.passphrase")
        settle()
        onNodeWithTag("export.encrypted.passphrase").performScrollTo().performTextInput("too short")
        onNodeWithTag("export.encrypted.confirm").performScrollTo().performTextInput("another")
        waitForTag("export.encrypted.tooShort")
    }

    @Test
    fun serverRefused() = page("settings-server-refused", SettingsRoute.serverSync, worldWithout("GET /api/version")) { waitForTag("settings.server.versionError") }

    @Test
    fun healthScoreRefused() =
        page("settings-health-score-refused", SettingsRoute.healthScore, worldWithout("GET /api/auth/me/health-score-config")) {
            waitFor(hasText(localized("Couldn't load which pillars count.")))
        }

    @Test
    fun sourcesEmpty() =
        page("sources-empty", SettingsRoute.sources, world("GET /api/auth/me/source-priority" to """{"metricPriority":{}}""")) { waitForTag("settings.sources.priority.empty") }

    // MARK: - Integrations

    @Test
    fun withingsRefused() =
        page("connection-withings-refused", SettingsIntegrationRoute(IntegrationRoute.withings), worldWithout("GET /api/withings/status")) { waitForTag("connection.error") }

    @Test
    fun whoopConnected() {
        val world = world("GET /api/whoop/status" to """{"connected":true,"configured":true,"lastSyncedAt":"2026-11-30T08:30:00.000Z"}""")
        page("integration-whoop-connected", SettingsIntegrationRoute(IntegrationRoute.whoop), world) { waitForTag("settings.whoop.syncButton") }
    }

    @Test
    fun whoopExpired() {
        val world = world("GET /api/whoop/status" to """{"connected":true,"configured":true,"tokenExpired":true}""")
        page("integration-whoop-expired", SettingsIntegrationRoute(IntegrationRoute.whoop), world) { waitForTag("settings.whoop.reconnectButton") }
    }

    /** The server took the test and said no; the reason stands once, in the words of the app. */
    @Test
    fun connectionTestRefused() {
        val world = world("GET /api/nightscout/status" to """{"connected":true,"lastSyncedAt":"2026-11-30T08:30:00.000Z"}""")
        page("connection-nightscout-test-refused", SettingsIntegrationRoute(IntegrationRoute.nightscout), world) {
            tapTag("integration.test.button")
            waitForTag("connection.error")
        }
    }

    @Test
    fun connectionTested() {
        val world = world(
            "GET /api/strava/status" to """{"connected":true,"available":true,"lastSyncedAt":"2026-11-30T08:30:00.000Z","health":{"state":"ok","reason":"data_arriving"}}""",
            "POST /api/strava/sync" to """{"imported":3,"failed":false,"outcome":"success"}""", "POST /api/strava/test" to """{"ok":true,"latencyMs":12}""",
        )
        page("connection-strava", SettingsIntegrationRoute(IntegrationRoute.strava), world) {
            tapTag("integration.sync.button")
            waitForTag("integration.sync.status")
            tapTag("integration.test.button")
            waitForTag("connection.testResult")
        }
    }

    // MARK: - Coach

    @Test
    fun coachConversation() = page("settings-coach-conversation", SettingsRoute.coachConversations, world()) {
        tapTag("coachConversations.row.v1")
        waitFor(hasText(localized("Earlier in this conversation")))
    }

    @Test
    fun aboutMeRefused() = page("settings-about-me-refused", SettingsRoute.aboutMe, worldWithout("GET /api/coach/about-me")) { waitFor(button("Try again")) }

    @Test
    fun coachMemoryEmpty() =
        page("settings-coach-memory-empty", SettingsRoute.coachMemory, world("GET /api/insights/coach/facts" to """{"facts":[]}""")) { waitFor(hasText(localized("Nothing learned yet"))) }

    @Test
    fun coachMemoryRefused() =
        page("settings-coach-memory-refused", SettingsRoute.coachMemory, worldWithout("GET /api/insights/coach/facts")) { waitFor(button("Try again")) }

    @Test
    fun coachConversationsEmpty() =
        page("settings-coach-conversations-empty", SettingsRoute.coachConversations, world("GET /api/insights/chat" to """{"conversations":[]}""")) { waitFor(hasText(localized("No conversations yet"))) }

    @Test
    fun coachConversationsRefused() =
        page("settings-coach-conversations-refused", SettingsRoute.coachConversations, worldWithout("GET /api/insights/chat")) { waitFor(button("Try again")) }

    private companion object {
        const val TIMEOUT = 10_000L
        const val MFA = "GET /api/auth/me/mfa"
        const val STEP_UP = "/api/auth/step-up"
        const val TOTP_SETUP = "/api/auth/me/mfa/totp/setup"
        const val TOTP_CONFIRM = "/api/auth/me/mfa/totp/confirm"
        const val NO_FACTOR = """{"totp":{"enabled":false},"recoveryCodesRemaining":0,"webauthn":[],"passkeyNudgeDismissed":true}"""
        const val NO_PASSWORD = """{"totp":{"enabled":false},"recoveryCodesRemaining":0,"webauthn":[],"passkeyNudgeDismissed":true,"proofMethods":["passkey"]}"""
        const val REJECTED = """{"username":"robin","displayName":"Robin Example","rejectedFields":[{"path":"heightCm","code":"too_big","message":"no"}]}"""
        val IMPORT = "POST /api/import/csv" to """{"inserted":40,"updated":3,"skipped":2,"total":45,"dryRun":true,"rows":[]}"""
        val securityKey = MfaStatus.SecurityKey(id = "k1", name = "Blue key", createdAt = "2026-08-02T10:00:00.000Z")
    }
}
