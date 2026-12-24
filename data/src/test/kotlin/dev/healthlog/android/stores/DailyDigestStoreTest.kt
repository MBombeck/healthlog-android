package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.repositories.DailyDigestRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import kotlinx.coroutines.runBlocking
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

/** The morning beside the digest, from the store cases of `DailyMorningTests.swift`. How its cards look comes with the start page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DailyDigestStoreTest {
    @get:Rule
    val server = TestServer()
    private var morningStatus = 200
    private val store by lazy {
        DailyDigestStore(DailyDigestRepository(World(server).api, featureKeys = { null }), defaults = InMemoryUserDefaults())
            .apply { morningOffered = { true } }
    }

    @Before
    fun answer() {
        server.answer = { request ->
            when {
                request.url.encodedPath != DailyDigestRepository.morningPath -> Answer.data(
                    """{"score":{"value":78,"band":"green"},"line":"A calm day.","worthALook":[{"kind":"dose_window","title":"Medication due","body":"x"}]}""",
                )
                morningStatus == 200 -> Answer.data(
                    """{"lead":{"rank":3,"key":"vital_outside","text":"Above your usual range.","language":"en"},"cards":[],"generatedAt":"x"}""",
                )
                else -> Answer(morningStatus, """{"data":null,"error":"no"}""")
            }
        }
    }

    private fun shown(): String = when (val shown = store.presentation) {
        is DailyDigestStore.Presentation.Data -> "digest"
        is DailyDigestStore.Presentation.Morning -> "morning"
        else -> "$shown"
    }

    @Test
    fun `a server that does not list the morning is never asked for it`() = runBlocking {
        assertFalse(ServerFeatureKeys.isOpen(ServerFeatureKey.dailyMorning, stored = "day.dose-offset\npush.relay-operator-decision"))
        assertTrue(ServerFeatureKeys.isOpen(ServerFeatureKey.dailyMorning, stored = "daily.morning\ninsights.chart-context"))
        store.morningOffered = { false }
        store.load()
        assertEquals(listOf("GET /api/daily/digest"), server.asked)
        assertEquals("digest", shown())
    }

    @Test
    fun `the morning stands above the rows of the digest`() = runBlocking {
        store.load()
        val shown = store.presentation as DailyDigestStore.Presentation.Morning
        assertEquals(DailyMorning.Lead.Key.vitalOutside, shown.morning.lead.keyToken)
        assertEquals(listOf("dose_window"), shown.digest.rail.map { it.kind })
        store.clearOnLogout()
        assertNull(store.morning)
    }

    @Test
    fun `a morning that fails leaves what is there, one that is no longer offered goes`() = runBlocking {
        val seen = mutableListOf<String>()
        for (status in listOf(404, 500, 200, 500)) {
            morningStatus = status
            store.load()
            seen += shown()
        }
        store.morningOffered = { false }
        store.load()
        assertEquals(listOf("digest", "digest", "morning", "morning", "digest"), seen + shown())
        assertNull(store.morning)
    }
}
