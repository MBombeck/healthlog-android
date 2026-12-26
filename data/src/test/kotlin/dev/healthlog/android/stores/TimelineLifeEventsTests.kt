package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.LifeEventWrite
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.LifeEventsRepository
import dev.healthlog.android.screens.timeline.TimelineGap
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.IdempotencyKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The events a person puts on the timeline, and the lanes that are still empty. */
class TimelineLifeEventsTests : StoreTest() {
    private val event = """{"id":"e1","category":"WORK","startDate":"2026-05-01","precision":"MONTH","title":"New job"}"""
    private val events by lazy { TimelineLifeEvents(LifeEventsRepository(world.api)) }

    @Test
    fun `an entry, a change and a deletion reach their routes`() = onMain {
        server.answer = { Answer.data(if (it.method == "GET") """{"events":[$event]}""" else event) }
        assertEquals("New job", events.event("e1")?.title)
        assertNull(events.event("e2"))
        assertEquals(TimelineLifeEvents.Outcome.Done, events.create(LifeEventWrite(title = "x"), IdempotencyKey()))
        assertEquals(TimelineLifeEvents.Outcome.Done, events.update("e1", LifeEventWrite(note = RecordPatchField.Clear)))
        assertEquals("nothing changed, nothing sent", TimelineLifeEvents.Outcome.Done, events.update("e1", LifeEventWrite()))
        assertEquals(TimelineLifeEvents.Outcome.Done, events.delete("e1"))
        assertEquals(listOf("POST /api/life-events", "PATCH /api/life-events/e1", "DELETE /api/life-events/e1"), server.asked.filterNot { it.startsWith("GET") })
    }

    @Test
    fun `a refusal says so, and one that is gone already counts as deleted`() = onMain {
        server.answer = { Answer(422, """{"data":null,"error":"no"}""") }
        assertTrue(events.create(LifeEventWrite(title = "x"), IdempotencyKey()) is TimelineLifeEvents.Outcome.Failed)
        assertTrue(events.delete("e1") is TimelineLifeEvents.Outcome.Failed)
        server.answer = { Answer(404, "<html>404 page not found</html>") }
        assertTrue("a proxy says nothing about it", events.delete("e1") is TimelineLifeEvents.Outcome.Failed)
        server.answer = { Answer.refusal(404, "http.not_found") }
        assertEquals(TimelineLifeEvents.Outcome.Done, events.delete("e1"))
    }

    @Test
    fun `a lane is named only when it is empty for a reason the app knows, and it is asked once`() = onMain {
        server.answer = {
            Answer.data(
                """{"lanes":[{"key":"visits","status":"empty","gaps":[{"key":"later"},{"key":"visitsEmpty"}]},{"key":"labs","status":"ready","gaps":[{"key":"labsEmpty"}]},{"key":"later","status":"empty","gaps":[{"key":"later"}]},{"key":"values","status":"empty","gaps":[{"key":"valuesEmpty"}]}]}""",
            )
        }
        events.loadGaps()
        events.loadGaps()
        assertEquals(listOf(TimelineGap.visitsEmpty, TimelineGap.valuesEmpty), events.gaps)
        assertEquals(1, server.asked.size)
        events.loadGaps(again = true)
        assertEquals(2, server.asked.size)
    }

    @Test
    fun `a refused read shows no gap`() = onMain {
        server.answer = { Answer(403, """{"data":null,"error":"no"}""") }
        events.loadGaps()
        assertTrue(events.gaps.isEmpty())
    }

    @Test
    fun `the record of somebody else is never asked for its life events`() {
        for (path in listOf("/api/life-events", "/api/life-events/e1")) assertEquals(APIClient.RecordRoute.Unclassified, APIClient.recordRoute(path))
    }
}
