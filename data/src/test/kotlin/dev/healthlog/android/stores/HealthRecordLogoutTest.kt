package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.context
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.Vaccination
import dev.healthlog.android.models.VaccinationCreate
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.FamilyHistoryPatch
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.AllergiesRepository
import dev.healthlog.android.repositories.DiabetesRepository
import dev.healthlog.android.repositories.EnvironmentRepository
import dev.healthlog.android.repositories.FamilyHistoryRepository
import dev.healthlog.android.repositories.IllnessRepository
import dev.healthlog.android.repositories.SeizuresRepository
import dev.healthlog.android.repositories.VaccinationsRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.testing.guards.assertClearsEverything
import java.io.File
import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The stores of the health record, each filled in every field and then like a new one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HealthRecordLogoutTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val main = MainThread()

    private val running = "true only while a request runs, and the one who started it takes it back"
    private val counter = "counts requests or sign-outs, so that a late answer is dropped"
    private val exclusive = "never beside what the test fills, and looked at on its own"
    private val stamps = """"createdAt":"2026-11-01T08:00:00.000Z","updatedAt":"2026-11-01T08:00:00.000Z""""

    @Test
    fun allergiesStore() {
        fun row(id: String) = """{"id":"$id","substance":"Penicillin","category":"MEDICATION","type":"ALLERGY","severity":null,"status":"ACTIVE","onsetAt":null,"reaction":null,"note":null,$stamps}"""
        server.answer = { if (it.method == "GET") Answer.data("[${row("a")},${row("b")}]") else Answer.refusal(422, "allergies") }
        assertClearsEverything(
            create = { World(server).let { AllergiesStore(AllergiesRepository(it.api, it.outbox)) } },
            fill = {
                main.run {
                    it.load()
                    it.delete(it.records.first(), undoMessage = "removed")
                    it.update("b", AllergyPatch(substance = RecordPatchField.Set("Amoxicillin")))
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "isReloading" to running),
        )
    }

    @Test
    fun familyHistoryStore() {
        fun row(id: String) = """{"id":"$id","relationship":"MOTHER","condition":"Hypertension","ageAtOnset":52,"note":null,$stamps}"""
        server.answer = { if (it.method == "GET") Answer.data("[${row("a")},${row("b")}]") else Answer.refusal(422, "family") }
        assertClearsEverything(
            create = { World(server).let { FamilyHistoryStore(FamilyHistoryRepository(it.api, it.outbox)) } },
            fill = {
                main.run {
                    it.load()
                    it.delete(it.records.first(), undoMessage = "removed")
                    it.update("b", FamilyHistoryPatch(condition = RecordPatchField.Set("Diabetes")))
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "isReloading" to running),
        )
    }

    @Test
    fun illnessStore() {
        var down = false
        val episode = """{"id":"a","label":"Cold","type":"INFECTION","lifecycle":"CHRONIC_ONGOING","onsetAt":"2026-11-18T08:00:00.000Z","resolvedAt":null,"parentConditionId":null,"note":null,$stamps}"""
        server.answer = {
            val path = it.url.encodedPath
            when {
                path.endsWith("/resolve") -> Answer.refusal(422, "illness.episode.chronic-no-resolve")
                down -> Answer.refusal(422, "illness")
                path.endsWith("/day-logs") ->
                    Answer.data("""{"dayLogs":[{"id":"d","episodeId":"a","date":"2026-11-20","functionalImpact":1,"feverC":null,"symptoms":[],"note":null,"updatedAt":"2026-11-20T20:00:00.000Z"}],"meta":{"total":1,"limit":200,"offset":0}}""")
                path.endsWith("/correlation") -> Answer.data("""{"episodeId":"a","status":"insufficient","value":null}""")
                path.endsWith("/insights") -> Answer.data("""{"windowDays":365,"episodeCount":1}""")
                else -> Answer.data("[$episode]")
            }
        }
        assertClearsEverything(
            create = { World(server).let { IllnessStore(IllnessRepository(it.api, it.outbox)) } },
            fill = {
                main.run {
                    it.load()
                    it.select(it.episodes.single())
                    it.loadInsights()
                    down = true
                    it.loadInsights()
                    it.resolveEpisode("a")
                    down = false
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf(
                "isLoading" to running, "isReloading" to running, "isLoadingInsights" to running, "isLoadingCorrelation" to running,
                "insightsRequest" to counter, "dayLogsRequest" to counter, "correlationRequest" to counter, "isDisabled" to exclusive,
            ),
        )
        server.answer = { Answer(403, """{"data":null,"error":"off","meta":{"errorCode":"illness.disabled","module":"illness"}}""") }
        val world = World(server)
        val store = IllnessStore(IllnessRepository(world.api, world.outbox))
        main.run { store.load() }
        assertTrue(store.isDisabled)
        store.clearOnLogout()
        assertFalse(store.isDisabled)
    }

    @Test
    fun vaccinationsStore() {
        ServerFeatureKeys.record(listOf(ServerFeatureKey.vaccinationsGroupBy.rawValue))
        server.answer = {
            when {
                it.method != "GET" -> Answer.refusal(422, "vaccination.invalid")
                it.url.encodedPath.endsWith("/custom") -> Answer.data("""[{"id":"own-1","name":"Travel"}]""")
                it.url.encodedPath.endsWith("/dose-1") ->
                    Answer.data("""{"id":"dose-1","occurredAt":"2026-09-14","antigenSlug":"tetanus","documents":[{"id":"doc-1","title":"Card"}]}""")
                else -> Answer.data(
                    """{"vaccinations":[{"id":"dose-1","occurredAt":"2026-09-14","antigenSlug":"tetanus"}],"renewals":[{"antigen":"tetanus","dueAt":"2036-09-14T00:00:00.000Z"}]}""",
                )
            }
        }
        assertClearsEverything(
            create = { VaccinationsStore(VaccinationsRepository(World(server).api)) },
            fill = {
                main.run {
                    it.load()
                    it.refresh("dose-1")
                    it.loadCustomVaccines()
                    it.create(VaccinationCreate(occurredAt = "2026-11-01"), preview = Vaccination(id = "pending", occurredAt = "2026-11-01"), attempt = CreateAttempt())
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "generation" to counter, "isRouteMissing" to exclusive),
        )
        ServerFeatureKeys.record(emptyList())
        server.answer = { Answer(404) }
        val store = VaccinationsStore(VaccinationsRepository(World(server).api))
        main.run { store.load() }
        assertTrue(store.isRouteMissing)
        store.clearOnLogout()
        assertFalse(store.isRouteMissing)
    }

    @Test
    fun seizuresStore() {
        var down = false
        fun event(id: String, day: String) = """{"id":"$id","typeProfileId":"t1","onsetAt":"${day}T10:00:00.000Z"}"""
        server.answer = {
            val from = it.url.queryParameter("from")
            when {
                down -> Answer.refusal(422, "seizures")
                it.method == "POST" -> Answer.data(event("new", "2026-11-30"))
                from == null -> Answer.data("""{"types":[{"id":"t1","label":"Staring","ilaeType":"FOCAL_IMPAIRED"}],"events":[${event("e1", "2026-11-29")}],"truncated":false}""")
                // Only the read of everything finds the one a link names.
                from.startsWith("2023") -> Answer.data("""{"types":[],"events":[${event("linked", "2024-01-05")}],"truncated":false}""")
                else -> Answer.data("""{"types":[],"events":[${event("old", "2026-08-01")}],"truncated":true}""")
            }
        }
        val moment = Instant.parse("2026-11-30T09:41:00Z")
        fun store() = SeizuresStore(
            SeizuresRepository(World(server).api), SeizureTimerStore(File(context.cacheDir, "${UUID.randomUUID()}.json")), eventReadOpen = { false }, now = { moment },
        )
        assertClearsEverything(
            create = ::store,
            fill = {
                main.run {
                    it.load()
                    it.loadOlder()
                    it.resolve("linked")
                    it.resolve("nowhere")
                    it.startTimer(at = moment)
                    down = true
                    it.load()
                    down = false
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf(
                "isLoading" to running, "isLoadingOlder" to running, "lookingUpIDs" to running, "generation" to counter,
                "isDisabled" to exclusive, "lastRecorded" to exclusive,
            ),
        )
        val recorded = store()
        main.run {
            recorded.load()
            recorded.startTimer(at = moment)
            recorded.stopTimer(at = moment.plusSeconds(60))
        }
        assertNotNull(recorded.lastRecorded)
        recorded.clearOnLogout()
        assertNull(recorded.lastRecorded)

        server.answer = { Answer(403, """{"data":null,"error":"off","meta":{"errorCode":"module.disabled","module":"seizures"}}""") }
        val off = store()
        main.run { off.load() }
        assertTrue(off.isDisabled)
        off.clearOnLogout()
        assertFalse(off.isDisabled)
    }

    @Test
    fun environmentStore() {
        var down = false
        server.answer = {
            if (down) {
                Answer.refusal(422, "environment")
            } else {
                Answer.data(
                    """{"home":{"lat":1,"lon":2,"label":"X"},"travel":[{"id":"t","startDate":"2026-07-01","endDate":"2026-07-02"}],"context":{"days":5},"attribution":"Weather data by somebody else","lastFetchFailure":{"lastFailedAt":null,"failures":3}}""",
                )
            }
        }
        assertClearsEverything(
            create = { EnvironmentStore(EnvironmentRepository(World(server).api)) },
            fill = {
                main.run {
                    it.load()
                    down = true
                    it.load()
                    down = false
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running, "isReloading" to running, "isDisabled" to exclusive),
        )
        server.answer = { Answer(403, """{"data":null,"error":"off","meta":{"errorCode":"module.disabled","module":"environment"}}""") }
        val store = EnvironmentStore(EnvironmentRepository(World(server).api))
        main.run { store.load() }
        assertTrue(store.isDisabled)
        store.clearOnLogout()
        assertFalse(store.isDisabled)
    }

    @Test
    fun diabetesStore() {
        server.answer = { if (it.method == "GET") Answer.data("""{"hasDiabetes":true}""") else Answer.refusal(422, "diabetes") }
        assertClearsEverything(
            create = { DiabetesStore(DiabetesRepository(World(server).api)) },
            fill = {
                main.run {
                    it.refresh()
                    it.setHasDiabetes(false)
                }
            },
            clear = { it.clearOnLogout() },
            kept = mapOf("isLoading" to running),
        )
        assertEquals(listOf("GET /api/auth/me/diabetes", "PATCH /api/auth/me/diabetes"), server.asked.distinct())
    }
}
