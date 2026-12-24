package dev.healthlog.android.services

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.MetricInsightsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `InsightsPrefetchServiceTests` in `InsightsDailyCacheTests.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InsightsPrefetchServiceTests {
    @get:Rule
    val server = TestServer()
    private val everything = listOf("blood-pressure-status", "bmi-status", "comprehensive", "pulse-status", "weight-status").map { "GET /api/insights/$it" }

    private fun service(shouldWarm: Boolean): InsightsPrefetchService {
        server.answer = { request ->
            if (request.url.encodedPath.endsWith("-status")) Answer.data("""{"hasProvider":true,"text":"X","cached":true,"updatedAt":null}""") else Answer.data("{}")
        }
        return InsightsPrefetchService(MetricInsightsRepository(World(server).api), shouldWarm = { shouldWarm }, resolveLocale = { "de" })
    }

    @Test
    fun gatedWarmFiresNothing() = runBlocking {
        service(shouldWarm = false).warmAndAwait()
        assertEquals(emptyList<String>(), server.asked)
    }

    /** Neither the targets nor the briefing: each is asked for where it is shown. */
    @Test
    fun openWarmFansOut() = runBlocking {
        val service = service(shouldWarm = true)
        service.warmAndAwait()
        assertEquals(everything, server.asked.sorted())
        assertEquals(setOf("de"), server.requests.mapNotNull { it.url.queryParameter("locale") }.toSet())
        service.warmAndAwait()
        assertEquals("the next return asks again", 2 * everything.size, server.requests.size)
    }

    @Test
    fun reentryGuardCollapses() = runBlocking {
        val service = service(shouldWarm = true)
        // The answers wait until both have begun.
        val answers = server.answer
        server.answer = { request -> Thread.sleep(200); answers(request) }
        List(2) { async(Dispatchers.Default) { service.warmAndAwait() } }.awaitAll()
        assertEquals(everything, server.asked.sorted())
    }

    @Test
    fun `one that fails leaves the others alone`() = runBlocking {
        val service = service(shouldWarm = true)
        server.answer = { Answer(404) }
        service.warmAndAwait()
        assertEquals(everything, server.asked.sorted())
    }
}
