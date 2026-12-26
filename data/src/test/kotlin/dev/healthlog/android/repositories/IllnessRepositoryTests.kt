package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.illness.IllnessCorrelationDTO
import dev.healthlog.android.models.illness.IllnessDayLogDTO
import dev.healthlog.android.models.illness.IllnessDayLogUpsert
import dev.healthlog.android.models.illness.IllnessDerivedStatus
import dev.healthlog.android.models.illness.IllnessDeviationDirection
import dev.healthlog.android.models.illness.IllnessEpisodeCreate
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.models.illness.IllnessInsightsDTO
import dev.healthlog.android.models.illness.IllnessLifecycle
import dev.healthlog.android.models.illness.IllnessSymptom
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.util.hlJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `IllnessRepositoryTests.swift` */
class IllnessRepositoryTests : RecordRepositoryTest() {
    private val repository by lazy { World(server).let { IllnessRepository(it.api, it.outbox) } }

    private fun episode(id: String, label: String = "Flu", type: String = "INFECTION", lifecycle: String = "ACUTE", resolvedAt: String? = null, note: String? = null) =
        """{"id":"$id","label":"$label","type":"$type","lifecycle":"$lifecycle","onsetAt":"2026-06-01T08:00:00.000Z",""" +
            """"resolvedAt":${resolvedAt?.let { "\"$it\"" }},"parentConditionId":null,"note":${note?.let { "\"$it\"" }},""" +
            """"createdAt":"2026-06-01T08:00:00.000Z","updatedAt":"2026-06-01T08:00:00.000Z"}"""

    private fun decodeEpisode(json: String) = hlJson.decodeFromString(IllnessEpisodeDTO.serializer(), json)

    private fun correlation(value: String, status: String = "ok", present: Int = 4, missing: String = "[]", reason: String = "null") =
        hlJson.decodeFromString(
            IllnessCorrelationDTO.serializer(),
            """{"episodeId":"e1","status":"$status","value":$value,"coverage":{"requiredInputs":4,"presentInputs":$present,"historyDays":90,"missing":$missing},""" +
                """"confidence":{"score":0.8,"band":"high"},"provenance":{"inputs":["RESTING_HEART_RATE"],"source":"server","windowDays":90,""" +
                """"computedAt":"2026-06-10T00:00:00.000Z"},"reason":$reason}""",
        )

    private fun insights(gap: String, extra: String = "") = hlJson.decodeFromString(
        IllnessInsightsDTO.serializer(),
        """{"windowDays":365,"episodeCount":5,"resolvedCount":4,"typicalRecoveryGapDays":$gap,"gapSampleSize":1,"byMonth":{"2026-06":2,"2026-01":1},"byType":{"INFECTION":4,"INJURY":1}$extra}""",
    )

    private val noInsights =
        """{"windowDays":365,"episodeCount":0,"resolvedCount":0,"typicalRecoveryGapDays":null,"gapSampleSize":0,"byMonth":{},"byType":{}}"""

    @Test
    fun `an episode that runs has no end`() {
        val flu = decodeEpisode(episode("e1", note = "bedrest"))
        assertEquals(Triple("e1", IllnessType.infection, IllnessLifecycle.acute), Triple(flu.id, flu.type, flu.lifecycle))
        assertNull(flu.resolvedAt)
        assertTrue(flu.isActive)
        assertEquals("bedrest", flu.note)
    }

    @Test
    fun `a word from a newer server is not claimed to be acute`() {
        val mystery = decodeEpisode(episode("e2", "Mystery", "NEW_SERVER_TYPE", "NEW_CYCLE", resolvedAt = "2026-06-09T08:00:00.000Z"))
        assertEquals(IllnessType.other to IllnessLifecycle.unknown, mystery.type to mystery.lifecycle)
        assertFalse(mystery.isActive)
    }

