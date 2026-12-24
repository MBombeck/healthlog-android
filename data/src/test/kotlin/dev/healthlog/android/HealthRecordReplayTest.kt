package dev.healthlog.android

import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.models.SymptomEventCreate
import dev.healthlog.android.models.SymptomEventPatch
import dev.healthlog.android.models.SymptomFieldChange
import dev.healthlog.android.models.illness.IllnessDayLogUpsert
import dev.healthlog.android.models.illness.IllnessEpisodeCreate
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.models.illness.IllnessEpisodePatch
import dev.healthlog.android.models.illness.IllnessLifecycle
import dev.healthlog.android.models.illness.IllnessSymptom
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.models.lifecircumstances.LifeActivityHabit
import dev.healthlog.android.models.lifecircumstances.LifeDietPattern
import dev.healthlog.android.models.lifecircumstances.LifeDietSpecific
import dev.healthlog.android.models.lifecircumstances.LifeFactKind
import dev.healthlog.android.models.lifecircumstances.LifeFactWireValue
import dev.healthlog.android.models.lifecircumstances.LifeFactWrite
import dev.healthlog.android.models.lifecircumstances.LifeFreeWeekdays
import dev.healthlog.android.models.lifecircumstances.LifeHabits
import dev.healthlog.android.models.lifecircumstances.LifeHealthGoal
import dev.healthlog.android.models.lifecircumstances.LifeHealthGoals
import dev.healthlog.android.models.lifecircumstances.LifeLatestCaffeine
import dev.healthlog.android.models.lifecircumstances.LifeSectionKey
import dev.healthlog.android.models.lifecircumstances.LifeTobaccoDetail
import dev.healthlog.android.models.lifecircumstances.LifeTobaccoProduct
import dev.healthlog.android.models.lifecircumstances.LifeWeekday
import dev.healthlog.android.models.lifecircumstances.LifeWorkContext
import dev.healthlog.android.models.lifecircumstances.LifeWorkExposure
import dev.healthlog.android.models.lifecircumstances.LifeWorkPhysicalNature
import dev.healthlog.android.models.lifecircumstances.LifeWorkSituation
import dev.healthlog.android.models.lifecircumstances.LifeYearMonth
import dev.healthlog.android.models.records.AllergyCategory
import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.models.records.AllergyDTO
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.AllergySeverity
import dev.healthlog.android.models.records.AllergyStatus
import dev.healthlog.android.models.records.AllergyType
import dev.healthlog.android.models.records.FamilyHistoryCreate
import dev.healthlog.android.models.records.FamilyHistoryPatch
import dev.healthlog.android.models.records.FamilyRelationship
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.seizures.SeizureCertainty
import dev.healthlog.android.models.seizures.SeizureClusterRule
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureDurationSource
import dev.healthlog.android.models.seizures.SeizureEventDTO
import dev.healthlog.android.models.seizures.SeizureEventWrite
import dev.healthlog.android.models.seizures.SeizureIlaeType
import dev.healthlog.android.models.seizures.SeizureOnsetPrecision
import dev.healthlog.android.models.seizures.SeizureRescueDoseCreate
import dev.healthlog.android.models.seizures.SeizureRescueDosePatch
import dev.healthlog.android.models.seizures.SeizureRescueEffect
import dev.healthlog.android.models.seizures.SeizureRescueRoute
import dev.healthlog.android.models.seizures.SeizureSemiology
import dev.healthlog.android.models.seizures.SeizureTypeWrite
import dev.healthlog.android.repositories.AllergiesRepository
import dev.healthlog.android.repositories.AnamnesisRepository
import dev.healthlog.android.repositories.AuditCSubmission
import dev.healthlog.android.repositories.DiabetesRepository
import dev.healthlog.android.repositories.EnvironmentRepository
import dev.healthlog.android.repositories.FamilyHistoryRepository
import dev.healthlog.android.repositories.IllnessRepository
import dev.healthlog.android.repositories.LifeCircumstancesRepository
import dev.healthlog.android.repositories.MovementRepository
import dev.healthlog.android.repositories.SeizuresRepository
import dev.healthlog.android.repositories.SymptomEventsRepository
import dev.healthlog.android.repositories.removeAuditC
import dev.healthlog.android.repositories.submitAuditC
import dev.healthlog.android.services.IdempotencyKey
import java.time.Instant
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The flows of `tools/requests/Sources/requests/HealthRecord.swift`: the pages of the health record ask for the same and read the same as iOS. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HealthRecordReplayTest : ReplayTest() {
    private val slot: Instant = Instant.parse("2026-12-23T06:00:00Z")
    private val key = IdempotencyKey(fixedKey)

    private fun tell(row: AllergyDTO) = say(
        row.id, row.substance, row.category.rawValue, row.type.rawValue, row.severity?.rawValue ?: "-", row.status.rawValue, row.onsetAt ?: "-", row.reaction ?: "-", row.note ?: "-",
    )

    private fun tell(row: IllnessEpisodeDTO) = say(
        row.id, row.label, row.type.rawValue, row.lifecycle.rawValue, row.onsetAt, row.resolvedAt ?: "-", row.note ?: "-", row.isActive, row.related?.items?.size ?: -1,
    )

    private fun tell(row: SeizureEventDTO) = say(
        row.id, row.onsetPrecision.rawValue, row.durationSec ?: -1, row.durationSource.rawValue, row.count, row.semiology.joinToString(",") { it.rawValue }, row.triggers.size,
        row.witnessRole?.rawValue ?: "-", row.loggedBy.rawValue, row.rescueDoses.size, row.flags.overT1 ?: false, row.flags.prolonged ?: false,
    )

    @Test
    fun `the allergies`() = flow("records.allergies") { w, _ ->
        val repo = AllergiesRepository(w.api, w.outbox)
        for (row in repo.list()) tell(row)
        say(repo.list(includeInactive = false).size)
        tell(repo.get(id = "allergy-1"))
        val body = AllergyCreate(
            substance = "Penicillin", category = AllergyCategory.medication, type = AllergyType.allergy, severity = AllergySeverity.severe, status = AllergyStatus.active,
            onsetAt = "2019-05-04", reaction = "Rash",
        )
        tell(repo.create(body))
        repo.replayCreate(body, idempotencyKey = fixedKey)
        val patch = AllergyPatch(
            substance = RecordPatchField.Set("Amoxicillin"), severity = RecordPatchField.Clear, status = RecordPatchField.Set(AllergyStatus.inactive),
            note = RecordPatchField.Set("Told at the surgery"),
        )
        tell(repo.update(id = "allergy-1", patch = patch))
        repo.replayUpdate(id = "allergy-1", patch = patch, idempotencyKey = fixedKey)
        say(repo.delete(id = "allergy-1"))
        repo.replayDelete(id = "allergy-1", idempotencyKey = fixedKey)
    }

    @Test
    fun `the family history`() = flow("records.family") { w, _ ->
        val repo = FamilyHistoryRepository(w.api, w.outbox)
        for (row in repo.list()) say(row.id, row.relationship.rawValue, row.condition, row.ageAtOnset ?: -1, row.note ?: "-")
        val body = FamilyHistoryCreate(relationship = FamilyRelationship.mother, condition = "Hypertension", ageAtOnset = 52)
        say(repo.create(body).id)
        repo.replayCreate(body, idempotencyKey = fixedKey)
        val patch = FamilyHistoryPatch(
            relationship = RecordPatchField.Set(FamilyRelationship.father), ageAtOnset = RecordPatchField.Clear, note = RecordPatchField.Set("Later than hers"),
        )
        say(repo.update(id = "family-1", patch = patch).id)
        repo.replayUpdate(id = "family-1", patch = patch, idempotencyKey = fixedKey)
        say(repo.delete(id = "family-1"))
        repo.replayDelete(id = "family-1", idempotencyKey = fixedKey)
    }

    @Test
    fun `whether diabetes is known`() = flow("records.diabetes") { w, _ ->
        val repo = DiabetesRepository(w.api)
        say(repo.fetch().hasDiabetes)
        say(repo.update(hasDiabetes = true).hasDiabetes)
    }

    @Test
    fun `the illnesses as they are read`() = flow("illness.read") { w, _ ->
        val repo = IllnessRepository(w.api, w.outbox)
        for (row in repo.episodes()) tell(row)
        tell(repo.episode(id = "episode-1"))
        for (log in repo.dayLogs(episodeId = "episode-1").dayLogs) {
            say(log.date, log.functionalImpact ?: -1, log.feverC ?: -1.0, log.symptoms.joinToString(",") { "${it.key}:${it.severity ?: 0}" }, log.note ?: "-")
        }
        runCatching { repo.dayLog(episodeId = "episode-1", date = "2026-12-22") }
        val found = repo.correlation(episodeId = "episode-1")
        val value = found.value
        say(
            found.status.rawValue, value?.recoveryGapDays ?: -1.0, value?.redFlags?.size ?: -1, value?.preOnset?.firstOrNull()?.direction?.rawValue ?: "-",
            value?.returns?.firstOrNull()?.returnedDay ?: "-",
        )
        val year = repo.insights(windowDays = 365, includeRecoveryGap = true)
        say(year.episodeCount, year.resolvedCount, year.typicalRecoveryGapDays ?: -1.0, year.byMonth.size, year.byType.size)
        repo.insights()
    }

    @Test
    fun `the illnesses as they are written`() = flow("illness.write") { w, _ ->
        val repo = IllnessRepository(w.api, w.outbox)
        val body = IllnessEpisodeCreate(
            label = "Cold", type = IllnessType.infection, lifecycle = IllnessLifecycle.acute, onsetAt = "2026-12-18T08:00:00Z", note = "Since the weekend",
        )
        tell(repo.createEpisode(body))
        repo.replayCreateEpisode(body, idempotencyKey = fixedKey)
        val patch = IllnessEpisodePatch(label = "Flu", resolvedAt = "2026-12-22T08:00:00Z")
        tell(repo.updateEpisode(id = "episode-1", patch = patch))
        repo.replayUpdateEpisode(id = "episode-1", patch = patch, idempotencyKey = fixedKey)
        tell(repo.resolveEpisode(id = "episode-1"))
        repo.replayResolveEpisode(id = "episode-1", resolvedAt = "2026-12-22T08:00:00Z", idempotencyKey = fixedKey)
        say(repo.deleteEpisode(id = "episode-1"))
        repo.replayDeleteEpisode(id = "episode-1", idempotencyKey = fixedKey)
        tell(repo.restore(id = "episode-1"))
        repo.replayRestore(id = "episode-1", idempotencyKey = fixedKey)
        val day = IllnessDayLogUpsert(
            date = "2026-12-22", feverC = 38.4, symptoms = listOf(IllnessSymptom(key = "cough", severity = 2), IllnessSymptom(key = "fatigue")), loggedAt = "2026-12-22T20:00:00Z",
        )
        say(repo.upsertDayLog(episodeId = "episode-1", body = day).id)
        repo.replayUpsertDayLog(episodeId = "episode-1", body = day, idempotencyKey = fixedKey)
    }

    @Test
    fun `the symptoms of an illness`() = flow("illness.symptoms") { w, _ ->
        val repo = SymptomEventsRepository(w.api)
        for (row in repo.events(episodeId = "episode-1")) say(row.id, row.definitionId, wire(row.occurredDate), row.intensity, row.note ?: "-", row.doseOffset?.minutes ?: -1)
        for ((id, intensity) in repo.latestIntensities().toSortedMap()) say(id, intensity)
        for (row in repo.definitions()) say(row.id, row.label ?: "-", row.sortOrder, row.isActive)
        say(repo.create(SymptomEventCreate(definitionId = "definition-1", occurredAt = slot, intensity = 6, note = " After lunch ", episodeId = "episode-1")).id)
        say(repo.update(id = "event-1", patch = SymptomEventPatch(intensity = 4, note = SymptomFieldChange.Clear, episodeId = SymptomFieldChange.Set("episode-2"))).id)
        repo.delete(id = "event-1")
    }

    @Test
    fun `the seizures as they are read`() = flow("seizures.read") { w, _ ->
        val repo = SeizuresRepository(w.api)
        val diary = repo.diary()
        for (row in diary.events) tell(row)
        val type = diary.activeTypes.firstOrNull()
        say(diary.types.size, type?.displayName ?: "-", type?.alert?.source?.rawValue ?: "-", diary.settings.rule.count, diary.truncated)
        say(diary.summary?.seizures ?: -1, diary.summary?.streak?.longestFreeDays ?: -1, diary.summary?.clusteredEventIDs?.size ?: -1)
        say(repo.diary(from = slot, to = slot.plusSeconds(7200)).events.size)
        say(repo.types().size, repo.settings().rule.windowHours)
    }

    @Test
    fun `the seizures as they are written`() = flow("seizures.write") { w, _ ->
        val repo = SeizuresRepository(w.api)
        val given = SeizureRescueDoseCreate(
            medicationId = "med-9", doseAmount = 7.5, doseUnit = "mg", route = SeizureRescueRoute.buccal, givenAt = SeizureDateFormat.wire(slot), effect = SeizureRescueEffect.stopped,
        )
        val timed = SeizureEventWrite(
            mode = SeizureEventWrite.Mode.create, typeProfileId = "type-1", onsetAt = SeizureDateFormat.wire(slot), durationSec = 247, durationSource = SeizureDurationSource.timed,
            witnessed = true, note = "  ", rescueDoses = listOf(given),
        )
        tell(repo.createEvent(timed, idempotencyKey = key))
        val edited = SeizureEventWrite(
            mode = SeizureEventWrite.Mode.update, onsetAt = SeizureDateFormat.wire(slot), onsetPrecision = SeizureOnsetPrecision.approx, count = 700,
            certainty = SeizureCertainty.suspected, semiology = listOf(SeizureSemiology.staring), note = " At the table ",
        )
        tell(repo.updateEvent(id = "seizure-1", body = edited))
        say(repo.addRescueDose(eventId = "seizure-1", body = given, idempotencyKey = key).effect.rawValue)
        val changed = SeizureRescueDosePatch(effect = SeizureRescueEffect.reduced, route = RecordPatchField.Clear)
        say(repo.updateRescueDose(eventId = "seizure-1", doseId = "dose-1", body = changed).id)
        repo.deleteRescueDose(eventId = "seizure-1", doseId = "dose-1")
        repo.deleteEvent(id = "seizure-1")
        say(repo.createType(SeizureTypeWrite(label = " Staring spell ", ilaeType = SeizureIlaeType.focalImpaired, usualDurationSec = RecordPatchField.Set(90))).id)
        say(repo.updateType(id = "type-1", body = SeizureTypeWrite(usualDurationSec = RecordPatchField.Clear, archived = true)).id)
        repo.deleteType(id = "type-1")
        say(repo.updateSettings(SeizureClusterRule(count = 40, windowHours = 12)).rule.count)
    }

    @Test
    fun `the life circumstances as they are read`() = flow("life.read") { w, _ ->
        val repo = LifeCircumstancesRepository(w.api)
        val life = repo.load()
        for (section in life.sections) {
            say(section.key.rawValue, section.aiIncluded, section.reviewDue, wire(section.lastConfirmedAt), section.facts.size, section.facts.count { it.isReadable }, wire(section.validSince))
        }
        val derived = life.derived
        say(
            life.shiftScheduleAIIncluded ?: false, derived.packYears?.value ?: -1.0, derived.activityMinutesPerWeek?.meetsWho150 ?: true, derived.screeningHints.size,
            derived.screeningHints.firstOrNull()?.sourceURL == null,
        )
        say(life.auditC?.latest?.totalScore ?: -1, life.auditC?.history?.size ?: -1, life.auditC?.instrument?.items?.size ?: -1)
        say(repo.aiSectionsToken() ?: "-")
        val facts = AnamnesisRepository(w.api).facts()
        for (kind in AnamnesisFactKind.entries) {
            say(kind.rawValue, facts.state(kind).isRecorded, facts.state(kind).value?.rawValue ?: "-", facts.history(kind).size)
        }
    }

    @Test
    fun `the life circumstances as they are written`() = flow("life.write") { w, _ ->
        val repo = LifeCircumstancesRepository(w.api)
        suspend fun create(kind: LifeFactKind, value: LifeFactWireValue) = repo.apply(LifeFactWrite.Create(kind, value, validFrom = null))
        create(LifeFactKind.smokingStatus, LifeFactWireValue.Text("NEVER"))
        val detail = LifeTobaccoDetail(
            products = listOf(LifeTobaccoProduct.cigarettes, LifeTobaccoProduct.cigarsPipe), cigarettesPerDay = 10, startYear = null, quitMonth = LifeYearMonth(2021, 3),
            secondhandSmoke = false,
        )
        repo.apply(LifeFactWrite.Correct("fact-2", LifeFactKind.tobaccoDetail, LifeFactWireValue.Tobacco(detail), validFrom = "2026-12-01"))
        create(LifeFactKind.activityHabit, LifeFactWireValue.Activity(LifeActivityHabit(moderateDaysPerWeek = 3, sittingHoursWorkday = 7.5)))
        val work = LifeWorkContext(situation = LifeWorkSituation.none, physicalNature = LifeWorkPhysicalNature.mostlySitting, exposures = listOf(LifeWorkExposure.fumesSolvents))
        create(LifeFactKind.workContext, LifeFactWireValue.Work(work))
        create(LifeFactKind.freeWeekdays, LifeFactWireValue.FreeWeekdays(LifeFreeWeekdays(days = listOf(LifeWeekday.sunday, LifeWeekday.monday))))
        val habits = LifeHabits(
            napRegularly = true, dietPattern = LifeDietPattern.vegan, dietSpecifics = listOf(LifeDietSpecific.lowCarb), lateMealsPerWeek = 2, caffeineDrinksPerDay = 3,
            latestCaffeine = LifeLatestCaffeine.noonTo15,
        )
        create(LifeFactKind.habits, LifeFactWireValue.Habits(habits))
        create(LifeFactKind.healthGoals, LifeFactWireValue.Goals(LifeHealthGoals(goals = listOf(LifeHealthGoal.sleep, LifeHealthGoal.quitSmoking))))
        repo.apply(LifeFactWrite.Remove("fact-1"))
        say(repo.setAISections(mapOf("SMOKING_STATUS" to false), baseUpdatedAt = "2026-12-20T08:00:00.000Z") ?: "-")
        repo.setAISections(mapOf("SHIFT_SCHEDULE" to true), baseUpdatedAt = null)
        repo.confirm(LifeSectionKey.tobacco)
        val submission = AuditCSubmission(
            items = listOf(4, 1, 2), takenAt = slot, timeZone = "Europe/Berlin", locale = "en", externalId = "00000000-0000-4000-8000-0000000000aa",
        )
        say(repo.submitAuditC(submission).totalScore)
        repo.removeAuditC(id = "audit-1")
        val facts = AnamnesisRepository(w.api)
        say(facts.create(kind = AnamnesisFactKind.smokingStatus, value = AnamnesisFactValue.never).id)
        say(facts.correct(revisionId = "fact-1", kind = AnamnesisFactKind.smokingStatus, to = AnamnesisFactValue.former).isCorrection)
        say(wire(facts.remove(revisionId = "fact-1").removedAt))
    }

    @Test
    fun `surroundings and movement`() = flow("environment.read") { w, _ ->
        val overview = EnvironmentRepository(w.api).overview()
        say(
            overview.home?.label ?: "-", overview.travel.size, overview.context.days, overview.attribution, overview.attributions.joinToString(","), overview.lastFetchFailure?.failures ?: -1,
        )
        val repo = MovementRepository(w.api)
        val status = repo.status()
        say(status.connected, status.oldestDay ?: "-", status.latestDay ?: "-")
        val day = repo.movement(on = "2026-12-22")
        say(
            day?.distance?.total ?: -1.0, day?.distance?.train ?: -1.0, day?.placesVisited ?: -1, day?.awayFromHomeMinutes ?: -1, day?.travel?.countryCode ?: "-", day?.hasValues ?: false,
        )
    }
}
