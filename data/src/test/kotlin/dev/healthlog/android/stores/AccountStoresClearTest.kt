package dev.healthlog.android.stores

import android.graphics.Bitmap
import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.models.McpTokenScope
import dev.healthlog.android.models.auth.MfaDisableRequestBody
import dev.healthlog.android.repositories.AIProviderRepository
import dev.healthlog.android.repositories.AccountSecurityRepository
import dev.healthlog.android.repositories.ApiTokenRepository
import dev.healthlog.android.repositories.AvatarRepository
import dev.healthlog.android.repositories.HealthScoreConfigRepository
import dev.healthlog.android.repositories.McpRepository
import dev.healthlog.android.repositories.NightscoutRepository
import dev.healthlog.android.repositories.OAuthIntegrationRepository
import dev.healthlog.android.repositories.PasskeyRepository
import dev.healthlog.android.repositories.SessionsRepository
import dev.healthlog.android.repositories.SourcePriorityRepository
import dev.healthlog.android.repositories.WhoopRepository
import dev.healthlog.android.repositories.WithingsRepository
import dev.healthlog.android.services.AIConsentStore
import dev.healthlog.android.services.ImportService
import dev.healthlog.android.services.StepUpElevationService
import dev.healthlog.android.testing.guards.assertClearsEverything
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The stores of the settings: filled in every field, then cleared, as in [LogoutClearTest]. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AccountStoresClearTest {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val running = "true only while a request runs, and the one who started it takes it back"
    private val wiring = "set once by the container, holds nothing of an account"
    private val api by lazy { World(server).api }

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        Dispatchers.resetMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    /** The answer for a path, by its end. What is not named is refused. */
    private fun answers(vararg known: Pair<String, String>) {
        server.answer = { request ->
            known.firstOrNull { (path, _) -> "${request.method} ${request.url.encodedPath}".endsWith(path) }?.let { Answer.data(it.second) } ?: Answer.refusal(422, "refused")
        }
    }

    @Test
    fun accountSecurityStore() {
        answers(
            "GET /api/version" to """{"version":"1.51.0"}""",
            "GET /api/auth/me/mfa" to """{"totp":{"enabled":true},"recoveryCodesRemaining":3,"webauthn":[],"passkeyNudgeDismissed":false}""",
            "/api/auth/step-up" to """{"elevation":"e1","expiresAt":"2026-12-24T10:00:00.000Z","expiresInSeconds":300,"method":"password","satisfiesFreshFactor":true}""",
            "/totp/setup" to """{"otpauthUri":"otpauth://totp/HealthLog","totpSecret":"ABC"}""",
            "/recovery-codes/regenerate" to """{"recoveryCodes":["a-1"],"recoveryCodesRemaining":1}""",
        )
        assertClearsEverything(
            create = {
                val repo = AccountSecurityRepository(api)
                AccountSecurityStore(repo, StepUpElevationService(repo))
            },
            fill = {
                onMain {
                    it.changePassword("a", "b", "c")
                    it.loadTwoFactor()
                    it.regenerateRecoveryCodes(it.mintPassword("secret"))
                    it.beginTotpSetup(it.mintPassword("secret"))
                    it.disableTotp("123456", MfaDisableRequestBody.Method.totp, it.mintPassword("secret"))
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isSaving" to running, "isBusy" to running, "adoptSession" to wiring),
        )
    }

    @Test
    fun sessionsStore() {
        answers(
            "GET /api/version" to """{"version":"1.51.0"}""",
            "GET /api/auth/me/sessions" to """{"sessions":[{"id":"s1","device":"Firefox","createdAt":"2026-12-24T10:00:00.000Z"}]}""",
            "DELETE /api/auth/me/sessions" to """{"sessionsRevoked":2,"grantsKept":[{"id":"g1","account":{"displayName":"Kim"}}]}""",
        )
        assertClearsEverything(
            create = { SessionsStore(SessionsRepository(api), AccountSecurityRepository(api)::serverVersion) },
            fill = {
                it.keepShareLinks = true
                onMain {
                    it.revokeOthers()
                    it.revoke("s1")
                }
                assertEquals(listOf("Kim"), it.keptGrantNames)
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "isRevokingOthers" to running, "revokingID" to running),
        )
    }

    @Test
    fun passkeyManagementStore() {
        answers("GET /api/auth/passkeys" to """[{"id":"p1","name":"Laptop","createdAt":"2026-12-24T10:00:00.000Z"}]""")
        assertClearsEverything(
            create = { PasskeyManagementStore(PasskeyRepository(api)) },
            fill = {
                onMain {
                    it.load()
                    it.delete("p1")
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running),
        )
    }

    @Test
    fun avatarStore() {
        answers("POST /api/user/avatar" to """{"avatarUrl":"/api/user/avatar/a1"}""")
        assertClearsEverything(
            create = { AvatarStore(AvatarRepository(api)) {} },
            fill = {
                onMain {
                    it.upload(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888))
                    it.remove()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isUploading" to running),
        )
    }

    @Test
    fun mcpStore() {
        answers(
            "GET /api/mcp/connections" to """[{"id":"c1","clientName":"Assistant"}]""",
            "GET /api/mcp/tokens" to """[{"id":"t1","name":"Kitchen"}]""",
            "POST /api/mcp/tokens" to """{"token":"hlk_secret","name":"Kitchen"}""",
        )
        assertClearsEverything(
            create = { McpStore(McpRepository(api), proofUpFront = { false }) },
            fill = {
                onMain {
                    it.load()
                    it.mintToken("Kitchen", McpTokenScope.read)
                    it.waiveProof()
                    it.revokeConnection("c2")
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "isMinting" to running, "revoking" to running),
        )
    }

    @Test
    fun apiTokenStore() {
        answers("GET /api/tokens" to """[{"id":"t1","name":"Kitchen"}]""")
        assertClearsEverything(
            create = { ApiTokenStore(ApiTokenRepository(api)) },
            fill = {
                onMain {
                    it.load()
                    it.revoke("t1")
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "revoking" to running),
        )
    }

    @Test
    fun healthScoreConfigStore() {
        answers("GET /api/auth/me/health-score-config" to """{"pillars":["SLEEP"],"excludedPillars":["ACTIVITY"],"hasSelection":true,"version":1}""")
        assertClearsEverything(
            create = { HealthScoreConfigStore(HealthScoreConfigRepository(api)) },
            fill = {
                onMain {
                    it.load()
                    it.toggle(HealthScorePillar.Activity, isOn = true)
                    it.save()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "isSaving" to running, "loadFailed" to "only true while nothing was ever loaded"),
        )
    }

    @Test
    fun importStore() {
        answers("POST /api/import/csv" to """{"inserted":1,"total":1,"dryRun":true}""")
        assertClearsEverything(
            create = { ImportStore(ImportService(api)) },
            fill = { onMain { it.preview("measured_at,type,value\n") } },
            clear = { it.clearOnLogout() },
        )
    }

    @Test
    fun sourcePriorityStore() {
        answers("GET /api/auth/me/source-priority" to """{"metricPriority":{"steps":["APPLE_HEALTH","MANUAL"]}}""")
        assertClearsEverything(
            create = { SourcePriorityStore(SourcePriorityRepository(api)) },
            fill = {
                onMain {
                    it.load()
                    it.updateLadder("steps", listOf("MANUAL", "APPLE_HEALTH"))
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "isSaving" to running),
        )
    }

    @Test
    fun oAuthIntegrationStores() {
        answers(
            "GET /api/fitbit/status" to """{"connected":true}""",
            "GET /api/fitbit/credentials" to """{"hasCredentials":true}""",
            "GET /api/integrations/status" to """{"integrations":[{"integration":"fitbit","retirement":{"endsOn":"2026-09-30","ended":false}}],"fitbitRemovalNotice":true}""",
        )
        assertClearsEverything(
            create = { FitbitIntegrationStore(OAuthIntegrationRepository(api, OAuthIntegrationRepository.Provider.fitbit)) },
            fill = {
                onMain {
                    it.loadStatus()
                    it.loadCredentialsStatus()
                    it.disconnect()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf(
                "isWorking" to running, "lastTestResult" to "Fitbit has no test, the store of Polar below fills it", "syncState" to "the same",
            ),
        )
        answers(
            "GET /api/polar/status" to """{"connected":true}""",
            "POST /api/polar/test" to """{"ok":true,"latencyMs":12}""",
            "POST /api/polar/sync" to """{"imported":3,"outcome":"success"}""",
        )
        assertClearsEverything(
            create = { PolarIntegrationStore(OAuthIntegrationRepository(api, OAuthIntegrationRepository.Provider.polar)) },
            fill = {
                onMain {
                    it.syncNow()
                    it.testConnection()
                    it.disconnect()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf(
                "isWorking" to running, "credentials" to "filled above", "retirement" to "of Fitbit alone, filled above", "fitbitListed" to "the same",
                "showsRemovalNotice" to "the same",
            ),
        )
    }

    @Test
    fun whoopIntegrationStore() {
        answers(
            "GET /api/whoop/status" to """{"connected":true,"configured":true}""",
            "POST /api/integrations/whoop/test" to """{"ok":true,"latencyMs":12}""",
        )
        assertClearsEverything(
            create = { WhoopIntegrationStore(WhoopRepository(api)) },
            fill = {
                onMain {
                    it.loadStatus()
                    it.resume()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isWorking" to running, "localGeneration" to "counts the sign-outs, the clear itself moves it", "lastTestResult" to "every action takes the last result back; checked below"),
        )
        val store = WhoopIntegrationStore(WhoopRepository(api))
        onMain { store.testConnection() }
        assertEquals(true, store.lastTestResult?.ok)
        store.clearOnLogout()
        assertEquals(null, store.lastTestResult)
    }

    @Test
    fun withingsIntegrationStore() {
        answers("GET /api/withings/status" to """{"connected":true}""")
        assertClearsEverything(
            create = { WithingsIntegrationStore(WithingsRepository(api)) },
            fill = {
                onMain {
                    it.loadStatus()
                    it.disconnect()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isWorking" to running),
        )
    }

    @Test
    fun nightscoutIntegrationStore() {
        answers(
            "GET /api/nightscout/status" to """{"connected":true}""",
            "POST /api/nightscout/test" to """{"ok":false}""",
            "POST /api/nightscout/sync" to """{"imported":0,"outcome":"empty"}""",
        )
        assertClearsEverything(
            create = { NightscoutIntegrationStore(NightscoutRepository(api)) },
            fill = {
                onMain {
                    it.syncNow()
                    it.testConnection()
                    it.disconnect()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isWorking" to running),
        )
    }

    @Test
    fun aiProviderStore() {
        answers("GET /api/user/ai-provider" to """{"provider":"LOCAL","model":"qwen3","baseUrl":"http://10.0.0.2:11434","hasLocalKey":true,"aiAvailable":true}""")
        assertClearsEverything(
            create = { AIProviderStore(AIProviderRepository(api)) },
            fill = {
                onMain {
                    it.load()
                    it.draftAPIKey = "sk-test"
                    it.save()
                }
                assertEquals(AIProvider.local, it.draftProvider)
            },
            clear = { it.clearOnLogout() },
            kept = mapOf(
                "isLoading" to running, "isSaving" to running, "didJustSave" to "true for two seconds after a save; the clear takes it back as well",
                "isShowingStaleCache" to "true only with a cache, which this store has none of",
            ),
        )
    }

    @Test
    fun aiCapabilityGate() {
        answers("GET /api/auth/me" to """{"modules":{},"ai":{"capabilities":{"coach":{"available":true,"onDeviceAllowed":false}},"consent":{"status":"needed"}}}""")
        val gate = AICapabilityGate()
        onMain { ModuleGate(dev.healthlog.android.repositories.ModuleGateRepository(api), aiCapabilityGate = gate).load() }
        assertEquals(true, gate.reportsCapabilities)
        gate.clearOnLogout()
        assertEquals(false, gate.reportsCapabilities)
        assertEquals(null, gate.standingConsent)
    }

    @Test
    fun aiConsentStore() {
        val store = AIConsentStore(World(server).keychain, InMemoryUserDefaults())
        store.grantServerManaged()
        store.decline(AIProvider.openai)
        store.setOnlineIntentPending(true)
        assertEquals(true, store.isAnyProviderGranted())
        store.clearOnLogout()
        assertEquals(false, store.isAnyProviderGranted() || store.wasDeclined(AIProvider.openai) || store.isOnlineIntentPending)
    }

    @Test
    fun `a proof the server did not take comes back`() {
        answers("/api/auth/step-up" to """{"elevation":"e1","expiresAt":"2026-12-24T10:00:00.000Z","expiresInSeconds":300,"method":"password","satisfiesFreshFactor":true}""")
        val repo = AccountSecurityRepository(api)
        val store = AccountSecurityStore(repo, StepUpElevationService(repo))
        onMain {
            val proof = store.mintPassword("secret")
            store.disableTotp("000000", MfaDisableRequestBody.Method.totp, proof)
            assertEquals(false, proof.isSpent)
        }
        assertEquals(true, store.actionError != null)
    }

    @Test
    fun `what a refused password means`() {
        fun outcome(status: Int, code: String?, message: String) = AccountSecurityStore.classify(HLError.Server(status, code, message))
        assertEquals(ChangePasswordOutcome.WrongCurrentPassword, outcome(401, "http.unauthenticated", "Current password is incorrect"))
        assertEquals(ChangePasswordOutcome.WrongCurrentPassword, outcome(401, null, "Current password is incorrect"))
        assertEquals(ChangePasswordOutcome.StepUpRequired, outcome(401, "auth.stepup.required", "Step-up authentication required"))
        assertEquals(ChangePasswordOutcome.Failure("Password too weak (score < 3)"), outcome(422, "http.invalid", "Password too weak (score < 3)"))
    }
}
