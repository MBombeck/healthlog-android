package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.MeasurementOutboxPayloads
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxReplayService
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A blood pressure goes and comes back as one reading: both halves, and on a server from 1.46.2 the pulse of the same cuff. */
class BloodPressureReadingDeleteTests : StoreTest() {
    private val at: Instant = Instant.ofEpochSecond(1_793_000_000)

    private fun pulse(id: String, value: Double, source: MeasurementSource, seconds: Long = 0, external: String? = null) = Measurement(
        id = id, kind = MetricKind.pulse, recordedAt = at.plusSeconds(seconds), value = MeasurementValue.Scalar(value), source = source, externalUUID = external,
    )

    private val reading = Measurement(
        id = "sys-1", kind = MetricKind.bloodPressure, recordedAt = at, value = MeasurementValue.BloodPressure(128.0, 84.0),
        source = MeasurementSource.withings, bloodPressureDiastolicId = "dia-1",
    )
    private val cuffPulse = pulse("pulse-1", 66.0, MeasurementSource.withings)
    private val others = listOf(
        pulse("pulse-later", 64.0, MeasurementSource.withings, seconds = 60),
        pulse("pulse-watch", 70.0, MeasurementSource.appleHealth),
        pulse("pulse-hour", 72.0, MeasurementSource.withings, external = "stats:HKQuantityTypeIdentifierHeartRate:2026-10-27T10"),
    )
    private val otherIDs = others.map { it.id }.toSet()
    private val undo = UndoCoordinator()

    /** The status of a restore, and of a DELETE. */
    private var restores = 200
    private var deletes = 200

    private fun store(version: String?, deleted: Int = 3): MeasurementsStore {
        server.requests.clear()
        server.answer = { request ->
            when (request.method to request.url.encodedPath) {
                "POST" to "/api/measurements/bulk-delete" -> Answer.data("""{"deleted":$deleted}""")
                "POST" to "/api/measurements/restore" -> if (restores == 200) Answer.data("""{"restored":3}""") else Answer(restores)
                "POST" to "/api/measurements" ->
                    Answer.data("""{"id":"new-sys","type":"BLOOD_PRESSURE_SYS","value":128,"measuredAt":"2026-11-04T10:00:00Z"}""")
                else -> if (request.method == "DELETE" && deletes != 200) Answer(deletes) else Answer.data("""{"deleted":true}""")
            }
        }
        return MeasurementsStore(
            MeasurementsRepository(world.api, outbox = world.outbox), undoCoordinator = undo,
            serverVersionDefaults = InMemoryUserDefaults(version?.let { mapOf(KnownServerVersion.defaultsKey to it) }.orEmpty()),
        ).apply { recent = listOf(others[0], reading, cuffPulse, others[1], others[2]) }
    }

    private val MeasurementsStore.ids: Set<String>
        get() = recent.map { it.id }.toSet()

    private fun sentIDs(): List<String> =
        Json.parseToJsonElement(server.requests.last().body?.utf8().orEmpty()).jsonObject.getValue("ids").jsonArray.map { it.jsonPrimitive.content }

    // MARK: - From 1.46.2

    @Test
    fun `a newer server takes the whole reading with one delete, and gives all of it back`() = onMain {
        val store = store("1.46.2")
        assertTrue(store.delete(reading))
        assertEquals(listOf("DELETE /api/measurements/sys-1"), server.asked)
        assertEquals(otherIDs, store.ids)

        undo.performUndo()
        assertEquals(listOf("DELETE /api/measurements/sys-1", "POST /api/measurements/restore"), server.asked)
        assertEquals("the systolic id stands for the reading", listOf("sys-1"), sentIDs())
        assertEquals(otherIDs + setOf("sys-1", "pulse-1"), store.ids)
        val times = store.recent.map { it.recordedAt }
        assertEquals("the newest first", times.sortedDescending(), times)
        assertEquals("pulse-later", store.recent.first().id)
        assertNull(store.error)
    }

    @Test
    fun `three deleted for two ids is no failure`() = onMain {
        val store = store("1.46.6", deleted = 3)
        assertTrue(store.bulkDelete(listOf(reading)))
        assertNull(store.error)
        assertEquals(listOf("POST /api/measurements/bulk-delete"), server.asked)
        assertEquals(listOf("sys-1", "dia-1"), sentIDs())
        assertEquals(otherIDs, store.ids)
    }

    @Test
    fun `an undo the server refuses takes the rows out again and says so`() = onMain {
        restores = 422
        val store = store("1.46.2")
        store.delete(reading)
        undo.performUndo()
        assertNotNull(store.error)
        assertEquals(otherIDs, store.ids)
        assertFalse("nothing is made anew", "POST /api/measurements" in server.asked)
    }

    @Test
    fun `a delete that waits is withdrawn by the undo, and the reading keeps its id and its time`() = onMain {
        deletes = 503
        val store = store("1.46.2")
        assertFalse(store.delete(reading))
        assertEquals(OutboxKind.deleteMeasurement, world.outbox.snapshot().first().kind)
        assertFalse("sys-1" in store.ids)

        undo.performUndo()
        assertEquals("it never goes out", 0, world.outbox.pendingCount())
        assertTrue("${server.asked}", server.asked.none { it.startsWith("POST") })
        assertEquals(at, store.recent.first { it.id == "sys-1" }.recordedAt)
    }

    // MARK: - Before that, or unknown

    @Test
    fun `an older server is told both halves, keeps the pulse, and gives both back`() = onMain {
        for (version in listOf("1.46.1", null)) {
            val store = store(version, deleted = 2)
            assertTrue("$version", store.delete(reading))
            assertEquals("$version", listOf("POST /api/measurements/bulk-delete"), server.asked)
            assertEquals(listOf("sys-1", "dia-1"), sentIDs())
            assertEquals(otherIDs + "pulse-1", store.ids)

            undo.performUndo()
            assertEquals("$version", "POST /api/measurements/restore", server.asked.last())
            assertEquals(2, server.asked.size)
            assertEquals(listOf("sys-1", "dia-1"), sentIDs())
            assertEquals(at, store.recent.first { it.id == "sys-1" }.recordedAt)
        }
    }

    @Test
    fun `a pulse goes alone`() = onMain {
        val store = store("1.46.2")
        store.delete(cuffPulse)
        assertEquals(listOf("DELETE /api/measurements/pulse-1"), server.asked)
        assertEquals(otherIDs + "sys-1", store.ids)
    }

    // MARK: - Later, from the outbox

    @Test
    fun `the outbox takes the larger number as well`() = onMain {
        store("1.46.2", deleted = 3)
        world.outbox.enqueue(
            OutboxQueue.Operation(
                kind = OutboxKind.bulkDeleteMeasurements,
                payload = OutboxQueue.Payloads.encode(MeasurementOutboxPayloads.BulkDeleteMeasurements(listOf("sys-1", "dia-1"))),
            ),
        )
        world.outbox.enqueue(
            OutboxQueue.Operation(
                kind = OutboxKind.deleteMeasurement, payload = OutboxQueue.Payloads.encode(MeasurementOutboxPayloads.DeleteMeasurement("sys-2")),
            ),
        )
        OutboxReplayService(
            outbox = world.outbox, medicationsRepo = MedicationsRepository(world.api, world.outbox), currentUserProvider = { "hermetic-user" },
            measurementsRepo = MeasurementsRepository(world.api, outbox = world.outbox),
        ).runOnce()
        assertEquals(0, world.outbox.pendingCount())
        assertEquals(setOf("POST /api/measurements/bulk-delete", "DELETE /api/measurements/sys-2"), server.asked.toSet())
    }
}
