package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.models.ProfilePatch
import dev.healthlog.android.models.WeightUnit
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.DisclaimerAckRepository
import dev.healthlog.android.repositories.InsightsTargetsRepository
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.repositories.MfaEnrollmentRepository
import dev.healthlog.android.repositories.ModuleGateRepository
import dev.healthlog.android.repositories.OnboardingTourRepository
import dev.healthlog.android.repositories.OutboxDiscardNotice
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.repositories.SyncStateRepository
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.services.invalidateAuthMeSnapshot
import dev.healthlog.android.testing.guards.assertClearsEverything
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import java.util.concurrent.Executors
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Each store is filled in every field and then has to be like a new one. A field added later fails here until it is filled too. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LogoutClearTest {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val running = "true only while a request runs, and the one who started it takes it back"
    private val wiring = "set once by the container, holds nothing of an account"

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        letGoOfMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private fun coordinator() = SWRCoordinator(
        SWRCache.makeInMemory(context),
        object : ReachabilityProviding {
            override val isOnlineStream = MutableStateFlow(true)
            override suspend fun isCurrentlyOnline() = true
        },
    )

    @Test
    fun undoCoordinator() = assertClearsEverything(
        create = { UndoCoordinator() },
        fill = { it.enqueue("Lisinopril deleted") {} },
        clear = { it.clearOnLogout() },
        kept = mapOf("lastDismissReason" to "empty while an undo stands, and checked by the store's own code"),
    )

    @Test
    fun moduleGate() {
        server.answer = {
            Answer.data("""{"modules":{"labs":false},"moduleAccess":{"labs":"disabled"},"features":{"trackIntake":true},"ai":{"capabilities":{}}}""")
        }
        assertClearsEverything(
            create = { ModuleGate(ModuleGateRepository(World(server).api)) },
            fill = { onMain { it.load() } },
            clear = { it.clearOnLogout() },
            kept = mapOf("modulesObservers" to wiring, "aiCapabilityGate" to wiring),
        )
    }

    @Test
    fun insightsStore() {
        var down = false
        server.answer = {
            if (down) Answer.refusal(422, "insights.comprehensive") else Answer.data("""{"bpPctInTarget":71.6,"bpClassification":{"category":"Hypertension grade 1"}}""")
        }
        assertClearsEverything(
            // Without a cache every load asks the server.
            create = { InsightsStore(MetricInsightsRepository(World(server).api)) },
            fill = {
                onMain {
                    it.load()
                    down = true
                    it.load()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "generation" to "counts the sign-outs, the clear itself moves it"),
        )
    }

    @Test
    fun insightsTargetsStore() {
        var down = false
        server.answer = {
            if (down) {
                Answer.refusal(422, "insights.targets")
            } else {
                Answer.data("""{"targets":[],"pageSummary":{"targetsMetThisWeek":0,"totalTargets":0}}""")
            }
        }
        lateinit var repo: InsightsTargetsRepository
        assertClearsEverything(
            create = {
                repo = InsightsTargetsRepository(World(server).api)
                InsightsTargetsStore(repo)
            },
            fill = {
                onMain {
                    it.load()
                    // Without the server and without an answer to fall back on.
                    repo.invalidateCache()
                    down = true
                    it.load()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "inFlight" to running),
        )
    }

    @Test
    fun settingsStore() {
        val registry = AuthenticatedSessionLeaseRegistry().apply { activate(ownerID = "hermetic-user") }
        server.answer = {
            if (it.url.encodedPath == "/api/user/profile") {
                Answer.data("""{"username":"hermetic","timezone":"Asia/Seoul"}""")
            } else {
                Answer.data("""{"unitPreference":"imperial","glucoseUnit":"mmol/L","timezone":"Asia/Seoul"}""")
            }
        }
        val moment = HLClock.now()
        assertClearsEverything(
            create = {
                SettingsStore(SettingsRepository(World(server).api), InMemoryUserDefaults(), coordinator(), registry, userIDProvider = { "hermetic-user" })
            },
            fill = {
                onMain {
                    it.load()
                    it.weightUnit = WeightUnit.lb
                    server.answer = { Answer(422, """{"data":null,"error":"refused","details":{"issues":[{"path":"heightCm","code":"too_big"}]}}""") }
                    it.updateProfile(ProfilePatch(heightCm = RecordPatchField.Set(999)))
                    // Later, without the server: the stored answer and an error.
                    server.answer = { Answer.refusal(422, "user.profile") }
                    HLClock.hold(moment.plusSeconds(3600), HLClock.zone())
                    try {
                        it.load()
                    } finally {
                        HLClock.release()
                    }
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf(
                "isLoading" to running, "onProfileTimeZoneChange" to wiring,
                "weightUnitOverride" to "a choice for this device, not of the account",
            ),
        )
    }

    @Test
    fun syncStateStore() {
        val counts = "the outbox and the requests report their own counts; they settle again after the sign-out"
        server.answer = { Answer.data(SYNC_STATE) }
        assertClearsEverything(
            create = { SyncStateStore(SyncStateRepository(World(server).api), minimumSyncingHold = Duration.ZERO, doneHold = 1.hours) },
            fill = {
                onMain {
                    it.handshake()
                    it.noteOutboxPending(2)
                    it.noteOutboxPending(0)
                    it.noteOutboxPending(1)
                    it.noteOutboxPending(0)
                    it.noteDiscarded(listOf(OutboxDiscardNotice("takeMedication", OutboxDiscardNotice.Reason.serverRejected)))
                }
            },
            clear = { onMain { it.clearOnLogout() } },
            kept = mapOf(
                "isLoading" to running, "error" to "stands only after a failed exchange, and cleared by the same function",
                "showsDrainConfirmation" to "taken back by the write that was given up", "pendingOutboxCount" to counts,
                "activeRevalidationCount" to counts, "outboxPendingSince" to counts, "outboxObservationTask" to wiring,
                "revalidationObservationTask" to wiring, "handshakeGeneration" to "only counts up",
            ),
        )
    }

    @Test
    fun alreadyTakenNoticeStore() = assertClearsEverything(
        create = { AlreadyTakenNoticeStore(InMemoryUserDefaults()) },
        fill = {
            onMain {
                it.isVisible = true
                it.show(MedicationAlreadyTaken(takenAt = HLClock.now(), source = "web"))
            }
        },
        clear = { onMain { it.clearOnLogout() } },
        kept = mapOf("hold" to wiring),
    )

    @Test
    fun medicationsStore() {
        server.answer = {
            when (it.url.encodedPath) {
                "/api/medications" -> Answer.data("""[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"schedules":[]}]""")
                "/api/medications/intake" ->
                    if (it.url.queryParameter("scope") == "today") {
                        Answer.data("""[{"id":"intake-1","medicationId":"med-1","scheduledAt":"2026-12-23T06:00:00.000Z","status":"pending"}]""")
                    } else {
                        Answer.data("""[{"date":"2026-12-22T00:00:00.000Z","scheduled":1,"taken":1}]""")
                    }
                else -> Answer.data("{}")
            }
        }
        val counter = "only ever counts up, so that a late answer is told from a new one"
        assertClearsEverything(
            create = { World(server).let { MedicationsStore(MedicationsRepository(it.api, it.outbox), capabilityDefaults = InMemoryUserDefaults()) } },
            fill = { store ->
                onMain { store.load() }
                val now = HLClock.now()
                store.listLayout = store.listLayout.copy(order = listOf("med-1"))
                store.complianceCardSnapshots = mapOf("med-1" to MedicationsStore.ComplianceCardSnapshot(rate7 = 90, rate30 = 80))
                store.isEmptyUnconfirmed = true
                store.error = HLError.Offline
                store.doseConfirmation = DoseStateConfirmation(asOf = now, isStale = true)
                store.dayBefore = DayBefore("2026-12-22")
                store.medicationsFanoutTask = Job()
                store.complianceRefreshTask = Job()
                store.foregroundRevalidationTask = Job()
                store.beginMark("intake-1")
                store.failedComplianceFetchIDs = setOf("med-1")
                store.lastComplianceFanoutIDs = setOf("med-1")
                store.lastComplianceFanoutAt = now
                store.lastFreshTodayIntakesAt = now
                store.recordForegroundLoad(at = now)
                store.dosesSettledByOutbox = 1
            },
            clear = { store -> onMain { store.clearOnLogout() } },
            kept = mapOf(
                "isLoading" to running,
                "isShowingStaleCache" to "true only between a stored and a fresh answer",
                "inFlightComplianceFetchIDs" to running,
                "mutationGeneration" to counter,
                "freshTodayIntakesDeliveries" to counter,
                "foregroundRevalidationGeneration" to counter,
                "authenticatedSessionRegistry" to wiring,
                "authenticatedSessionOwnerProvider" to wiring,
                "ownsAuthenticatedSessionRegistry" to wiring,
                "profileTimeZoneProvider" to wiring,
                "derivedIntakeSynthesisEnabledProvider" to wiring,
                "onIntakesDidChange" to wiring,
                "onDoseTakenBack" to wiring,
                "onMedicationsDidChange" to wiring,
            ),
        )
    }

    @Test
    fun onboardingTourStore() {
        server.answer = { Answer.data("""{"onboardingTourCompleted":true}""") }
        assertClearsEverything(
            create = { OnboardingTourStore(OnboardingTourRepository(World(server).api), InMemoryUserDefaults()) },
            fill = { onMain { it.refresh(PostAuthenticationRouteInput.Owner(id = "hermetic-user", generation = 1)) } },
            clear = { it.clearOnLogout() },
        )
    }

    @Test
    fun disclaimerAckStore() {
        server.answer = { Answer.data("""{"disclaimerAcknowledgedAt":"2026-08-20T10:00:00.000Z"}""") }
        assertClearsEverything(
            create = { DisclaimerAckStore(DisclaimerAckRepository(World(server).api)) },
            fill = {
                onMain {
                    it.refresh()
                    server.answer = { Answer.refusal(422, "onboarding.disclaimer") }
                    it.acknowledge()
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isAcknowledging" to running),
        )
    }

    @Test
    fun mfaEnrollmentGateStore() {
        assertClearsEverything(
            create = {
                val api = World(server).api
                MfaEnrollmentGateStore(
                    MfaEnrollmentRepository(api),
                    MfaEnrollmentHoldControl(
                        engage = {}, release = {}, isHeld = { true },
                        forgetAccountRead = { withContext(api.isolation) { api.invalidateAuthMeSnapshot() } },
                    ),
                    InMemoryUserDefaults(),
                )
            },
            fill = {
                onMain {
                    server.answer = { Answer.data("""{"mfaEnrollment":{"state":"required","dueAt":"2026-11-01T00:00:00.000Z"}}""") }
                    it.recheck(userInitiated = true)
                    server.answer = { Answer.refusal(422, "auth.me") }
                    it.recheck(userInitiated = true)
                }
            },
            clear = { onMain { it.clearOnLogout() } },
            kept = mapOf(
                "isRechecking" to running,
                "graceDueAt" to "stands only while no factor is demanded, which the other fields say here; cleared by the same function",
            ),
        )
    }

    private companion object {
        const val SYNC_STATE = """{"userId":"hermetic-user","timezone":"Europe/Berlin","lastSyncedAt":null,"serverNow":"2026-12-23T12:00:00.000Z",""" +
            """"measurements":{"lastUpdatedAt":null,"liveCount":3,"tombstonedCount":0}}"""
    }
}
