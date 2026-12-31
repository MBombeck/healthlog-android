package dev.healthlog.sync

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
import dev.healthlog.sync.sync.InMemorySyncStore
import dev.healthlog.sync.sync.SentTotal
import dev.healthlog.sync.sync.SyncEngine
import dev.healthlog.sync.sync.TypeState
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** A total is lowered only by the phone it came from, and that phone names the number it sent. */
class SentTotalsTest {
    private val steps = RecordKinds.byName("StepsRecord")!!
    private val water = RecordKinds.byName("HydrationRecord")!!
    private val now = Instant.parse("2026-11-28T12:00:00Z")
    private val day = LocalDate.parse("2026-11-27")

    /** What Health Connect holds, and the changes it reports next. */
    private inner class Source : HealthSource {
        val totals = mutableMapOf<LocalDate, Double>()
        val records = mutableListOf<SourceRecord>()
        var page: ChangesPage? = null
        var unreadable = false
        override suspend fun changesToken(kind: RecordKind) = "t0"
        override suspend fun changes(kind: RecordKind, token: String) = page?.also { page = null } ?: ChangesPage(emptyList(), emptyList(), token, hasMore = false)
        override suspend fun read(kind: RecordKind, start: Instant, end: Instant, pageToken: String?): RecordsPage {
            if (unreadable) throw SecurityException("taken back")
            return RecordsPage(records.filter { Instant.parse(it.wire.startTime) in start..<end }, null)
        }
        override suspend fun earliest(kind: RecordKind) = records.minOfOrNull { Instant.parse(it.wire.startTime) }
        override suspend fun dailyTotals(kind: RecordKind, from: LocalDate, to: LocalDate) =
            totals.filterKeys { it in from..to }.map { (d, v) -> WireAggregate.dayTotal(if (kind == steps) WireAggregate.STEPS else WireAggregate.HYDRATION, d, v, "hc") }
        override suspend fun hourlyHeartRate(start: Instant, end: Instant) = emptyList<WireAggregate>()

        fun change(on: LocalDate = day) { page = ChangesPage(listOf(record(on)), emptyList(), "t1", hasMore = false) }
        fun deletion() { page = ChangesPage(emptyList(), listOf("gone"), "t1", hasMore = false) }
    }

    private fun record(on: LocalDate) = SourceRecord(
        "${on}T09:00:00Z".let { WireRecord(id = "r-$on", type = "StepsRecord", startTime = it, endTime = it, startZoneOffsetSeconds = 0, endZoneOffsetSeconds = 0) },
    )

    private val source = Source()
    private val store = InMemorySyncStore()
    private val sent = mutableListOf<WireAggregate>()
    private var status: (WireAggregate) -> Pair<String, String?> = { "updated" to null }
    private var losesAnswer = false

    private suspend fun run(kind: RecordKind = steps, capabilities: List<String> = listOf("day-total-replaces"), history: Boolean = true) {
        sent.clear()
        if (store.load(kind.name) == TypeState()) {
            store.save(kind.name, TypeState(changesToken = "t0", backfillDone = true, backfillFloor = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()))
        }
        val answer: suspend (Batch) -> BatchResponse? = { batch ->
            sent += batch.aggregates
            if (losesAnswer) error("no answer")
            BatchResponse(results = batch.aggregates.mapIndexed { i, a -> status(a).let { ItemResult("aggregate", i, it.first, it.second) } })
        }
        val server = StateResponse(capabilities = capabilities)
        runCatching { SyncEngine(source, store, answer, { now }, ZoneOffset.UTC).run(listOf(kind), server, now.plus(Duration.ofDays(1)), history) }
            .onFailure { if (!losesAnswer) throw it }
    }

    private fun wire(a: WireAggregate) = WireJson.encodeToJsonElement(WireAggregate.serializer(), a).jsonObject["replaces"]?.toString()

    @Test
    fun `a day never sent says null, one that was sent says its number`() = runTest {
        source.totals[day] = 700.0
        source.change()
        run()
        assertEquals(listOf("null"), sent.map(::wire))
        source.totals[day] = 650.0
        source.change()
        run()
        assertEquals(listOf("700.0"), sent.map(::wire))
        assertEquals(listOf(650.0), sent.map { it.value })
    }

    @Test
    fun `a server without the word for it never sees the field, but the phone remembers`() = runTest {
        source.totals[day] = 700.0
        source.change()
        run(capabilities = emptyList())
        assertEquals(listOf(null), sent.map(::wire))
        source.change()
        run()
        assertEquals("the server was updated meanwhile", listOf("700.0"), sent.map(::wire))
    }

