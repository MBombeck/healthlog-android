package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.designsystem.AISourceOptions
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.models.SetupState.TaskStatus
import dev.healthlog.android.repositories.CategoryAssignmentMap
import dev.healthlog.android.services.AIMode
import dev.healthlog.android.stores.DeviceLocalSetupState
import dev.healthlog.android.stores.HealthAccessRequest
import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.stores.PostAuthenticationRoute
import dev.healthlog.android.stores.PostAuthenticationRouteResolver
import dev.healthlog.android.stores.PostAuthenticationSetupScope
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of the setup behind the sign-in, without a page. Cases of
 * `OnboardingWithoutHealthKitRouteTests`, `DeviceLocalSetupRoutingTests`,
 * `SetupTaskPresentationTests`, `HealthKitPermissionGroupTests`,
 * `OnboardingAnamnesisStepTests`, `OnboardingPermissionOutcomeTests` and
 * `AISourceOptionsTests`. A text is its key here.
 */
class SetupRulesTest {
    // MARK: - The route

    @Test
    fun `a phone without Health Connect walks one step less and starts behind the sign-in with the notifications`() {
        val whole = listOf(
            OnboardingStep.welcome, OnboardingStep.serverURL, OnboardingStep.auth, OnboardingStep.healthKit, OnboardingStep.notifications,
            OnboardingStep.aiSource, OnboardingStep.anamnesis, OnboardingStep.baselineProfile,
        )
        assertEquals(whole, OnboardingFlowRoute.activeRoute())
        assertEquals(whole - OnboardingStep.healthKit, OnboardingFlowRoute.activeRoute(includesHealthKit = false))
        assertEquals(OnboardingStep.healthKit, OnboardingFlowRoute.firstPostAuthenticationStep(includesHealthKit = true))
        assertEquals(OnboardingStep.notifications, OnboardingFlowRoute.firstPostAuthenticationStep(includesHealthKit = false))
        val phone = OnboardingFlowRoute.progress(OnboardingStep.notifications)
        val without = OnboardingFlowRoute.progress(OnboardingStep.notifications, includesHealthKit = false)
        assertEquals(listOf(5, 8, 4, 7), listOf(phone.position, phone.total, without.position, without.total))
    }

    @Test
    fun `back never crosses the sign-in`() {
        assertNull(OnboardingFlowRoute.previousStep(from = OnboardingStep.healthKit))
        assertNull(OnboardingFlowRoute.previousStep(from = OnboardingStep.notifications, includesHealthKit = false))
        assertEquals(OnboardingStep.healthKit, OnboardingFlowRoute.previousStep(from = OnboardingStep.notifications))
        assertEquals(OnboardingStep.notifications, OnboardingFlowRoute.previousStep(from = OnboardingStep.aiSource, includesHealthKit = false))
    }

    @Test
    fun `a finished account on a new phone walks the steps of the phone and nothing else`() {
        fun state(healthKit: Boolean, requested: Boolean?, open: Boolean?) =
            OnboardingFlowRoute.deviceLocalSetupState(includesHealthKit = healthKit, healthKitRequested = requested, notificationPermissionOpen = open)
        assertEquals(DeviceLocalSetupState.outstanding, state(healthKit = true, requested = false, open = null))
        assertEquals(DeviceLocalSetupState.complete, state(healthKit = true, requested = true, open = true))
        assertEquals("what cannot be read is no work", DeviceLocalSetupState.unknown, state(healthKit = true, requested = null, open = null))
        assertEquals(DeviceLocalSetupState.outstanding, state(healthKit = false, requested = null, open = true))
        assertEquals(DeviceLocalSetupState.complete, state(healthKit = false, requested = null, open = false))
        val scope = PostAuthenticationRouteResolver.setupScope(accountSetupComplete = true, deviceLocalSetup = DeviceLocalSetupState.outstanding)
        assertEquals(PostAuthenticationSetupScope.deviceLocalOnly, scope)
        assertEquals(listOf(OnboardingStep.healthKit, OnboardingStep.notifications), OnboardingFlowRoute.activeRoute(scope))
        assertEquals(listOf(OnboardingStep.notifications), OnboardingFlowRoute.activeRoute(scope, includesHealthKit = false))
    }

