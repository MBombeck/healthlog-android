package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.illness.IllnessDayLogUpsert
import dev.healthlog.android.models.illness.IllnessEpisodeCreate
import dev.healthlog.android.models.illness.IllnessLifecycle
import dev.healthlog.android.models.illness.IllnessType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** The illness half of `OutboxLabsIllnessTests.swift`. The laboratory has no writes here yet. */
class OutboxIllnessTests : RecordRepositoryTest() {
    private val flu = IllnessEpisodeCreate(label = "Flu", type = IllnessType.infection, lifecycle = IllnessLifecycle.acute, onsetAt = "2026-01-01T00:00:00Z")
    private val world by lazy { World(server) }
    private val repository by lazy { IllnessRepository(world.api, world.outbox) }

    private suspend fun replay() = OutboxReplayService(
        outbox = world.outbox, medicationsRepo = MedicationsRepository(world.api, world.outbox), illnessRepo = repository,
        currentUserProvider = { "hermetic-user" }, pause = {},
    ).runOnce()

    @Test
    fun `an episode the server cannot take now waits`() = runBlocking<Unit> {
        server.answer = { Answer(503) }
        assertNotNull(failure { repository.createEpisode(flu) })
        assertEquals(listOf(OutboxKind.createIllnessEpisode), world.outbox.snapshot().map { it.kind })
    }

    @Test
    fun `a waiting episode goes out under its own key`() = runBlocking<Unit> {
        val payload = OutboxQueue.Payloads.encode(IllnessOutboxPayloads.CreateIllnessEpisode(flu))
        world.outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.createIllnessEpisode, payload = payload, idempotencyKey = "key-createep-1"))
        server.answer = {
            Answer.data(
                """{"id":"srv-ep-1","label":"Flu","type":"INFECTION","lifecycle":"ACUTE","onsetAt":"2026-01-01T00:00:00Z","resolvedAt":null,"parentConditionId":null,""" +
                    """"note":null,"createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z"}""",
            )
        }
        replay()
        assertEquals(0, world.outbox.pendingCount())
        assertEquals(listOf("POST /api/illness/episodes"), server.asked)
        assertEquals("key-createep-1", server.requests.single().headers["Idempotency-Key"])
    }

    @Test
    fun `a waiting day goes to its episode`() = runBlocking<Unit> {
        val day = IllnessDayLogUpsert(date = "2026-01-02", functionalImpact = 2, feverC = 38.5)
        val payload = OutboxQueue.Payloads.encode(IllnessOutboxPayloads.UpsertIllnessDayLog(episodeId = "srv-ep-1", body = day))
        world.outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.upsertIllnessDayLog, payload = payload, idempotencyKey = "key-daylog-1"))
        server.answer = {
            Answer.data("""{"id":"dl1","episodeId":"srv-ep-1","date":"2026-01-02","functionalImpact":2,"feverC":38.5,"symptoms":[],"updatedAt":"2026-01-02T00:00:00Z"}""")
        }
        replay()
        assertEquals(0, world.outbox.pendingCount())
        assertEquals(listOf("POST /api/illness/episodes/srv-ep-1/day-logs"), server.asked)
        assertEquals("2026-01-02" to "38.5", body().text("date") to body().text("feverC"))
    }
}
