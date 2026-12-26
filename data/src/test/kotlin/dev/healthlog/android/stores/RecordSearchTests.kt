package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.services.APIClient
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.thrownBy
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.decodeJSON
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An answer as the server builds it: marks counted in UTF-16 units, a title
 * behind an emoji, a note without a title, a hit without an id, one that opens
 * nowhere, and a kind of a later server.
 */
private const val ANSWER = """{"groups":[
  {"kind":"visit","more":true,"hits":[
    {"id":"visit:enc_1","kind":"visit","title":{"text":"MRT Schulter","marks":[[4,12]]},"context":[{"text":"Facharzt","marks":[]},{"text":"Dr. Weber","marks":[]}],"snippet":null,"day":"2026-03-03","path":"/checkups?visit=enc_1","source":null},
    {"kind":"visit","title":null,"context":[],"snippet":null,"day":null,"path":"/checkups","source":null}]},
  {"kind":"document","more":false,"hits":[
    {"id":"document:doc_1","kind":"document","title":{"text":"🩻 Schulter links","marks":[[3,11]]},"context":[],"snippet":{"text":"…","marks":[]},"day":"2026-03-04","path":"/documents?doc=doc_1","source":null}]},
  {"kind":"note","more":false,"hits":[
    {"id":"moodNote:m1","kind":"note","title":null,"context":[],"snippet":{"text":"Nach dem Aufstehen hat heute wieder die Schulter gezogen","marks":[[40,48]]},"day":"2026-03-05","path":"/mood?from=2026-03-05&to=2026-03-05","source":"mood"}]},
  {"kind":"galaxy","more":false,"hits":[
    {"id":"galaxy:g1","kind":"galaxy","title":{"text":"Schulter","marks":[]},"context":[],"snippet":null,"day":null,"path":"/galaxy/g1","source":null}]},
  {"kind":"future","more":false,"hits":[
    {"id":"future:f1","kind":"future","title":{"text":"Schulter","marks":[]},"context":[],"snippet":null,"day":null,"path":"/seizures?event=f1","source":null}]}
],"truncated":false}"""

/** A record shared to read, as a whole (`null`) or in parts. */
private fun sharedRecord(sections: String): AccountAccessEntry = decodeJSON(
    """{"accountId":"a","username":"u","access":"read","level":"read","recordKind":"shared","sections":$sections,"canWrite":false}""".toByteArray(),
)

/** What goes to the server, what is read from its answer, and what the store makes of it. From `RecordSearchTests.swift`. */
class RecordSearchTests : StoreTest() {
    private val repository by lazy { RecordSearchRepository(world.api) }

    private fun answers(given: Answer = Answer.data(ANSWER)) {
        server.answer = { given }
    }

    private fun store() = RecordSearchStore(repository, wait = {})

    private suspend fun RecordSearchStore.search(words: String) {
        query = words
        task?.join()
    }

    private suspend fun decoded(): RecordSearchAnswer {
        answers()
        return repository.search("schulter", limit = 5)
    }

    private fun limits() = server.requests.map { Json.parseToJsonElement(it.body?.utf8().orEmpty()).jsonObject.getValue("limit").jsonPrimitive.int }

    // MARK: - Wire contract

    @Test
    fun `the words travel in the body of a POST, never in the address`() = onMain {
        answers()
        repository.search("Schulter", limit = 5)
        assertEquals(listOf("POST /api/search"), server.asked)
        val request = server.requests.single()
        assertNull(request.url.encodedQuery)
        assertEquals(Json.parseToJsonElement("""{"q":"Schulter","limit":5}"""), Json.parseToJsonElement(request.body?.utf8().orEmpty()))
    }

    @Test
    fun `a hit without an id or a page is left out, a later kind with a known page stays`() = onMain {
        val answer = decoded()
        assertEquals(listOf("visit", "document", "note", "future"), answer.groups.map { it.kind.rawValue })
        assertEquals(listOf(1, 1, 1, 1), answer.groups.map { it.hits.size })
        assertTrue(answer.groups[0].hasMore)
        assertFalse(answer.isTruncated)
        assertEquals(RecordSearchPage.Area(RecordSearchPage.Place.seizures), answer.groups[3].hits[0].page)
    }

