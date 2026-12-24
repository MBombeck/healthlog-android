package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.ThresholdMetric
import dev.healthlog.android.models.ThresholdRange
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.stores.UserThresholdsStore
import dev.healthlog.android.thrownBy
import dev.healthlog.android.util.HLError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The person's own targets: what is allowed, how they are written, and how one waits for the server. */
class UserThresholdsRepositoryTests : StoreTest() {
    private val band = ThresholdRange(min = 70.0, max = 80.0)
    private val echo = Answer.data("""{"overrides":{"WEIGHT":{"min":70,"max":80}}}""")
    private val repo by lazy { UserThresholdsRepository(world.api, world.outbox) }

    private fun replay(thresholds: UserThresholdsRepository?) = OutboxReplayService(
        outbox = world.outbox, medicationsRepo = MedicationsRepository(world.api, world.outbox), currentUserProvider = { "hermetic-user" },
        userThresholdsRepo = thresholds,
    )

    private suspend fun enqueue(key: String) = world.outbox.enqueue(
        OutboxQueue.Operation(
            kind = OutboxKind.updateThresholds, payload = OutboxQueue.Payloads.encode(ThresholdOutboxPayloads.UpdateThresholds(mapOf("WEIGHT" to band))),
            idempotencyKey = key,
        ),
    )

    @Test
    fun `a band lies within the bounds of its metric, and its ends in order`() {
        assertEquals(band, UserThresholdsStore.validate(band, `for` = ThresholdMetric.weight))
        for ((min, max) in listOf(80.0 to 70.0, 75.0 to 75.0, 10.0 to 80.0, 70.0 to 500.0)) {
            assertNull("$min $max", UserThresholdsStore.validate(ThresholdRange(min, max), `for` = ThresholdMetric.weight))
        }
        assertNull(UserThresholdsStore.validate(ThresholdRange(95.0, 101.0), `for` = ThresholdMetric.oxygenSaturation))
    }

    @Test
    fun `only what changed goes out, and all of one's own come back`() = onMain {
        server.answer = { echo }
        assertEquals(band, repo.update(mapOf("WEIGHT" to band)).overrides["WEIGHT"])
        assertEquals("PUT /api/user/thresholds", server.asked.single())
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `without the server it waits, and goes out later under its key`() = onMain {
        server.answer = { Answer(503) }
        assertTrue(thrownBy { repo.update(mapOf("WEIGHT" to band)) } is HLError)
        val waiting = world.outbox.snapshot().single()
        assertEquals(OutboxKind.updateThresholds, waiting.kind)
        assertEquals(band, OutboxQueue.Payloads.decode<ThresholdOutboxPayloads.UpdateThresholds>(waiting.payload).patch["WEIGHT"])
        world.outbox.remove(waiting.id)

        enqueue(key = "key-thr-1")
        server.answer = { echo }
        server.requests.clear()
        replay(repo).runOnce()
        assertEquals("PUT /api/user/thresholds", server.asked.single())
        assertEquals("key-thr-1", server.requests.single().headers["Idempotency-Key"])
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `a row nobody can send does not hold up the others`() = onMain {
        enqueue(key = "key-thr-2")
        replay(thresholds = null).runOnce()
        assertEquals(0, world.outbox.pendingCount())
        assertEquals(emptyList<String>(), server.asked)
    }
}
