package dev.healthlog.android

import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodEntryPatch
import dev.healthlog.android.models.RatedFactorInput
import dev.healthlog.android.models.ServerMoodLevel
import dev.healthlog.android.models.cycle.CycleCervicalMucus
import dev.healthlog.android.models.cycle.CycleContraceptiveKind
import dev.healthlog.android.models.cycle.CycleCustomSymptomCreate
import dev.healthlog.android.models.cycle.CycleCustomSymptomPatch
import dev.healthlog.android.models.cycle.CycleDayLogPatch
import dev.healthlog.android.models.cycle.CycleDayLogWrite
import dev.healthlog.android.models.cycle.CycleFlowLevel
import dev.healthlog.android.models.cycle.CycleGoal
import dev.healthlog.android.models.cycle.CycleOvulationTest
import dev.healthlog.android.models.cycle.CyclePeriodAction
import dev.healthlog.android.models.cycle.CyclePeriodRequest
import dev.healthlog.android.models.cycle.CyclePrefsPatch
import dev.healthlog.android.models.cycle.CycleSecondarySymptom
import dev.healthlog.android.models.cycle.CycleSymptomDTO
import dev.healthlog.android.models.mentalhealth.CreateAssessmentRequest
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.CycleRepository
import dev.healthlog.android.repositories.MentalHealthRepository
import dev.healthlog.android.repositories.MoodEntrySource
import dev.healthlog.android.repositories.MoodHistoryQuery
import dev.healthlog.android.repositories.MoodRelationsRepository
import dev.healthlog.android.repositories.MoodRepository
import dev.healthlog.android.repositories.MoodTagCatalogRepository
import dev.healthlog.android.repositories.restore
import java.time.Instant
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The flows of `tools/requests/Sources/requests/Wellbeing.swift`: mood, mental health and cycle ask for the same and read the same as iOS. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WellbeingReplayTest : ReplayTest() {
    private val slot: Instant = Instant.parse("2026-12-23T06:00:00Z")

    private fun tell(row: MoodEntry) =
        say(row.id, row.mood.rawValue, row.tags.joinToString(","), row.tagKeys.joinToString(","), wire(row.recordedAt), row.note ?: "-", row.ratedFactors.size, row.droppedKeys.size)

    @Test
    fun `the mood as it is read`() = flow("mood.read") { w, _ ->
        val repo = MoodRepository(w.api, w.outbox)
        val page = repo.history(MoodHistoryQuery(from = "2026-12-01", to = "2026-12-23", mood = ServerMoodLevel.good, source = MoodEntrySource.web, limit = 25, offset = 25))
        say(page.entries.size, page.meta?.total ?: -1)
        for (row in page.entries) tell(row)
        val series = repo.dailySeries()
        say(series?.slope7 ?: -1.0, series?.slope30 ?: -1.0, series?.avg30LastMonth ?: -1.0, series?.days?.size ?: -1)
        val relations = MoodRelationsRepository(w.api)
        val year = relations.fetch()
        say(year.tagInfluence.structured.size, year.stability?.score ?: -1, year.patterns?.size ?: -1)
        val month = relations.stability(days = 30)
        say(month.stabilityWindowDays ?: -1)
    }

    @Test
    fun `the mood as it is written`() = flow("mood.write") { w, _ ->
        val repo = MoodRepository(w.api, w.outbox)
        tell(repo.log(score = 4, tags = listOf("Sport"), tagKeys = listOf("happy"), note = "Coffee with a friend", recordedAt = slot, localID = "local-1"))
        val patch = MoodEntryPatch.of(
            score = 2, tags = emptyList(), tagKeys = listOf("sad"), ratedFactors = listOf(RatedFactorInput(key = "factor_stress", rating = 4)), recordedAt = slot, note = null, clearsNote = true,
        )
        tell(repo.replayUpdate(id = "mood-1", patch = patch, idempotencyKey = fixedKey))
        repo.replayDelete(id = "mood-1", idempotencyKey = fixedKey)
        say(repo.restore(listOf("mood-1")))
    }

    @Test
    fun `the tags of the mood`() = flow("mood.tags") { w, _ ->
        val repo = MoodTagCatalogRepository(w.api)
        for (category in repo.managementCatalog().categories) {
            say(category.key, category.localizedLabel, category.custom, category.tags.size, category.tags.firstOrNull()?.usageCount ?: -1)
        }
        val arrangement = repo.layout()
        say(arrangement.groupOrder.joinToString(","), arrangement.placements.size, arrangement.updatedAt ?: "-")
        say(repo.createCustom(label = "Garden", icon = "Star", categoryKey = "custom").key)
        say(repo.updateCustom(key = "custom:abc", label = "Garden", icon = null, isActive = false, categoryKey = "custom").key)
        repo.setCatalogueHidden(key = "happy", hidden = true)
        repo.deleteCustom(key = "custom:abc", purge = true)
        say(repo.createGroup(label = "Mine", icon = "Leaf").key)
        say(repo.updateGroup(key = "custom-group", label = "Mine", icon = "Leaf", isActive = null).key)
        say(repo.deleteGroup(key = "custom-group").rehomedCount)
        say(repo.updateGroupOrder(listOf("custom", "feelings")).groupOrder.size)
        say(repo.updatePlacements(mapOf("custom" to listOf("custom:abc"))).placements.size)
    }

    @Test
    fun `the self-checks`() = flow("mentalHealth.checks") { w, _ ->
        val repo = MentalHealthRepository(w.api, w.outbox)
        for (row in repo.history()) say(row.id, row.instrument.rawValue, row.totalScore, row.severityBand, row.item9Flagged, row.takenAt)
        say(repo.history(instrument = MentalHealthInstrument.phq9, limit = 200).size)
        say(repo.assessment(id = "check-1").items?.size ?: -1)
        val body = CreateAssessmentRequest(
            instrument = MentalHealthInstrument.phq9, items = listOf(1, 1, 1, 1, 1, 2, 2, 1, 1), functionalDifficulty = 1, locale = "en-DE", englishOriginal = null, source = "IOS",
            externalId = "00000000-0000-4000-8000-0000000000AA",
        )
        val answer = repo.submit(body)
        say(answer.assessment.totalScore, answer.actionThreshold, answer.crisis?.emergencyNumber ?: "-", answer.crisis?.resources?.size ?: -1)
        repo.replaySubmit(body, idempotencyKey = fixedKey)
    }

    @Test
    fun `the cycle as it is read`() = flow("cycle.read") { w, _ ->
        val repo = CycleRepository(w.api, w.outbox)
        val calendar = repo.calendar(from = "2026-09-24", to = "2027-06-21", dayAnchor = "2026-12-23")
        say(calendar.days.size, calendar.verdict?.dayOfCycle ?: -1, calendar.verdict?.spans?.size ?: -1, calendar.projection?.firstOrNull()?.k ?: -1, wire(calendar.generatedAt))
        val list = repo.cycles()
        say(list.cycles.firstOrNull()?.startDate ?: "-", list.stats?.avgLengthDays ?: -1, list.stats?.lengthVariabilityDays ?: -1.0)
        val person = repo.profile()
        say(person.goal, person.discreetNotifications, person.typicalCycleLength ?: -1, person.secondarySymptom)
        val row = repo.dayLog(date = "2026-12-22")
        say(row?.id ?: "-", row?.symptoms?.size ?: -1, row?.basalBodyTempC ?: -1.0, row?.note ?: "-")
        say(repo.customSymptoms().firstOrNull()?.displayLabel ?: "-")
        say(repo.insights().symptomPatterns.firstOrNull()?.topShare ?: -1.0)
    }

    @Test
    fun `the cycle as it is written`() = flow("cycle.write") { w, _ ->
        val repo = CycleRepository(w.api, w.outbox)
        val write = CycleDayLogWrite(
            date = "2026-12-22", flow = CycleFlowLevel.light, intermenstrualBleeding = false, basalBodyTempC = 36.52, ovulationTest = CycleOvulationTest.positiveLHSurge,
            cervicalMucus = CycleCervicalMucus.eggWhite, sexualActivity = true, protectedSex = true, contraceptive = CycleContraceptiveKind.oral,
            symptoms = listOf(CycleSymptomDTO(key = "cramps", severity = 2)), note = "Slept badly", loggedAt = "2026-12-22T20:00:00Z", externalId = "cycle-manual:2026-12-22",
        )
        say(repo.logDayLog(write).id)
        repo.replayLogDayLog(write, idempotencyKey = fixedKey)
        val patch = CycleDayLogPatch(
            flow = RecordPatchField.Set(CycleFlowLevel.heavy), intermenstrualBleeding = false, basalBodyTempC = RecordPatchField.Clear, temperatureExcluded = false,
            cervicalMucus = RecordPatchField.Clear, sexualActivity = false, protectedSex = RecordPatchField.Clear, symptoms = RecordPatchField.Set(emptyList()),
            note = RecordPatchField.Clear, loggedAt = "2026-12-22T20:00:00Z",
        )
        say(repo.replayUpdateDayLog(id = "day-1", patch = patch, idempotencyKey = fixedKey).id)
        repo.replayDeleteDayLog(id = "day-1", idempotencyKey = fixedKey)
        repo.replayPeriod(
            CyclePeriodRequest(CyclePeriodAction.start, date = "2026-12-12", loggedAt = "2026-12-12T08:00:00Z", externalId = "cycle-period:start:2026-12-12"), idempotencyKey = fixedKey,
        )
        val prefs = CyclePrefsPatch(
            goal = CycleGoal.generalHealth, rawChartMode = false, typicalCycleLength = RecordPatchField.Set(28), typicalPeriodLength = RecordPatchField.Clear,
            lutealPhaseLength = RecordPatchField.Set(14), predictionEnabled = true, discreetNotifications = true, sensitiveCategoryEncryption = false,
            secondarySymptom = CycleSecondarySymptom.mucus,
        )
        say(repo.updatePrefs(prefs).discreetNotifications)
        say(repo.createCustomSymptom(CycleCustomSymptomCreate(label = "Warm hands")).key)
        say(repo.updateCustomSymptom(key = "custom:warm", patch = CycleCustomSymptomPatch(label = "Warm hands", icon = RecordPatchField.Clear)).key)
        say(repo.softDeleteCustomSymptom(key = "custom:warm").purged)
        say(repo.purgeAll().dayLogs)
    }
}
