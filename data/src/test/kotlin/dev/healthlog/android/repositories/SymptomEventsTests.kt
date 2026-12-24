package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.SymptomDefinitionList
import dev.healthlog.android.models.SymptomEpisodeLink
import dev.healthlog.android.models.SymptomEvent
import dev.healthlog.android.models.SymptomEventCreate
import dev.healthlog.android.models.SymptomEventPage
import dev.healthlog.android.models.SymptomEventPatch
import dev.healthlog.android.models.SymptomFieldChange
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.models.illness.IllnessLifecycle
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `SymptomEventsTests.swift` without its page: what is read, linked and sent. The page stands in the test of the same name beside it. */
class SymptomEventsTests : RecordRepositoryTest() {
    private val repository by lazy { SymptomEventsRepository(World(server).api) }
    private val at: Instant = Instant.parse("2026-10-02T08:00:00Z")

    private fun json(id: String, at: String, episode: String?) =
        """{"id":"$id","definitionId":"def-cough","occurredAt":"$at","intensity":5,"note":null,"episodeId":${episode?.let { "\"$it\"" }},"createdAt":"$at","updatedAt":"$at"}"""

    private fun page(vararg events: String, hasMore: Boolean = false) = Answer.data("""{"events":[${events.joinToString(",")}],"limit":500,"hasMore":$hasMore}""")

    private fun event(note: String? = null, episode: String? = "ep-a") =
        SymptomEvent(id = "ev-1", definitionId = "def-cough", occurredAt = "2026-10-02T08:00:00Z", intensity = 5, note = note, episodeId = episode)

    private fun episode(id: String, onset: String, resolved: String?) = IllnessEpisodeDTO(
        id = id, label = id, type = IllnessType.infection, lifecycle = IllnessLifecycle.acute, onsetAt = onset, resolvedAt = resolved, parentConditionId = null, note = null,
        createdAt = onset, updatedAt = onset,
    )

    private fun fields(patch: SymptomEventPatch): Map<String, Any> = hlJson.encodeToJsonElement(SymptomEventPatch.serializer(), patch).jsonObject.toMap()

    private fun fields(body: SymptomEventCreate): JsonObject = hlJson.encodeToJsonElement(SymptomEventCreate.serializer(), body).jsonObject

    @Test
    fun `an entry, a page and the symptoms are read`() {
        val page = hlJson.decodeFromString(
            SymptomEventPage.serializer(),
            """{"events":[{"id":"e1","definitionId":"d1","occurredAt":"2026-10-02T08:00:00.000Z","intensity":7,"note":"nach dem Treppensteigen","episodeId":"ep-a","createdAt":"x","updatedAt":"y"}],"limit":500,"hasMore":true}""",
        )
        assertTrue(page.hasMore)
        assertEquals(SymptomEvent("e1", "d1", "2026-10-02T08:00:00.000Z", 7, "nach dem Treppensteigen", "ep-a"), page.events.single())
        assertEquals(at, page.events.single().occurredDate)
        val list = hlJson.decodeFromString(
            SymptomDefinitionList.serializer(),
            """{"definitions":[{"id":"d1","label":"Husten","icon":"Activity","sortOrder":0,"isActive":true,"recent":{"count30d":3,"maxIntensity30d":7,"lastOccurredAt":null}},""" +
                """{"id":"d2","label":null,"icon":null,"sortOrder":1,"isActive":false,"recent":{"count30d":0,"maxIntensity30d":null,"lastOccurredAt":null}}],"limit":8}""",
        )
        assertEquals(listOf("d1" to "Husten", "d2" to null), list.definitions.map { it.id to it.label })
        assertFalse(list.definitions[1].isActive)
    }

