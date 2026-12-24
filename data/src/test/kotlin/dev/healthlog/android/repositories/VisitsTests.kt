package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitList
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The visits as the server lists them, and as they are kept for a page without a network. */
class VisitsTests : StoreTest() {
    private class Connection(private val isOnline: Boolean) : ReachabilityProviding {
        override val isOnlineStream: Flow<Boolean> = MutableStateFlow(isOnline)
        override suspend fun isCurrentlyOnline(): Boolean = isOnline
    }

    private val list = """
        {"upcoming":[
          {"id":"enc_next","occurredAt":"2026-12-21T08:30:00.000Z","status":"PLANNED","kind":"SPECIALIST",
           "practitioner":{"id":"p1","name":"Dr. A","specialty":"Dermatology","practice":"Practice at the market","location":null},
           "reason":"Questions:\n- mole on the shoulder\n- cream every day?","outcome":null,"links":{"documents":[]},"series":null}
        ],"past":[
          {"id":"enc_done","occurredAt":"2026-11-20T09:15:00.000Z","status":"DONE","kind":"ROUTINE","practitioner":null,"reason":null,
           "outcome":"A little high.\r\nKeep measuring.","bodySite":"Knee","series":{"id":"s1","title":"Physio","position":2}},
          {"occurredAt":"2026-10-01T09:00:00.000Z","status":"DONE"}
        ]}
    """

    @Test
    fun `both halves of the list, and a row without an id is left out`() = onMain {
        server.answer = { Answer.data(list) }
        val visits = VisitsRepository(world.api).list()
        assertEquals(listOf("GET /api/encounters"), server.asked)
        assertEquals(listOf("enc_done"), visits.past.map { it.id })
        val next = visits.upcoming.single()
        assertEquals(
            Visit(
                id = "enc_next", occurredAt = Instant.parse("2026-12-21T08:30:00Z"), status = "PLANNED", kind = "SPECIALIST",
                practitioner = Visit.Practitioner(id = "p1", name = "Dr. A", specialty = "Dermatology", practice = "Practice at the market"),
                reason = "Questions:\n- mole on the shoulder\n- cream every day?",
            ),
            next,
        )
        assertNull(visits.past.single().practitioner)
        assertEquals("the breaks stay as they were typed", "A little high.\r\nKeep measuring.", visits.past.single().outcome)
    }

    @Test
    fun `an empty or an older answer is two empty halves`() {
        for (text in listOf("{}", """{"upcoming":[]}""", """{"upcoming":null,"past":"x"}""")) {
            assertEquals(text, VisitList(), hlJson.decodeFromString(VisitList.serializer(), text))
        }
    }

    @Test
    fun `what is kept is what was read`() = onMain {
        val shelf = SWRCache.makeInMemory(context)
        val online = SWRCoordinator(shelf, Connection(isOnline = true))
        server.answer = { Answer.data(list) }
        val read = VisitsRepository(world.api, online).list()
        online.drainPendingWrites()
        VisitsRepository(world.api, online).list()
        assertEquals("fresh for a while", 1, server.requests.size)

        val offline = VisitsRepository(world.api, SWRCoordinator(shelf, Connection(isOnline = false)))
        assertEquals(read, offline.list(forceRevalidate = true))
        assertEquals(1, server.requests.size)
        online.invalidate(listOf(CacheKey.Visits))
        VisitsRepository(world.api, online).list()
        assertEquals(2, server.requests.size)
    }

    @Test
    fun `a server without visits is no error`() {
        for (status in listOf(404, 403)) assertTrue("$status", VisitsRepository.isRouteMissing(HLError.Server(status, code = null, message = "")))
        assertTrue(VisitsRepository.isRouteMissing(HLError.ModuleDisabled("illness")))
        assertFalse(VisitsRepository.isRouteMissing(HLError.Server(422, code = null, message = "")))
        assertFalse(VisitsRepository.isRouteMissing(HLError.Offline))
    }
}
