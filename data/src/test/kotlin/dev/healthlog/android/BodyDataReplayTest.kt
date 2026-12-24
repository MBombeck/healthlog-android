package dev.healthlog.android

import dev.healthlog.android.models.GlucoseContext
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementPatch
import dev.healthlog.android.models.MeasurementReminderCreate
import dev.healthlog.android.models.MeasurementReminderUpdate
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MedicationContainerType
import dev.healthlog.android.models.MedicationInventoryCreate
import dev.healthlog.android.models.MedicationInventoryPatch
import dev.healthlog.android.models.MedicationSideEffectCreate
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.NutrientPersonalTarget
import dev.healthlog.android.models.NutrientTargetDirection
import dev.healthlog.android.models.NutrientTargetsPatchDTO
import dev.healthlog.android.models.NutrientWaterWriteMode
import dev.healthlog.android.models.ReminderCadence
import dev.healthlog.android.models.ThresholdMetric
import dev.healthlog.android.models.ThresholdRange
import dev.healthlog.android.models.TreatmentSeriesDraft
import dev.healthlog.android.models.VisitCreate
import dev.healthlog.android.models.VisitPatch
import dev.healthlog.android.models.WorkoutsListLayoutPut
import dev.healthlog.android.models.WorkoutsSummaryLayout
import dev.healthlog.android.models.custommetrics.CustomMetricCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryPatch
import dev.healthlog.android.models.custommetrics.CustomMetricPatch
import dev.healthlog.android.models.documents.DocumentAiTextRequest
import dev.healthlog.android.models.documents.DocumentBulkAction
import dev.healthlog.android.models.documents.DocumentChatHistory
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentPatch
import dev.healthlog.android.models.documents.DocumentSummaryMode
import dev.healthlog.android.models.imaging.ImagingExamCreate
import dev.healthlog.android.models.imaging.ImagingExamPatch
import dev.healthlog.android.models.imaging.ImagingSide
import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.labs.LabResultPatch
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.CustomMetricsRepository
import dev.healthlog.android.repositories.DocumentAIConsentLease
import dev.healthlog.android.repositories.DocumentAIConsentLeaseProvider
import dev.healthlog.android.repositories.DocumentListFilter
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.EncountersRepository
import dev.healthlog.android.repositories.EnergyBalanceRepository
import dev.healthlog.android.repositories.Glp1DoseChangeCreate
import dev.healthlog.android.repositories.Glp1DoseChangePatch
import dev.healthlog.android.repositories.Glp1DoseChangeRepository
import dev.healthlog.android.repositories.ImagingRepository
import dev.healthlog.android.repositories.InjectionSitePrefsRepository
import dev.healthlog.android.repositories.LabsRepository
import dev.healthlog.android.repositories.MeasurementReminderRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.NutrientReadRepository
import dev.healthlog.android.repositories.PractitionersRepository
import dev.healthlog.android.repositories.RecordSettingsRepository
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.repositories.TreatmentSeriesRepository
import dev.healthlog.android.repositories.UserThresholdsRepository
import dev.healthlog.android.repositories.VisitsRepository
import dev.healthlog.android.repositories.WorkoutRoutesSettingRepository
import dev.healthlog.android.repositories.WorkoutsRepository
import dev.healthlog.android.repositories.bulkDelete
import dev.healthlog.android.repositories.chatHistory
import dev.healthlog.android.repositories.create
import dev.healthlog.android.repositories.dailyPulse
import dev.healthlog.android.repositories.delete
import dev.healthlog.android.repositories.deleteByExternalIDs
import dev.healthlog.android.repositories.deletedDocuments
import dev.healthlog.android.repositories.markerHistory
import dev.healthlog.android.repositories.mergeBiomarkers
import dev.healthlog.android.repositories.purge
import dev.healthlog.android.repositories.restore
import dev.healthlog.android.repositories.suggest
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.repositories.update
import dev.healthlog.android.services.IdempotencyKey
import java.time.Instant
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `tools/requests/Sources/requests/BodyData.swift` in Kotlin, see [ReplayTest]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BodyDataReplayTest : ReplayTest() {
    private val slot: Instant = Instant.parse("2026-12-23T06:00:00Z")
    private val now: Instant = Instant.parse("2026-12-23T08:00:00Z")
    private val key = IdempotencyKey(raw = fixedKey)

    @Test
    fun labs() = flow("body.labs") { w, _ ->
        val repo = LabsRepository(w.api, w.outbox)
        for (row in repo.labs().results) say(row.id, row.analyte, row.value ?: -1.0, row.unit, row.rangeStatus.rawValue, row.takenAt, row.hasNote)
        repo.labs(
            biomarkerId = "bio-1", analyte = "Ferritin", panel = "Iron", from = "2026-01-01", to = "2026-12-31", limit = 50, offset = 50,
            sortDir = "asc",
        )
        val overview = repo.labsOverview()
        say(overview?.grouped ?: false, overview?.markers?.firstOrNull()?.trend?.size ?: 0, overview?.categories?.firstOrNull()?.counts?.below ?: 0)
        val layout = repo.labsListLayout()
        say(layout?.groupBy?.rawValue ?: "-", layout?.groupsOpen?.rawValue ?: "-")
        for (row in repo.biomarkers().biomarkers) {
            say(row.id, row.name, row.lowerBound ?: -1.0, row.upperBound ?: -1.0, row.aliases.joinToString(","), row.context ?: "-")
        }
        say(repo.labDetail("lab-1").note ?: "-")
        repo.biomarker("bio-1")
        repo.createLab(LabResultCreate(biomarkerId = "bio-1", value = 21.5, takenAt = "2026-12-01", note = "after a cold"), idempotencyKey = key)
        repo.createLab(
            LabResultCreate(
                panel = "Iron", analyte = "Transferrin", valueText = "negative", unit = "g/L", referenceLow = 2.0, referenceHigh = 3.6,
                takenAt = "2026-12-01", source = "OCR",
            ),
        )
        repo.updateLab(
            "lab-1",
            LabResultPatch(
                panel = RecordPatchField.Clear, value = 22.0, referenceLow = RecordPatchField.Set(25.0), takenAt = "2026-12-02",
                note = RecordPatchField.Clear,
            ),
        )
        repo.deleteLab("lab-1")
        say(repo.restoreLabs(listOf("lab-1", "lab-2")))
        repo.createBiomarker(BiomarkerCreate(name = "Ferritin", unit = "µg/L", lowerBound = 30.0, context = "fasting", panel = "Iron"))
        repo.updateBiomarker(
            "bio-1",
            BiomarkerPatch(
                name = "Ferritin", upperBound = RecordPatchField.Clear, context = RecordPatchField.Set("sober"), hidden = true,
                aliases = listOf("Ferritin (S)"),
            ),
        )
        val merge = repo.mergeBiomarkers(into = "bio-1", sourceIds = listOf("bio-2"), dryRun = true)
        say(merge.movedReadings, merge.sources.firstOrNull()?.conversion?.rawValue ?: "-", merge.aliasesAdded.joinToString(","))
        say(repo.markerHistory(biomarkerId = "bio-1", analyte = null).size)
        repo.deleteBiomarker("bio-1")
    }

    @Test
    fun documents() = flow("body.documents") { w, _ ->
        val consent = DocumentAIConsentLeaseProvider {
            DocumentAIConsentLease(ownerUserID = "hermetic-user", bearerToken = "bearer-1", scope = DocumentAIConsentLease.Scope.ServerManaged)
        }
        val repo = DocumentsRepository(w.api, externalAIConsent = consent)
        val filter = DocumentListFilter(q = "iron", kinds = listOf(DocumentKind.labResult, DocumentKind.imaging), episodeId = "ep-1", year = 2026)
        val page = repo.list(filter = filter, cursor = "c-1", limit = 20)
        for (row in page.documents) {
            say(row.id, row.kind.rawValue, row.title ?: "-", row.byteSize, row.status.rawValue, row.conditionLinks.size, row.servingClass.rawValue)
        }
        say(page.nextCursor ?: "-")
        val usage = repo.usage()
        say(
            usage.usedBytes, usage.quotaBytes, usage.acceptedExtensions.joinToString(","), usage.assistAvailable,
            usage.contentIndex?.indexedCount ?: -1, usage.deletedCount ?: -1,
        )
        val detail = repo.detail("doc-1")
        val fact = detail.facts.firstOrNull()
        say(fact?.factType?.rawValue ?: "-", fact?.provenance?.page ?: -1, fact?.data?.size ?: 0)
        repo.update("doc-1", DocumentPatch.title("Blood count"))
        repo.update("doc-1", DocumentPatch.title(null))
        repo.update("doc-1", DocumentPatch.kind(DocumentKind.imaging))
        repo.update("doc-1", DocumentPatch.documentDate("2026-12-01"))
        repo.update("doc-1", DocumentPatch.episodeIds(listOf("ep-1")))
        say(repo.delete("doc-1"))
        repo.restore("doc-1")
        val bulk = repo.bulk(listOf("doc-1", "doc-2"), action = DocumentBulkAction.linkEpisode, episodeId = "ep-1")
        say(bulk.results.joinToString(",") { "${it.id}:${it.ok}" })
        repo.bulk(listOf("doc-1"), action = DocumentBulkAction.setKind, kind = DocumentKind.referral)
        val deleted = repo.deletedDocuments()
        say(deleted.data.documents.firstOrNull()?.kind?.rawValue ?: "-", deleted.data.graceDays ?: -1)
        say(repo.purge("doc-9"))
        val suggestion = repo.suggest("doc-1", preferRun = false)
        say(suggestion.title ?: "-", suggestion.kind?.rawValue ?: "-", suggestion.documentDate ?: "-")
        say(repo.summary("doc-1", mode = DocumentSummaryMode.summary, preferRun = false).summary ?: "-")
        repo.summary(
            "doc-1", mode = DocumentSummaryMode.text, text = DocumentAiTextRequest(text = "Ferritin 21,5", kind = DocumentKind.labResult),
            preferRun = false,
        )
        val history = repo.chatHistory("doc-1")
        if (history is DocumentChatHistory.List) {
            say(history.value.conversations.firstOrNull()?.title ?: "-", history.value.conversations.firstOrNull()?.messageCount ?: -1)
        }
        val settings = RecordSettingsRepository(w.api)
        say(settings.documentSettings().autoAiRead)
        say(settings.setAutoAiRead(false).autoAiRead)
    }

    @Test
    fun imaging() = flow("body.imaging") { w, _ ->
        val repo = ImagingRepository(w.api)
        for (row in repo.list()) say(row.id, row.performedAt, row.bodyPart ?: "-", row.side?.rawValue ?: "-", row.documents.size)
        val exam = repo.exam("exam-1")
        repo.create(
            ImagingExamCreate(
                modality = exam.modality, day = "2026-11-20", side = ImagingSide.right, bodyPart = "Knee", facility = null,
                requestingDoctor = "Dr. A", conclusion = null, documentIds = listOf("doc-1"), dateOnly = false,
            ),
            idempotencyKey = key,
        )
        repo.create(
            ImagingExamCreate(
                modality = exam.modality, day = "2026-11-20", side = null, bodyPart = null, facility = null, requestingDoctor = null,
                conclusion = null, documentIds = emptyList(), dateOnly = true,
            ),
            idempotencyKey = key,
        )
        repo.update(
            "exam-1",
            ImagingExamPatch(
                from = exam, modality = exam.modality, day = "2026-11-22", side = null, bodyPart = "Knee", facility = "Clinic",
                requestingDoctor = "Dr. A", conclusion = null, documentIds = listOf("doc-1", "doc-2"), dateOnly = true,
            ),
        )
        repo.delete("exam-1")
    }

    @Test
    fun `metrics of one's own`() = flow("body.customMetrics") { w, _ ->
        val repo = CustomMetricsRepository(w.api, w.outbox)
        for (row in repo.customMetrics().customMetrics) {
            say(row.id, row.name, row.targetHigh ?: -1.0, row.decimals ?: -1, row.latest?.value ?: -1.0, row.entryCount, row.correlationEnabled)
        }
        repo.customMetric("metric-1")
        val page = repo.entries("metric-1")
        say(page.meta.total, page.entries.firstOrNull()?.note ?: "-")
        repo.createMetric(
            CustomMetricCreate(
                name = "Back pain", unit = "points", targetLow = 0.0, targetHigh = 3.0, decimals = 0, description = "in the evening",
                correlationEnabled = true,
            ),
        )
        repo.updateMetric(
            "metric-1",
            CustomMetricPatch(
                name = "Back", targetLow = RecordPatchField.Clear, targetHigh = RecordPatchField.Set(4.0), decimals = RecordPatchField.Set(1),
                description = RecordPatchField.Clear, correlationEnabled = false,
            ),
        )
        repo.createEntry("metric-1", CustomMetricEntryCreate(value = 2.0, measuredAt = "2026-12-20T08:00:00Z", note = "evening"))
        repo.updateEntry("metric-1", "entry-1", CustomMetricEntryPatch(value = 3.0, note = RecordPatchField.Clear))
        repo.deleteEntry("metric-1", "entry-1")
        repo.deleteMetric("metric-1")
    }

    private fun row(kind: MetricKind, value: MeasurementValue, note: String? = null, context: GlucoseContext? = null) = Measurement(
        id = "manual-1", kind = kind, recordedAt = now, value = value, note = note, source = MeasurementSource.manual, glucoseContext = context,
    )

    @Test
    fun readings() = flow("body.readings") { w, _ ->
        val repo = MeasurementsRepository(w.api, outbox = w.outbox)
        say(repo.create(row(MetricKind.weight, MeasurementValue.Scalar(81.4), note = "after sport")).id)
        val pressure = repo.create(row(MetricKind.bloodPressure, MeasurementValue.BloodPressure(systolic = 124.0, diastolic = 81.0), note = "after sport"))
        say(pressure.id, pressure.bloodPressureDiastolicId ?: "-")
        repo.create(row(MetricKind.glucose, MeasurementValue.Scalar(98.0)))
        repo.create(row(MetricKind.glucose, MeasurementValue.Scalar(98.0), context = GlucoseContext.afterMeal))
        val others = listOf(
            MetricKind.pulse, MetricKind.spo2, MetricKind.bodyFat, MetricKind.bodyTemperature, MetricKind.bodyWater, MetricKind.boneMass,
            MetricKind.restingHeartRate, MetricKind.hrv, MetricKind.vo2Max, MetricKind.respiratoryRate, MetricKind.painNRS,
            MetricKind.gripStrength, MetricKind.waistCircumference,
        )
        for (kind in others) repo.create(row(kind, MeasurementValue.Scalar(7.0)))
        repo.update("row-1", patch = MeasurementPatch.of(value = 80.0, measuredAt = slot, clearsNotes = true), kind = MetricKind.weight)
        repo.update(
            "row-1",
            patch = MeasurementPatch.of(
                value = 98.0, measuredAt = slot, notes = "sober", glucoseContext = GlucoseContext.fasting, sendsGlucoseContext = true,
            ),
            kind = MetricKind.glucose,
        )
        repo.update("row-1", patch = MeasurementPatch.of(value = 98.0, sendsGlucoseContext = true), kind = MetricKind.glucose)
        val edited = repo.update(
            "sys-1", patch = MeasurementPatch.of(value = 124.0, measuredAt = slot, notes = "sober", diastolic = 81.0),
            kind = MetricKind.bloodPressure, diastolicId = "dia-1",
        )
        val value = edited.value as MeasurementValue.BloodPressure
        say(edited.id, "bloodPressure(systolic: ${value.systolic}, diastolic: ${value.diastolic})", edited.bloodPressureDiastolicId ?: "-", edited.note ?: "-")
        repo.delete("row-1")
        say(repo.bulkDelete(listOf("a", "day:2026-12-01", "b", "c")))
        say(repo.restore(listOf("a", "b")))
        repo.deleteByExternalIDs(listOf("hk-1", "hk-2"))
        for (day in repo.dailyPulse(from = slot, to = now)) say(wire(day.day), day.mean, day.count, day.min ?: -1.0, day.max ?: -1.0)
        val thresholds = UserThresholdsRepository(w.api, w.outbox)
        val bands = thresholds.fetch()
        for ((name, band) in bands.effective.toSortedMap()) say(name, band.min, band.max)
        say(bands.defaults["WEIGHT"]?.max ?: -1, bands.overrides.size)
        say(thresholds.update(mapOf("PULSE" to ThresholdRange(min = 50.0, max = 85.0))).overrides.size)
        thresholds.reset(ThresholdMetric.pulse)
    }

    @Test
    fun `the journals of a medication`() = flow("body.journals") { w, _ ->
        val repo = MedicationTherapyLogRepository(w.api, w.outbox)
        for (row in repo.sideEffects("med-1", sinceDays = 90)) say(row.id, row.entry, row.severity, wire(row.occurredAt), row.notes ?: "-")
        repo.createSideEffect("med-1", MedicationSideEffectCreate(entry = "NAUSEA", severity = 2, occurredAt = slot, notes = "after dinner"))
        repo.deleteSideEffect("med-1", logID = "log-1")
        repo.createInventoryItem(
            "med-1",
            MedicationInventoryCreate(
                unitsTotal = 4.0, containerType = MedicationContainerType.pen, manufacturer = "Mounjaro", doseStrength = "5 mg", purchasedAt = slot,
            ),
        )
        repo.updateInventoryItem(
            "med-1", "box-1",
            MedicationInventoryPatch(markAsFirstUseAt = RecordPatchField.Set(slot), printedExpiry = RecordPatchField.Clear, unitsRemaining = 2.5),
        )
        repo.updateInventoryItem("med-1", "box-1", MedicationInventoryPatch(markAsUsedUp = true))
        repo.deleteInventoryItem("med-1", "box-1")
        val steps = Glp1DoseChangeRepository(w.api, medications = MedicationsRepository(w.api, w.outbox))
        val step = steps.create("med-1", Glp1DoseChangeCreate(effectiveFrom = slot, doseValue = 5.0, note = null, clientId = "step-1"))
        say(step.id, step.doseValue, wire(step.effectiveFrom), step.clientId ?: "-")
        steps.update(
            "med-1", "dose-1",
            Glp1DoseChangePatch(effectiveFrom = slot, doseValue = 7.5, doseUnit = "mg", note = MedicationsRepository.PatchField.Null),
        )
        steps.delete("med-1", doseChangeID = "dose-1")
        steps.deleteByClientId("med-1", clientId = "step-1")
        val shown = SeenIntake(scheduledFor = slot, takenAt = slot)
        steps.setInjectionSite("med-1", intakeID = "intake-1", site = InjectionSite.thighLeft, shown = shown)
        steps.setInjectionSite("med-1", intakeID = "intake-1", site = null, shown = shown)
        val prefs = InjectionSitePrefsRepository(w.api)
        say(prefs.fetch().joinToString(",") { it.rawValue })
        prefs.update(listOf(InjectionSite.armLeft, InjectionSite.abdomenLeftUpper))
    }

    @Test
    fun nutrition() = flow("body.nutrition") { w, _ ->
        val repo = NutrientReadRepository(w.api, w.outbox)
        val overview = repo.overview(days = 90)
        say(overview.windowDays)
        for (row in overview.nutrients) {
            say(
                row.rawNutrient, row.nutrient.rawValue, row.latestAmount, row.latestBySource?.visibleParts?.size ?: -1,
                row.upperLimit?.resolvedScope?.rawValue ?: "-",
            )
        }
        val series = repo.dailySeries(NutrientCode.magnesium)
        say(series.latestNonEmptyDay?.day ?: "-", series.reference?.value ?: -1.0, series.personalTarget?.value ?: -1.0)
        say(repo.targets().targets.keys.sorted().joinToString(","))
        repo.updateTargets(
            NutrientTargetsPatchDTO(
                mapOf("magnesium" to NutrientPersonalTarget(value = 380.0, direction = NutrientTargetDirection.target), "sodium" to null),
            ),
        )
        say(repo.quickAddWater(amountMl = 500.0, mode = NutrientWaterWriteMode.add, day = "2026-12-23").amount)
        val balance = EnergyBalanceRepository(w.api).read(days = 3)
        say(
            balance.days.size, balance.headlineKcal ?: -1.0, balance.headlineIsTrend, balance.completeDays.size, balance.runningDay?.day ?: "-",
            balance.estimatedDayCount, balance.hasIntake,
        )
    }

    @Test
    fun workouts() = flow("body.workouts") { w, _ ->
        val repo = WorkoutsRepository(w.api)
        val page = repo.list()
        say(
            page.meta.total, page.meta.droppedDuplicates, page.workouts.firstOrNull()?.distanceM ?: -1.0, page.sports?.size ?: -1,
            page.sources?.joinToString(",") ?: "-",
        )
        repo.list(limit = 20, offset = 40, since = slot, until = now, sportType = "RUNNING")
        val row = repo.workout("workout-1")
        say(
            row.minHr ?: -1.0, row.stepCount ?: -1, row.route?.geometry?.coordinates?.size ?: -1, row.route?.samples?.size ?: -1,
            row.samples?.samples?.size ?: -1, row.hrSeries?.points?.size ?: -1,
        )
        say(
            row.zones?.zones?.size ?: -1, row.splits?.firstOrNull()?.paceSecPerKm ?: -1, row.sportContext?.count ?: -1,
            row.performance?.aerobicTrainingEffect ?: -1.0, row.performance?.trainingLoad ?: -1.0, row.performance?.hasFigures ?: false,
        )
        val month = repo.activityMonthSummary()
        say(month.start, month.available.steps, month.available.load, month.summary.steps?.change ?: -1.0, month.summary.load?.value ?: -1.0)
        val layout = repo.workoutsSummaryLayout()
        say(layout?.summary ?: true, layout?.measure?.rawValue ?: "-")
        val saved = repo.saveWorkoutsSummaryLayout(WorkoutsListLayoutPut.of(summary = true))
        say(saved?.summary ?: false, saved?.measure?.rawValue ?: "-")
        repo.saveWorkoutsSummaryLayout(WorkoutsListLayoutPut.of(summaryMeasure = WorkoutsSummaryLayout.Measure.load))
        val routes = WorkoutRoutesSettingRepository(w.api)
        say(routes.fetch().storeWorkoutRoutes)
        routes.update(storeWorkoutRoutes = false)
    }

    @Test
    fun visits() = flow("body.visits") { w, _ ->
        val encounters = EncountersRepository(w.api)
        for (row in encounters.upcoming().upcoming) {
            say(
                row.id, wire(row.occurredAt), row.status ?: "-", row.practitioner?.specialty ?: "-", row.preparation?.from ?: "-",
                row.preparation?.since?.kind ?: "-", row.preparation?.capped ?: false,
            )
            say(row.series?.title ?: "-", row.series?.sessionNumber ?: -1, row.series?.plannedSessions ?: -1)
        }
        val notable = encounters.notableSinceLastVisit()
        say(notable.from, notable.observations.size, notable.changes.firstOrNull()?.title ?: "-", notable.changes.firstOrNull()?.count ?: -1)
        val repo = TreatmentSeriesRepository(w.api)
        for (row in repo.list()) {
            say(
                row.id, row.title ?: "-", row.plannedSessions ?: -1, row.isOpen, row.sessions?.remaining ?: -1,
                wire(row.nextSessionAt), row.prescriber?.displayName ?: "-", row.performer?.id ?: "-",
                row.condition?.label ?: "-",
            )
        }
        val series = repo.series("series-1")
        say(series.visits.size)
        val draft = TreatmentSeriesDraft.of(today = now).copy(title = " Back ", prescriberId = "doc-a", episodeId = "ep-1", note = " mornings ")
        repo.create(draft.createBody())
        val change = TreatmentSeriesDraft.of(editing = series, today = now)
            .copy(title = "Shoulder", plannedSessions = null, validUntil = null, prescriberId = null, note = "")
        repo.update("series-1", change.patch(against = series))
        repo.update("series-1", TreatmentSeriesDraft.endBody(ended = true, today = now))
        repo.update("series-1", TreatmentSeriesDraft.endBody(ended = false, today = now))
        // iOS 1.8.0 writes the session of a series as any other visit, and reads the address book in its own repository.
        val visits = VisitsRepository(w.api)
        visits.create(VisitCreate(occurredAt = slot, status = "PLANNED", kind = series.kind, seriesId = "series-1"), idempotencyKey = key)
        visits.update("visit-1", VisitPatch(status = RecordPatchField.Set("DONE"), seriesId = RecordPatchField.Clear))
        for (row in PractitionersRepository(w.api).list()) say(row.id, row.reference.displayName ?: "-")
        repo.delete("series-1")

        val reminders = MeasurementReminderRepository(w.api)
        for (row in reminders.list()) {
            say(
                row.id, row.label, row.intervalDays ?: -1, row.origin.rawValue, wire(row.nextDueAt), row.skipCount,
                row.enabled,
            )
        }
        reminders.create(
            MeasurementReminderCreate(
                label = "Teeth", measurementType = null, cadence = ReminderCadence.Interval(180), anchorDate = slot, notifyHour = 9,
                location = " ", enabled = true,
            ),
            IdempotencyKey(),
        )
        reminders.create(
            MeasurementReminderCreate(
                label = "Blood", measurementType = "WEIGHT", cadence = ReminderCadence.Rrule("FREQ=YEARLY"), anchorDate = null, notifyHour = 8,
                location = " Clinic ", enabled = false,
            ),
            IdempotencyKey(),
        )
        reminders.update(
            "rem-1",
            MeasurementReminderUpdate(
                label = "Teeth", intervalDays = RecordPatchField.Clear, rrule = RecordPatchField.Set("FREQ=YEARLY"),
                anchorDate = RecordPatchField.Set(slot), location = RecordPatchField.Clear,
            ),
        )
        reminders.satisfy("rem-1")
        say(reminders.complete("rem-1").completed)
        say(reminders.skip("rem-1").skipped)
        reminders.snooze("rem-1", until = "2027-01-04")
        val history = reminders.history("rem-1", limit = 20, offset = 0)
        val event = history.events.firstOrNull()
        say(history.meta.total, event?.kind?.wireValue ?: "-", event?.source?.wireValue ?: "-", event?.onTime ?: false)
        reminders.delete("rem-1")
    }
}