    @Test
    fun `what is missing is not invented`() {
        val page = hlJson.decodeFromString(SymptomEventPage.serializer(), """{"limit":500}""")
        assertEquals(emptyList<Any>(), page.events)
        assertFalse(page.hasMore)
        val bare = hlJson.decodeFromString(SymptomEvent.serializer(), """{"id":"e","definitionId":"d","occurredAt":"2026-10-02T08:00:00Z","intensity":0}""")
        assertNull(bare.episodeId)
        assertNull(bare.note)
        assertEquals(0, bare.intensity)
    }

    @Test
    fun `two episodes at the same time show their own symptoms`() = runBlocking<Unit> {
        val filed = mapOf("ep-chronic" to "e-chronic", "ep-cold" to "e-cold")
        server.answer = { request -> request.url.queryParameter("episodeId").let { page(json(filed.getValue(it.orEmpty()), "2026-10-02T08:00:00.000Z", it)) } }
        assertEquals(listOf("e-chronic"), repository.events("ep-chronic").map { it.id })
        assertEquals(listOf("e-cold"), repository.events("ep-cold").map { it.id })
        for (request in server.requests) {
            assertEquals("/api/symptoms/events", request.url.encodedPath)
            assertEquals(setOf("episodeId", "limit"), request.url.queryParameterNames)
            assertEquals("500", query("limit", request))
        }
    }

    @Test
    fun `a server that sends more than was asked for shows no symptom of another episode`() = runBlocking<Unit> {
        server.answer = {
            page(json("mine", "2026-10-03T08:00:00Z", "ep-a"), json("other", "2026-10-02T08:00:00Z", "ep-b"), json("loose", "2026-10-01T08:00:00Z", null))
        }
        assertEquals(listOf("mine"), repository.events("ep-a").map { it.id })
    }

    @Test
    fun `the next page ends at the oldest entry, which counts once`() = runBlocking<Unit> {
        server.answer = {
            if (it.url.queryParameter("to") == null) {
                page(json("e3", "2026-10-03T08:00:00Z", "ep-a"), json("e2", "2026-10-02T08:00:00Z", "ep-a"), hasMore = true)
            } else {
                page(json("e2", "2026-10-02T08:00:00Z", "ep-a"), json("e1", "2026-10-01T08:00:00Z", "ep-a"))
            }
        }
        assertEquals(listOf("e3", "e2", "e1"), repository.events("ep-a").map { it.id })
        assertEquals(listOf(null, "2026-10-02T08:00:00Z"), server.requests.map { query("to", it) })
    }

    @Test
    fun `the symptoms are read with the hidden ones`() = runBlocking<Unit> {
        server.answer = { Answer.data("""{"definitions":[{"id":"d1","label":"Husten","sortOrder":0,"isActive":false}],"limit":8}""") }
        assertEquals(listOf("d1"), repository.definitions().map { it.id })
        assertEquals("GET /api/symptoms/definitions" to "true", server.asked.single() to query("includeHidden"))
    }

    @Test
    fun `an episode that is over takes a symptom of its own time only`() {
        val open = episode("ep-open", onset = "2026-09-01T08:00:00Z", resolved = null)
        val ended = episode("ep-ended", onset = "2026-10-01T08:00:00Z", resolved = "2026-10-05T08:00:00Z")
        val inside = Instant.parse("2026-10-03T08:00:00Z")
        val after = Instant.parse("2026-10-06T08:00:00Z")
        assertTrue(SymptomEpisodeLink.isLinkable(open, at = after))
        assertTrue(SymptomEpisodeLink.isLinkable(ended, at = inside))
        assertTrue(SymptomEpisodeLink.isLinkable(ended, at = Instant.parse("2026-10-05T08:00:00Z")))
        assertFalse(SymptomEpisodeLink.isLinkable(ended, at = after))
        assertFalse(SymptomEpisodeLink.isLinkable(ended, at = Instant.parse("2026-09-30T08:00:00Z")))
        val both = listOf(open, ended)
        assertEquals(listOf("ep-open", "ep-ended"), SymptomEpisodeLink.options(both, at = inside).map { it.id })
        val options = SymptomEpisodeLink.options(both, at = after)
        assertEquals(listOf("ep-open"), options.map { it.id })
        assertEquals("a link that is there stays", listOf("ep-open", "ep-ended"), SymptomEpisodeLink.options(both, at = after, keep = "ep-ended").map { it.id })
        assertNull(SymptomEpisodeLink.effective("ep-ended", options))
        assertEquals("ep-open", SymptomEpisodeLink.effective("ep-open", options))
        assertNull(SymptomEpisodeLink.effective(null, options))
    }

