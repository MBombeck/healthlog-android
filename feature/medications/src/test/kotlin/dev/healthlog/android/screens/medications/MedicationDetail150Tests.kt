package dev.healthlog.android.screens.medications

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationDoseHistoryRow
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.screens.shared.RelatedRecordFormat
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.MedicationDetailStore
import dev.healthlog.android.stores.MedicationReminderLanding
import dev.healthlog.android.stores.consumeMedicationLanding
import dev.healthlog.android.stores.openMedicationsList
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationDoseLook
import dev.healthlog.android.widgetshared.MedicationDosePhase
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the page of a medication says, from the suites `MedicationDetail150Tests`,
 * `VerlaufGlyphTrackTests`, `MedicationReminderLandingTests`,
 * `MedicationDeepLinkPlaceholderTests` and `MedicationReminderPhasesTests` of iOS.
 * Which dose is next and what a tap books stands in `MedicationCardVectorTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationDetail150Tests {
    private val base = Instant.parse("2026-11-30T09:41:00Z")
    private val berlin = ZoneId.of("Europe/Berlin")
    private val formats = LocaleFormats.current
    private val catalogue = Localized.catalogue
    private val zone = TimeZone.getDefault()

    @Before
    fun speakAsTheAppDoes() {
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone(berlin))
        HLClock.hold(base, berlin)
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { ApplicationProvider.getApplicationContext<Application>().resources }
    }

    @After
    fun restore() {
        HLClock.release()
        LocaleFormats.current = formats
        Localized.catalogue = catalogue
        TimeZone.setDefault(zone)
    }

    private fun medication(active: Boolean = true, canEnd: Boolean? = null, canStart: Boolean? = null, times: List<TimeOfDay> = emptyList()) = Medication(
        id = "m", name = "Substanz A", dose = "5 mg", schedule = MedicationSchedule(times), active = active, canEndCourse = canEnd, canStartCourse = canStart,
    )

    // MARK: Lifecycle

    @Test
    fun `the menu offers the same actions by the same rule`() {
        assertEquals(listOf(MedicationLifecycleAction.pause, MedicationLifecycleAction.end), MedicationLifecycleAction.offered(medication()))
        assertEquals(listOf(MedicationLifecycleAction.pause), MedicationLifecycleAction.offered(medication(canEnd = false, canStart = false)))
        assertEquals(
            listOf(MedicationLifecycleAction.pause, MedicationLifecycleAction.end, MedicationLifecycleAction.start),
            MedicationLifecycleAction.offered(medication(canEnd = true, canStart = true)),
        )
        assertEquals(listOf(MedicationLifecycleAction.reactivate), MedicationLifecycleAction.offered(medication(active = false, canEnd = true, canStart = true)))
    }

    @Test
    fun `only end asks first, and every action has its own words`() {
        assertEquals(listOf(MedicationLifecycleAction.end), MedicationLifecycleAction.entries.filter { it.asksFirst })
        for (action in MedicationLifecycleAction.entries) assertNotEquals(action.titleKey, action.title)
        assertEquals(MedicationLifecycleAction.entries.size, MedicationLifecycleAction.entries.map { it.title }.toSet().size)
    }

    // MARK: Compliance

    private fun server(rate: Int, taken: Int, expected: Int, windowDays: Int? = null, missed: Int? = null) =
        MedicationDetailStore.ComplianceKPIState.Server(MedicationDetailStore.ServerAdherence(rate, taken, expected, windowDays, missed))

    @Test
    fun `the heading names the days of the server, the fixed 30 only for an older one`() {
        val ninety = ComplianceKPISection.headerTitle(server(92, 11, 12, 90, 1))
        val legacy = ComplianceKPISection.headerTitle(server(75, 3, 4))
        assertTrue(ninety, "90" in ninety && "30" !in ninety)
        assertEquals(localized("med.compliance.section.header"), legacy)
        assertEquals(legacy, ComplianceKPISection.headerTitle(MedicationDetailStore.ComplianceKPIState.Pending))
    }

    @Test
    fun `the sentence says what was missed, N of M only from an older server`() {
        val sentences = listOf(0, 1, 3).map { ComplianceKPISection.caption(server(92, 11, 12, 90, it).adherence).orEmpty() }
        assertEquals(3, sentences.toSet().size)
        for (sentence in sentences) assertTrue(sentence, "90" in sentence && "%" !in sentence && !sentence.startsWith("med.") && "12" !in sentence)
        assertEquals(localized("med.compliance.caption.taken", 3, 4), ComplianceKPISection.caption(server(75, 3, 4).adherence))
        assertNull(ComplianceKPISection.caption(server(80, 8, 10, 30).adherence))
    }

    @Test
    fun `a record has no section, one without a plan says so`() {
        assertFalse(ComplianceKPISection.hasContent(MedicationDetailStore.ComplianceKPIState.NotTracked))
        assertTrue(ComplianceKPISection.hasContent(MedicationDetailStore.ComplianceKPIState.NotApplicable))
        assertFalse(ComplianceKPISection.discloses(MedicationDetailStore.ComplianceKPIState.NotApplicable))
    }

    // MARK: Verlauf

    @Test
    fun `green, yellow and red, and a day without a dose is none of them`() {
        val colors = MedicationDetailStore.VerlaufGlyph.entries.map(VerlaufGlyphTrack::statusColor)
        assertEquals(listOf(HLColor.statusOK, HLColor.statusWarn, HLColor.statusBad), colors.take(3))
        assertEquals(4, colors.toSet().size)
    }

    @Test
    fun `folded the track shows the last seven days, the oldest first`() {
        val tail = List(7) { MedicationDetailStore.VerlaufGlyph.entries[it % 3] }
        val glyphs = List(83) { MedicationDetailStore.VerlaufGlyph.missed } + tail
        assertEquals(tail, VerlaufGlyphTrack.visibleGlyphs(glyphs, isExpanded = false))
        assertEquals(90, VerlaufGlyphTrack.visibleGlyphs(glyphs, isExpanded = true).size)
        assertEquals(5, VerlaufGlyphTrack.visibleGlyphs(glyphs.take(5), isExpanded = false).size)
        assertFalse(VerlaufGlyphTrack.canExpand(tail))
        assertTrue(VerlaufGlyphTrack.canExpand(glyphs))
        assertEquals("Last 7 days", VerlaufGlyphTrack.headerKey(isExpanded = false, canExpand = true, isWeeklyCadence = false))
        assertEquals("med.verlauf.section.header", VerlaufGlyphTrack.headerKey(isExpanded = false, canExpand = true, isWeeklyCadence = true))
    }

    // MARK: Today

    @Test
    fun `a taken row adds when it was taken, and the card says when nothing is left`() {
        val taken = MedicationIntake("t", "m", base.minusSeconds(3600), takenAt = base.minusSeconds(3000), status = IntakeStatus.taken)
        val look = MedicationDoseLook(MedicationDosePhase.taken)
        assertEquals("${look.title} ${HLTimeFormat.time(base.minusSeconds(3000), UserDefaults.standard)}", MedicationDetailDoseActions.stateText(taken, look))
        val open = MedicationIntake("o", "m", base.plusSeconds(3600), status = IntakeStatus.pending)
        val missed = MedicationIntake("x", "m", base.minusSeconds(9000), status = IntakeStatus.missed)
        assertEquals(localized("med.detail.today.noneToday"), MedicationDetailDoseActions.restingSentence(emptyList(), base))
        assertEquals(localized("med.detail.today.nothingOpen"), MedicationDetailDoseActions.restingSentence(listOf(taken, missed), base))
        assertNull(MedicationDetailDoseActions.restingSentence(listOf(taken, open), base))
        assertEquals(listOf("x", "t", "o"), MedicationDetailDoseActions.todayDoses("m", listOf(open, taken, missed)).map { it.id })
    }

    @Test
    fun `the next dose in words, due and overdue today with the time alone`() {
        val now = base
        assertEquals("tomorrow, 8:00 AM", MedicationHeroSection.nextLine(Instant.parse("2026-12-01T07:00:00Z"), MedicationHeroSection.NextWording.plain, now).normal())
        assertEquals("Due, 10:00 AM", MedicationHeroSection.nextLine(Instant.parse("2026-11-30T09:00:00Z"), MedicationHeroSection.NextWording.due, now).normal())
        assertEquals(
            "Overdue, yesterday, 10:00 PM",
            MedicationHeroSection.nextLine(Instant.parse("2026-11-29T21:00:00Z"), MedicationHeroSection.NextWording.overdue, now).normal(),
        )
        assertEquals("Thu, Dec 31, 8:00 AM", MedicationCard.relativeDateTime(Instant.parse("2026-12-31T07:00:00Z"), now).normal())
        assertEquals("Mon, Jan 4, 2027, 8:00 AM", MedicationCard.relativeDateTime(Instant.parse("2027-01-04T07:00:00Z"), now).normal())
    }

    /** English puts a narrow space before AM. */
    private fun String.normal() = replace('\u202F', ' ')

    // MARK: Plan and reminders

    @Test
    fun `the plan on one line, one day by its full name and several by the short ones`() {
        val times = listOf(TimeOfDay(8, 0), TimeOfDay(20, 30))
        assertEquals("Daily 8:00 AM, 8:30 PM", MedicationPlanText.line(MedicationSchedule(times))?.normal())
        assertEquals("Weekly Wednesday 8:00 AM", MedicationPlanText.line(MedicationSchedule(times.take(1), weekdays = setOf(Weekday.fromRawValue(3)!!)))?.normal())
        assertEquals(
            "Every 2 weeks Sun, Thu 8:00 AM",
            MedicationPlanText.line(MedicationSchedule(times.take(1), weekdays = setOf(Weekday.fromRawValue(4)!!, Weekday.fromRawValue(0)!!), intervalWeeks = 2))?.normal(),
        )
        assertNull(MedicationPlanText.line(MedicationSchedule(emptyList<ScheduleEntry>())))
    }

    @Test
    fun `plans with different amounts stand on a line each`() {
        fun entry(hour: Int, dose: String? = null, units: Double? = null) =
            ScheduleEntry(cadence = Cadence.Daily, timesOfDay = listOf(TimeOfDay(hour, 0)), windowStart = TimeOfDay(hour, 0), dose = dose, unitsPerDose = units, resolvedUnitsPerDose = units)
        fun line(vararg entries: ScheduleEntry) =
            MedicationPlanText.line(Medication(id = "m", name = "Ramipril", dose = "10 mg", schedule = MedicationSchedule(entries = entries.toList())))?.normal()
        assertEquals("Daily 8:00 AM: 5 mg\nDaily 8:00 PM: 10 mg", line(entry(8, dose = "5 mg"), entry(20)))
        val unknown = checkNotNull(line(entry(8), entry(20, units = 2.0)))
        assertEquals(2, unknown.lines().size)
        assertTrue(unknown, unknown.endsWith(" 2"))
        assertEquals("the same amount is not repeated", 1, line(entry(8), entry(20, units = 1.0))?.lines()?.size)
        val asNeeded = entry(12, dose = "20 mg").copy(cadence = Cadence.AsNeeded)
        assertEquals("Daily 8:00 AM: 10 mg\n${localized("meds.quick.asneeded.header")}: 20 mg", line(entry(8), asNeeded))
    }

    @Test
    fun `when the reminders come, in words`() {
        val twice = medication(times = listOf(TimeOfDay(20, 0), TimeOfDay(8, 0)))
        val dose = ComplianceCurrentDose(
            targetAt = Instant.parse("2026-11-30T07:00:00Z"), state = "due", dueAt = Instant.parse("2026-11-30T06:00:00Z"),
            overdueSince = Instant.parse("2026-11-30T08:00:00Z"), missedAfter = Instant.parse("2026-11-30T12:00:00Z"),
        )
        fun text(medication: Medication, dose: ComplianceCurrentDose? = null) =
            MedicationReminderWords.summary(medication, dose)?.let { MedicationReminderWords.text(it, Locale.US, berlin).normal() }
        assertEquals("Reminders for the doses at 8:00 AM and 8:00 PM.", text(twice))
        assertEquals(
            "Reminders for the doses at 8:00 AM and 8:00 PM. Current dose 8:00 AM: due from 7:00 AM, overdue from 9:00 AM, missed from 1:00 PM.",
            text(twice, dose),
        )
        assertEquals("Reminders for the doses at 8:00 AM and 8:00 PM.", text(twice, dose.copy(missedAfter = null)))
        assertEquals("Reminder for the dose at 8:00 AM.", text(medication(times = listOf(TimeOfDay(8, 0)))))
        assertEquals("Reminders are off for this medication.", text(twice.copy(remindersActive = false)))
        assertEquals("Doses are recorded automatically, so no reminders are sent.", text(twice.copy(autoMarkTaken = true)))
        for (absent in listOf(twice.copy(asNeeded = true), twice.copy(trackIntake = false), twice.copy(active = false), medication())) assertNull(text(absent))
    }

    // MARK: History

    private fun row(status: String, intake: Boolean = true, kind: String = "slot", at: Instant = base.minusSeconds(3600), filled: Boolean? = null, pinned: Boolean? = null) =
        MedicationDoseHistoryRow(
            kind = kind, at = at, timeOfDay = "08:00", statusRaw = status, pinned = pinned,
            nearestSlot = filled?.let { MedicationDoseHistoryRow.NearestSlot(at, "08:00", it) },
            intake = if (intake) MedicationDoseHistoryRow.Intake(id = "i", scheduledFor = at, takenAt = at, skipped = status == "skipped", doseTaken = " 5 mg ") else null,
        )

    @Test
    fun `what the long press offers`() {
        fun offers(row: MedicationDoseHistoryRow) = LedgerHistoryRow.offers(row, base)
        assertEquals(LedgerHistoryRow.Offers(marksTaken = false, marksSkipped = true, pins = false, unpins = false, deletes = true), offers(row("taken_late")))
        assertEquals(LedgerHistoryRow.Offers(marksTaken = true, marksSkipped = false, pins = false, unpins = false, deletes = true), offers(row("skipped")))
        // A dose to come and one without a row have nothing to write to.
        assertEquals(LedgerHistoryRow.Offers(marksTaken = false, marksSkipped = false, pins = false, unpins = false, deletes = true), offers(row("upcoming", at = base.plusSeconds(60))))
        assertFalse(offers(row("missed", intake = false)).any)
        assertTrue(offers(row("ad_hoc", kind = "ad_hoc", filled = false)).pins)
        assertFalse(offers(row("ad_hoc", kind = "ad_hoc", filled = true)).pins)
        assertTrue(offers(row("taken_late", pinned = true)).unpins)
        val waiting = row("taken_on_time").copy(waits = true)
        assertEquals("nothing to correct on the server yet", LedgerHistoryRow.Offers(marksTaken = false, marksSkipped = false, pins = false, unpins = false, deletes = true), offers(waiting))
    }

    @Test
    fun `only a dose taken reports one, and only what was logged`() {
        assertEquals("5 mg", LedgerHistoryRow.shownDose(row("taken_on_time")))
        assertNull(LedgerHistoryRow.shownDose(row("skipped")))
        assertNull(LedgerHistoryRow.shownDose(row("a word of tomorrow")))
        val silent = row("taken_on_time").let { it.copy(intake = it.intake?.copy(doseTaken = null)) }
        assertNull("the plan of today says nothing about that day", LedgerHistoryRow.shownDose(silent))
        assertNull(LedgerHistoryRow.statusLine(row("a word of tomorrow")))
        assertEquals(MedicationDosePhase.missed.title, LedgerHistoryRow.statusLine(row("missed", intake = false))?.title)
    }

    @Test
    fun `an open entry reads as skipped a day after its time`() {
        fun event(hours: Long, skipped: Boolean = false) = PaginatedIntakeEvent(id = "e", skipped = skipped, scheduledFor = base.minusSeconds(hours * 3600))
        assertFalse(event(23).isEffectivelySkipped(base))
        assertTrue(event(25).isEffectivelySkipped(base))
        assertFalse(event(25, skipped = true).isEffectivelySkipped(base))
        assertEquals(
            listOf(
                IntakeHistorySection.HistoryLink.loadMore, IntakeHistorySection.HistoryLink.none, IntakeHistorySection.HistoryLink.showMore,
                IntakeHistorySection.HistoryLink.none, IntakeHistorySection.HistoryLink.loadMore, IntakeHistorySection.HistoryLink.showFewer,
            ),
            listOf(
                IntakeHistorySection.historyLink(filtersMissed = true, isExpanded = false, hasOlderLoadedRows = true, hasMore = true),
                IntakeHistorySection.historyLink(filtersMissed = true, isExpanded = false, hasOlderLoadedRows = true, hasMore = false),
                IntakeHistorySection.historyLink(filtersMissed = false, isExpanded = false, hasOlderLoadedRows = true, hasMore = false),
                IntakeHistorySection.historyLink(filtersMissed = false, isExpanded = false, hasOlderLoadedRows = false, hasMore = false),
                IntakeHistorySection.historyLink(filtersMissed = false, isExpanded = true, hasOlderLoadedRows = true, hasMore = true),
                IntakeHistorySection.historyLink(filtersMissed = false, isExpanded = true, hasOlderLoadedRows = true, hasMore = false),
            ),
        )
    }

    // MARK: Links

    @Test
    fun `a page not found is said only once the list has come`() {
        assertTrue(MedicationDeepLinkPlaceholder.isNotFound(isLoading = false, hasError = false, isCatalogEmpty = false, isResolvable = false))
        for (case in 0 until 4) {
            assertFalse(MedicationDeepLinkPlaceholder.isNotFound(case == 0, case == 1, case == 2, case == 3))
        }
    }

    @Test
    fun `a day keeps its date in every zone, a visit is a moment`() {
        val day = "2026-11-30T00:00:00.000Z"
        HLClock.hold(base, ZoneId.of("America/Los_Angeles"))
        assertEquals("Nov 30, 2026", RelatedRecordFormat.date(day, RelatedLink.Kind.medication))
        assertEquals("Nov 30, 2026", RelatedRecordFormat.date("2026-11-30", RelatedLink.Kind.vaccination))
        assertEquals("Nov 29, 2026", RelatedRecordFormat.date(day, RelatedLink.Kind.encounter))
        assertEquals("sometime", RelatedRecordFormat.date("sometime", RelatedLink.Kind.document))
        assertNull(RelatedRecordFormat.date("", RelatedLink.Kind.document))
    }

    @Test
    fun `a reminder parks its landing once and leaves the page that was open`() {
        val router = AppRouter()
        router.medsPath.add(MedicationDetailRoute("old"))
        router.openMedicationsList("m", base)
        assertEquals(AppRouter.TabIdentifier.meds, router.selectedTab)
        assertTrue(router.medsPath.isEmpty())
        val first = router.consumeMedicationLanding()
        assertEquals("m" to base, first?.let { it.medicationId to it.slot })
        assertNull(router.consumeMedicationLanding())
        router.openMedicationsList("m", null, isHiddenFromMedicationsList = { true })
        assertEquals(listOf<Any>(MedicationDetailRoute("m")), router.medsPath.toList())
        router.openMedicationsList(null, null)
        assertNull(router.pendingMedicationLanding)
    }

    @Test
    fun `every open dose of the slot is marked, in the order of the list`() {
        fun intake(medication: String, at: Instant, status: IntakeStatus = IntakeStatus.pending) = MedicationIntake("$medication-$at", medication, at, status = status)
        val evening = base.plusSeconds(12 * 3600)
        val intakes = listOf(intake("a", base), intake("b", base.plusSeconds(30)), intake("c", evening), intake("d", base, IntakeStatus.taken))
        val order = listOf("d", "c", "a", "b")
        assertEquals(listOf("a", "b"), MedicationReminderLanding.markedIDs("b", base, intakes, order, base.plusSeconds(60)))
        assertEquals(listOf("a", "b"), MedicationReminderLanding.markedIDs("a", null, intakes, order, base.plusSeconds(600)))
        assertEquals(listOf("a"), MedicationReminderLanding.markedIDs("a", base, emptyList(), listOf("a", "b"), base))
        assertTrue(MedicationReminderLanding.markedIDs("x", base, listOf(intake("x", base)), listOf("a"), base).isEmpty())
    }
}
