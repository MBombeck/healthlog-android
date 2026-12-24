package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.models.DailyBriefing
import dev.healthlog.android.models.DashboardBriefingRenderPolicy
import dev.healthlog.android.models.DashboardBriefingState
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.repositories.InsightsRepository
import dev.healthlog.android.util.HLError
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `DailyBriefingStoreTests.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DailyBriefingStoreTests {
    @get:Rule
    val server = TestServer()
    private val summary = "Everything within its range."
    private val written = Answer.data(
        """
        {
            "insights": {
                "summary": "$summary", "recommendations": [], "citations": [], "warnings": [],
                "dailyBriefing": {"paragraph": "Down by 4 mmHg to 132/86 since last week.", "keyFindings": []},
                "provider": "anthropic"
            },
            "cached": false, "legacyPayload": false
        }
        """,
    )
    private val old = DashboardSnapshotBriefing(
        briefing = DailyBriefing(paragraph = "Yesterday: 124/82, steady."), briefingState = DashboardBriefingState.Preparing,
        briefingUpdatedAt = Instant.ofEpochSecond(1_780_000_000), briefingStale = true,
    )
    private val store by lazy { DailyBriefingStore(InsightsRepository(World(server).api)) }

    @Before
    fun answer() {
        server.answer = { written }
    }

    @Test
    fun directFetchHappyPath() = runBlocking {
        store.load()
        assertEquals(listOf("GET /api/insights/generate"), server.asked)
        assertEquals(summary, store.summary)
        assertTrue(store.briefing?.paragraph.orEmpty().contains("132/86"))
        assertEquals("Anthropic", store.providerLabel)
        assertNull(store.error)
        assertNotNull(store.lastUpdatedAt)
    }

    /** Opening the page never lets the server write. The button does. */
    @Test
    fun refreshSetsForceFlag() = runBlocking {
        store.refresh()
        val request = server.requests.single()
        assertEquals("POST", request.method)
        assertTrue(request.body?.utf8().orEmpty().contains("\"force\":true"))
        assertEquals(summary, store.summary)
        assertFalse(store.isShowingStaleCache)
    }

    @Test
    fun errorPathPreservesPrevious() = runBlocking {
        store.load()
        server.answer = { Answer(503, """{"error":"down"}""") }
        store.refresh()
        assertEquals(summary, store.summary)
        assertNotNull(store.error)
        assertFalse(store.isGenerating)
    }

    @Test
    fun clearOnLogout() = runBlocking {
        store.snapshotFetch = { old }
        store.load()
        assertNotNull(store.snapshotBriefing)
        store.clearOnLogout()
        assertNull(store.response)
        assertNull(store.lastUpdatedAt)
        assertNull(store.snapshotBriefing)
        assertFalse(store.isShowingStaleCache)
    }

    @Test
    fun `the stored one is one of its day`() {
        val today = CacheKey.DailyBriefing(day = "2026-06-06")
        assertEquals(24 * 60 * 60.0, today.staleAfter, 0.0)
        assertEquals(today.persistentHash, CacheKey.DailyBriefing(day = "2026-06-06").persistentHash)
        assertNotEquals(today.persistentHash, CacheKey.DailyBriefing(day = "2026-06-07").persistentHash)
    }

    @Test
    fun `without a consent nobody is asked, and that is no error`() = runBlocking {
        store.consentGate = { false }
        store.load()
        store.refresh()
        assertEquals(emptyList<String>(), server.asked)
        assertNull(store.response)
        assertNull(store.error)
        assertNull(store.lastUpdatedAt)
    }

    @Test
    fun staleSnapshotBriefingSurfaces() = runBlocking {
        store.consentGate = { false }
        store.snapshotFetch = { old }
        store.load()
        assertNull(store.response)
        assertEquals("Yesterday: 124/82, steady.", store.briefing?.paragraph)
        assertEquals(old.briefingUpdatedAt, store.staleBriefingAsOf)
        assertFalse(store.isServerBriefingUnavailable)
    }

    @Test
    fun freshResponseMasksStaleCaption() = runBlocking {
        store.snapshotFetch = { old }
        store.load()
        assertTrue(store.briefing?.paragraph.orEmpty().contains("132/86"))
        assertNull(store.staleBriefingAsOf)
    }

    @Test
    fun noProviderSnapshotFlagsFallback() = runBlocking {
        store.consentGate = { false }
        store.snapshotFetch = { DashboardSnapshotBriefing(briefingState = DashboardBriefingState.NoProvider) }
        store.load()
        assertTrue(store.isServerBriefingUnavailable)
        assertNull(store.briefing)
        assertNull(store.staleBriefingAsOf)
        assertEquals(DashboardBriefingRenderPolicy.DeterministicFallback, store.snapshotRenderPolicy)
    }

    @Test
    fun snapshotFetchFailureIsSilent() = runBlocking {
        store.snapshotFetch = { throw HLError.Offline }
        store.load()
        assertNull(store.snapshotBriefing)
        assertEquals(summary, store.summary)
        assertNull(store.error)
    }
}