    @Test
    fun `marks stand on the word behind an emoji, and one past the end marks nothing`() = onMain {
        val title = checkNotNull(decoded().groups[1].hits[0].title)
        assertEquals(listOf("Schulter"), title.marks.map { title.text.substring(it) })
        assertFalse(RecordSearchText.of("abc", 2 to 9, 1 to 1).isMarked)
    }

    @Test
    fun `a passage starts at a word shortly before its match`() = onMain {
        val near = checkNotNull(decoded().groups[2].hits[0].snippet).startingNearMatch()
        assertEquals("…wieder die Schulter gezogen", near.text)
        assertEquals(listOf(12..19), near.marks)
        val early = RecordSearchText.of("Schulter links", 0 to 8)
        assertEquals(early, early.startingNearMatch())
    }

    @Test
    fun `the query is trimmed and within the length of the server`() {
        assertNull(RecordSearchRepository.wireQuery(""))
        assertNull(RecordSearchRepository.wireQuery(" a "))
        assertEquals("Knie", RecordSearchRepository.wireQuery("  Knie "))
        assertEquals("x".repeat(100), RecordSearchRepository.wireQuery("x".repeat(140)))
        assertEquals("never half a character", "x".repeat(99), RecordSearchRepository.wireQuery("x".repeat(99) + "🩻"))
    }

    // MARK: - Where a hit opens

    @Test
    fun `every path the server builds opens its own page`() {
        fun record(kind: RelatedLink.Kind) = RecordSearchPage.Record(RelatedLink(kind, recordID = "a1", label = "T", date = null))
        val pages = mapOf(
            "/checkups?visit=a1" to record(RelatedLink.Kind.encounter),
            "/illness/a1" to record(RelatedLink.Kind.conditionEpisode),
            "/documents?doc=a1" to record(RelatedLink.Kind.document),
            "/vaccinations?dose=a1" to record(RelatedLink.Kind.vaccination),
            "/medications/a1" to record(RelatedLink.Kind.medication),
            "/labs/a1" to RecordSearchPage.LabMarker("a1", "T"),
            "/labs?analyte=LDL%20%2F%20HDL" to RecordSearchPage.LabMarker(null, "LDL / HDL"),
            "/imaging?exam=a1" to RecordSearchPage.ImagingExam("a1"),
            "/insights/workouts/a1" to RecordSearchPage.Workout("a1"),
            "/illness?symptom=a1" to RecordSearchPage.Area(RecordSearchPage.Place.illness),
            "/illness?day=2026-03-03" to RecordSearchPage.Area(RecordSearchPage.Place.illness),
            "/measurements?day=2026-03-03" to RecordSearchPage.Area(RecordSearchPage.Place.measurements),
            "/mood?from=2026-03-03&to=2026-03-03" to RecordSearchPage.MoodHistory,
        )
        for ((path, page) in pages) assertEquals(path, page, RecordSearchPage.of(path, title = "T"))
    }

    @Test
    fun `an address that is no page of the app opens nothing`() {
        for (path in listOf("https://example.com/illness/a1", "//example.com", "/", "/admin", "/medications/a%2F..%2Fb", "")) {
            assertNull(path, RecordSearchPage.of(path, title = "T"))
        }
    }

    // MARK: - Availability

    @Test
    fun `not on a server before the route, not after a refusal, not on a record shared in parts`() {
        fun isAvailable(version: String?, active: AccountAccessEntry? = null, refused: Boolean = false) =
            RecordSearchAvailability.isAvailable(serverVersion = version, active = active, isRefused = refused)
        assertTrue(isAvailable("1.42.2"))
        assertTrue(isAvailable(null))
        assertFalse(isAvailable("1.41.9"))
        assertFalse(isAvailable("1.50.0", refused = true))
        assertTrue(isAvailable("1.50.0", active = sharedRecord("null")))
        assertFalse(isAvailable("1.50.0", active = sharedRecord("""["labs"]""")))
    }

