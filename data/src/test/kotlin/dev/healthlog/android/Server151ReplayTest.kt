package dev.healthlog.android

import dev.healthlog.android.models.BloodPressureWeekStart
import dev.healthlog.android.models.CustomVaccineWrite
import dev.healthlog.android.models.EfficacyTargetSelection
import dev.healthlog.android.models.LifeEventCategory
import dev.healthlog.android.models.LifeEventDraft
import dev.healthlog.android.models.LifeEventPrecision
import dev.healthlog.android.models.PractitionerDraft
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.SymptomDefinitionCreate
import dev.healthlog.android.models.SymptomDefinitionPatch
import dev.healthlog.android.models.VaccinationBoosterPlan
import dev.healthlog.android.models.VaccinationCreate
import dev.healthlog.android.models.VaccinationPatch
import dev.healthlog.android.models.VaccinationSite
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitCreate
import dev.healthlog.android.models.VisitPatch
import dev.healthlog.android.models.VisitQuestion
import dev.healthlog.android.models.VisitQuestionList
import dev.healthlog.android.models.VisitSide
import dev.healthlog.android.models.records.EmergencyProfileDraft
import dev.healthlog.android.models.records.EmergencyText
import dev.healthlog.android.models.records.OrganDonorStatus
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.BloodPressureWeekRepository
import dev.healthlog.android.repositories.EmergencyProfileRepository
import dev.healthlog.android.repositories.LifeEventsRepository
import dev.healthlog.android.repositories.MedicationIngredientsRepository
import dev.healthlog.android.models.MedicationPhaseConfig
import dev.healthlog.android.repositories.MedicationPhaseConfigRepository
import dev.healthlog.android.models.MedicationReminderPhase
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.MovementRepository
import dev.healthlog.android.repositories.PractitionersRepository
import dev.healthlog.android.repositories.SymptomEventsRepository
import dev.healthlog.android.repositories.VaccinationsRepository
import dev.healthlog.android.repositories.VisitsRepository
import dev.healthlog.android.repositories.complianceReport
import dev.healthlog.android.repositories.createCategory
import dev.healthlog.android.repositories.customCategories
import dev.healthlog.android.repositories.efficacy
import dev.healthlog.android.repositories.glp1Plateau
import dev.healthlog.android.repositories.planHistory
import dev.healthlog.android.repositories.planRows
import dev.healthlog.android.repositories.replacePlan
import dev.healthlog.android.repositories.setEfficacyTarget
import dev.healthlog.android.services.IdempotencyKey
import java.time.Instant
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The requests that came with iOS 1.8.0: `tools/requests/Sources/requests/Server151.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Server151ReplayTest : ReplayTest() {
    private val slot = Instant.parse("2026-12-23T06:00:00Z")
    private val now = Instant.parse("2026-12-23T08:00:00Z")
    private val key = IdempotencyKey(raw = fixedKey)

    private fun tell(visit: Visit) {
        say(
            visit.id, wire(visit.occurredAt), visit.status ?: "-", visit.kind ?: "-", visit.practitioner?.name ?: "-", visit.reason ?: "-",
            visit.outcome ?: "-", visit.bodySite ?: "-", visit.laterality?.rawValue ?: "-",
        )
        say(
            visit.links?.documents?.size ?: -1, visit.links?.conditions?.firstOrNull()?.label ?: "-",
            visit.relatedIDs(RelatedLink.Kind.medication).joinToString(","), visit.questions?.joinToString(",") { "${it.text}:${it.done}" } ?: "-",
        )
    }

    @Test
    fun visits() = flow("visits.book") { w, _ ->
        val repo = VisitsRepository(w.api)
        val list = repo.list()
        for (visit in list.upcoming + list.past) tell(visit)
        tell(repo.detail("visit-1"))
        val body = VisitCreate(
            occurredAt = slot, status = "DONE", kind = "PROCEDURE", practitionerId = "doc-a", reason = "Mole", bodySite = "Left arm",
            laterality = VisitSide.left, documentIds = listOf("doc-1"), episodeIds = listOf("ep-1"),
        )
        tell(repo.create(body, idempotencyKey = key))
        repo.create(VisitCreate(occurredAt = slot, status = "PLANNED"), idempotencyKey = key)
        val patch = VisitPatch(
            occurredAt = RecordPatchField.Set(now), status = RecordPatchField.Set("CANCELLED"), practitionerId = RecordPatchField.Clear,
            laterality = RecordPatchField.Set(VisitSide.both), labResultIds = emptyList(),
        )
        repo.update("visit-1", patch)
        repo.saveQuestions("visit-1", VisitQuestionList.adding(" What else? ", to = listOf(VisitQuestion(text = "How long?", done = true))))
        repo.link("visit-1", RelatedLink.Kind.document, listOf("doc-1", "doc-2"))
        repo.link("visit-1", RelatedLink.Kind.labResult, listOf("lab-1"), isLinked = false)
        repo.link("visit-1", RelatedLink.Kind.document, emptyList())
        repo.delete("visit-1")
        repo.restore("visit-1")
        val found = repo.suggestions(anchor = slot)
        say(found.candidates.joinToString(",") { it.id }, found.preselected ?: "-")
        say(repo.procedures().joinToString(",") { it.id })
    }

    @Test
    fun `the address book`() = flow("visits.addressBook") { w, _ ->
        val repo = PractitionersRepository(w.api)
        val entries = repo.list()
        for (row in entries) say(row.id, row.name ?: "-", row.specialty ?: "-", row.practice ?: "-", row.location ?: "-", row.phone ?: "-")
        val known = repo.suggestions()
        say(known.practices.size, known.specialties.joinToString(","))
        repo.create(checkNotNull(PractitionerDraft(name = " Dr. A ").settingPractice("north", known = known.practices).createBody()), idempotencyKey = key)
        repo.create(checkNotNull(PractitionerDraft(practice = "North").createBody()), idempotencyKey = key)
        val before = PractitionerDraft.of(entries[0])
        repo.update("doc-a", before.copy(phone = "", note = "Behind the house").patch(from = before))
        repo.delete("doc-a")
    }

    @Test
    fun `vaccines of one's own`() = flow("vaccinations.own") { w, _ ->
        val repo = VaccinationsRepository(w.api)
        for (row in repo.list().vaccinations) {
            say(
                row.id, row.occurredAt, row.vaccineName ?: "-", row.customVaccine?.components?.joinToString(",") ?: "-", row.lotExpiry ?: "-",
                row.series.firstOrNull()?.position ?: -1,
            )
        }
        for (row in repo.customVaccines()) say(row.id, row.name, row.typicalSeriesDoses ?: -1, row.boosterIntervalMonths ?: -1)
        val own = checkNotNull(
            CustomVaccineWrite.of(name = " Travel ", components = setOf("typhoid", "hepatitis-a", "nothing"), typicalSeriesDoses = 2, boosterIntervalMonths = null),
        )
        say(repo.saveCustomVaccine(null, own, idempotencyKey = key).id)
        say(repo.saveCustomVaccine("vaccine-1", own, idempotencyKey = key).id)
        repo.deleteCustomVaccine("vaccine-1")
        val body = VaccinationCreate(
            occurredAt = "2026-12-01", customVaccineId = "vaccine-1", lotNumber = "L-1", site = VaccinationSite.leftArm, practitionerId = "doc-a",
            lotExpiry = "lotExpiry" to "2027-06-30",
        )
        say(repo.create(body, idempotencyKey = key).id)
        val patch = VaccinationPatch(
            antigenSlug = RecordPatchField.Clear, customVaccineId = RecordPatchField.Set("vaccine-1"), note = RecordPatchField.Set("Sore arm"),
        )
        repo.update("dose-1", patch)
        repo.delete("dose-1")
        repo.restore("dose-1")
        repo.planBooster("dose-1", VaccinationBoosterPlan.of(intervalMonths = 900, label = " Typhoid "))
    }

    @Test
    fun `life events`() = flow("life.events") { w, _ ->
        val repo = LifeEventsRepository(w.api)
        val events = repo.list()
        for (event in events) {
            say(event.id, event.category?.rawValue ?: "-", event.startDate, event.endDate ?: "-", event.precision.rawValue, event.title ?: "-", event.note ?: "-")
        }
        val new = LifeEventDraft.of(day = "2026-05-17").settingTitle(" New job ").settingCategory(LifeEventCategory.work)
            .settingPrecision(LifeEventPrecision.month).settingEnd("2026-08-20")
        repo.create(checkNotNull(new.createBody()), idempotencyKey = key)
        repo.update("life-1", checkNotNull(LifeEventDraft.of(events[0]).settingStart("2026-04-09").settingNote("").patch(events[0])))
        repo.delete("life-1")
        for (lane in repo.readiness().lanes) say(lane.key, lane.status, lane.gaps.joinToString(","))
    }

    @Test
    fun `the emergency profile`() = flow("records.emergency") { w, _ ->
        val repo = EmergencyProfileRepository(w.api)
        val profile = repo.profile()
        say(
            profile.bloodType?.rawValue ?: "-", profile.organDonor?.rawValue ?: "-", profile.advanceDirective?.rawValue ?: "-",
            profile.contacts.editable, profile.implants == EmergencyText.Empty, profile.note == EmergencyText.Unreadable,
        )
        val draft = EmergencyProfileDraft.of(profile).copy(bloodType = null, organDonor = OrganDonorStatus.no, contacts = "  ", implants = " Pacemaker \n")
        repo.update(draft.patch(from = profile))
    }

    @Test
    fun `the week of the blood pressure`() = flow("bloodPressure.week") { w, _ ->
        val repo = BloodPressureWeekRepository(w.api)
        val week = checkNotNull(repo.current())
        say(
            week.id, week.status.rawValue, week.dayIndexToday ?: -1, week.progress.countedReadings, week.progress.plannedReadings,
            week.summary.minReadings, week.summary.reference?.systolic ?: -1,
        )
        for (reading in week.days[0].morning.readings) {
            say(reading.id, wire(reading.at), reading.systolic, reading.diastolic, reading.pulse ?: -1, reading.counted, reading.reason?.rawValue ?: "-")
        }
        say(week.nextStep?.kind ?: "-", wire(week.nextStep?.after), wire(week.nextStep?.until), week.dueStep(at = now) != null)
        repo.start(BloodPressureWeekStart(), idempotencyKey = key)
        repo.start(BloodPressureWeekStart(startDay = BloodPressureWeekStart.FirstDay.tomorrow, morningHour = 6, reminders = false), idempotencyKey = key)
        repo.end("week-1")
    }

    @Test
    fun `the list of symptoms`() = flow("illness.symptomList") { w, _ ->
        val repo = SymptomEventsRepository(w.api)
        val new = repo.createDefinition(SymptomDefinitionCreate(label = "Aura", icon = "Zap"))
        say(new.id, new.label ?: "-", new.icon ?: "-", new.sortOrder, new.isActive, new.isBuiltIn)
        repo.updateDefinition("symptom-1", SymptomDefinitionPatch.between(new, label = "Flashes", icon = "Zap"))
        repo.updateDefinition("symptom-1", SymptomDefinitionPatch(isActive = false))
        repo.updateDefinition("symptom-1", SymptomDefinitionPatch(sortOrder = 2))
        repo.deleteDefinition("symptom-1")
    }

    @Test
    fun `the weather of a day`() = flow("environment.weather") { w, _ ->
        val repo = MovementRepository(w.api)
        val day = repo.day("2026-12-22")
        val weather = day.weather
        say(
            day.movement == null, weather?.low ?: -99, weather?.high ?: -99, weather?.precipitation ?: -1, weather?.precipitationUnit ?: "-",
            weather?.pressureSwingHpa ?: -1,
        )
        val flags = repo.weather("2026-12-22")?.flags
        say(flags?.hotNight ?: true, flags?.veryPoorAir ?: false, flags?.highPollen?.joinToString(",") ?: "-")
    }

    @Test
    fun `the effect of a medication, its reminders and what is in it`() = flow("medication.effect") { w, _ ->
        val repo = MedicationsRepository(w.api, w.outbox)
        val found = repo.efficacy("med-1")
        val target = found?.targets?.firstOrNull()
        say(
            found?.eligible ?: false, found?.windowDays ?: -1, target?.key ?: "-", target?.beforeAfter?.delta?.mean ?: 0, target?.series?.size ?: -1,
            found?.markers?.doseChanges?.firstOrNull()?.label ?: "-",
        )
        for (selection in listOf(EfficacyTargetSelection.Metric("WEIGHT"), EfficacyTargetSelection.Lab("bio-1"), EfficacyTargetSelection.Clear)) {
            say(repo.setEfficacyTarget("med-1", selection, primary = if (selection == EfficacyTargetSelection.Clear) null else true).ok ?: false)
        }
        repo.glp1Plateau()
        val reminders = MedicationPhaseConfigRepository(w.api)
        val config = reminders.phaseConfig("med-1")
        for (phase in MedicationReminderPhase.entries) say(phase.rawValue, config[phase].value, config[phase].mode.rawValue, config[phase].minutes(windowMinutes = 90))
        reminders.savePhaseConfig(config.copy(overdue = MedicationPhaseConfig.Setting(value = 15, mode = MedicationPhaseConfig.Mode.percent)), "med-1")
        reminders.resetPhaseConfig("med-1")
        val content = MedicationIngredientsRepository(w.api)
        say(content.catalog().entries.joinToString(",") { it.code })
        val lines = listOf(MedicationIngredientsRepository.Line("magnesium", 100.0, "mg"), MedicationIngredientsRepository.Line("zinc", 7.5, "mg"))
        val stored = content.save("med-1", MedicationIngredientsRepository.PutBody(lines, MedicationIngredientsRepository.Source.manual), idempotencyKey = key)
        say(stored.ingredients.items.size, stored.recomputeQueued)
        content.save("med-1", MedicationIngredientsRepository.PutBody(emptyList(), MedicationIngredientsRepository.Source.labelAI), idempotencyKey = key)
    }

    @Test
    fun `the rows of a plan go back as they came`() = flow("medication.plan") { w, _ ->
        val repo = MedicationsRepository(w.api, w.outbox)
        for (id in listOf("med-1", "med-2")) {
            val rows = repo.planRows(id)
            say(rows.medicationID, rows.rows.size, rows.isRecord, rows.canBeReplaced)
            val (medication, plan) = repo.replacePlan(rows)
            say(medication.id, plan == rows)
            say(rows.copy(rows = rows.rows.dropLast(1)).canBeReplaced)
        }
        for (closed in repo.planHistory("med-1").revisions) {
            say(closed.id, wire(closed.validFrom), wire(closed.validUntil), closed.entries.joinToString(",") { "${it.timesOfDay.joinToString("+")}:${it.dose ?: "-"}" })
        }
    }

    @Test
    fun `categories of one's own`() = flow("medications.categories") { w, _ ->
        val repo = MedicationsRepository(w.api, w.outbox)
        for (own in repo.customCategories()) say(own.key, own.label, own.isActive)
        val new = repo.createCategory("Travel")
        say(new.key, new.label, new.isActive)
    }

    @Test
    fun `the report over all medications`() = flow("medications.report") { w, _ ->
        val repo = MedicationsRepository(w.api, w.outbox)
        for (days in listOf(null, 90, 365, 12)) {
            val report = repo.complianceReport(days = days)
            say(report.entries.firstOrNull()?.medicationId ?: "-", report.entries.firstOrNull()?.compliance30?.rate ?: -1, report.aggregate != null)
        }
    }
}
