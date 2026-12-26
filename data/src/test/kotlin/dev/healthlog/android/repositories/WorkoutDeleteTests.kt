package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.WorkoutBatchAcceptance
import dev.healthlog.android.models.WorkoutBatchAcceptanceError
import dev.healthlog.android.models.WorkoutBatchResponseDTO
import dev.healthlog.android.models.WorkoutBatchResponseDTO.Entry
import dev.healthlog.android.models.WorkoutBatchResponseDTO.Status
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.stores.WorkoutsStore
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deleting a workout, on server 1.51 and before it, and what a batch does with one the person deleted. */
class WorkoutDeleteTests : StoreTest() {
    @Test
    fun `a workout that is gone already counts as deleted`() = onMain {
        server.answer = { Answer.refusal(404, "http.not_found") }
        assertTrue(WorkoutsStore(WorkoutsRepository(world.api)).delete("w-1"))
        assertEquals(listOf("DELETE /api/workouts/w-1"), server.asked)
    }

    @Test
    fun `a 404 of a proxy deletes no workout`() = onMain {
        server.answer = { Answer(404, "<html>404 page not found</html>") }
        assertFalse(WorkoutsStore(WorkoutsRepository(world.api)).delete("w-1"))
    }

    @Test
    fun `an older server keeps a synced workout, and the person is told`() = onMain {
        server.answer = { Answer.refusal(409, "workout.delete.synced_source") }
        val store = WorkoutsStore(WorkoutsRepository(world.api))
        assertFalse(store.delete("w-2"))
        assertEquals(localized("workouts.delete.unsupported"), store.deleteError)
        assertFalse(WorkoutsRepository.isSyncedSourceRefusal(HLError.Server(409, code = "other", message = "")))
    }

    private fun answered(vararg entries: Entry) =
        WorkoutBatchResponseDTO(processed = entries.size, inserted = entries.count { it.status == Status.inserted }, duplicates = 0, entries = entries.toList())

    @Test
    fun `a batch is settled when the person deleted the workout, and by no other skip`() {
        WorkoutBatchAcceptance.validate(
            postedCount = 2,
            response = answered(Entry(index = 0, status = Status.inserted), Entry(index = 1, status = Status.skipped, reason = "deleted_in_healthlog")),
        )
        for (reason in listOf("invalid", null)) {
            assertThrows(WorkoutBatchAcceptanceError::class.java) {
                WorkoutBatchAcceptance.validate(postedCount = 1, response = answered(Entry(index = 0, status = Status.skipped, reason = reason)))
            }
        }
    }
}
