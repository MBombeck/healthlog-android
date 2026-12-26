package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.context
import dev.healthlog.android.environment
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.AllergiesRepository
import dev.healthlog.android.repositories.CoachAboutMeRepository
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.AIConsentStore
import dev.healthlog.android.services.FakeHealthSync
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.services.HealthSyncProgress
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.testing.guards.assertClearsEverything
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The stores of the setup after a sign-out, and what becomes of the health data of the phone then. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SetupLogoutClearTest {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val running = "true only while a request runs, and the one who started it takes it back"

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        letGoOfMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    @Test
    fun setupStore() = assertClearsEverything(
        create = {
            val shown = setupState("units", cardShown = true, tasks = listOf(SetupState.TaskRow("reading", SetupState.TaskStatus.todo)))
            SetupStore(SetupTransportSpy(listOf(shown), failure = HLError.Offline), isOpen = { true })
        },
        fill = {
            onMain {
                it.refresh()
                it.setCardDismissed(true)
                it.noteTaskOpened()
            }
        },
        clear = { it.clearOnLogout() },
        kept = mapOf("isDismissing" to running),
    )

    @Test
    fun coachAboutMeStore() {
        var down = false
        server.answer = {
            if (down) {
                Answer.refusal(422, "coach.about-me")
            } else {
                Answer.data("""{"aboutMe":"a","conditions":"b","allergies":"c","coachFocus":"d","pendingQuestions":["e?"],"updatedAt":"T1","maxChars":3000,"fieldMaxChars":400}""")
            }
        }
        assertClearsEverything(
            create = { CoachAboutMeStore(CoachAboutMeRepository(World(server).api)) },
            fill = {
                onMain {
                    down = false
                    it.load()
                    down = true
                    it.conditions = "changed"
                    it.save()
                    it.dismissQuestion("e?")
                    it.load()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf(
                "isLoading" to running, "isSaving" to running, "inFlightQuestions" to running,
                "maxChars" to "a bound of the server, the same for everyone", "fieldMaxChars" to "the same",
            ),
        )
    }

    @Test
    fun allergiesStore() {
        server.answer = {
            if (it.method == "GET") Answer.data("""[{"id":"a-1","substance":"Pollen"},{"id":"a-2","substance":"Nuts"}]""") else Answer.refusal(422, "allergies.invalid")
        }
        assertClearsEverything(
            create = {
                val world = World(server)
                AllergiesStore(AllergiesRepository(world.api, world.outbox))
            },
            fill = {
                onMain {
                    it.load()
                    it.delete(it.records.first(), undoMessage = "Pollen")
                    it.update("a-2", AllergyPatch(note = RecordPatchField.Set("changed")))
                }
            },
            clear = { onMain { it.clearOnLogout() } },
            kept = mapOf("isLoading" to running, "isReloading" to running),
        )
    }

    @Test
    fun aiConsentStore() = assertClearsEverything(
        create = { AIConsentStore(InMemoryKeychain(), InMemoryUserDefaults()) },
        fill = {
            it.grant(AIProvider.openai)
            it.requestExplicitPrompt()
            it.noteAIPage()
        },
        clear = { it.clearOnLogout() },
        kept = mapOf(
            "lastCheckedProvider" to "names a provider and no person; the clear itself asks every one",
            "revision" to "a counter that only goes up, the clear moves it",
            "explicitPromptToken" to "the same",
        ),
    )

    @Test
    fun `the health data waits for the same account and is lost to any other`() = onMain {
        server.answer = {
            when (it.url.encodedPath) {
                "/api/version" -> Answer.data("""{"version":"1.51.0","features":[]}""")
                else -> Answer.data("{}")
            }
        }
        val phone = FakeHealthSync()
        val container = container()
        container.connectHealthSync(phone)
        phone.owner = "hermetic-user"
        container.performFullLocalLogout(LogoutReason.userInitiated)
        container.performFullLocalLogout(LogoutReason.tokenExpired)
        assertEquals(listOf("pause", "pause"), phone.calls)
        assertEquals("hermetic-user", phone.owner)
        phone.calls.clear()
        container.performFullLocalLogout(LogoutReason.switchServer)
        container.performFullLocalLogout(LogoutReason.accountDeleted)
        assertEquals(listOf("pause", "disconnect tellsServer=true", "pause", "disconnect tellsServer=false"), phone.calls)
    }

    private fun container() = AppContainer(
        environment = environment(server),
        keychain = dev.healthlog.android.keychain(server),
        defaults = InMemoryUserDefaults(),
        networkPathMonitor = { it(NetworkPath(true)) },
        openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) },
        openCache = { SWRCache.makeInMemory(context) },
        webAuthenticationDriver = null,
    )

    /** Up to 1.50 the page of the server shows the code only as a picture, and no phone can scan its own screen. */
    @Test
    fun `the setup and the start page offer Health Connect only where the way comes back`() {
        val container = container()
        assertFalse("a phone without it", container.onboardingIncludesHealthKitStep)
        container.connectHealthSync(FakeHealthSync())
        assertTrue("nothing is known of the server yet", container.onboardingIncludesHealthKitStep)
        for (features in listOf(emptyList(), listOf(HealthSync.serverFeature), listOf(HealthSync.connectFeature))) {
            KnownServerVersion.record(ServerVersionInfo("1.50.2", features = features), container.defaults)
            assertFalse("$features", container.onboardingIncludesHealthKitStep)
            assertFalse("$features", container.showsHealthConnectBanner(isConnected = false))
        }
        KnownServerVersion.record(ServerVersionInfo("1.51.0", features = listOf(HealthSync.serverFeature, HealthSync.connectFeature)), container.defaults)
        assertTrue(container.onboardingIncludesHealthKitStep)
        assertTrue(container.showsHealthConnectBanner(isConnected = false))
    }

    @Test
    fun `declined is who was asked and allowed nothing`() {
        val container = container()
        val paired = HealthSyncProgress(isPaired = true)
        assertFalse("closed between the browser and the dialog", container.hasDeclinedHealthData(paired))
        HKReadiness.markAuthorizationRequested(container.ownerIDProvider(), container.defaults)
        assertTrue(container.hasDeclinedHealthData(paired))
        assertFalse(container.hasDeclinedHealthData(HealthSyncProgress(isConnected = true)))
        assertFalse("without a key the browser comes first", container.hasDeclinedHealthData(HealthSyncProgress()))
    }
}