    @Test
    fun `the key decides about the setup of the server, never a version`() {
        assertFalse(setupKeyIsOpen(features = listOf("daily.asks"), remembered = true))
        assertFalse(setupKeyIsOpen(features = null, remembered = false))
        assertTrue(setupKeyIsOpen(features = null, remembered = true))
        assertTrue(setupKeyIsOpen(features = listOf("setup.resolved-state"), remembered = false))
        assertFalse(OnboardingStep.serverSetup in OnboardingFlowRoute.activeRoute())
        assertEquals(OnboardingFlowRoute.Scope.transient, OnboardingFlowRoute.scope(of = OnboardingStep.serverSetup))
        assertEquals(true, accountSetupComplete(PostAuthenticationRoute.authenticatedShell))
        assertEquals(false, accountSetupComplete(PostAuthenticationRoute.setup))
        assertNull(accountSetupComplete(PostAuthenticationRoute.retryCompletionLookup))
    }

    // MARK: - The permissions

    @Test
    fun `one request at a time, and an answer for a page that was left is dropped`() {
        val request = OnboardingPermissionRequest()
        val first = checkNotNull(request.begin())
        assertNull("a second tap", request.begin())
        assertTrue(request.settle(OnboardingPermissionOutcome.failed, first))
        assertTrue(request.needsAnAnswer)
        assertFalse(request.advancesWithoutTheUser)
        val second = checkNotNull(request.begin())
        assertEquals("the last verdict is gone", OnboardingPermissionOutcome.idle, request.outcome)
        request.invalidate()
        assertFalse(request.settle(OnboardingPermissionOutcome.granted, second))
        assertEquals(OnboardingPermissionOutcome.idle, request.outcome)
        val third = checkNotNull(request.begin())
        assertFalse(request.settle(OnboardingPermissionOutcome.granted, second))
        assertTrue(request.settle(OnboardingPermissionOutcome.granted, third) && request.advancesWithoutTheUser)
    }

    @Test
    fun `Health Connect says no, and only a yes moves on`() {
        assertEquals(OnboardingPermissionOutcome.granted, OnboardingPermissionOutcome.healthKit(HealthAccessRequest.Answer.granted))
        assertEquals(OnboardingPermissionOutcome.declined, OnboardingPermissionOutcome.healthKit(HealthAccessRequest.Answer.declined))
        assertEquals(OnboardingPermissionOutcome.failed, OnboardingPermissionOutcome.healthKit(HealthAccessRequest.Answer.failed))
        assertEquals(OnboardingPermissionOutcome.declined, OnboardingPermissionOutcome.notifications(granted = false))
    }

    @Test
    fun `the rows follow the categories of the server, and within one they keep their order`() {
        val map = CategoryAssignmentMap.bundledFallback
        val rows = HealthKitPermissionGroup.onboardingDefaults
        val ordered = HealthKitPermissionGroup.ordered(by = map)
        assertEquals(rows.map { it.id }.toSet(), ordered.map { it.id }.toSet())
        assertEquals(rows.size, ordered.size)
        val order = map.orderedCategories.map { it.id }
        assertTrue(rows.all { it.categoryId in order })
        assertEquals(ordered.map { order.indexOf(it.categoryId) }.sorted(), ordered.map { order.indexOf(it.categoryId) })
        assertEquals(rows.filter { it.categoryId == "vitals" }, ordered.filter { it.categoryId == "vitals" })
        assertEquals("vitals", ordered.first().categoryId)
        assertEquals("metabolic", ordered.last().categoryId)
        val unknown = HealthKitPermissionGroup.ordered(by = map.copy(categories = map.categories.filter { it.id == "metabolic" }))
        assertEquals("a category nobody knows comes last", listOf("metabolic", "metabolic"), unknown.take(2).map { it.categoryId })
    }

    // MARK: - The questions about the account

    @Test
    fun `an online assistant is chosen up front only when the server has one, and an earlier choice wins`() {
        val options = AISourceOptions.offered()
        assertEquals(listOf(AIMode.none, AIMode.online, AIMode.byoKey), options.map { it.mode })
        assertEquals(AIMode.online, AISourceStep.initialSelection(AIMode.none, providerConfigured = true, options = options))
        assertEquals(AIMode.none, AISourceStep.initialSelection(AIMode.none, providerConfigured = false, options = options))
        assertEquals(AIMode.byoKey, AISourceStep.initialSelection(AIMode.byoKey, providerConfigured = true, options = options))
        assertFalse(AISourceStep.shouldDefaultToOnline(providerConfigured = true, options = options.filter { it.mode != AIMode.online }))
    }