    @Test
    fun `a day holds symptoms with and without a grade`() {
        val day = hlJson.decodeFromString(
            IllnessDayLogDTO.serializer(),
            """{"id":"d1","episodeId":"e1","date":"2026-06-02","functionalImpact":2,"feverC":38.4,"symptoms":[{"key":"cough","severity":2},{"key":"fatigue","severity":null}],"note":"rough day","updatedAt":"2026-06-02T20:00:00.000Z"}""",
        )
        assertEquals(2, day.functionalImpact)
        assertEquals(38.4, checkNotNull(day.feverC), 0.0)
        assertEquals(listOf("cough" to 2, "fatigue" to null), day.symptoms.map { it.key to it.severity })
    }

    @Test
    fun `what the vital signs did around the episode is read`() {
        val found = correlation(
            """{"episodeId":"e1","preOnset":[{"type":"RESTING_HEART_RATE","day":"2026-05-31","value":62,"baselineCenter":54,"deviationSd":2.1,"direction":"above","adverse":true}],"nadir":[],""" +
                """"returns":[{"type":"RESTING_HEART_RATE","returnedDay":"2026-06-08","gapDays":3}],"recoveryGapDays":3.0,"feltBetterDay":"2026-06-05",""" +
                """"redFlags":[{"type":"SPO2","reason":"sustained_low_spo2","worstValue":91,"days":2}]}""",
        )
        assertEquals(IllnessDerivedStatus.ok, found.status)
        val value = checkNotNull(found.value)
        assertEquals(3.0, checkNotNull(value.recoveryGapDays), 0.0)
        assertEquals(IllnessDeviationDirection.above to true, value.preOnset.first().let { it.direction to it.adverse })
        assertEquals("sustained_low_spo2", value.redFlags.first().reason)
        assertEquals(4, found.coverage.requiredInputs)
        assertNull("an older server names no driver", value.gapDriverType)
        assertNull(value.sleepContext)
    }

    @Test
    fun `too little data is a reason and no value`() {
        val nothing = correlation("null", status = "insufficient", present = 1, missing = """["HRV","SPO2"]""", reason = "\"not enough history\"")
        assertEquals(IllnessDerivedStatus.insufficient, nothing.status)
        assertNull(nothing.value)
        assertEquals("not enough history", nothing.reason)
        assertTrue("HRV" in nothing.coverage.missing)
    }

    @Test
    fun `a gap the server holds back stays unknown`() {
        val year = insights(gap = "null")
        assertEquals(5, year.episodeCount)
        assertNull(year.typicalRecoveryGapDays)
        assertEquals(4, year.byType["INFECTION"])
        assertEquals(2, year.byMonth["2026-06"])
        assertNull(year.gapDriverType)
    }

    @Test
    fun `the overview asks for no recovery gap by itself`() = runBlocking<Unit> {
        server.answer = { Answer.data(noInsights) }
        repository.insights()
        assertEquals("false", query("includeRecoveryGap"))
    }

    @Test
    fun `the overview asks for the recovery gap when it is wanted`() = runBlocking<Unit> {
        server.answer = { Answer.data(noInsights) }
        repository.insights(windowDays = 90, includeRecoveryGap = true)
        assertEquals("true" to "90", query("includeRecoveryGap") to query("windowDays"))
    }

    @Test
    fun `the list is asked for with or without what is over`() = runBlocking<Unit> {
        server.answer = { Answer.data("[${episode("e1")}]") }
        assertEquals(listOf("Flu"), repository.episodes(includeResolved = false).map { it.label })
        assertEquals(listOf("GET /api/illness/episodes"), server.asked)
        assertEquals("false", query("includeResolved"))
    }

    @Test
    fun `the days of an episode come newest first with their count`() = runBlocking<Unit> {
        server.answer = {
            Answer.data(
                """{"dayLogs":[{"id":"d2","episodeId":"e1","date":"2026-06-03","functionalImpact":1,"feverC":null,"symptoms":[{"key":"cough","severity":2}],"note":null,"updatedAt":"2026-06-03T20:00:00.000Z"},""" +
                    """{"id":"d1","episodeId":"e1","date":"2026-06-02","functionalImpact":2,"feverC":38.1,"symptoms":[],"note":"x","updatedAt":"2026-06-02T20:00:00.000Z"}],""" +
                    """"meta":{"total":2,"limit":200,"offset":0}}""",
            )
        }
        val days = repository.dayLogs("e1")
        assertEquals(listOf("GET /api/illness/episodes/e1/day-logs"), server.asked)
        assertEquals(Triple(null, "200", "0"), Triple(query("date"), query("limit"), query("offset")))
        assertEquals(listOf("2026-06-03", "2026-06-02"), days.dayLogs.map { it.date })
        assertEquals(Triple(2, 200, 0), days.meta.let { Triple(it.total, it.limit, it.offset) })
    }

