package dev.healthlog.android.screens.onboarding

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.SetupAnswer
import dev.healthlog.android.models.SetupLedger
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.repositories.SetupTransport
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.WebAreaScreen
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SetupFlowModel
import dev.healthlog.android.stores.SetupStore
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every page of the setup behind the sign-in, and the card that is left of it. The answers of the server stand here, no request leaves the machine. */
class SetupCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private val aboutMe = """{"aboutMe":null,"conditions":"Hypertension","allergies":null,"coachFocus":"Sleep better","pendingQuestions":[],"updatedAt":"T1","maxChars":4000,"fieldMaxChars":500}"""
    private val answers = mapOf(
        "GET /api/coach/about-me" to aboutMe,
        "PUT /api/coach/about-me" to aboutMe,
        "GET /api/allergies" to """[{"id":"a-1","substance":"Penicillin"}]""",
        "GET /api/measurement-categories" to
            """{"version":1,"categories":[{"id":"vitals","labelKey":"vitals","order":0},{"id":"body","labelKey":"body","order":1}],"assignments":{}}""",
    )

    private fun container(): AppContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keychain = InMemoryKeychain(mapOf(KeychainKey.serverURL to "https://health.example.org", KeychainKey.userID to "user-1", KeychainKey.authToken to "bearer-1"))
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val data = answers["${request.method} ${request.url.encodedPath}"]
            val body = if (data == null) """{"data":null,"error":"refused","meta":{"errorCode":"setup.test"}}""" else """{"data":$data,"error":null}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (data == null) 422 else 200).message("")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return AppContainer(
            environment = AppEnvironment.resolve(keychain),
            keychain = keychain,
            defaults = InMemoryUserDefaults(),
            networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(context) },
            webAuthenticationDriver = null,
            httpClient = client,
        )
    }

    @Composable
    private fun Step(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().background(HLColor.background).statusBarsPadding()) { content() }

    private fun ComposeContentTestRule.waitFor(tag: String) = waitUntil(10_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    // MARK: - The two questions of the phone

    /** The order of the rows comes from the server, after the page. */
    private fun ComposeContentTestRule.waitForTheOrder(of: AppContainer) = waitUntil(10_000) { of.measurementCategoriesRepo.cacheState }

    @Test
    fun healthConnect() {
        val container = container()
        val screen = capture("onboarding-health-connect", before = { waitForTheOrder(of = container) }) {
            Step { HealthKitPermissionStep(container, FakeOnboardingPermissions(), onNext = {}, onSkip = {}) }
        }
        assertTrue(screen.elements.any { it.id == "onboarding.healthKit.connect" } && screen.elements.any { it.id == "onboarding.healthKit.skip" })
    }

    /** The first time on this phone, with the separate sync app beside it. */
    @Test
    fun healthConnectWithDetours() {
        val permissions = FakeOnboardingPermissions(detours = OnboardingPermissions.HealthDetour.entries.toSet())
        val container = container()
        val screen = capture("onboarding-health-connect-uebernahme", before = {
            waitForTheOrder(of = container)
            waitFor("onboarding.healthKit.detours")
        }) {
            Step { HealthKitPermissionStep(container, permissions, onNext = {}, onSkip = {}) }
        }
        assertTrue(screen.elements.any { it.id == "onboarding.healthKit.detours" })
    }

    /** While the person is in the browser the button turns, and a second tap asks nothing. */
    @Test
    fun healthConnectUnderWay() {
        val permissions = FakeOnboardingPermissions(health = null)
        val container = container()
        capture("onboarding-health-connect-laeuft", before = {
            waitForTheOrder(of = container)
            onNodeWithTag("onboarding.healthKit.connect").performClick()
            waitUntil(10_000) {
                // The tap is answered by the main thread, which only a look at the page lets run.
                waitForIdle()
                permissions.asked.isNotEmpty()
            }
        }) { Step { HealthKitPermissionStep(container, permissions, onNext = {}, onSkip = {}) } }
        assertEquals(listOf("health allTime"), permissions.asked)
    }

    @Test
    fun healthConnectWindow() {
        val container = container()
        capture("onboarding-health-connect-zeitraum", before = {
            waitForTheOrder(of = container)
            onNodeWithTag("backfillWindowPicker").performScrollTo()
        }) {
            Step { HealthKitPermissionStep(container, FakeOnboardingPermissions(), onNext = {}, onSkip = {}) }
        }
    }

    @Test
    fun healthConnectFailed() {
        val permissions = FakeOnboardingPermissions(health = OnboardingPermissionOutcome.failed)
        var next = 0
        val container = container()
        val screen = capture("onboarding-health-connect-fehler", before = {
            waitForTheOrder(of = container)
            onNodeWithTag("onboarding.healthKit.connect").performClick()
            waitFor("onboarding.healthKit.retry")
        }) { Step { HealthKitPermissionStep(container, permissions, onNext = { next += 1 }, onSkip = {}) } }
        assertTrue(screen.elements.any { it.id == "onboarding.healthKit.denied" })
        assertEquals("a no keeps the page", 0, next)
        assertEquals(listOf("health allTime"), permissions.asked)
    }

    @Test
    fun notifications() {
        capture("onboarding-notifications") { Step { NotificationsPermissionStep(FakeOnboardingPermissions(), onNext = {}, onSkip = {}) } }
    }

    @Test
    fun notificationsDeclined() {
        val screen = capture("onboarding-notifications-abgelehnt", before = {
            onNodeWithTag("onboarding.notifications.allow").performClick()
            waitFor("onboarding.notifications.openSettings")
        }) { Step { NotificationsPermissionStep(FakeOnboardingPermissions(notifications = false), onNext = {}, onSkip = {}) } }
        assertTrue(screen.elements.any { it.id == "onboarding.notifications.denied" } && screen.elements.any { it.id == "onboarding.notifications.continue" })
    }

    /** Whoever says "Later" is not asked again right after the setup. */
    @Test
    fun `later is written down on both pages`() {
        var later = 0
        val permissions = FakeOnboardingPermissions(owesOnTime = true)
        drive({ Step { NotificationsPermissionStep(permissions, onNext = { later += 1 }, onSkip = { later += 1 }) } }) {
            onNodeWithTag("onboarding.notifications.skip").performClick()
            waitForIdle()
            assertEquals(listOf("notifications later"), permissions.asked)
            onNodeWithTag("onboarding.notifications.allow").performClick()
            waitFor("onboarding.onTime.skip")
            onNodeWithTag("onboarding.onTime.skip").performClick()
            waitForIdle()
        }
        assertEquals(listOf("notifications later", "notifications", "onTime later"), permissions.asked)
        assertEquals(2, later)
    }

    /** The second right of Android follows at once, on the same step. */
    @Test
    fun onTime() {
        val permissions = FakeOnboardingPermissions(owesOnTime = true)
        var next = 0
        capture("onboarding-puenktlich", before = {
            onNodeWithTag("onboarding.notifications.allow").performClick()
            waitFor("onboarding.onTime.allow")
        }) { Step { NotificationsPermissionStep(permissions, onNext = { next += 1 }, onSkip = {}) } }
        assertEquals(0, next)
        assertEquals(listOf("notifications"), permissions.asked)
    }

    // MARK: - The questions about the account

    @Test
    fun assistant() {
        val container = container()
        val screen = capture("onboarding-ai-source") { Step { AISourceStep(container, onNext = {}, onSkip = {}) } }
        assertEquals(listOf("aiSourceChoice.none", "aiSourceChoice.online", "aiSourceChoice.byoKey"), screen.elements.mapNotNull { it.id }.filter { it.startsWith("aiSourceChoice.") })
    }

    @Test
    fun assistantOnline() {
        val container = container()
        capture("onboarding-ai-source-online", before = { onNodeWithTag("aiSourceChoice.online").performScrollTo().performTouchInput { click(topCenter + Offset(0f, 20f)) } }) {
            Step { AISourceStep(container, onNext = {}, onSkip = {}) }
        }
        assertTrue("the wish waits for its consent", container.aiConsentStore.isOnlineIntentPending)
    }

    /** What the server has stands in the fields, so walking the setup again takes nothing away. */
    private fun ComposeContentTestRule.waitForTheFields() = waitUntil(10_000) { onAllNodes(hasText("Penicillin")).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun anamnesis() {
        val screen = capture("onboarding-anamnesis", before = { waitForTheFields() }) { Step { AnamnesisStep(remember { container() }, onNext = {}, onSkip = {}) } }
        assertTrue(screen.elements.any { it.id == "onboarding.anamnesis.goals" })
    }

    /** The server takes the conditions and refuses the allergy: what it refused stays in the field. */
    @Test
    fun anamnesisPartlySaved() {
        val screen = capture("onboarding-anamnesis-teilweise", before = {
            waitForTheFields()
            onNodeWithTag("onboarding.anamnesis.allergies").performScrollTo().performTextReplacement("Penicillin, Pollen")
            onNodeWithTag("onboarding.anamnesis.continue").performClick()
            waitFor("onboarding.anamnesis.partialFailure")
        }) { Step { AnamnesisStep(remember { container() }, onNext = {}, onSkip = {}) } }
        assertTrue(screen.elements.any { it.id == "onboarding.anamnesis.partialFailure" })
    }

    /** Four lines, then the text scrolls inside: the next card and the buttons stay where they are. */
    @Test
    fun anamnesisLongText() {
        val screen = capture("onboarding-anamnesis-lang", before = {
            waitForTheFields()
            onNodeWithTag("onboarding.anamnesis.goals").performTextReplacement(List(9) { "Zeile ${it + 1}" }.joinToString("\n"))
        }) { Step { AnamnesisStep(remember { container() }, onNext = {}, onSkip = {}) } }
        val goals = screen.elements.single { it.id == "onboarding.anamnesis.goals" }.frame.height
        assertTrue("$goals", goals in 60.0..(4 * 24.0 * screen.fontScale))
    }

    @Test
    fun baselineProfile() {
        capture("onboarding-profil") { Step { BaselineProfileStep(remember { container() }, onNext = {}, onSkip = {}) } }
    }

    @Test
    fun baselineProfileInvalid() {
        val screen = capture("onboarding-profil-fehler", before = {
            onNodeWithTag("onboarding.baselineProfile.hasDateOfBirth").performScrollTo().performClick()
            onNodeWithTag("onboarding.baselineProfile.height").performScrollTo().performTextInput("17")
            onNodeWithTag("onboarding.baselineProfile.continue").performClick()
        }) { Step { BaselineProfileStep(remember { container() }, onNext = {}, onSkip = {}) } }
        assertTrue(screen.elements.any { it.id == "onboarding.baselineProfile.invalidHeight" })
    }

    // MARK: - The setup of the server

    private class Transport(private val ledger: SetupLedger, private val refuses: Boolean = false) : SetupTransport {
        override suspend fun state(): SetupState = throw HLError.Offline
        override suspend fun setCardDismissed(dismissed: Boolean): SetupState = throw HLError.Server(403, "setup.demo", "demo")
        override suspend fun ledger() = ledger
        override suspend fun answer(answer: SetupAnswer): SetupLedger = if (refuses) throw HLError.Offline else ledger
        override suspend fun serverFeatures(): List<String>? = null
    }

    private fun state(current: String, tasks: List<SetupState.TaskRow> = emptyList()) = SetupState(
        SetupState.Person(
            status = SetupState.FlowStatus.pending,
            currentStep = current,
            segments = listOf("you" to listOf("who", "areas", "units", "profile"), "sources" to listOf("sources"), "reminders" to listOf("reminders"), "ai" to listOf("ai"))
                .map { (id, screens) -> SetupState.Segment(id, screens.map { SetupState.Screen(it, SetupState.ScreenStatus.pending) }) },
            planned = true,
            cardShown = true,
            tasks = tasks,
        ),
    )

    private fun flow(current: String, ledger: SetupLedger = SetupLedger(), refuses: Boolean = false) =
        SetupFlowModel(Transport(ledger, refuses), includesHealthKit = true).also { runBlocking { it.begin(state(current), owesDeviceScreens = false) } }

    @Composable
    private fun Flow(model: SetupFlowModel, closes: Boolean = false) =
        SetupFlowView(model, remember { container() }, FakeOnboardingPermissions(), onFinished = {}, onClose = if (closes) ({}) else null)

    @Test
    fun who() {
        val model = flow("who")
        val screen = capture("setup-who") { Flow(model) }
        assertTrue(screen.elements.any { it.id == "setup.flow" })
        assertTrue("the first page has no way back", screen.elements.none { it.id == "setup.flow.back" })
    }

    @Test
    fun areas() {
        val model = flow("areas", SetupLedger(SetupLedger.Needs(areas = listOf("blood-pressure", "sleep"))))
        val screen = capture("setup-areas") { Flow(model, closes = true) }
        assertTrue(screen.elements.any { it.id == "setup.flow.back" } && screen.elements.any { it.id == "setup.flow.close" })
    }

    @Test
    fun units() {
        val model = flow("units", SetupLedger(SetupLedger.Needs(areas = listOf("glucose"))))
        capture("setup-units") { Flow(model) }
    }

    @Test
    fun profile() {
        val model = flow("profile")
        capture("setup-profile") { Flow(model) }
    }

    /** Before the first page is known. */
    @Test
    fun flowWithoutAPage() {
        capture("setup-laden") { Flow(SetupFlowModel(Transport(SetupLedger()), includesHealthKit = true)) }
    }

    @Test
    fun answerRefused() {
        val model = flow("profile", refuses = true)
        val screen = capture("setup-fehler", before = {
            runBlocking { model.submit(SetupAnswer.Confirm(managedRecordId = null)) }
            waitFor("setup.flow.failed")
        }) { Flow(model) }
        assertTrue(screen.elements.any { it.id == "setup.flow.failed" })
    }

    // MARK: - The card

    // Late: the words are those of the variant, and that is set up after the test is made.
    private val rows by lazy {
        SetupTaskPresentation.rows(
            listOf(
                SetupState.TaskRow("resume", SetupState.TaskStatus.todo),
                SetupState.TaskRow("medication", SetupState.TaskStatus.done),
                SetupState.TaskRow("second-factor", SetupState.TaskStatus.warning, deadlineDate = "2026-12-01"),
                SetupState.TaskRow("about-you", SetupState.TaskStatus.todo),
                SetupState.TaskRow("reading", SetupState.TaskStatus.todo),
                SetupState.TaskRow("source", SetupState.TaskStatus.todo),
                SetupState.TaskRow("second-channel", SetupState.TaskStatus.todo),
                SetupState.TaskRow("coach", SetupState.TaskStatus.declined, value = "off"),
            ),
            resumesNatively = true,
        )
    }

    @Test
    fun card() {
        val screen = capture("setup-card") { HLPage { SetupCard(rows, onOpen = {}, onHide = {}) } }
        assertTrue(screen.elements.any { it.id == "setup.card" })
    }

    /** Where it stands until the start page is here. What the card leaves no room for has to scroll, not shrink. */
    @Test
    fun cardOnTheStartPage() {
        val screen = capture("setup-card-start", before = { onNodeWithTag("webArea.open").performScrollTo() }) {
            WebAreaScreen(localizedString("Home"), "house", WebArea.home, remember { container() }.configuredServer, cards = { SetupCard(rows, onOpen = {}, onHide = {}) })
        }
        assertTrue(screen.elements.single { it.id == "webArea.open" }.frame.height >= 44)
    }

    /** With the settled rows unfolded, and with the word that hiding it did not work. */
    @Test
    fun cardUnfolded() {
        val screen = capture("setup-card-unfolded", before = { onNodeWithTag("setup.card.toggleDone").performScrollTo().performClick() }) {
            HLPage { SetupCard(rows, hideFailure = SetupStore.DismissFailure.failed, onOpen = {}, onHide = {}) }
        }
        assertEquals("every row stands there", rows.size, screen.elements.count { it.id.orEmpty().startsWith("setup.card.task.") })
        assertTrue(screen.elements.any { it.id == "setup.card.hideFailure" })
    }

    @Test
    fun cardOnTheDemo() {
        capture("setup-card-demo") { HLPage { SetupCard(rows.take(3), hideFailure = SetupStore.DismissFailure.demo, onOpen = {}, onHide = {}) } }
    }
}