    @Test
    fun `allergies are split at commas and lines and cut where the server cuts`() {
        assertEquals(listOf("Penicillin", "Pollen", "Lactose"), AnamnesisStep.parseSubstances("Penicillin, Pollen\n  Lactose  \n\n , "))
        assertEquals(emptyList<String>(), AnamnesisStep.parseSubstances("   \n , "))
        assertEquals(listOf(160), AnamnesisStep.parseSubstances("a".repeat(200)).map { it.length })
    }

    @Test
    fun `what was refused is told, and a refused text outranks it`() {
        val some = AnamnesisStep.AllergySaveResult(attempted = 5, failed = listOf("Pollen", "Lactose"))
        assertEquals(AnamnesisStep.SaveDisclosure.Partial(failed = 2), AnamnesisStep.disclosure(some, conditionsFailed = false))
        assertEquals(AnamnesisStep.SaveDisclosure.Failed, AnamnesisStep.disclosure(some, conditionsFailed = true))
        assertEquals(AnamnesisStep.SaveDisclosure.Complete, AnamnesisStep.disclosure(AnamnesisStep.AllergySaveResult.nothingAttempted, conditionsFailed = false))
    }

    @Test
    fun `a height is blank, between 50 and 300, or wrong`() {
        for (blank in listOf("", "   ", "\t")) assertEquals(BaselineProfileStep.HeightEntry.Blank, BaselineProfileStep.validateHeight(blank))
        for ((raw, value) in listOf("50" to 50, "300" to 300, " 170 " to 170)) assertEquals(BaselineProfileStep.HeightEntry.Valid(value), BaselineProfileStep.validateHeight(raw))
        for (wrong in listOf("49", "301", "0", "-170", "abc", "17.0", "1e2", "170cm")) assertEquals(wrong, BaselineProfileStep.HeightEntry.Invalid, BaselineProfileStep.validateHeight(wrong))
    }

    // MARK: - The pages of the server's setup

    @Test
    fun `units follow the answer, then the region, and glucose is asked only where it is watched`() {
        assertTrue(SetupUnitsStep.asksGlucose(listOf("sleep", "glucose")))
        assertFalse(SetupUnitsStep.asksGlucose(listOf("sleep")))
        assertEquals(HLUnitPreference.imperial, SetupUnitsStep.unitPreference(answered = "imperial", locale = Locale.GERMANY))
        assertEquals(HLUnitPreference.metric, SetupUnitsStep.unitPreference(answered = null, locale = Locale.GERMANY))
        assertEquals(HLUnitPreference.imperial, SetupUnitsStep.unitPreference(answered = null, locale = Locale.US))
        assertEquals(listOf("blood-pressure", "sleep"), SetupAreasStep.ordered(setOf("sleep", "blood-pressure", "nonsense")))
        assertEquals(listOf("me", "someone-else", "both"), SetupWhoStep.targets)
    }

    // MARK: - The card

    private fun row(id: String, status: TaskStatus, value: String? = null) =
        SetupTaskPresentation.row(SetupState.TaskRow(id = id, status = status, value = value), resumesNatively = true) { "1.12.2026" }

    private val rows = SetupTaskPresentation.rows(
        listOf(
            SetupState.TaskRow("resume", TaskStatus.todo),
            SetupState.TaskRow("medication", TaskStatus.done),
            SetupState.TaskRow("second-factor", TaskStatus.warning, deadline = Instant.parse("2026-12-01T00:00:00Z")),
            SetupState.TaskRow("reading", TaskStatus.todo),
            SetupState.TaskRow("coach", TaskStatus.declined, value = "off"),
        ),
        resumesNatively = true,
    ) { "1.12.2026" }