    @Test
    fun `after a lost answer both numbers go out, and an answer leaves the new one`() = runTest {
        source.totals[day] = 700.0
        source.change()
        run()
        losesAnswer = true
        source.totals[day] = 650.0
        source.change()
        run()
        losesAnswer = false
        source.totals[day] = 600.0
        source.change()
        run()
        assertEquals(listOf("[700.0,650.0]"), sent.map(::wire))
        source.change()
        run()
        assertEquals(listOf("600.0"), sent.map(::wire))
    }

    @Test
    fun `a total the server keeps lower is settled and changes nothing that was known`() = runTest {
        source.totals[day] = 300.0
        source.change()
        status = { "skipped" to "lower_than_stored" }
        run()
        source.change()
        run()
        assertEquals("never taken, so never this phone's", listOf("null"), sent.map(::wire))
        status = { "updated" to null }
        source.totals[day] = 900.0
        source.change()
        run()
        status = { "skipped" to "stale" }
        source.totals[day] = 800.0
        source.change()
        run()
        source.change()
        run()
        assertEquals(listOf("900.0"), sent.map(::wire))
    }

    @Test
    fun `a day that may be half hidden is never lowered`() = runTest {
        val old = LocalDate.parse("2026-10-20")
        source.totals[old] = 9000.0
        source.change(old)
        run()
        source.totals[old] = 12.0
        source.change(old)
        run(history = false)
        assertEquals("without the history permission part of it may be missing", listOf("null"), sent.map(::wire))
        source.totals[day] = 700.0
        source.change()
        run()
        source.change()
        run(history = false)
        assertEquals("a day it can read whole", listOf("700.0"), sent.map(::wire))
    }

    @Test
    fun `at most four numbers, and the confirmed one always among them`() {
        var total = SentTotal(confirmed = 1.0)
        for (value in listOf(2.0, 3.0, 4.0, 5.0, 6.0)) total = total.sending(value)
        assertEquals(listOf(1.0, 4.0, 5.0, 6.0), total.possible)
        assertEquals(JsonNull, SentTotal().wire())
    }

    @Test
    fun `a day that was emptied takes back the total this phone sent`() = runTest {
        source.totals[day] = 700.0
        source.change()
        run()
        source.totals.clear()
        source.deletion()
        run()
        assertEquals(listOf(day.toString() to 0.0), sent.map { it.day to it.value })
        assertEquals(listOf("700.0"), sent.map(::wire))
        source.deletion()
        run()
        assertEquals("said once", emptyList<WireAggregate>(), sent)
    }

    @Test
    fun `a day that only looks empty is left alone`() = runTest {
        source.totals[day] = 700.0
        source.change()
        run()
        source.totals.clear()
        source.records += record(day)
        source.deletion()
        run()
        assertEquals("its record is there, the sum is not", emptyList<WireAggregate>(), sent)
        source.records.clear()
        source.unreadable = true
        source.deletion()
        run()
        assertEquals("nobody can say", emptyList<WireAggregate>(), sent)
    }

    @Test
    fun `an expired token never empties a day`() = runTest {
        source.totals[day] = 1.5
        source.change()
        run(water)
        source.totals.clear()
        source.records += record(LocalDate.parse("2026-11-20"))
        source.page = ChangesPage(emptyList(), emptyList(), "", hasMore = false, expired = true)
        run(water)
        assertTrue("$sent", sent.none { it.value == 0.0 })
    }

    @Test
    fun `a deletion sends the day it changed and not thirty days again`() = runTest {
        for (back in 0L..29) {
            source.totals[day.minusDays(back)] = 2.0
            source.change(day.minusDays(back))
            run(water)
        }
        source.totals[day.minusDays(3)] = 1.0
        source.deletion()
        run(water)
        assertEquals(listOf(day.minusDays(3).toString() to 1.0), sent.map { it.day to it.value })
        // An older server hears of a day it may hold from before the numbers were kept.
        source.deletion()
        run(water, capabilities = emptyList())
        assertTrue(sent.none { it.value == 2.0 || it.value == 1.0 })
    }

    @Test
    fun `the numbers go with the pairing and with a type the server drops`() = runTest {
        source.totals[day] = 700.0
        source.change()
        run()
        assertFalse(store.all().values.all { it.totals.isEmpty() })
        val listsOthers = StateResponse(wantedTypes = listOf("WeightRecord"))
        SyncEngine(source, store, { null }, { now }, ZoneOffset.UTC).run(emptyList(), listsOthers, now.plus(Duration.ofDays(1)))
        assertTrue(store.all().values.all { it.totals.isEmpty() })
        source.change()
        run()
        store.clear()
        source.change()
        run()
        assertEquals(listOf("null"), sent.map(::wire))
    }
}