    @Test
    fun `a record shared as a whole is searched under its own name, one shared in parts is not asked`() = onMain {
        assertEquals(APIClient.RecordRoute.WholeRecordQuery, APIClient.recordRoute("/api/search", HTTPMethod.post))
        answers()
        world.api.selectAccount(sharedRecord("null"))
        repository.search("schulter", limit = 5)
        assertEquals(listOf("a"), server.requests.map { it.headers["X-HealthLog-Account"] })
        world.api.selectAccount(sharedRecord("""["labs"]"""))
        assertTrue(thrownBy { repository.search("schulter", limit = 5) } is HLError)
        assertEquals(1, server.requests.size)
    }

    // MARK: - Store

    @Test
    fun `typing asks once it pauses, and an emptied field is idle again`() = onMain {
        answers()
        val store = store()
        store.query = "s"
        assertEquals(RecordSearchStore.Phase.Idle, store.phase)
        store.query = "schulter"
        assertEquals(RecordSearchStore.Phase.Searching, store.phase)
        store.task?.join()
        val loaded = store.phase as RecordSearchStore.Phase.Loaded
        assertEquals(4, loaded.answer.groups.size)
        store.query = "schulter links"
        assertEquals("the hits stand in while the next word is on its way", loaded, store.phase)
        assertTrue(store.showsEarlierWord)
        store.query = ""
        assertEquals(RecordSearchStore.Phase.Idle, store.phase)
        assertFalse(store.isRefreshing)
    }

    @Test
    fun `more asks for the most the server gives, once`() = onMain {
        answers()
        val store = store()
        store.search("schulter")
        val answer = (store.phase as RecordSearchStore.Phase.Loaded).answer
        val visits = answer.groups.first()
        assertTrue(store.canShowMore(visits))
        assertFalse(store.isCutShort(answer))
        store.showMore(visits)
        assertTrue(store.isLoadingMore(visits))
        store.task?.join()
        assertEquals(listOf(5, 20), limits())
        assertFalse(store.canShowMore(visits))
        assertTrue("the server still has more than it gives", store.isCutShort(answer))
    }

    @Test
    fun `a refusal takes the search away, another failure can be tried again`() = onMain {
        for (status in listOf(404, 403, 500)) {
            answers(Answer.refusal(status, "x"))
            val store = store()
            store.search("schulter")
            assertEquals(RecordSearchStore.Phase.Failed, store.phase)
            assertEquals("$status", status != 500, store.isRefused)
            answers()
            store.retry()
            store.task?.join()
            assertTrue(store.phase is RecordSearchStore.Phase.Loaded)
        }
    }

    @Test
    fun `a held back search waits as long as the server says, a minute at most`() {
        assertEquals(12.seconds, RecordSearchStore.delayBeforeRetry(HLError.RateLimited(12.0)))
        assertEquals(60.seconds, RecordSearchStore.delayBeforeRetry(HLError.RateLimited(600.0)))
        assertEquals(1.seconds, RecordSearchStore.delayBeforeRetry(HLError.Server(409, null, "")))
        assertNull(RecordSearchStore.delayBeforeRetry(HLError.Server(500, null, "")))
    }

    @Test
    fun `the sign-out takes the words and the hits away`() = onMain {
        answers()
        val store = store()
        store.search("schulter")
        store.showMore((store.phase as RecordSearchStore.Phase.Loaded).answer.groups.first())
        store.clearOnLogout()
        assertEquals("", store.query)
        assertEquals(RecordSearchStore.Phase.Idle, store.phase)
        assertNull(store.answered)
        assertTrue(store.expanded.isEmpty())
        assertFalse(store.isRefused)
        assertFalse(store.isActive)
    }
}

/**
 * Which answer stands under which word. The server and the waits are held by
 * hand, so every step has happened when it is looked at. From
 * `RecordSearchAnswerOrderTests.swift`.
 */
class RecordSearchAnswerOrderTests : StoreTest() {
    /** Answers in the order the test gives them, and does not notice that nobody waits any more. */
    private class HeldSearch : APIClientProtocol {
        private val requests = mutableListOf<CompletableDeferred<RecordSearchAnswer>>()
        private val count = MutableStateFlow(0)