    @Test
    fun `the order of the days goes along when it is given`() = runBlocking<Unit> {
        server.answer = { Answer.data("""{"dayLogs":[],"meta":{"total":0,"limit":50,"offset":0}}""") }
        val days = repository.dayLogs("e1", limit = 50, sortDir = "asc")
        assertEquals("asc" to "50", query("sortDir") to query("limit"))
        assertEquals(emptyList<Any>(), days.dayLogs)
        assertEquals(50, days.meta.limit)
    }

    @Test
    fun `a day without an entry is nothing`() = runBlocking<Unit> {
        server.answer = { Answer(200, """{"data":null,"error":null}""") }
        assertNull(repository.dayLog("e1", "2026-06-02"))
        assertEquals("GET /api/illness/episodes/e1/day-logs" to "2026-06-02", server.asked.single() to query("date"))
    }

    private val day =
        """{"id":"d1","episodeId":"e1","date":"2026-06-02","functionalImpact":2,"feverC":38.1,"symptoms":[{"key":"cough","severity":1}],"note":"x","updatedAt":"2026-06-02T20:00:00.000Z"}"""

    @Test
    fun `a day with an entry is that entry`() = runBlocking<Unit> {
        server.answer = { Answer.data(day) }
        val entry = checkNotNull(repository.dayLog("e1", "2026-06-02"))
        assertEquals(Triple("d1", 2, "cough"), Triple(entry.id, entry.functionalImpact, entry.symptoms.first().key))
    }

    @Test
    fun `a new episode is posted and comes back`() = runBlocking<Unit> {
        server.answer = { Answer(201, """{"data":${episode("e9", "Cold")},"error":null}""") }
        assertEquals("e9", repository.createEpisode(IllnessEpisodeCreate(label = "Cold", type = IllnessType.infection)).id)
        assertEquals(listOf("POST /api/illness/episodes"), server.asked)
        assertEquals("Cold" to "INFECTION", body().text("label") to body().text("type"))
    }

    @Test
    fun `a day is stored whether it is new or known`() = runBlocking<Unit> {
        for (status in listOf(201, 200)) {
            server.answer = { Answer(status, """{"data":$day,"error":null}""") }
            assertEquals("d1", repository.upsertDayLog("e1", IllnessDayLogUpsert(date = "2026-06-02", functionalImpact = 1)).id)
        }
        assertEquals(List(2) { "POST /api/illness/episodes/e1/day-logs" }, server.asked)
    }

    @Test
    fun `deleting says that it is deleted`() = runBlocking<Unit> {
        server.answer = { Answer.data("""{"deleted":true}""") }
        assertTrue(repository.deleteEpisode("e1"))
        assertEquals(listOf("DELETE /api/illness/episodes/e1"), server.asked)
    }

    @Test
    fun `a delete that says nothing is no failure`() = runBlocking<Unit> {
        server.answer = { Answer.data("{}") }
        assertFalse(repository.deleteEpisode("e1"))
    }

    @Test
    fun `restoring brings back the same episode`() = runBlocking<Unit> {
        server.answer = { Answer.data(episode("e1", note = "bedrest")) }
        val restored = repository.restore("e1")
        assertEquals(listOf("POST /api/illness/episodes/e1/restore"), server.asked)
        assertEquals("e1" to "bedrest", restored.id to restored.note)
    }

