package dev.healthlog.android

import dev.healthlog.android.models.AIProviderUpdate
import dev.healthlog.android.models.AIUsageLevel
import dev.healthlog.android.models.CoachReasoningLevel
import dev.healthlog.android.models.ConnectionProvider
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.models.McpTokenScope
import dev.healthlog.android.models.ProfilePatch
import dev.healthlog.android.models.auth.MfaDisableRequestBody
import dev.healthlog.android.models.auth.StepUpMintBody
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.AICoachSettingsRepository
import dev.healthlog.android.repositories.AIProviderRepository
import dev.healthlog.android.repositories.AccountDataResetRepository
import dev.healthlog.android.repositories.AccountSecurityRepository
import dev.healthlog.android.repositories.ApiTokenRepository
import dev.healthlog.android.repositories.ConnectionRepository
import dev.healthlog.android.repositories.ConsentReceiptRepository
import dev.healthlog.android.repositories.HealthScoreConfigRepository
import dev.healthlog.android.repositories.IntegrationOverviewRepository
import dev.healthlog.android.repositories.McpRepository
import dev.healthlog.android.repositories.ModuleGateRepository
import dev.healthlog.android.repositories.PasskeyRepository
import dev.healthlog.android.repositories.SessionsRepository
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.repositories.SourcePriorityRepository
import dev.healthlog.android.repositories.WhoopRepository
import dev.healthlog.android.repositories.setAIUsage
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The flows of `tools/requests/Sources/requests/Account.swift` in Kotlin. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsReplayTest : ReplayTest() {
    private val now: Instant = Instant.parse("2026-12-23T08:00:00Z")

    @Test
    fun `who may sign in`() = flow("settings.security") { w, _ ->
        val sessions = SessionsRepository(w.api)
        for (row in sessions.list()) say(row.id, row.device, row.locationLine ?: "-", wire(row.effectiveActivityDate), row.isCurrent)
        sessions.revoke("s2")
        val ended = sessions.revokeOthers(keepShareLinks = true)
        say(ended.sessionsRevoked, ended.shareLinksRevoked ?: -1, ended.grantsKept.mapNotNull { it.label }.joinToString(","))
        sessions.revokeOthers()
        val passkeys = PasskeyRepository(w.api)
        for (row in passkeys.list()) say(row.id, row.name ?: "-", row.credentialDeviceType ?: "-", wire(row.createdAt), wire(row.lastUsedAt))
        passkeys.rename("p1", "  Work laptop ")
        passkeys.delete("p1")
        val security = AccountSecurityRepository(w.api)
        security.changePassword("old", "new password", "new password")
        val status = security.mfaStatus()
        say(status.totp.enabled, status.recoveryCodesRemaining, status.webauthn.joinToString(",") { it.name }, status.proofMethods?.joinToString(",") ?: "-")
        say(security.stepUpMint(StepUpMintBody.Password("old")).elevation)
        say(security.stepUpMint(StepUpMintBody.Totp("123456")).satisfiesFreshFactor)
        say(security.totpSetup(elevation = "proof-1").totpSecret)
        say(security.totpConfirm("123456", elevation = "proof-1").recoveryCodes.joinToString(","))
        say(security.regenerateRecoveryCodes(elevation = "proof-1").recoveryCodes.joinToString(","))
        security.disableTotp("a-1", MfaDisableRequestBody.Method.recovery, elevation = "proof-1")
        security.renameSecurityKey("k1", " Red key ", elevation = "proof-1")
        security.deleteSecurityKey("k1", elevation = "proof-1")
    }

    @Test
    fun `what reaches the account from outside`() = flow("settings.access") { w, _ ->
        val mcp = McpRepository(w.api)
        for (row in mcp.listConnections()) say(row.id, row.displayName, row.grantsWrite, wire(row.lastUsedAt))
        for (row in mcp.listTokens()) say(row.id, row.displayName, row.permissions.joinToString(","), row.isLive(now), wire(row.expiresAt))
        say(mcp.mintToken("Kitchen", McpTokenScope.readWrite, elevation = "proof-1").token)
        say(mcp.mintToken("Kitchen", McpTokenScope.read).name)
        mcp.revokeConnection("c1")
        mcp.revokeToken("t1")
        val tokens = ApiTokenRepository(w.api)
        say(tokens.list().size)
        tokens.revoke("t1")
    }

    @Test
    fun `what the account holds and counts`() = flow("settings.account") { w, _ ->
        val settings = SettingsRepository(w.api)
        val result = settings.patchProfile(
            ProfilePatch(displayName = RecordPatchField.Set("Kim"), heightCm = RecordPatchField.Set(178), insuranceNumber = RecordPatchField.Clear),
        )
        say(result.profile.displayName ?: "-", result.rejectedFields.joinToString(",") { "${it.path} ${it.code}" })
        settings.patchProfile(
            ProfilePatch(
                dateOfBirth = RecordPatchField.Set(Instant.ofEpochSecond(453_636_000)), gender = RecordPatchField.Clear,
                insuranceNumberCountry = RecordPatchField.Set("US"), insuranceGroupNumber = RecordPatchField.Set("G-1"),
            ),
        )
        tryOrNull { settings.setUnitPreference("imperial") }
        tryOrNull { settings.setGlucoseUnit("mmol/L") }
        val score = HealthScoreConfigRepository(w.api)
        val config = score.fetch()
        say(config.pillars.joinToString(",") { it.rawValue }, config.hasSelection, config.version)
        score.update(listOf(HealthScorePillar.Sleep, HealthScorePillar.Activity))
        say(ModuleGateRepository(w.api).updateModules(mapOf("labs" to false)).map { "${it.key}=${it.value}" }.sorted().joinToString(","))
        val sources = SourcePriorityRepository(w.api)
        val ladder = sources.fetch()
        say(ladder.ladder(forMetric = "steps")?.joinToString(",") ?: "-", ladder.ladder(forMetric = "weight")?.joinToString(",") ?: "-")
        sources.update(ladder.replacingLadder(forMetric = "weight", to = listOf("WITHINGS", "MANUAL")))
        say(wire(AccountDataResetRepository(w.api).resetAllData().restorableUntil))
    }

    /** Of an earlier iOS; build 365 sends these as ConnectionTests has them, see port/request-differences.tsv. */
    private fun sentAnotherWay(exchange: JsonObject): Boolean =
        "${exchange.getValue("method").jsonPrimitive.content} ${exchange.getValue("path").jsonPrimitive.content}" in
            setOf("POST /api/withings/sync", "DELETE /api/withings/disconnect", "GET /api/oura/credentials", "POST /api/nightscout/connect")

    @Test
    fun `where the values come from`() = flow("settings.integrations", replaced = ::sentAnotherWay) { w, _ ->
        for (row in IntegrationOverviewRepository(w.api).overview().items) say(row.key, row.setUp, row.status ?: "-", wire(row.lastAt), row.offered)
        val withings = ConnectionRepository(w.api, ConnectionProvider.withings)
        val status = withings.status()
        say(status.connected, wire(status.lastSyncedAt), status.health?.let { "${it.state.wireValue} ${it.reason.wireValue}" } ?: "-")
        withings.resume()
        val whoop = WhoopRepository(w.api)
        say(whoop.status().needsReconnect)
        whoop.saveCredentials("id", "secret")
        whoop.sync()
        say(whoop.test().latencyMs ?: -1)
        whoop.resume()
        whoop.disconnect()
        whoop.deleteCredentials()
        val oura = ConnectionRepository(w.api, ConnectionProvider.oura)
        // Whether an app of one's own is stored came from a second read, which the status answers now.
        say(wire(oura.status().lastSync), true)
        oura.saveCredentials("id", "secret")
        say(oura.sync().imported, oura.test().ok)
        oura.disconnect()
        oura.deleteCredentials()
        val nightscout = ConnectionRepository(w.api, ConnectionProvider.nightscout)
        say(nightscout.status().connected, nightscout.sync().outcome, nightscout.test().ok)
        nightscout.disconnect()
    }

    @Test
    fun `what the assistant may do`() = flow("settings.assistant") { w, _ ->
        val providers = AIProviderRepository(w.api)
        val config = providers.config()
        say(config.resolvedProvider.rawValue, config.isFullyConfigured, config.activeKeyPreview ?: "-")
        providers.update(
            AIProviderUpdate(provider = RecordPatchField.Set("LOCAL"), model = RecordPatchField.Clear, baseUrl = RecordPatchField.Set("http://10.0.0.2:11434")),
        )
        providers.update(AIProviderUpdate(openaiKey = RecordPatchField.Clear))
        val settings = SettingsRepository(w.api)
        val usage = settings.setAIUsage(AIUsageLevel.frugal)
        say(usage.level.rawValue, usage.options.size)
        settings.setAIUsage(null)
        AICoachSettingsRepository(w.api).setCoachReasoning(CoachReasoningLevel.medium)
        val consent = ConsentReceiptRepository(w.api)
        say(consent.recordAcceptedConsent("seen", checkExisting = true))
        consent.revokeAll()
    }
}
