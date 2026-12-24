package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * From `DashboardStoreSettleStabilityTests.swift` and `DashboardStorePolicyTickTests.swift`.
 * The moment the first read ended stays: coming back to the page must not
 * bring the hidden tiles up again for a moment.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DashboardStoreSettleStabilityTests {
    @get:Rule
    val server = TestServer()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val first = Instant.ofEpochSecond(1_700_000_000)
    private val world by lazy { World(server) }
    private val store by lazy { DashboardStore(DashboardRepository(world.api)) }

    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        server.answer = { request ->
            Answer.data(if (request.url.encodedPath.endsWith("/series")) """{"series":{"kind":"WEIGHT","points":[]}}""" else """{"measurements":[]}""")
        }
    }

    @After
    fun releaseMain() {
        // The look that is still to come belongs to this test.
        onMain { store.clearOnLogout() }
        Dispatchers.resetMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    private suspend fun refresh(after: Double) = store.refreshMetricStates(
        kinds = listOf(MetricKind.weight, MetricKind.pulse), measurementsRepo = MeasurementsRepository(world.api), now = first.addingTimeInterval(after),
    )

    @Test
    fun successiveRefreshesPreserveSettleTimestamp() = onMain {
        refresh(after = 0.0)
        assertEquals(first, store.fanOutSettledAt)
        refresh(after = 45.0)
        assertEquals(first, store.fanOutSettledAt)
    }

    @Test
    fun successiveFailuresPreserveSettleTimestamp() = onMain {
        server.answer = { Answer(500, "{}") }
        refresh(after = 0.0)
        assertEquals("a read that failed is over as well", first, store.fanOutSettledAt)
        refresh(after = 45.0)
        assertEquals(first, store.fanOutSettledAt)
        assertTrue(store.metricStates.isEmpty())
    }

    @Test
    fun pullToRefreshReopensSettleAnchor() = onMain {
        refresh(after = 0.0)
        store.resetMetricStatesForRefresh()
        assertNull(store.fanOutSettledAt)
        assertTrue(store.metricStates.isEmpty())
        refresh(after = 120.0)
        assertEquals(first.addingTimeInterval(120.0), store.fanOutSettledAt)
    }

    @Test
    fun clearOnLogoutResetsSettleAnchor() = onMain {
        refresh(after = 0.0)
        store.clearOnLogout()
        assertNull(store.fanOutSettledAt)
        assertEquals(0, store.policyTick)
    }

    /** Nothing else changes once the moment is over, so the page has to be told to look again. */
    @Test
    fun `the page looks again once the moment is over`() = onMain {
        refresh(after = 0.0)
        assertEquals(0, store.policyTick)
        repeat(500) { if (store.policyTick == 0) delay(10) }
        assertEquals(1, store.policyTick)
    }
}
