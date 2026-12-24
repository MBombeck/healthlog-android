package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.models.custommetrics.CustomMetricPatch
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.LabResultPatch
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.stores.MeasurementRemindersStore
import dev.healthlog.android.stores.StoreTest
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test

/** What is written down for a page without a network, and for a change that waits, is read back as it was. */
class KeptPagesTest : StoreTest() {
    private class Connection(private val isOnline: Boolean) : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(isOnline)
        override suspend fun isCurrentlyOnline() = isOnline
    }

    /** Once from the server and once from the shelf. */
    private suspend fun <Page> keeps(answer: String, read: suspend (SWRCoordinator) -> Page): Page {
        val shelf = SWRCache.makeInMemory(context)
        server.requests.clear()
        server.answer = { Answer.data(answer) }
        val online = SWRCoordinator(shelf, Connection(isOnline = true))
        val first = read(online)
        online.drainPendingWrites()
        assertEquals(first, read(SWRCoordinator(shelf, Connection(isOnline = false))))
        assertEquals(1, server.requests.size)
        return first
    }

    @Test
    fun `lab values and their markers`() = onMain {
        val labs = keeps(
            """{"results":[
             {"id":"l1","biomarkerId":"bm1","panel":"Metabolic","analyte":"Glucose","value":5.4,"valueText":null,"unit":"mmol/L","referenceLow":3.9,
              "referenceHigh":5.6,"takenAt":"2026-06-10T08:00:00.000Z","source":"MANUAL","hasNote":true,"rangeStatus":"in-range",
              "createdAt":"2026-06-10T08:00:00.000Z","updatedAt":"2026-06-10T08:00:00.000Z","converted":true,"sourceValue":97.3,"sourceUnit":"mg/dL",
              "printedReferenceText":"70 - 100"},
             {"id":"l2","biomarkerId":null,"panel":null,"analyte":"Nitrite","value":null,"valueText":"negative","unit":"","referenceLow":null,
              "referenceHigh":null,"takenAt":"2026-06-10T08:00:00.000Z","source":"MANUAL","hasNote":false,"rangeStatus":"unknown",
              "createdAt":"2026-06-10T08:00:00.000Z","updatedAt":"2026-06-10T08:00:00.000Z"}],
             "meta":{"total":2,"limit":100,"offset":0}}""",
        ) { LabsRepository(world.api, world.outbox, it).labs() }
        assertEquals(listOf(true, null), labs.results.map { it.converted })

        val markers = keeps(
            """{"biomarkers":[{"id":"bm1","name":"Glucose","unit":"mmol/L","lowerBound":3.9,"upperBound":null,"panel":"Metabolic","hasContext":true,
             "context":"fasting","hidden":true,"aliases":["Glukose"],"units":[{"unit":"mg/dL","factor":0.0555}],
             "createdAt":"2026-06-10T08:00:00.000Z","updatedAt":"2026-06-10T08:00:00.000Z"}],"customPanels":["Mine"]}""",
        ) { LabsRepository(world.api, world.outbox, it).biomarkers() }
        assertEquals(listOf("Glukose"), markers.biomarkers.single().aliases)
        assertEquals(1, markers.biomarkers.single().units?.size)
    }

    @Test
    fun `metrics of one's own and the check-ups`() = onMain {
        val metrics = keeps(
            """{"customMetrics":[{"id":"metric-1","name":"Back pain","unit":"points","targetLow":0,"targetHigh":3,"decimals":0,"description":null,
             "correlationEnabled":true,"entryCount":7,"latest":{"measuredAt":"2026-12-20T08:00:00.000Z","unit":"points","value":2},
             "createdAt":"2026-01-01T00:00:00.000Z","updatedAt":"2026-01-01T00:00:00.000Z"}]}""",
        ) { CustomMetricsRepository(world.api, world.outbox, it).customMetrics() }
        assertEquals(7, metrics.customMetrics.single().entryCount)

        val checkUps = keeps(
            """[{"id":"r1","label":"Skin","measurementType":null,"intervalDays":365,"rrule":null,"anchorDate":"2024-08-01T00:00:00Z","endsOn":null,
             "origin":"COACH","notifyHour":10,"location":"Practice","nextDueAt":"2027-08-15T08:00:00Z","lastSatisfiedAt":"2025-08-11T08:04:00Z",
             "snoozedUntil":"2027-08-16T08:00:00Z","lastSkippedAt":"2026-08-15T11:20:00Z","skipCount":3,"enabled":false}]""",
        ) { swr -> MeasurementRemindersStore(MeasurementReminderRepository(world.api), swr = swr).apply { load() }.reminders }
        assertEquals(3, checkUps.single().skipCount)
    }

    /** Set, cleared and not named are three different wishes, also after a night in the outbox. */
    @Test
    fun `a change that waits`() {
        val lab = LabResultPatch(panel = RecordPatchField.Clear, note = RecordPatchField.Set("fasting"))
        assertEquals(lab, OutboxQueue.Payloads.decode<LabResultPatch>(OutboxQueue.Payloads.encode(lab)))
        val marker = BiomarkerPatch(name = "Ferritin", upperBound = RecordPatchField.Set(400.0), context = RecordPatchField.Clear, aliases = emptyList())
        assertEquals(marker, OutboxQueue.Payloads.decode<BiomarkerPatch>(OutboxQueue.Payloads.encode(marker)))
        val metric = CustomMetricPatch(targetLow = RecordPatchField.Clear, decimals = RecordPatchField.Set(1))
        assertEquals(metric, OutboxQueue.Payloads.decode<CustomMetricPatch>(OutboxQueue.Payloads.encode(metric)))
    }
}
