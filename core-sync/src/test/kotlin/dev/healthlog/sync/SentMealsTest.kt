package dev.healthlog.sync

import dev.healthlog.sync.api.ApiException
import dev.healthlog.sync.api.BatchResponse
import dev.healthlog.sync.api.ItemResult
import dev.healthlog.sync.api.StateResponse
import dev.healthlog.sync.api.WireAggregate
import dev.healthlog.sync.api.WireJson
import dev.healthlog.sync.api.WireRecord
import dev.healthlog.sync.health.ChangesPage
import dev.healthlog.sync.health.HealthSource
import dev.healthlog.sync.health.RecordKind
import dev.healthlog.sync.health.RecordKinds
import dev.healthlog.sync.health.RecordsPage
import dev.healthlog.sync.health.SourceRecord
import dev.healthlog.sync.sync.Batch
import dev.healthlog.sync.sync.InMemorySentLedger
import dev.healthlog.sync.sync.InMemorySyncStore
import dev.healthlog.sync.sync.Sent
import dev.healthlog.sync.sync.SentDatabase
import dev.healthlog.sync.sync.SentLedger
import dev.healthlog.sync.sync.SentMeals
import dev.healthlog.sync.sync.SyncEngine
import dev.healthlog.sync.sync.TypeState
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** What the phone says a meal replaces, against a server that keeps to the contract of HealthLog 1.51. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SentMealsTest {
    private val asks = StateResponse(capabilities = listOf(StateResponse.MEAL_REPLACES))

    /** Takes something out of a meal only for a request that names what is stored. */
    private class Server {
        val meals = mutableMapOf<String, JsonObject>()
        val got = mutableListOf<Batch>()

        /** The next requests arrive (true) or not, and get no answer either way. */
        val lose = ArrayDeque<Boolean>()
        private fun mark(meal: JsonObject) = "m" + meal.hashCode()

        suspend fun send(b: Batch): BatchResponse? {
            got += b
            val lost = lose.removeFirstOrNull()
            if (lost == false) throw ApiException.Offline(IOException("no route"))
            val answer = BatchResponse(results = b.records.mapIndexed(::meal) + b.deletes.mapIndexed { i, id ->
                ItemResult("delete", i, if (meals.remove(id) != null) "deleted" else "not_found")
            })
            if (lost == true) throw ApiException.Offline(IOException("no answer"))
            return answer
        }

        private fun meal(i: Int, r: WireRecord): ItemResult {
            val old = meals[r.id]
            val new = r.fields!!
            val loses = old != null && old.any { (k, v) -> (new[k]?.jsonPrimitive?.double ?: 0.0) < v.jsonPrimitive.double }
            if (loses && r.replaces != null && r.replaces != JsonPrimitive(mark(old!!))) return ItemResult("record", i, "skipped", "would_lose_nutrients")
            meals[r.id] = new
            return ItemResult("record", i, if (old == null) "inserted" else if (old == new) "unchanged" else "updated", state = mark(new).takeIf { r.replaces != null })
        }
    }

    private fun meal(vararg fields: Pair<String, Double>) = Batch(
        listOf(WireRecord(id = "soup", type = "NutritionRecord", name = "Soup", fields = buildJsonObject { fields.forEach { (k, v) -> put(k, v) } })), emptyList(), emptyList(),
    )

    private fun phone(server: Server, ledger: SentLedger = InMemorySentLedger(), state: StateResponse = asks) = SentMeals(ledger, state, server::send)

    private suspend fun SentMeals.lost(batch: Batch) = assertTrue(runCatching { send(batch) }.exceptionOrNull() is ApiException.Offline)

    @Test
    fun `an older server hears nothing of it`() = runTest {
        val server = Server()
        phone(server, state = StateResponse()).send(meal("energy" to 520.0))
        assertEquals(null, server.got.single().records.single().replaces)
    }

    @Test
    fun `on the wire it reads as the contract's examples do`() {
        fun json(r: WireRecord) = WireJson.encodeToString(WireRecord.serializer(), r)
        val meal = meal("energy" to 1.0).records.single()
        assertTrue(json(meal.copy(replaces = JsonPrimitive("_xF4"))).contains(""""replaces":"_xF4""""))
        assertTrue(json(meal.copy(replaces = JsonNull)).contains(""""replaces":null"""))
        assertFalse(json(meal).contains("replaces"))
    }

    @Test
    fun `the phone that sent a meal can take something out, another cannot`() = runTest {
        val server = Server()
        val mine = phone(server)
        mine.send(meal("energy" to 520.0, "protein" to 32.0))
        assertEquals(JsonNull, server.got.last().records.single().replaces)
        phone(server).send(meal("energy" to 520.0))
        assertEquals(setOf("energy", "protein"), server.meals["soup"]!!.keys)
        mine.send(meal("energy" to 520.0))
        assertEquals(setOf("energy"), server.meals["soup"]!!.keys)
        mine.send(meal("energy" to 400.0))
        assertEquals(400.0, server.meals["soup"]!!["energy"]!!.jsonPrimitive.double, 0.0)
    }

    @Test
    fun `a meal without an answer goes out once more as it was, before it changes`() = runTest {
        for (arrived in listOf(true, false)) {
            val server = Server()
            val phone = phone(server)
            server.lose += arrived
            phone.lost(meal("energy" to 520.0, "protein" to 32.0))
            phone.send(meal("energy" to 520.0))
            val (first, again, changed) = server.got.map { it.records.single() }
            assertEquals(first, again)
            assertEquals(setOf("energy"), changed.fields!!.keys)
            assertEquals("arrived $arrived", setOf("energy"), server.meals["soup"]!!.keys)
        }
    }

    @Test
    fun `the same meal again needs no extra request`() = runTest {
        val server = Server()
        val phone = phone(server)
        server.lose += true
        phone.lost(meal("energy" to 520.0))
        phone.send(meal("energy" to 520.0))
        assertEquals(2, server.got.size)
        phone.send(meal("energy" to 100.0))
        assertEquals(100.0, server.meals["soup"]!!["energy"]!!.jsonPrimitive.double, 0.0)
    }

    @Test
    fun `a meal another phone added to meanwhile keeps what was added`() = runTest {
        val server = Server()
        val phone = phone(server)
        phone.send(meal("energy" to 520.0))
        server.lose += true
        phone.lost(meal("energy" to 500.0))
        phone(server).send(meal("energy" to 520.0, "protein" to 32.0))
        phone.send(meal("energy" to 400.0))
        assertEquals(setOf("energy", "protein"), server.meals["soup"]!!.keys)
    }

    @Test
    fun `a last content the server refuses as a whole does not hold back the next`() = runTest {
        val ledger = InMemorySentLedger()
        var refuse = false
        val got = mutableListOf<Batch>()
        val phone = SentMeals(ledger, asks) { b ->
            got += b
            if (got.size == 1) throw ApiException.Offline(IOException())
            if (refuse) { refuse = false; throw ApiException.Failed(422, null) }
            BatchResponse(results = listOf(ItemResult("record", 0, "inserted", state = "s")))
        }
        phone.lost(meal("energy" to 1.0))
        refuse = true
        phone.send(meal("energy" to 2.0))
        assertEquals(listOf(1.0, 1.0, 2.0), got.map { it.records.single().fields!!["energy"]!!.jsonPrimitive.double })
        assertEquals(Sent("s"), ledger.load("NutritionRecord", listOf("soup"))["soup"])
    }

    @Test
    fun `a deleted meal is forgotten`() = runTest {
        val server = Server()
        val ledger = InMemorySentLedger()
        val phone = phone(server, ledger)
        phone.send(meal("energy" to 520.0))
        phone.send(Batch(emptyList(), emptyList(), listOf("soup")))
        assertTrue(ledger.load("NutritionRecord", listOf("soup")).isEmpty())
    }

    @Test
    fun `the database keeps what the one in memory does, per pairing`() = runTest {
        val db = SentDatabase(RuntimeEnvironment.getApplication())
        for (ledger in listOf(InMemorySentLedger(), db.of("a"))) {
            ledger.save("k", mapOf("1" to Sent("5.0", listOf("6.0", "7.0")), "2" to Sent(null, listOf("{\"a\":\"ü\"}")), "3" to Sent("x")))
            ledger.save("k", mapOf("3" to null, "1" to Sent("8.0")))
            assertEquals(mapOf("1" to Sent("8.0"), "2" to Sent(null, listOf("{\"a\":\"ü\"}"))), ledger.load("k", listOf("1", "2", "3", "4")))
            assertTrue(ledger.load("other", listOf("1")).isEmpty())
        }
        assertTrue(db.of("b").load("k", listOf("1")).isEmpty())
        db.of("a").save("other", mapOf("1" to Sent("1")))
        db.of("a").forget("k")
        assertTrue(db.of("a").load("k", listOf("1", "2")).isEmpty())
        assertEquals(1, db.of("a").load("other", listOf("1")).size)
        db.clear()
        assertTrue(db.of("a").load("other", listOf("1")).isEmpty())
    }

    @Test
    fun `a run names what it sent before, and forgets it with the type`() = runTest {
        val kind = RecordKinds.byName("NutritionRecord")!!
        val now = Instant.parse("2026-12-22T12:00:00Z")
        var next = 520.0
        val source = object : HealthSource {
            override suspend fun changesToken(kind: RecordKind) = "t"
            override suspend fun changes(kind: RecordKind, token: String) =
                ChangesPage(meal("energy" to next).records.map { SourceRecord(it) }, emptyList(), token, hasMore = false)
            override suspend fun read(kind: RecordKind, start: Instant, end: Instant, pageToken: String?) = RecordsPage(emptyList(), null)
            override suspend fun earliest(kind: RecordKind): Instant? = null
            override suspend fun dailyTotals(kind: RecordKind, from: LocalDate, to: LocalDate) = emptyList<WireAggregate>()
            override suspend fun hourlyHeartRate(start: Instant, end: Instant) = emptyList<WireAggregate>()
        }
        val server = Server()
        val ledger = InMemorySentLedger()
        val store = InMemorySyncStore().apply { save(kind.name, TypeState(changesToken = "t", backfillDone = true)) }
        suspend fun run(kinds: List<RecordKind>, state: StateResponse) =
            SyncEngine(source, store, server::send, { now }, ZoneOffset.UTC, meals = ledger).run(kinds, state, now.plus(Duration.ofDays(1)))
        run(listOf(kind), asks)
        next = 400.0
        run(listOf(kind), asks)
        assertEquals(400.0, server.meals["soup"]!!["energy"]!!.jsonPrimitive.double, 0.0)
        assertEquals(1, ledger.load(kind.name, listOf("soup")).size)
        run(emptyList(), asks.copy(wantedTypes = listOf("WeightRecord")))
        assertTrue(ledger.load(kind.name, listOf("soup")).isEmpty())
    }
}
