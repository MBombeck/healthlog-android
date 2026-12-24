package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.repositories.MeasurementsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A deleted reading, and the offer to take that back. */
class MeasurementsStoreUndoDeleteTests : StoreTest() {
    private fun weight(id: String) = """{"id":"$id","type":"WEIGHT","value":72.4,"unit":"kg","measuredAt":"2023-11-14T22:13:20Z","source":"MANUAL"}"""

    @Test
    fun `an undo brings back the same reading and makes no new one`() = onMain {
        server.answer = {
            when {
                it.method == "DELETE" -> Answer.data("{}")
                it.url.encodedPath == "/api/measurements/restore" -> Answer.data("""{"restored":1}""")
                it.method == "POST" -> Answer.data(weight("m-restored"))
                else -> Answer.data("""{"measurements":[${weight("m-1")}],"meta":{"total":1,"limit":400,"offset":0}}""")
            }
        }
        val undo = UndoCoordinator()
        val store = MeasurementsStore(MeasurementsRepository(world.api, outbox = world.outbox), undoCoordinator = undo)
        store.load()
        val row = store.recent.single()
        assertTrue(store.delete(row))
        assertEquals(0, store.recent.size)
        assertNotNull(undo.current)
        undo.performUndo()
        assertEquals(listOf("m-1" to row.recordedAt), store.recent.map { it.id to it.recordedAt })
        assertNull(undo.current)
    }
}