    @Test
    fun `a change sends what changed, a cleared note and a dropped link as null`() {
        val original = event(note = "abends")
        fun change(at: Instant = this.at, intensity: Int = 5, note: String = "abends", episodeId: String? = "ep-a") =
            SymptomEventPatch.between(original, occurredAt = at, intensity = intensity, note = note, episodeId = episodeId)
        assertTrue(change().isEmpty)
        assertEquals(emptyMap<String, Any>(), fields(change()))
        assertEquals(mapOf("episodeId" to JsonPrimitive("ep-b")), fields(change(episodeId = "ep-b")))
        assertEquals(
            mapOf("intensity" to JsonPrimitive(7), "note" to JsonNull, "episodeId" to JsonNull), fields(change(intensity = 7, note = "  ", episodeId = null)),
        )
        assertEquals(mapOf("occurredAt" to JsonPrimitive("2026-10-02T09:30:00Z")), fields(change(at = Instant.parse("2026-10-02T09:30:00Z"))))
    }

    @Test
    fun `a new entry leaves an empty note and a missing link away`() {
        val body = fields(SymptomEventCreate(definitionId = "def-cough", occurredAt = at, intensity = 0, note = " ", episodeId = "ep-a"))
        assertEquals(
            mapOf(
                "definitionId" to JsonPrimitive("def-cough"), "occurredAt" to JsonPrimitive("2026-10-02T08:00:00Z"), "intensity" to JsonPrimitive(0),
                "episodeId" to JsonPrimitive("ep-a"),
            ),
            body.toMap(),
        )
        val unlinked = fields(SymptomEventCreate(definitionId = "d", occurredAt = at, intensity = 3, note = "x", episodeId = null))
        assertFalse("episodeId" in unlinked)
        assertEquals("x", unlinked.text("note"))
    }

    @Test
    fun `a link is changed and changed back`() = runBlocking<Unit> {
        server.answer = { Answer.data(json("ev-1", "2026-10-02T08:00:00Z", body(it).text("episodeId"))) }
        val away = repository.update("ev-1", SymptomEventPatch.between(event(), occurredAt = at, intensity = 5, note = "", episodeId = "ep-b"))
        assertEquals("ep-b", away.episodeId)
        val back = repository.update("ev-1", SymptomEventPatch.between(away, occurredAt = at, intensity = 5, note = "", episodeId = "ep-a"))
        assertEquals("ep-a", back.episodeId)
        assertEquals(List(2) { "PATCH /api/symptoms/events/ev-1" }, server.asked)
    }

    @Test
    fun `a link the server refuses is recognised`() = runBlocking<Unit> {
        server.answer = { Answer.refusal(422, "symptoms.episode.notOpen", "Episode did not run at that time") }
        val refused = checkNotNull(failure { repository.update("ev-1", SymptomEventPatch(episodeId = SymptomFieldChange.Set("ep-ended"))) })
        assertTrue("$refused", SymptomEventsRepository.isEpisodeNotOpen(refused))
    }

    @Test
    fun `an entry is deleted, and one that is gone is recognised`() = runBlocking<Unit> {
        server.answer = { Answer.data("""{"deleted":true}""") }
        repository.delete("ev-9")
        assertEquals(listOf("DELETE /api/symptoms/events/ev-9"), server.asked)
        server.answer = { Answer.refusal(404, "symptoms.event.notFound") }
        assertTrue(SymptomEventsRepository.isGone(checkNotNull(failure { repository.delete("ev-9") })))
    }
}
