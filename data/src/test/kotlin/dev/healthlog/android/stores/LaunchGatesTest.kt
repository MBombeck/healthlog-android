package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.AuthMeMfaEnrollment
import dev.healthlog.android.repositories.AuthMeOnboarding
import dev.healthlog.android.repositories.DisclaimerAckRepository
import dev.healthlog.android.repositories.MfaEnrollmentRepository
import dev.healthlog.android.repositories.MfaEnrollmentStatus
import dev.healthlog.android.repositories.OnboardingTourRepository
import dev.healthlog.android.repositories.TourUpdateBody
import dev.healthlog.android.services.engageMfaEnrollmentHold
import dev.healthlog.android.stores.PostAuthenticationRouteInput.CachedCompletion
import dev.healthlog.android.stores.PostAuthenticationRouteInput.Owner
import dev.healthlog.android.stores.PostAuthenticationRouteInput.ServerCompletion
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import java.time.Instant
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What stands between a sign-in and the app: whether the setup is done, the
 * medical notice, the second factor. Cases of `AccountSetupCompletenessTests`,
 * `OnboardingTourStoreTests`, `DisclaimerAckStoreTests`, `MfaEnrollmentGateTests`
 * and `MfaGateFollowsHoldTests`, against a real server on this machine.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LaunchGatesTest {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val owner = Owner(id = "owner-a", generation = 1)
    private val defaults = InMemoryUserDefaults()

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        Dispatchers.resetMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private fun tour() = OnboardingTourStore(OnboardingTourRepository(World(server).api), defaults)

    // MARK: - The setup

    @Test
    fun `an account set up in the browser is done, although nobody set the marker`() = onMain {
        server.answer = {
            Answer.data("""{"onboardingTourCompleted":false,"onboardingCompletedAt":"2026-08-20T10:00:00.000Z","heightCm":172,"gender":"FEMALE"}""")
        }
        val store = tour()
        store.refresh(owner)
        assertEquals(ServerCompletion.completed, store.resolution)
        assertTrue(store.isCompleted)
    }

    @Test
    fun `a new account is not done, and null is no evidence`() = onMain {
        server.answer = {
            Answer.data("""{"onboardingTourCompleted":false,"onboardingCompletedAt":null,"heightCm":null,"dateOfBirth":null,"gender":""}""")
        }
        val store = tour()
        store.refresh(owner)
        assertEquals(ServerCompletion.incomplete, store.resolution)
        assertFalse(store.isCompleted)
        assertEquals(PostAuthenticationRoute.setup, PostAuthenticationRouteResolver.resolve(ServerCompletion.incomplete, store.evidence))
    }

    @Test
    fun `every combination of marker and evidence has its answer`() {
        for (marker in listOf(true, false, null)) for (record in listOf(true, false)) for (substance in listOf(true, false)) {
            val expected = when {
                marker == true || record || substance -> ServerCompletion.completed
                marker == false -> ServerCompletion.incomplete
                else -> ServerCompletion.endpointAbsent
            }
            assertEquals(expected, OnboardingTourStore.classifySetupCompletion(AuthMeOnboarding(marker, record, substance)))
        }
    }

    @Test
    fun `without an answer the app asks again, unless this very account was done before`() = onMain {
        server.answer = { Answer.refusal(422, "auth.me") }
        val store = tour()
        store.refresh(owner)
        assertEquals(ServerCompletion.unavailable, store.resolution)
        assertEquals(PostAuthenticationRoute.retryCompletionLookup, PostAuthenticationRouteResolver.resolve(ServerCompletion.unavailable, store.evidence))

        server.answer = { Answer.data("""{"onboardingTourCompleted":true}""") }
        store.refresh(owner)
        server.answer = { Answer.refusal(422, "auth.me") }
        val later = tour()
        later.refresh(owner)
        assertEquals(CachedCompletion.SameAccount(completed = true), later.evidence)
        assertTrue(later.isCompleted)

        // Nobody else profits from it.
        val other = tour()
        other.refresh(Owner(id = "owner-b", generation = 2))
        assertEquals(CachedCompletion.OtherAccount(completed = true), other.evidence)
        assertFalse(other.isCompleted)
    }

    @Test
    fun `finishing is told to the server once, and signing out forgets it for every account`() = onMain {
        server.answer = { Answer.data("""{"onboardingTourCompleted":true,"progress":null}""") }
        val store = tour()
        store.markCompleted(owner)
        store.markCompleted(owner)
        assertEquals(listOf("POST /api/onboarding/tour"), server.asked)
        assertEquals("""{"completed":true,"outcome":"completed"}""", server.requests.single().body?.utf8())
        assertTrue(store.isCompleted)
        store.clearOnLogout()
        assertTrue(defaults.keys.none { it.startsWith(OnboardingTourStore.cacheKey) })
    }

    @Test
    fun `a value from before accounts were told apart counts only for a server without the field`() = onMain {
        defaults.set(true, forKey = OnboardingTourStore.cacheKey)
        server.answer = { Answer.refusal(422, "auth.me") }
        val store = tour()
        store.refresh(owner)
        assertEquals(CachedCompletion.Absent, store.evidence)
        server.answer = { Answer.data("""{"username":"x"}""") }
        store.refresh(owner)
        assertEquals(ServerCompletion.endpointAbsent, store.resolution)
        assertTrue(store.isCompleted)
    }

    @Test
    fun `a reset leaves out what it does not say`() = assertEquals("""{"completed":false}""", encodeJSON(TourUpdateBody(completed = false)).decodeToString())

    // MARK: - The medical notice

    @Test
    fun `the notice comes up only on a clear no, and goes with the confirmation`() = onMain {
        server.answer = { Answer.refusal(422, "auth.me") }
        val store = DisclaimerAckStore(DisclaimerAckRepository(World(server).api))
        store.refresh()
        assertFalse(DisclaimerAckStore.shouldGate(store.hasLoaded, store.isAcknowledged))

        server.answer = {
            if (it.method == "POST") Answer.data("""{"acknowledgedVersion":"2026-06-18"}""") else Answer.data("""{"disclaimerAcknowledgedAt":null}""")
        }
        store.refresh()
        assertTrue(DisclaimerAckStore.shouldGate(store.hasLoaded, store.isAcknowledged))
        store.acknowledge()
        assertFalse(DisclaimerAckStore.shouldGate(store.hasLoaded, store.isAcknowledged))
        assertEquals("""{"version":"2026-06-18"}""", server.requests.last().body?.utf8())
    }

    // MARK: - The second factor

    @Test
    fun `the page follows the hold of the client and never the word required alone`() = onMain {
        server.answer = { Answer.data("""{"mfaEnrollment":{"state":"required","dueAt":"2026-11-01T00:00:00.000Z"}}""") }
        val api = World(server).api
        val store = MfaEnrollmentGateStore(MfaEnrollmentRepository(api), MfaEnrollmentHoldControl.live(api), defaults)
        store.refresh()
        assertTrue(store.isRequired)
        assertEquals(Instant.parse("2026-11-01T00:00:00Z"), store.requiredSinceDueAt)
        assertFalse(MfaEnrollmentGateStore.shouldGate(store.hasLoaded, store.isEnforcedByServer))
        assertTrue(MfaEnrollmentGateStore.showsRequiredNotice(store.hasLoaded, store.isRequired, store.isEnforcedByServer))

        api.engageMfaEnrollmentHold()
        store.syncWithHold()
        assertTrue(MfaEnrollmentGateStore.shouldGate(store.hasLoaded, store.isEnforcedByServer))
        assertFalse(store.recheck(userInitiated = true))
        assertTrue(store.recheckFoundNoFactor)

        // The factor is there now.
        server.answer = { Answer.data("""{"mfaEnrollment":{"state":"none","dueAt":null}}""") }
        assertTrue(store.recheck())
        assertFalse(store.isEnforcedByServer)
        assertFalse(store.recheckFoundNoFactor)
    }

    @Test
    fun `an unknown state is no answer, and an older server answers with its cookie`() = onMain {
        val repo = MfaEnrollmentRepository(World(server).api)
        server.answer = { Answer.data("""{"mfaEnrollment":{"state":"paused"}}""") }
        assertEquals(MfaEnrollmentStatus.Unknown, repo.fetchEnrollment())
        val older = MfaEnrollmentRepository(World(server).api)
        server.answer = { Answer.data("{}").copy(headers = mapOf("Set-Cookie" to "hl_mfa_enroll=required; Path=/; Secure")) }
        assertEquals(MfaEnrollmentStatus.Required, older.fetchEnrollment())
        assertFalse(MfaEnrollmentRepository.isEnrollmentPending("hl_mfa_enroll=; Max-Age=0"))
        assertFalse(MfaEnrollmentRepository.isEnrollmentPending("hl_session=required"))
        assertNull(decodeJSON<AuthMeMfaEnrollment>("{}".encodeToByteArray()).status)
        assertEquals(MfaEnrollmentStatus.Unknown, decodeJSON<AuthMeMfaEnrollment>("""{"mfaEnrollment":"soon"}""".encodeToByteArray()).reading?.status)
    }

    @Test
    fun `the quiet notice shows until the deadline and stays away once it was hidden`() {
        val now = Instant.parse("2026-12-01T00:00:00Z")
        val due = now.plusSeconds(86_400)
        assertTrue(MfaEnrollmentGateStore.showsGraceNotice(due, isRequired = false, dismissedDueAt = "", now = now))
        assertFalse(MfaEnrollmentGateStore.showsGraceNotice(due, isRequired = false, MfaEnrollmentGateStore.graceDismissalToken(due), now))
        assertFalse(MfaEnrollmentGateStore.showsGraceNotice(now, isRequired = false, dismissedDueAt = "", now = now))
    }
}
