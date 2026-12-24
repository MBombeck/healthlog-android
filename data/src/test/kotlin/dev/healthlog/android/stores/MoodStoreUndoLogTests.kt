package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.repositories.MoodRepository
import dev.healthlog.android.repositories.MoodWriteOutcome
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.util.HLError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Stores/MoodStoreUndoLogTests.swift and, for an entry made by hand, MoodDurableWriteTests.swift. */
class MoodStoreUndoLogTests : WellbeingStoreTest() {
    private val entry = """{"id":"mood-1","mood":"GUT","tags":[],"moodLoggedAt":"2026-11-30T09:41:00Z","source":"MANUAL","note":null}"""
    private val repository by lazy { MoodRepository(world.api, world.outbox) }
    private val undo = UndoCoordinator()
    private val store by lazy { MoodStore(repository, undo) }

    private suspend fun write() = repository.logDurable(score = 4, tags = emptyList(), note = null)

    @Test
    fun undoRemovesLoggedEntry() = onMain {
        server.answer = { if (it.method == "DELETE") Answer(204) else Answer.data(entry) }
        assertEquals("mood-1", store.logUndoable(score = 4)?.id)
        assertEquals(listOf("mood-1"), store.entries.map { it.id })
        undo.performUndo()
        assertTrue(store.entries.isEmpty())
        assertNull(undo.current)
        assertEquals("DELETE /api/mood-entries/mood-1", server.asked.last())
    }

    /** Offline the entry only waits: the way back takes the waiting write away, and the server never hears of either. */
    @Test
    fun undoOfAWaitingEntryLeavesNothing() = onMain {
        server.answer = { Answer(503) }
        assertTrue(store.logUndoable(score = 4)?.id.orEmpty().startsWith("local-"))
        assertEquals(listOf(OutboxKind.logMood), world.outbox.snapshot().map { it.kind })
        val asked = server.asked.size
        undo.performUndo()
        assertTrue(store.entries.isEmpty())
        assertTrue(world.outbox.snapshot().isEmpty())
        assertEquals(asked, server.asked.size)
    }

    /** iOS 1.7 says "could not save" and sends the change later all the same. */
    @Test
    fun aChangeWithoutAServerIsSavedAndWaits() = onMain {
        server.answer = { Answer.data(entry) }
        val saved = checkNotNull(store.logUndoable(score = 4))
        server.answer = { Answer(503) }
        assertTrue(store.update(saved, score = 2, tags = emptyList(), recordedAt = saved.recordedAt, note = "Tired"))
        assertNull(store.error)
        assertEquals(2 to "Tired", store.entries.single().let { it.score to it.note })
        assertEquals(listOf(OutboxKind.updateMood), world.outbox.snapshot().map { it.kind })
    }

    @Test
    fun acceptedWriteReturnsTheServerRow() = onMain {
        server.answer = { Answer.data(entry) }
        assertEquals("mood-1", (write() as MoodWriteOutcome.Accepted).entry.id)
        assertTrue(world.outbox.snapshot().isEmpty())
    }

    @Test
    fun retriableFailureIsQueued() = onMain {
        server.answer = { Answer(503) }
        val first = write()
        assertTrue(first.isDurable)
        assertTrue((first as MoodWriteOutcome.Queued).transport.shouldPersistToOutbox)
        assertEquals("each entry is one of its own", 2, setOf(first.entry.id, (write() as MoodWriteOutcome.Queued).entry.id).size)
        assertEquals(2, world.outbox.snapshot().size)
    }

    @Test
    fun nonRetriableRefusalIsRejected() = onMain {
        server.answer = { Answer(422, """{"data":null,"error":"Validation failed"}""") }
        val outcome = write()
        assertTrue(outcome is MoodWriteOutcome.Rejected)
        assertFalse(outcome.isDurable)
        assertTrue(world.outbox.snapshot().isEmpty())
        assertNull(store.logUndoable(score = 4))
        assertTrue("a refused entry does not stay on the page", store.entries.isEmpty())
        assertNull(undo.current)
    }

    @Test
    fun logProjectsTheDurableOutcome() {
        server.answer = { Answer(503) }
        assertThrows(HLError::class.java) { onMain { repository.log(score = 3, tags = emptyList(), note = null) } }
        onMain { assertNotEquals(0, world.outbox.snapshot().size) }
    }
}
