package dev.healthlog.android

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.ChartContextLayout
import dev.healthlog.android.models.ChartContextMarks
import dev.healthlog.android.models.ChartContextWording
import dev.healthlog.android.models.CoachAboutMeFieldChanges
import dev.healthlog.android.models.CoachAboutMeWrite
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.SetupAnswer
import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.repositories.AllergiesRepository
import dev.healthlog.android.repositories.BloodPressureTimeOfDayRepository
import dev.healthlog.android.repositories.ChartContextRepository
import dev.healthlog.android.repositories.CoachAboutMeRepository
import dev.healthlog.android.repositories.CoachReadRepository
import dev.healthlog.android.repositories.InsightsTargetsRepository
import dev.healthlog.android.repositories.MeasurementCategoriesRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.MedicationsRepository.IntakePatch
import dev.healthlog.android.repositories.MedicationsRepository.PatchField
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.repositories.SetupRepository
import dev.healthlog.android.repositories.SyncStateRepository
import dev.healthlog.android.repositories.availableKinds
import dev.healthlog.android.repositories.bloodPressureDailySeries
import dev.healthlog.android.repositories.compliance
import dev.healthlog.android.repositories.complianceSummary
import dev.healthlog.android.repositories.courses
import dev.healthlog.android.repositories.listLayout
import dev.healthlog.android.repositories.logIntakeReturningSlot
import dev.healthlog.android.repositories.medication
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.repositories.recordFromReminderReturningReceipt
import dev.healthlog.android.repositories.remember
import dev.healthlog.android.repositories.series
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.LoginOutcome
import dev.healthlog.android.services.MfaMethod
import dev.healthlog.android.services.fetchServerVersion
import dev.healthlog.android.services.registrationStatus
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.serialization.json.JsonObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The flows of `tools/requests/Sources/requests/main.swift` in Kotlin, against
 * the answers iOS got. Each has to send the same requests, method, path, query,
 * headers and body, and has to read the same things.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RequestReplayTest : ReplayTest() {
    private val slot: Instant = Instant.parse("2026-12-23T06:00:00Z")
    private val now: Instant = Instant.parse("2026-12-23T08:00:00Z")
    private val key = IdempotencyKey(raw = fixedKey)
    private val operation: UUID = UUID.fromString("00000000-0000-4000-8000-0000000000AA")

    @Test
    fun `the list of medications`() = flow("medications.list") { w, _ ->
        val repo = repository(w)
        for (row in repo.list()) say(row.id, row.name, row.dose, row.active, row.tracksIntake, row.schedule.entries.size)
        for (row in repo.todayIntakes()) say(row.id, row.medicationId, row.status.rawValue, wire(row.scheduledAt), wire(row.takenAt))
        tryOrNull { repo.compliance(days = CacheKey.complianceWindowDays) }
        val layout = repo.listLayout()
        say(layout.version, layout.order.joinToString(","), layout.updatedAt ?: "-")
        for (row in repo.complianceSummary()) say(row.medicationId, row.compliance7.rate, row.compliance30.rate)
    }

    @Test
    fun `one medication`() = flow("medications.detail") { w, _ ->
        val repo = repository(w)
        val id = repo.list().first().id
        val glp1 = repo.glp1Details(medicationID = id)
        val change = glp1.doseChanges.first()
        say(change.doseValue, change.doseUnit, wire(change.effectiveFrom), glp1.recentIntakes.size, glp1.inventory?.pensRemaining ?: 0)
        for (row in repo.intakeHistory(medicationID = id, limit = 30, offset = 0).events) {
            say(row.id, row.skipped, wire(row.scheduledFor), wire(row.takenAt))
        }
        val adherence = repo.compliance(medicationID = id)
        say(adherence.isApplicable, adherence.compliance7.rate, adherence.compliance30.rate)
        for (row in repo.doseHistory(medicationID = id, now = now).rows) {
            say(row.id, row.kind, wire(row.at), row.status?.rawValue ?: "-", wire(row.intake?.takenAt))
        }
        val boxes = MedicationTherapyLogRepository(w.api, w.outbox).inventoryList(medicationID = id)
        for (box in boxes.items) {
            say(
                box.id, box.state, box.unitsTotal ?: -1.0, box.unitsRemaining ?: -1.0, box.containerType?.rawValue ?: "-",
                wire(box.printedExpiry),
            )
        }
        say(boxes.summary?.dosesRemaining ?: -1.0, boxes.meta.total)
        val courses = repo.courses(medicationID = id)
        for (course in courses.courses) {
            say(course.id, course.startsOn, course.endsOn ?: "-", wire(course.endedAt), course.status?.rawValue ?: "-")
        }
        say(courses.canStartCourse)
        tryOrNull { repo.medication(id = id) }
    }

    @Test
    fun `a dose taken`() = flow("intake.take", bySlot = true) { w, _ -> answerBySlot(w, IntakeStatus.taken, takenAt = slot) }

    @Test
    fun `a dose skipped`() = flow("intake.skip", bySlot = true) { w, _ -> answerBySlot(w, IntakeStatus.skipped, takenAt = now) }

    private suspend fun answerBySlot(w: World, status: IntakeStatus, takenAt: Instant) {
        repository(w).recordFromReminderReturningReceipt(
            "med-1", scheduledFor = slot, status = status, takenAt = takenAt, injectionSite = InjectionSite.abdomenLeftUpper,
            operationID = operation, idempotencyKey = key,
        )
    }

    @Test
    fun `a dose for later`() = flow("intake.snooze") { w, _ ->
        repository(w).record("intake-1", IntakeStatus.snoozed, takenAt = now, idempotencyKey = key)
    }

    @Test
    fun `a dose taken that has no row`() = flow("intake.takeWithoutRow") { w, _ ->
        repository(w).recordFromReminderReturningReceipt(
            "med-1", scheduledFor = slot, status = IntakeStatus.taken, takenAt = slot, operationID = operation, idempotencyKey = key,
        )
    }

    @Test
    fun `a dose skipped that has no row`() = flow("intake.skipWithoutRow") { w, _ ->
        repository(w).recordFromReminderReturningReceipt(
            "med-1", scheduledFor = slot, status = IntakeStatus.skipped, takenAt = now, operationID = operation, idempotencyKey = key,
        )
    }

    @Test
    fun `a dose two hours early`() = flow("intake.takeEarly") { w, _ ->
        repository(w).recordFromReminderReturningReceipt(
            "med-1", scheduledFor = now.addingTimeInterval(2.0 * 3600), status = IntakeStatus.taken, takenAt = now,
            operationID = operation, idempotencyKey = key,
        )
    }

    @Test
    fun `a dose nine hours early`() = flow("intake.takeFarAhead") { w, _ ->
        repository(w).recordFromReminderReturningReceipt(
            "med-1", scheduledFor = now.addingTimeInterval(9.0 * 3600), status = IntakeStatus.taken, takenAt = now,
            operationID = operation, idempotencyKey = key,
        )
    }

    @Test
    fun `a dose entered by hand`() = flow("intake.logFree") { w, _ ->
        val repo = repository(w)
        repo.logIntakeReturningSlot("med-1", slot, slot, skipped = false, doseTaken = " 5 mg ", operationID = operation, idempotencyKey = key)
        repo.logIntakeReturningSlot("med-1", null, now, skipped = false, extraDose = true, operationID = operation, idempotencyKey = key)
        repo.logIntakeReturningSlot("med-1", slot, null, skipped = true, operationID = operation, idempotencyKey = key)
    }

    @Test
    fun `a dose corrected`() = flow("intake.correct", looksAt = { """[{"id":"intake-1","scheduledFor":"$slot","takenAt":"$slot","skipped":false}]""" }) { w, _ ->
        val repo = repository(w)
        repo.remember("intake-1", SeenIntake(slot))
        // The page shows what the last answer said.
        fun shown() = repo.seenIntakes.getValue("intake-1")
        for (
            patch in listOf(
                IntakePatch(status = "taken", takenAt = slot, skipped = false),
                IntakePatch(status = "skipped", skipped = true, takenAt = PatchField.Null),
                IntakePatch(takenAt = PatchField.Value(now)),
                IntakePatch(forceSlotInstant = PatchField.Value(slot)),
                IntakePatch(forceSlotInstant = PatchField.Null),
            )
        ) {
            repo.updateIntake("med-1", "intake-1", patch, shown())
        }
        repo.deleteIntake("med-1", "intake-1", shown())
    }

    @Test
    fun `a medication added, changed, archived and deleted`() = flow("medication.edit") { w, _ ->
        val repo = repository(w)
        val schedule = MedicationScheduleDTO(
            windowStart = "08:00", windowEnd = "09:00", label = "morning", dose = "10 mg", timesOfDay = listOf("08:00"),
        )
        repo.create(
            MedicationsRepository.MedicationCreate(
                name = "Lisinopril", dose = "10 mg", active = true, schedules = listOf(schedule), startsOn = "2026-12-23",
            ),
        )
        repo.update("med-1", MedicationsRepository.MedicationPatch(name = "Lisinopril", dose = "20 mg"))
        repo.update("med-1", MedicationsRepository.MedicationPatch(active = false))
        repo.archive("med-1")
    }

    @Test
    fun `the page of the blood pressure`() = flow("bloodPressure.chart") { w, _ ->
        val measurements = MeasurementsRepository(w.api)
        val insights = MetricInsightsRepository(w.api)
        for (point in measurements.series(MetricKind.bloodPressure, days = 30).points) {
            say(point.id, wire(point.at), point.value, point.secondary ?: 0.0)
        }
        for (row in measurements.recent(MetricKind.bloodPressure, limit = 400)) {
            say(row.kind.rawValue, wire(row.recordedAt), row.value.primaryComponent, row.source.rawValue)
        }
        val status = insights.fetch(MetricKind.bloodPressure, locale = "en")
        say(status?.text ?: "-", status?.hasProvider ?: false, status?.cached ?: false, wire(status?.updatedAt))
        val summary = insights.summary(MetricKind.bloodPressure)
        say(
            summary?.count ?: 0, summary?.mean ?: 0.0, summary?.slope30?.slope ?: 0.0, summary?.slope30?.direction?.rawValue ?: "-",
            summary?.avg30LastYear ?: 0.0,
        )
        val trend = insights.rangeTrend(MetricKind.bloodPressure, windowDays = 30)
        say(trend?.trend?.rawValue ?: "-", trend?.delta ?: 0.0, trend?.deltaPct ?: 0.0, trend?.unit ?: "-")
        for (part in BloodPressureTimeOfDayRepository(w.api).fetch(days = 30).parts) {
            say(part.part.rawValue, part.startHour, part.endHour, part.readingCount, part.systolic ?: 0, part.diastolic ?: 0)
        }
        for (point in measurements.bloodPressureDailySeries(BloodPressureTimeOfDay.Part.morning, from = slot, to = now)) {
            say(point.id, wire(point.at), point.value, point.secondary ?: 0.0)
        }
        val context = ChartContextRepository(w.api).fetch()
        for (days in listOf(30, 365)) {
            sayMarks(
                ChartContextLayout.resolve(
                    context, window = now.addingTimeInterval(-days * 86400.0)..now, rangeDays = days, showCycle = true,
                    timeZone = ZoneId.of("Europe/Berlin"),
                ),
            )
        }
        val targets = InsightsTargetsRepository(w.api).fetch()
        for (target in targets.targets) {
            say(
                target.type, target.current ?: 0.0, target.average30 ?: 0.0, target.trend?.rawValue ?: "-", target.range?.min ?: 0.0,
                target.range?.max ?: 0.0, target.daysInRange7d,
            )
            say(
                target.consistency7d.joinToString(",") { it?.rawValue ?: "-" }, target.direction?.direction?.rawValue ?: "-",
                target.direction?.basis?.rawValue ?: "-", target.trendSentiment?.rawValue ?: "-",
            )
        }
        say(targets.bpDiastolic?.average30 ?: 0.0, targets.pageSummary.totalTargets, targets.profile?.heightCm ?: 0.0)
        say(measurements.availableKinds().map { it.rawValue }.sorted().joinToString(","))
        val line = tryOrNull { CoachReadRepository(w.api).fetch(checkNotNull(CoachReadRepository.metric(MetricKind.bloodPressure))) }
        say("usual range", line != null)
    }

    @Test
    fun `the account`() = flow("account.profile") { w, _ ->
        val settings = SettingsRepository(w.api)
        val profile = settings.profile()
        say(profile.username ?: "", profile.displayName ?: "", profile.timezone ?: "", profile.heightCm ?: 0.0)
        val prefs = settings.authMeServerPrefs()
        say(prefs.unitPreference ?: "", prefs.glucoseUnit ?: "", prefs.timezone ?: "")
        say(w.api.fetchServerVersion().version)
        val state = SyncStateRepository(w.api).handshake()
        say(
            state.userId, state.timezone, wire(state.lastSyncedAt), wire(state.serverNow), state.measurements.liveCount,
            wire(state.medications?.lastUpdatedAt), wire(state.intakes?.lastUpdatedAt), state.intakes?.liveCount ?: -1,
        )
    }

    @Test
    fun `the setup of the server`() = flow("setup.walk") { w, _ ->
        val setup = SetupRepository(w.api)
        val state = setup.state()
        say(state.person.status.rawValue, state.person.currentStep ?: "-", state.firstRunOwed == true, state.person.planned)
        for (screen in state.person.screens) say(screen.id, screen.status.rawValue)
        for (task in state.person.tasks) {
            say(task.id, task.status.rawValue, task.value ?: "-", wire(task.deadline), task.deadlineDate ?: "-", task.count?.total ?: -1)
        }
        say(state.offers.relay.rawValue, state.offers.ai)
        val known = setup.ledger()
        say(known?.needs?.recordTarget ?: "-", known?.needs?.areas?.joinToString(",") ?: "-", known?.needs?.units?.glucoseUnit ?: "-")
        for (
            answer in listOf(
                SetupAnswer.Who("me"), SetupAnswer.Areas(listOf("glucose", "sleep")), SetupAnswer.Units("metric", "mg/dL", "Europe/Berlin"),
                SetupAnswer.Units("metric", null, "Europe/Berlin"), SetupAnswer.Skipped("sources"), SetupAnswer.Reminders, SetupAnswer.Ai,
                SetupAnswer.Confirm(managedRecordId = null),
            )
        ) {
            setup.answer(answer)
        }
        setup.setCardDismissed(true)
        val map = MeasurementCategoriesRepository(w.api).categoryMap()
        say(map.orderedCategories.joinToString(",") { it.id }, map.categoryId(forRawType = "WEIGHT") ?: "-")
    }

    @Test
    fun `conditions and allergies in the setup`() = flow("setup.anamnesis") { w, _ ->
        val about = CoachAboutMeRepository(w.api)
        val stored = about.get()
        say(stored.conditions ?: "-", stored.coachFocus ?: "-", stored.pendingQuestions.size, stored.maxChars, stored.fieldMaxChars)
        val base = CoachAboutMeWrite(aboutMe = "", conditions = "Hypertension", allergies = "", coachFocus = "")
        about.save(CoachAboutMeFieldChanges(from = base, to = base.copy(coachFocus = "Sleep better")))
        val allergies = AllergiesRepository(w.api, w.outbox)
        for (row in allergies.list(includeInactive = true)) say(row.id, row.substance, row.severity?.rawValue ?: "-", row.status.rawValue)
        say(allergies.create(AllergyCreate(substance = "Pollen")).id)
    }

    @Test
    fun `signing out`() = flow("account.signOut") { w, _ -> w.auth.logout() }

    @Test
    fun `signing in with a password`() = flow("signIn.password", signedIn = false) { w, asked -> signIn(w, asked) }

    @Test
    fun `signing in with a second factor`() = flow("signIn.secondFactor", signedIn = false) { w, asked -> signIn(w, asked) }

    private suspend fun signIn(w: World, asked: List<JsonObject>) {
        val outcome = w.auth.login(asked[0].body("email"), asked[0].body("password"))
        if (outcome is LoginOutcome.MfaRequired) {
            w.auth.verifyMFA(outcome.ticket, MfaMethod.totp, code = "123456", rememberDevice = true)
            w.auth.verifyMFA(outcome.ticket, MfaMethod.recovery, code = "abcd-efgh")
        }
        say(w.keychain.getString(KeychainKey.userID).orEmpty(), w.keychain.getString(KeychainKey.userDisplayName).orEmpty())
    }

    @Test
    fun `signing in through the browser`() = flow("signIn.browser", signedIn = false) { w, _ ->
        w.auth.registrationStatus()
        w.auth.oidcStatus()
        w.auth.webLoginAvailable()
        w.auth.webLoginTokenExchange(code = "hlh_code", codeVerifier = "verifier-1")
    }

    @Test
    fun `signing in with an identity provider`() = flow("signIn.identityProvider", signedIn = false) { w, _ ->
        w.auth.oidcNativeTokenExchange(code = "hlh_code", codeVerifier = "verifier-1")
    }

    @Test
    fun `a new account`() = flow("signIn.register", signedIn = false) { w, asked ->
        val body = asked[0]
        w.auth.register(body.body("email"), body.body("username"), body.body("password"), inviteToken = body.body("inviteToken"))
    }

    @Test
    fun `renewing the session`() = flow("session.refresh") { w, _ -> w.auth.refresh() }

    private fun sayMarks(marks: ChartContextMarks?) {
        if (marks == null) return say("no marks")
        for (line in marks.lines) say("line", line.id, wire(line.at))
        for (area in marks.areas) say("area", area.id, wire(area.range.start), wire(area.range.endInclusive))
        for (phase in marks.phases) say("phase", phase.id, phase.phase.rawValue, wire(phase.range.start), wire(phase.range.endInclusive))
        say("cycle", marks.hasCycle)
        for (group in marks.groups(plotWidth = 320.0, minimumGap = 44.0)) say("group", group.id, (group.position * 1000).rounded())
        for (anchor in marks.anchors) say("link", ChartContextWording.link(anchor.entry)?.recordID ?: "-", ChartContextWording.day(anchor.entry))
    }
}
