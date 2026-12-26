package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.DailyDigestRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The blood pressure week on the start page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BloodPressureWeekOfferTests {
    @get:Rule
    val server = TestServer()

    @Test
    fun `the offer is a row only where the server names the key`() = runBlocking {
        server.answer = {
            Answer.data(
                """{"score":null,"worthALook":[],"asks":[
                    {"kind":"bp_week_offer","tier":"decision","itemKey":"bp_week_offer:m1","title":"Week","body":null,"actions":[]},
                    {"kind":"sync_issue","tier":"decision","itemKey":"sync_issue:x","title":"Sync","body":null,"actions":[]}]}""",
            )
        }
        val store = DailyDigestStore(DailyDigestRepository(World(server).api, featureKeys = { null }), defaults = InMemoryUserDefaults())
        store.morningOffered = { false }
        store.bloodPressureWeekOffered = { false }
        store.load()
        assertEquals(listOf("sync_issue"), store.shownAsks.map { it.kind })
        store.bloodPressureWeekOffered = { true }
        assertEquals(listOf("bp_week_offer", "sync_issue"), store.shownAsks.map { it.kind })
    }
}
