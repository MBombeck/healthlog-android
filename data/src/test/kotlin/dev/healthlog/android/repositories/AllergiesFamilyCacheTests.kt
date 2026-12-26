package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.services.ReachabilityProviding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The allergies and the family history of `RecordsRepositorySWRTests.swift`. The laboratory and the questionnaires have no cache here yet. */
class AllergiesFamilyCacheTests : RecordRepositoryTest() {
    private object Online : ReachabilityProviding {
        override val isOnlineStream: Flow<Boolean> = flowOf(true)
        override suspend fun isCurrentlyOnline(): Boolean = true
    }

    private val world by lazy { World(server) }
    private val swr by lazy { SWRCoordinator(SWRCache.makeInMemory(context), Online) }
    private val lists: Int get() = server.requests.count { it.method == "GET" }

    @Before
    fun answerNothing() {
        server.answer = { Answer.data(if (it.method == "DELETE") """{"deleted":true}""" else "[]") }
    }

    @Test
    fun `the allergies are read once a minute, and again after a delete`() = runBlocking<Unit> {
        val repository = AllergiesRepository(world.api, world.outbox, swr)
        repository.list(includeInactive = true)
        swr.drainPendingWrites()
        repository.list(includeInactive = true)
        assertEquals(1, lists)
        repository.delete("a-1")
        repository.list(includeInactive = true)
        assertEquals(2, lists)
    }

    @Test
    fun `after a delete the allergies are still there on a start without a connection`() = runBlocking<Unit> {
        server.answer = { Answer.data(if (it.method == "DELETE") """{"deleted":true}""" else """[{"id":"a-1","substance":"Penicillin"},{"id":"a-2","substance":"Latex"}]""") }
        val shelf = SWRCache.makeInMemory(context)
        val first = SWRCoordinator(shelf, Online)
        AllergiesRepository(world.api, world.outbox, first).run {
            list(includeInactive = true)
            first.drainPendingWrites()
            delete("a-1")
        }
        server.answer = { Answer(503) }
        val offline = object : ReachabilityProviding {
            override val isOnlineStream: Flow<Boolean> = flowOf(false)
            override suspend fun isCurrentlyOnline(): Boolean = false
        }
        val restarted = AllergiesRepository(world.api, world.outbox, SWRCoordinator(shelf, offline))
        assertEquals(listOf("a-1", "a-2"), restarted.list(includeInactive = true).map { it.id })
    }

    @Test
    fun `the allergies that hold are never kept`() = runBlocking<Unit> {
        val repository = AllergiesRepository(world.api, world.outbox, swr)
        repository.list(includeInactive = false)
        swr.drainPendingWrites()
        repository.list(includeInactive = false)
        assertEquals(2, lists)
    }

    @Test
    fun `the family history is read once a minute, and again after a delete`() = runBlocking<Unit> {
        val repository = FamilyHistoryRepository(world.api, world.outbox, swr)
        repository.list()
        swr.drainPendingWrites()
        repository.list()
        assertEquals(1, lists)
        repository.delete("f-1")
        repository.list()
        assertEquals(2, lists)
    }
}