    @Test
    fun `a grade is one to three, and nought is none`() {
        fun graded(severity: String) = hlJson.decodeFromString(IllnessSymptom.serializer(), """{"key":"cough","severity":$severity}""").severity
        assertEquals(listOf(null, 3, 2, null), listOf("0", "7", "2", "null").map(::graded))
        assertNull(IllnessSymptom("x", severity = 0).severity)
        assertEquals(3, IllnessSymptom("x", severity = 9).severity)
        assertEquals(1..3, IllnessSymptom.severityRange)
    }

    @Test
    fun `an ongoing condition has no end, and that is not the area being off`() = runBlocking<Unit> {
        server.answer = { Answer(422, """{"data":null,"error":"Ongoing condition cannot be resolved","errorCode":"illness.episode.chronic-no-resolve"}""") }
        val refused = checkNotNull(failure { repository.resolveEpisode("e1") })
        assertEquals(listOf("PATCH /api/illness/episodes/e1/resolve"), server.asked)
        assertTrue("$refused", IllnessRepository.isChronicNoResolve(refused))
        assertFalse(IllnessRepository.isIllnessDisabled(refused))
    }

    @Test
    fun `an area that is off is recognised`() = runBlocking<Unit> {
        server.answer = { Answer(403, """{"data":null,"error":"Illness journal is not enabled","meta":{"errorCode":"illness.disabled","module":"illness"}}""") }
        val refused = checkNotNull(failure { repository.episodes() })
        assertTrue("$refused", IllnessRepository.isIllnessDisabled(refused))
    }

    /** Every area asks the same way, see `RefusalGuardTests`. */
    @Test
    fun `a page of a proxy switches no area off`() = runBlocking<Unit> {
        server.answer = { Answer(403, "<html>Forbidden</html>") }
        val page = checkNotNull(failure { repository.episodes() })
        val checks = listOf(IllnessRepository::isIllnessDisabled, DocumentsRepository::isModuleDisabled, NutrientReadRepository::isNutrientsDisabled, EnvironmentRepository::isEnvironmentDisabled)
        assertEquals(List(checks.size) { false }, checks.map { it(page) })
        server.answer = { Answer(403, """{"data":null,"error":"off"}""") }
        val refused = checkNotNull(failure { repository.episodes() })
        assertEquals("an older server names no code", List(checks.size) { true }, checks.map { it(refused) })
    }

    @Test
    fun `no evaluation for an episode is not the area being off`() = runBlocking<Unit> {
        server.answer = { Answer(404, """{"data":null,"error":"Not found"}""") }
        val refused = checkNotNull(failure { repository.correlation("missing") })
        assertTrue("$refused", IllnessRepository.isNotFound(refused))
        assertFalse(IllnessRepository.isIllnessDisabled(refused))
    }

    @Test
    fun `the sign that took longest and the sleep are read`() {
        val value = checkNotNull(
            correlation(
                """{"episodeId":"e2","preOnset":[],"nadir":[],"returns":[{"type":"RESTING_HEART_RATE","returnedDay":"2026-06-08","gapDays":3}],"recoveryGapDays":3.0,""" +
                    """"feltBetterDay":"2026-06-05","gapDriverType":"RESTING_HEART_RATE","redFlags":[],""" +
                    """"sleepContext":{"baselineMeanMinutes":420,"episodeMeanMinutes":510,"deltaMinutes":90,"nightsCounted":3}}""",
            ).value,
        )
        assertEquals("RESTING_HEART_RATE", value.gapDriverType)
        val sleep = checkNotNull(value.sleepContext)
        assertEquals(listOf(420.0, 510.0, 90.0), listOf(sleep.baselineMeanMinutes, sleep.episodeMeanMinutes, sleep.deltaMinutes))
        assertEquals(3, sleep.nightsCounted)
    }

    @Test
    fun `the overview names the sign that took longest`() {
        val year = insights(gap = "2.5", extra = ""","gapDriverType":"HEART_RATE_VARIABILITY"""")
        assertEquals(2.5, checkNotNull(year.typicalRecoveryGapDays), 0.0)
        assertEquals("HEART_RATE_VARIABILITY", year.gapDriverType)
    }
}
