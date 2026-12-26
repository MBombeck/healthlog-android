package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.MedicationDayKey
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.ProfileDay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deleted on the server, an entry is gone from what a start without a connection reads. The rest of its list stays. */
class DeletedEntriesCacheTests : RecordRepositoryTest() {
    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private val world by lazy { World(server) }

    private class Case(val what: String, val key: CacheKey, val row: String, val left: String?, val delete: suspend DeletedEntriesCacheTests.(SWRCoordinator) -> Unit)

    private fun list(name: String? = null, field: String = "id"): Pair<String, String> {
        fun wrap(items: String) = if (name == null) "[$items]" else """{"$name":[$items],"note":"stays"}"""
        return wrap("""{"$field":"x-1","text":"gone"},{"$field":"x-2","text":"stays"}""") to wrap("""{"$field":"x-2","text":"stays"}""")
    }

    private fun case(what: String, key: CacheKey, rows: Pair<String, String> = list(), delete: suspend DeletedEntriesCacheTests.(SWRCoordinator) -> Unit) =
        Case(what, key, rows.first, rows.second, delete)

    private val key = "11111111-1111-4111-8111-111111111111"

    private fun labs(swr: SWRCoordinator) = LabsRepository(world.api, world.outbox, swr)
    private fun metrics(swr: SWRCoordinator) = CustomMetricsRepository(world.api, world.outbox, swr)
    private fun readings(swr: SWRCoordinator) = MeasurementsRepository(world.api, swr = swr, outbox = world.outbox)
    private fun mood(swr: SWRCoordinator) = MoodRepository(world.api, world.outbox, swr)

    private fun doses(swr: SWRCoordinator) = MedicationsRepository(world.api, world.outbox, swr)
    private val at = HLClock.now()
    private val today = MedicationDayKey.string(at, ProfileDay.timeZone)

    private val recent = CacheKey.MeasurementsRecentKind(type = "WEIGHT", limit = 400)
    private val series = CacheKey.MeasurementSeries(MetricKind.weight, days = 30)
    private val oneMetric = """{"metrics":[{"id":"m-1","latest":{"value":7,"unit":"","measuredAt":""}}]}"""

    private val cases = listOf(
        case("family history", CacheKey.FamilyHistory) { FamilyHistoryRepository(world.api, world.outbox, it).delete("x-1") },
        case("family history, queued", CacheKey.FamilyHistory) { FamilyHistoryRepository(world.api, world.outbox, it).replayDelete("x-1", key) },
        case("vaccination", CacheKey.Vaccinations, list("vaccinations")) { VaccinationsRepository(world.api, it).delete("x-1") },
        case("visit", CacheKey.Visits, list("visits")) { VisitsRepository(world.api, it).delete("x-1") },
        case("lab value", CacheKey.LabsResults, list("results")) { labs(it).deleteLab("x-1") },
        case("lab value, queued", CacheKey.LabsResults, list("results")) { labs(it).replayDeleteLab("x-1", key) },
        case("marker", CacheKey.Biomarkers, list("biomarkers")) { labs(it).deleteBiomarker("x-1") },
        case("marker, queued", CacheKey.Biomarkers, list("biomarkers")) { labs(it).replayDeleteBiomarker("x-1", key) },
        case("own metric", CacheKey.CustomMetrics, list("metrics")) { metrics(it).deleteMetric("x-1") },
        case("own metric, queued", CacheKey.CustomMetrics, list("metrics")) { metrics(it).replayDeleteMetric("x-1", key) },
        // The row names the newest value without its id: whether it was this one, nobody can say.
        Case("value of an own metric", CacheKey.CustomMetrics, oneMetric, left = null) { metrics(it).deleteEntry("m-1", "x-1") },
        Case("value of an own metric, queued", CacheKey.CustomMetrics, oneMetric, left = null) { metrics(it).replayDeleteEntry("m-1", "x-1", key) },
        case("mood", CacheKey.MoodEntries(days = 365)) { mood(it).delete("x-1") },
        case("mood, queued", CacheKey.MoodEntries(days = 365)) { mood(it).replayDelete("x-1", key) },
        case("own symptom", CacheKey.CycleCustomSymptoms, list("symptoms", field = "key")) { CycleRepository(world.api, world.outbox, it).softDeleteCustomSymptom("x-1") },
        case("reading", recent) { readings(it).delete("x-1") },
        case("reading, queued", recent) { readings(it).replayDelete("x-1", key) },
        case("reading in a chart", series, list("points")) { readings(it).delete("x-1") },
        case("several readings", recent) { readings(it).bulkDelete(listOf("x-1", "x-9")) },
        case("several readings, queued", series, list("points")) { readings(it).replayBulkDelete(listOf("x-1", "x-9"), key) },
        case("dose", CacheKey.MedicationsTodayIntakes(today)) { doses(it).deleteIntake("med-1", "x-1", shown = SeenIntake(at, takenAt = at)) },
        case("dose, queued", CacheKey.MedicationsTodayIntakes(today)) {
            doses(it).replayDeleteIntake("med-1", "x-1", IntakeUndoPrecondition.of(syncVersion = 1, idempotencyKey = null), SeenIntake(at, takenAt = at), key)
        },
        case("readings by their id in the health store", recent, list(field = "externalUUID")) { readings(it).deleteByExternalIDs(listOf("x-1")) },
    )

    @Test
    fun `a deleted entry is gone from the stored list, and the others stay`() = runBlocking<Unit> {
        server.answer = {
            Answer.data(
                when {
                    it.url.encodedPath.endsWith("bulk-delete") -> """{"deleted":1}"""
                    // A deletion that waited asks first whether the dose is still the one that was meant.
                    it.method == "GET" -> """{"events":[{"id":"x-1","medicationId":"med-1","scheduledFor":"${iso8601(at)}","takenAt":"${iso8601(at)}","skipped":false,"syncVersion":1}],"meta":{"total":1,"limit":25,"offset":0}}"""
                    else -> """{"deleted":true,"key":"x-1"}"""
                },
            )
        }
        val wrong = cases.mapNotNull { case ->
            val shelf = SWRCache.makeInMemory(context)
            shelf.write(case.key, case.row.encodeToByteArray())
            case.delete(this@DeletedEntriesCacheTests, SWRCoordinator(shelf, Online))
            val row = shelf.readPayload(case.key)
            if (row != null && case.left != null) assertTrue("${case.what} is asked for again", row.isStale(per = case.key))
            val left = row?.value?.decodeToString()
            if (left == case.left) null else "${case.what}: $left"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    /** A refused or unanswered delete takes nothing: the entry is still there. */
    @Test
    fun `what was not deleted stays in the stored list`() = runBlocking<Unit> {
        for (status in listOf(422, 503, 404)) {
            // The 404 is the one of a proxy.
            server.answer = { Answer(status, if (status == 404) "<html>404 page not found</html>" else """{"data":null,"error":"no"}""") }
            val shelf = SWRCache.makeInMemory(context)
            val (row, _) = list()
            shelf.write(recent, row.encodeToByteArray())
            val swr = SWRCoordinator(shelf, Online)
            failure { readings(swr).delete("x-1") }
            assertEquals("$status", row, shelf.readPayload(recent)?.value?.decodeToString())
        }
    }
}