        suspend fun sent(number: Int) = count.first { it >= number }
        fun answer(index: Int, given: RecordSearchAnswer) = requests[index].complete(given)
        fun refuse(index: Int, error: Exception) = requests[index].completeExceptionally(error)

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Any> send(request: APIRequest<T>): T = withContext(NonCancellable) {
            val held = CompletableDeferred<RecordSearchAnswer>().also { requests += it }
            count.value = requests.size
            held.await() as T
        }

        override suspend fun sendVoid(request: APIRequest<EmptyPayload>): Unit = error("unexpected")
        override suspend fun download(request: APIRequest<ByteArray>): Pair<ByteArray, HTTPURLResponse> = error("unexpected")
    }

    /** Those of a held length last until the test ends them, every other one is over at once. */
    private class HeldWaits(lengths: List<Duration>) {
        private val begun = lengths.associateWith { CompletableDeferred<Unit>() }
        private val over = lengths.associateWith { CompletableDeferred<Unit>() }

        suspend fun wait(length: Duration) {
            begun[length]?.complete(Unit)
            over[length]?.await()
        }

        suspend fun begun(length: Duration) = begun.getValue(length).await()
        fun end(length: Duration) = over.getValue(length).complete(Unit)
    }

    private val pause = 300.milliseconds
    private val standIn = pause + RecordSearchStore.patience
    private val api = HeldSearch()

    private fun store(waits: HeldWaits = HeldWaits(listOf()), shared: AccountAccessEntry? = null) =
        RecordSearchStore(RecordSearchRepository(api), sharedRecord = { shared }, pause = pause, wait = waits::wait)

    private fun answer(title: String, more: Boolean = false): RecordSearchAnswer {
        val hit = RecordSearchHit(id = "visit:$title", kind = RecordSearchKind.visit, title = RecordSearchText.of(title), path = "/checkups?visit=a1")
        return RecordSearchAnswer(listOf(RecordSearchGroup(RecordSearchKind.visit, listOf(hit), hasMore = more)))
    }

    private fun loaded(title: String, more: Boolean = false) = RecordSearchStore.Phase.Loaded(answer(title, more))

    /** A store with the hits for "knie" on the screen. */
    private suspend fun answeredKnee(waits: HeldWaits, more: Boolean = false): RecordSearchStore {
        val store = store(waits)
        store.query = "knie"
        val running = store.task
        api.sent(1)
        api.answer(0, answer("Knie", more))
        running?.join()
        return store
    }

    @Test
    fun `an answer that lands after the sign-out is dropped`() = onMain {
        for ((index, succeeds) in listOf(true, false).withIndex()) {
            val store = store()
            store.query = "schulter"
            val running = store.task
            api.sent(index + 1)
            store.clearOnLogout()
            if (succeeds) api.answer(index, answer("Schulter")) else api.refuse(index, HLError.Server(403, null, ""))
            running?.join()
            assertEquals("", store.query)
            assertEquals(RecordSearchStore.Phase.Idle, store.phase)
            assertNull(store.answered)
            assertFalse(store.isRefused)
        }
    }

    @Test
    fun `the answer to an older word never stands under the newer one, whichever comes first`() = onMain {
        val store = store()
        store.query = "knie"
        val first = store.task
        api.sent(1)
        store.query = "schulter"
        val second = store.task
        api.sent(2)
        api.answer(0, answer("Knie"))
        first?.join()
        assertEquals(RecordSearchStore.Phase.Searching, store.phase)
        api.answer(1, answer("Schulter"))
        second?.join()
        assertEquals(loaded("Schulter"), store.phase)

        store.query = "knie links"
        val third = store.task
        api.sent(3)
        store.query = "hand"
        val fourth = store.task
        api.sent(4)
        api.answer(3, answer("Hand"))
        fourth?.join()
        api.refuse(2, HLError.Server(500, null, ""))
        third?.join()
        assertEquals(loaded("Hand"), store.phase)
        assertFalse(store.showsEarlierWord)
    }

