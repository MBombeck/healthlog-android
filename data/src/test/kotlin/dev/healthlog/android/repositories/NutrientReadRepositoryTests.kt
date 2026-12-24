package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.NutrientWaterWriteMode
import dev.healthlog.android.models.NutrientWaterWriteRequestDTO
import dev.healthlog.android.stores.NutrientStore
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.thrownBy
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.decodeJSON
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Nutrients by day, and a glass of water that keeps the day it was tapped on. */
class NutrientReadRepositoryTests : StoreTest() {
    private val repo by lazy { NutrientReadRepository(world.api, world.outbox) }
    private val saved = Answer.data("""{"day":"2026-07-06","nutrient":"water","source":"MANUAL","amount":300,"unit":"ml"}""")

    private fun body() = decodeJSON<NutrientWaterWriteRequestDTO>(checkNotNull(server.requests.last().body).toByteArray())

    private suspend fun waiting() =
        world.outbox.snapshot().filter { it.kind == OutboxKind.logNutrientWater }.map { OutboxQueue.Payloads.decode<NutrientOutboxPayloads.LogNutrientWater>(it.payload).body }

    // MARK: - Reads

    @Test
    fun `the overview of some days, and one nutrient day by day`() = onMain {
        server.answer = {
            Answer.data("""{"windowDays":14,"nutrients":[{"nutrient":"water","unit":"ml","latestDay":"2026-07-06","latestAmount":1500,"daysWithData":3}]}""")
        }
        val overview = repo.overview(days = 14)
        assertEquals("/api/nutrients?days=14", server.requests.last().url.run { "$encodedPath?$query" })
        assertEquals(14, overview.windowDays)
        assertEquals(listOf(NutrientCode.water to 1500.0), overview.nutrients.map { it.nutrient to it.latestAmount })
        server.answer = {
            Answer.data(
                """{"nutrient":"vitamin_c","unit":"mg","windowDays":7,"days":[{"day":"2026-07-05","amount":0},{"day":"2026-07-06","amount":88}],
                 "reference":{"kind":"PRI","direction":"target","value":95,"source":"EFSA DRV 2013 (adults)"}}""",
            )
        }
        val series = repo.dailySeries(nutrient = NutrientCode.vitaminC, days = 7)
        assertEquals("/api/nutrients/daily?nutrient=vitamin_c&days=7", server.requests.last().url.run { "$encodedPath?$query" })
        assertEquals(95.0, series.reference?.value)
        assertEquals(88.0, series.latestNonEmptyDay?.amount)
    }

    // MARK: - Water

    @Test
    fun `a glass of water goes out with its day and a key, and a queued one under its own`() = onMain {
        server.answer = { saved }
        assertEquals("MANUAL", repo.quickAddWater(amountMl = 300.0, mode = NutrientWaterWriteMode.add).source)
        assertEquals("POST /api/nutrients/water", server.asked.single())
        assertFalse(server.requests.single().headers["Idempotency-Key"].isNullOrEmpty())
        assertEquals(300.0 to NutrientWaterWriteMode.add, body().amountMl to body().mode)
        assertNotNull(body().day)
        repo.replayWaterQuickAdd(NutrientWaterWriteRequestDTO(200.0, NutrientWaterWriteMode.add, day = "2026-07-06"), idempotencyKey = "persisted-key-xyz")
        assertEquals("persisted-key-xyz", server.requests.last().headers["Idempotency-Key"])
    }

    @Test
    fun `one that waits over midnight keeps the day of the tap`() = onMain {
        server.answer = { Answer(503, "{}") }
        val midnight = checkNotNull(ProfileDay.startOfDay(forKey = "2026-09-21", timeZone = ProfileDay.timeZone))
        assertNotNull(thrownBy { repo.quickAddWater(amountMl = 250.0, mode = NutrientWaterWriteMode.add, capturedAt = midnight.minusSeconds(600)) })
        assertEquals(listOf(NutrientWaterWriteRequestDTO(250.0, NutrientWaterWriteMode.add, day = "2026-09-20")), waiting())
    }

    @Test
    fun `a row without a day is sent without one`() = onMain {
        server.answer = { saved }
        world.outbox.enqueue(
            OutboxQueue.Operation(
                kind = OutboxKind.logNutrientWater, payload = """{"body":{"amountMl":250,"mode":"add"}}""".encodeUtf8(), idempotencyKey = "legacy-water-key",
            ),
        )
        OutboxReplayService(
            outbox = world.outbox, medicationsRepo = MedicationsRepository(world.api, world.outbox), currentUserProvider = { "hermetic-user" },
            nutrientReadRepo = repo,
        ).runOnce()
        val sent = Json.parseToJsonElement(server.requests.single().body?.utf8().orEmpty()).jsonObject
        assertEquals(setOf("amountMl", "mode"), sent.keys)
        assertEquals(JsonPrimitive("add"), sent["mode"])
        assertEquals("legacy-water-key", server.requests.single().headers["Idempotency-Key"])
        assertEquals(0, waiting().size)
    }

    /** `NutrientStoreProfileDayTests` */
    @Test
    fun `today is the day of the account and not of the phone`() = onMain {
        server.answer = { Answer(503) }
        for ((zone, day) in listOf("Pacific/Kiritimati" to "2026-06-20", "Pacific/Pago_Pago" to "2026-06-19")) {
            val store = NutrientStore(repository = repo)
            store.profileTimeZone = { ZoneId.of(zone) }
            store.now = { Instant.parse("2026-06-19T11:00:00Z") }
            store.addWater(amountMl = 250.0)
            val water = store.rows.single { it.nutrient == NutrientCode.water }
            assertEquals(zone, day to 250.0, water.latestDay to water.latestAmount)
            assertEquals(day, store.todayKey())
        }
    }
}
