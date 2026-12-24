package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.GlucoseContextEdit
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementPatch
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.stores.MeasurementsStore
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From server 1.48 the context of a glucose reading can be changed: null clears it, a missing key keeps it. An older server hears nothing of it. */
class GlucoseContextEditTests : StoreTest() {
    private val at: Instant = Instant.ofEpochSecond(1_780_000_000)
    private val glucose = Measurement(
        id = "srv-glu-1", kind = MetricKind.glucose, recordedAt = at, value = MeasurementValue.Scalar(110.0), glucoseContext = GlucoseContext.fasting,
    )

    private fun defaults(version: String?) =
        InMemoryUserDefaults(version?.let { mapOf(KnownServerVersion.defaultsKey to it) }.orEmpty())

    private fun echo(context: String) = Answer.data(
        """{"id":"srv-glu-1","type":"BLOOD_GLUCOSE","value":110,"measuredAt":"2026-11-01T08:00:00Z","createdAt":"2026-11-01T08:00:00Z",
         "source":"MANUAL","externalId":null,"glucoseContext":$context,"notes":null}""",
    )

    private fun sent(): List<JsonObject> = server.requests.map { Json.parseToJsonElement(it.body?.utf8().orEmpty()).jsonObject }

    @Test
    fun `only a server that is known to take it is offered the change`() {
        for ((version, expected) in listOf("1.48.0" to true, "1.48.1" to true, "1.47.6" to false, null to false)) {
            assertEquals("$version", expected, GlucoseContextEdit.isSupported(defaults(version)))
        }
    }

    @Test
    fun `it is sent only for a glucose reading whose context changed`() {
        fun sends(kind: MetricKind, initial: GlucoseContext?, edited: GlucoseContext?, supported: Boolean = true) =
            GlucoseContextEdit.sends(kind = kind, initial = initial, edited = edited, supported = supported)
        assertTrue(sends(MetricKind.glucose, GlucoseContext.fasting, GlucoseContext.afterMeal))
        assertTrue("clearing it is a change", sends(MetricKind.glucose, GlucoseContext.fasting, null))
        assertTrue(sends(MetricKind.glucose, null, GlucoseContext.random))
        assertFalse(sends(MetricKind.glucose, GlucoseContext.fasting, GlucoseContext.fasting))
        assertFalse(sends(MetricKind.glucose, GlucoseContext.fasting, GlucoseContext.afterMeal, supported = false))
        assertFalse(sends(MetricKind.weight, null, GlucoseContext.fasting))
    }

    @Test
    fun `what the sheet changed becomes the patch`() {
        fun edit(row: Measurement, to: MeasurementValue, context: GlucoseContext?, taken: Boolean) =
            MeasurementPatch.edit(row, to = to, at = at, notes = null, context = context, serverTakesContext = taken)
        val changed = edit(glucose, MeasurementValue.Scalar(115.0), GlucoseContext.random, taken = true)
        assertEquals(115.0, changed.value)
        assertEquals(GlucoseContext.random, changed.glucoseContext)
        assertTrue(changed.sendsGlucoseContext)
        assertFalse(edit(glucose, MeasurementValue.Scalar(115.0), GlucoseContext.random, taken = false).sendsGlucoseContext)

        val reading = Measurement(id = "bp", kind = MetricKind.bloodPressure, recordedAt = at, value = MeasurementValue.BloodPressure(120.0, 80.0))
        val pressure = edit(reading, MeasurementValue.BloodPressure(125.0, 82.0), GlucoseContext.fasting, taken = true)
        assertEquals(125.0 to 82.0, pressure.value to pressure.diastolic)
        assertNull(pressure.glucoseContext)
        assertFalse(pressure.sendsGlucoseContext)
    }

    @Test
    fun `the word of the server, null to clear, and nothing at all`() {
        fun wire(patch: MeasurementPatch) = Json.parseToJsonElement(encodeJSON(patch).decodeToString()).jsonObject["glucoseContext"]
        assertEquals(JsonPrimitive("POSTPRANDIAL"), wire(MeasurementPatch.of(110.0, glucoseContext = GlucoseContext.afterMeal, sendsGlucoseContext = true)))
        assertEquals(JsonNull, wire(MeasurementPatch.of(110.0, sendsGlucoseContext = true)))
        assertNull(wire(MeasurementPatch.of(110.0, glucoseContext = GlucoseContext.afterMeal)))

        fun kept(text: String) = decodeJSON<MeasurementPatch>(text.encodeToByteArray()).let { it.sendsGlucoseContext to it.glucoseContext }
        assertEquals(true to GlucoseContext.random, kept("""{"value":99,"glucoseContext":"RANDOM"}"""))
        assertEquals(true to null, kept("""{"value":99,"glucoseContext":null}"""))
        assertEquals(false to null, kept("""{"value":99}"""))
    }

    @Test
    fun `the change goes out at once, or from the outbox as it was saved`() = onMain {
        val repo = MeasurementsRepository(world.api, outbox = world.outbox)
        server.answer = { echo("\"POSTPRANDIAL\"") }
        val patch = MeasurementPatch.of(110.0, glucoseContext = GlucoseContext.afterMeal, sendsGlucoseContext = true)
        assertEquals(GlucoseContext.afterMeal, repo.update("srv-glu-1", patch = patch, kind = MetricKind.glucose).glucoseContext)
        repo.update("srv-glu-1", patch = MeasurementPatch.of(110.0, sendsGlucoseContext = true), kind = MetricKind.glucose)
        assertEquals(listOf(JsonPrimitive("POSTPRANDIAL"), JsonNull), sent().map { it["glucoseContext"] })

        val random = MeasurementPatch.of(110.0, glucoseContext = GlucoseContext.random, sendsGlucoseContext = true)
        world.outbox.enqueue(
            OutboxQueue.Operation(
                kind = OutboxKind.updateMeasurement,
                payload = OutboxQueue.Payloads.encode(
                    MeasurementOutboxPayloads.UpdateMeasurement("srv-glu-1", random, MetricKind.glucose, glucoseContext = GlucoseContext.random),
                ),
                idempotencyKey = "key-glucose-edit-replay",
            ),
        )
        server.requests.clear()
        OutboxReplayService(
            outbox = world.outbox, medicationsRepo = MedicationsRepository(world.api, world.outbox), currentUserProvider = { "hermetic-user" },
            measurementsRepo = repo,
        ).runOnce()
        assertEquals(0, world.outbox.pendingCount())
        assertEquals(JsonPrimitive("RANDOM"), sent().single()["glucoseContext"])
    }

    @Test
    fun `the store asks the version of the server`() = onMain {
        server.answer = { echo("\"FASTING\"") }
        for ((version, expected) in listOf("1.48.0" to JsonPrimitive("BEDTIME"), "1.47.6" to null)) {
            server.requests.clear()
            val store = MeasurementsStore(MeasurementsRepository(world.api, outbox = world.outbox), serverVersionDefaults = defaults(version))
            assertTrue(store.update(glucose, value = glucose.value, recordedAt = at, note = null, glucoseContext = GlucoseContext.bedtime))
            assertEquals(version, expected, sent().last()["glucoseContext"])
        }
    }
}