    @Test
    fun `the hits of the word before stand in as such, and go when the answer takes too long`() = onMain {
        val waits = HeldWaits(listOf(standIn))
        val store = answeredKnee(waits, more = true)
        assertFalse(store.showsEarlierWord)
        store.query = "schulter"
        val running = store.task
        api.sent(2)
        waits.begun(standIn)
        assertEquals(loaded("Knie", more = true), store.phase)
        assertTrue(store.showsEarlierWord)
        store.showMore(answer("Knie", more = true).groups[0])
        assertTrue("nothing further for a word that is no longer asked", store.expanded.isEmpty())

        waits.end(standIn)
        store.standInTask?.join()
        assertEquals(RecordSearchStore.Phase.Searching, store.phase)
        api.answer(1, answer("Schulter"))
        running?.join()
        assertEquals(loaded("Schulter"), store.phase)
        assertFalse(store.showsEarlierWord)
    }

    @Test
    fun `no matches does not outlive its word`() = onMain {
        val store = store()
        store.query = "knie"
        val first = store.task
        api.sent(1)
        api.answer(0, RecordSearchAnswer(emptyList()))
        first?.join()
        assertEquals(RecordSearchStore.Phase.Loaded(RecordSearchAnswer(emptyList())), store.phase)
        store.query = "schulter"
        assertEquals(RecordSearchStore.Phase.Searching, store.phase)
        val second = store.task
        api.sent(2)
        api.answer(1, answer("Schulter"))
        second?.join()
    }

    @Test
    fun `a search the server holds back shows neither the hits before nor no matches, and goes on by itself`() = onMain {
        val waits = HeldWaits(listOf(standIn, 40.seconds))
        val store = answeredKnee(waits)
        store.query = "schulter"
        val running = store.task
        api.sent(2)
        waits.begun(standIn)
        assertTrue(store.showsEarlierWord)
        api.refuse(1, HLError.RateLimited(40.0))
        waits.begun(40.seconds)
        assertEquals(RecordSearchStore.Phase.Waiting, store.phase)
        assertFalse(store.isRefreshing)

        waits.end(40.seconds)
        api.sent(3)
        api.answer(2, answer("Schulter"))
        running?.join()
        assertEquals(loaded("Schulter"), store.phase)
        val late = store.standInTask
        waits.end(standIn)
        late?.join()
        assertEquals("the time of the stand-in runs out later and takes nothing away", loaded("Schulter"), store.phase)
    }

    @Test
    fun `further hits that are held back leave the first ones on the screen`() = onMain {
        val waits = HeldWaits(listOf(40.seconds))
        val store = answeredKnee(waits, more = true)
        val group = answer("Knie", more = true).groups[0]
        store.showMore(group)
        val running = store.task
        api.sent(2)
        api.refuse(1, HLError.RateLimited(40.0))
        waits.begun(40.seconds)
        assertEquals(loaded("Knie", more = true), store.phase)
        assertTrue(store.isLoadingMore(group))
        waits.end(40.seconds)
        api.sent(3)
        api.answer(2, answer("Knie", more = true))
        running?.join()
        assertFalse(store.isLoadingMore(group))
    }

    @Test
    fun `a workout is offered in one's own record only`() = onMain {
        val run = RecordSearchHit(id = "workout:w1", kind = RecordSearchKind.workout, title = null, path = "/insights/workouts/w1")
        for ((index, shared) in listOf(null, sharedRecord("null")).withIndex()) {
            val store = store(shared = shared)
            store.query = "knie"
            val running = store.task
            api.sent(index + 1)
            api.answer(index, RecordSearchAnswer(listOf(RecordSearchGroup(RecordSearchKind.workout, listOf(run))) + answer("Knie").groups))
            running?.join()
            val kinds = (store.phase as RecordSearchStore.Phase.Loaded).answer.groups.map { it.kind }
            assertEquals(if (shared == null) listOf(RecordSearchKind.workout, RecordSearchKind.visit) else listOf(RecordSearchKind.visit), kinds)
        }
        assertEquals("the route takes no record", APIClient.RecordRoute.Actor, APIClient.recordRoute("/api/workouts/w1", HTTPMethod.get))
    }
}
