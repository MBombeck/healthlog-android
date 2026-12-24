package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricTypeKindResolver
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.TimeBucket
import dev.healthlog.android.repositories.PersonalRecordsRepository
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `PersonalRecordsStoreEnrichmentTests.swift` and `PersonalRecordsStoreDerivedMergeTests.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersonalRecordsStoreEnrichmentTests {
    @get:Rule
    val server = TestServer()

    /** A Tuesday. */
    private val now = Instant.ofEpochSecond(1_716_854_400)
    private val calendar = Calendar(ZoneOffset.UTC)

    private fun daysAgo(days: Int): Instant = now.addingTimeInterval(-days * 86_400.0)

    private fun record(id: String, metricType: String, value: Double, at: Instant = now, slot: String? = null, unit: String = "") = PersonalRecordDTO(
        id = id, userId = "u1", metricType = metricType, metricSlot = slot, direction = PersonalRecordDTO.Direction.max, value = value, unit = unit,
        achievedAt = at, sourceMeasurementId = null, source = "TEST", externalId = null, createdAt = at,
    )

    /** What the phone works out itself, and what it was asked to leave out. */
    private class Derived(private val records: List<PersonalRecordDTO>) : PersonalRecordsDerivedSource {
        var excluded: Set<String> = emptySet()

        override suspend fun derivedRecords(metricTypeFilter: String?, excluding: Set<String>): List<PersonalRecordDTO> {
            excluded = excluding
            return records.filter { it.metricType !in excluding }
        }
    }

    private fun makeStore(derived: PersonalRecordsDerivedSource?, answer: Answer = Answer.data("[]")): PersonalRecordsStore {
        server.answer = { answer }
        return PersonalRecordsStore(PersonalRecordsRepository(World(server).api), derivedSource = derived, clock = { now })
    }

    private suspend fun enrich(record: PersonalRecordDTO, previous: Double?) =
        PersonalRecordsStore.enrich(record, previousValue = previous, provider = null, now = now, calendar = calendar)

    @Test
    fun enrichmentResolvesKindAndBucket() = runBlocking {
        val enriched = enrich(record("weight.1", "WEIGHT", 78.2), previous = 81.0)
        assertEquals(MetricKind.weight, enriched.kind)
        assertEquals(TimeBucket.week, enriched.bucket)
        val delta = checkNotNull(enriched.delta)
        assertEquals(-2.8, delta.absolute, 0.0001)
        assertEquals(-2.8 / 81.0, checkNotNull(delta.percent), 0.0001)
    }

    @Test
    fun enrichmentTolerantOfUnknownTypes() = runBlocking {
        val enriched = enrich(record("x.1", "UNKNOWN_METRIC", 1.0), previous = null)
        assertNull(enriched.kind)
        assertEquals(emptyList<Double>(), enriched.sparklineValues)
        assertNull(enriched.peakIndex)
        assertNull("the first of its kind", enriched.delta)
    }

    @Test
    fun `the newest window has the record on top, and a window holds the narrower ones`() = runBlocking {
        val records = listOf(
            record("all", "HRV", 60.0, daysAgo(3 * 365)), record("week", "WEIGHT", 80.0), record("year", "PULSE", 64.0, daysAgo(140)),
        )
        val store = makeStore(Derived(records))
        store.load()
        assertEquals("week", store.heroRecord?.id)
        val shown = TimeBucket.entries.associateWith { bucket ->
            store.selectedBucket = bucket
            store.visibleRecords.map { it.id }.toSet()
        }
        assertEquals(setOf("week"), shown[TimeBucket.week])
        assertEquals(setOf("week"), shown[TimeBucket.month])
        assertEquals(setOf("week", "year"), shown[TimeBucket.year])
        assertEquals(setOf("week", "year", "all"), shown[TimeBucket.allTime])
        store.clearOnLogout()
        assertEquals(0, store.enrichedRecords.size)
        assertEquals(TimeBucket.week, store.selectedBucket)
    }

    /** The words of the catalogue, one for each language the app speaks. */
    @Test
    fun `a row of days is told by its name in every language`() = runBlocking {
        val slots = listOf(
            "Längste Serie ≥ 10.000 (30 Tage)", "Longest streak ≥ 10,000 (30 days)", "Langste reeks ≥ 10.000 (30 dagen)", "10,000 이상 최장 연속 기록 (30일)",
            "Racha más larga ≥ 10.000 (30 días)", "Самая длинная серия ≥ 10 000 (30 дней)", "最长连续 ≥ 10,000（30 天）",
        )
        for (slot in slots) {
            val row = record("row", "ACTIVITY_STEPS", 30.0, slot = slot)
            val store = makeStore(Derived(listOf(record("plain", "ACTIVITY_STEPS", 23_000.0), row)))
            store.load()
            assertEquals(slot, listOf("row"), store.streakRecords.map { it.id })
        }
    }

    @Test
    fun timeBucketInclusion() {
        for (window in TimeBucket.entries) for (record in TimeBucket.entries) assertEquals("$window $record", record <= window, window.includes(record))
    }

    @Test
    fun timeBucketClassify() {
        fun bucket(days: Int) = TimeBucket.classify(achievedAt = daysAgo(days), now = now, calendar = calendar, firstWeekday = 2)
        assertEquals(
            listOf(TimeBucket.week, TimeBucket.week, TimeBucket.month, TimeBucket.year, TimeBucket.allTime), listOf(0, 1, 2, 40, 4 * 365).map(::bucket),
        )
    }

    @Test
    fun previousValuesPerRecord() {
        val weights = listOf(record("w1", "WEIGHT", 78.0), record("w2", "WEIGHT", 80.0, daysAgo(30)), record("w3", "WEIGHT", 82.0, daysAgo(90)))
        assertEquals(mapOf("w1" to 80.0, "w2" to 82.0), PersonalRecordsStore.previousValuesByRecord(weights))
    }

    /** Five kilometres and the longest run share a type and have nothing to say to each other. */
    @Test
    fun previousValuesPerSlot() {
        val type = "WALKING_RUNNING_DISTANCE"
        val runs = listOf(
            record("5k.new", type, 1500.0, slot = "running_5km_time", unit = "s"),
            record("longest", type, 21_000.0, daysAgo(30), slot = "running_longest", unit = "m"),
            record("5k.old", type, 1560.0, daysAgo(31), slot = "running_5km_time", unit = "s"),
        )
        assertEquals(mapOf("5k.new" to 1560.0), PersonalRecordsStore.previousValuesByRecord(runs))
    }

    @Test
    fun resolverHandlesCanonicalAndUnknown() {
        val expected = mapOf(
            "WEIGHT" to MetricKind.weight, "BLOOD_PRESSURE_SYS" to MetricKind.bloodPressure, "FLIGHTS_CLIMBED" to MetricKind.flightsClimbed,
            "TIME_IN_DAYLIGHT" to MetricKind.timeInDaylight, "ACTIVITY_STEPS" to MetricKind.steps, "SLEEP_DURATION" to MetricKind.sleep,
            "UNKNOWN_FUTURE" to null,
        )
        assertEquals(expected, expected.keys.associateWith { MetricTypeKindResolver.kind(forMetricType = it) })
    }

    // MARK: - Beside the records of the server

    private val steps = record("client.steps.best", "ACTIVITY_STEPS", 18_500.0)

    @Test
    fun emptyServerSurfacesDerived() = runBlocking {
        val store = makeStore(Derived(listOf(steps)))
        store.load()
        assertEquals(listOf("client.steps.best"), store.records.map { it.id })
    }

    @Test
    fun serverWinsBucket() = runBlocking {
        val derived = Derived(listOf(steps))
        val store = makeStore(
            derived,
            Answer.data(
                """
                [{"id":"server.steps.1","userId":"u1","metricType":"ACTIVITY_STEPS","metricSlot":null,"direction":"MAX","value":21000,"unit":"steps",
                  "achievedAt":"2026-05-01T10:00:00Z","sourceMeasurementId":null,"source":"APPLE_HEALTH","externalId":null,"createdAt":"2026-05-01T10:01:00Z"}]
                """,
            ),
        )
        store.load()
        assertEquals(setOf("ACTIVITY_STEPS"), derived.excluded)
        assertEquals(listOf("server.steps.1"), store.records.map { it.id })
    }

    @Test
    fun serverFailureKeepsDerived() = runBlocking {
        val failing = Answer(500, """{"data":null,"error":"boom"}""")
        val store = makeStore(Derived(listOf(steps)), failing)
        store.load()
        assertEquals(listOf("client.steps.best"), store.records.map { it.id })
        assertNull(store.error)
        val alone = makeStore(null, failing)
        alone.load()
        assertTrue(alone.records.isEmpty() && alone.error != null)
    }

    @Test
    fun noDerivedSourceBackcompat() = runBlocking {
        val store = makeStore(null)
        store.load()
        assertEquals(0, store.records.size)
        assertNull(store.error)
    }
}
