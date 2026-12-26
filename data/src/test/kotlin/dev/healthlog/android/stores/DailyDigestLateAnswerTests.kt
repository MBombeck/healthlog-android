package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.DailyDigestRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `DailyDigestLateAnswerTests.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DailyDigestLateAnswerTests {
    @get:Rule
    val server = TestServer()
    private val store by lazy {
        DailyDigestStore(DailyDigestRepository(World(server).api, featureKeys = { null }), defaults = InMemoryUserDefaults()).apply { morningOffered = { false } }
    }
    private fun reads() = server.asked.count { it == "GET /api/daily/digest" }

    @Test
    fun `an answer that comes after the sign-out is nobody's`() = runBlocking {
        val held = CountDownLatch(1)
        server.answer = {
            if (reads() == 1) check(held.await(20, TimeUnit.SECONDS))
            Answer.data(DailyDigestTests.FULL)
        }
        val late = launch { store.load() }
        while (reads() == 0) delay(5)
        store.reloadAfterCapabilityChange()
        store.clearOnLogout()
        held.countDown()
        late.join()
        assertNull("the day of the account before is back", store.digest)
        assertNull(store.error)
        assertNull(store.loadedDayKey)
        assertFalse(store.hasLoadedOnce)
        assertEquals("the read that was owed went out for nobody", 1, reads())
        store.refreshIfStale()
        assertEquals("the late answer counted as a fresh read", 2, reads())
        assertNotNull(store.digest)
    }
}