    @Test
    fun `done, declined, open and warning read differently`() {
        val byID = rows.associateBy { it.id }
        fun check(id: String, tone: SetupTaskPresentation.Tone, value: String) {
            assertEquals(id, tone, byID.getValue(id).tone)
            assertEquals(id, value, byID.getValue(id).value)
        }
        check("medication", SetupTaskPresentation.Tone.settled, "setup.value.done")
        check("coach", SetupTaskPresentation.Tone.settled, "setup.value.off")
        check("reading", SetupTaskPresentation.Tone.open, "setup.value.notSetUp")
        check("resume", SetupTaskPresentation.Tone.due, "setup.value.continue")
        assertEquals(SetupTaskPresentation.Tone.warning, byID.getValue("second-factor").tone)
        assertEquals("setup.task.requiredHere", byID.getValue("second-factor").detail)
        assertEquals(2, SetupCard.doneCount(rows))
        assertEquals(listOf("resume", "second-factor", "reading"), SetupCard.visibleRows(rows, showsDone = false).map { it.id })
        assertEquals(5, SetupCard.visibleRows(rows, showsDone = true).size)
    }

    @Test
    fun `a word of the server counts only on its own row`() {
        assertEquals("setup.value.addKey", row("coach", TaskStatus.todo, "add-key")?.value)
        assertEquals("setup.value.passkey", row("second-factor", TaskStatus.done, "passkey")?.value)
        assertEquals("setup.value.done", row("coach", TaskStatus.done, "central-account")?.value)
        assertEquals("setup.value.done", row("medication", TaskStatus.done, "on")?.value)
        assertEquals("setup.value.notSetUp", row("reading", TaskStatus.todo, "add-key")?.value)
    }

    @Test
    fun `a waiting row and a warning are a status word, the rest is text`() {
        val byID = rows.associateBy { it.id }
        val warning = byID.getValue("second-factor")
        assertEquals(HLRowStatus(warning.value, icon = "exclamationmark.triangle.fill", tone = HLBadge.Tone.warning), SetupCard.status(warning))
        assertEquals(HLRowStatus("setup.value.notSetUp"), SetupCard.status(byID.getValue("reading")))
        assertNull(SetupCard.status(byID.getValue("medication")))
        assertTrue(SetupCard.showsValueAsText(SetupTaskPresentation.Tone.due))
        assertFalse(SetupCard.showsValueAsText(SetupTaskPresentation.Tone.warning))
    }

    @Test
    fun `a deadline is the day the server sent, else its day in the zone of the profile`() {
        val auckland = ZoneId.of("Pacific/Auckland")
        val newYork = ZoneId.of("America/New_York")
        val instant = Instant.parse("2026-12-01T22:30:00Z")
        fun day(shown: Instant?, zone: ZoneId) = shown?.atZone(zone)?.toLocalDate()
        val task = SetupState.TaskRow("second-factor", TaskStatus.warning, deadline = instant, deadlineDate = "2026-12-01", deadlineTimeZone = "Europe/Berlin")
        assertEquals(LocalDate.of(2026, 12, 1), day(SetupTaskPresentation.deadlineDay(task, device = auckland), auckland))
        assertEquals(LocalDate.of(2026, 12, 1), day(SetupTaskPresentation.profileDay(instant, ZoneId.of("Europe/Berlin"), newYork), newYork))
        assertEquals(LocalDate.of(2026, 12, 2), day(SetupTaskPresentation.profileDay(instant, ZoneId.of("Asia/Tokyo"), newYork), newYork))
        assertNull(SetupTaskPresentation.calendarDay("2026-13-40"))
        assertNull(SetupTaskPresentation.calendarDay("soon"))
        assertEquals(SetupTaskPresentation.Tone.due, SetupTaskPresentation.tone(SetupState.TaskRow("second-factor", TaskStatus.todo, deadlineDate = "2026-12-24")))
    }

    @Test
    fun `every task leads to where it is done, and an unknown one is no row`() {
        val routes = mapOf(
            "resume" to SetupTaskRoute.ResumeFlow, "medication" to SetupTaskRoute.Medications, "second-factor" to SetupTaskRoute.Security,
            "about-you" to SetupTaskRoute.AboutMe, "reading" to SetupTaskRoute.Capture, "source" to SetupTaskRoute.Integrations,
            "second-channel" to SetupTaskRoute.Notifications, "coach" to SetupTaskRoute.Assistant, "managed-profile" to SetupTaskRoute.Web("/settings/access"),
        )
        for ((id, route) in routes) assertEquals(id, route, row(id, TaskStatus.todo)?.route)
        assertEquals(SetupTaskRoute.Web("/onboarding"), SetupTaskRoute.resolve("resume", resumesNatively = false))
        assertNull(row("new-task", TaskStatus.todo))
        assertNull(row("reading", TaskStatus.unknown))
    }
}
