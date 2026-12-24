package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.models.SetupState.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rows of the card "Finish setting up". What the card stores and how it is hidden stands in `SetupStoreTest`. A text is its key here. */
class SetupCardTests {
    /** The tasks of `SetupFixtures.meOnUnits`, whose decoding `SetupStateTest` holds. */
    private val rows = SetupTaskPresentation.rows(
        listOf(
            SetupState.TaskRow("resume", TaskStatus.todo),
            SetupState.TaskRow("medication", TaskStatus.done),
            SetupState.TaskRow("second-factor", TaskStatus.warning, deadline = Instant.parse("2026-12-01T00:00:00Z")),
            SetupState.TaskRow("about-you", TaskStatus.todo),
            SetupState.TaskRow("reading", TaskStatus.todo),
            SetupState.TaskRow("source", TaskStatus.todo),
            SetupState.TaskRow("second-channel", TaskStatus.todo),
            SetupState.TaskRow("coach", TaskStatus.declined, value = "off"),
        ),
        resumesNatively = true,
    ) { "1.12.2026" }
    private val byID = rows.associateBy { it.id }

    private fun row(id: String, status: TaskStatus, value: String? = null) =
        SetupTaskPresentation.row(SetupState.TaskRow(id = id, status = status, value = value), resumesNatively = true)

    @Test
    fun `every task of the server is a row, in its order`() {
        assertEquals(listOf("resume", "medication", "second-factor", "about-you", "reading", "source", "second-channel", "coach"), rows.map { it.id })
    }

    @Test
    fun `done, declined, open and warning read differently`() {
        fun check(id: String, tone: SetupTaskPresentation.Tone, value: String? = null) {
            assertEquals(id, tone, byID.getValue(id).tone)
            if (value != null) assertEquals(id, value, byID.getValue(id).value)
        }
        check("medication", SetupTaskPresentation.Tone.settled, "setup.value.done")
        check("coach", SetupTaskPresentation.Tone.settled, "setup.value.off")
        check("reading", SetupTaskPresentation.Tone.open, "setup.value.notSetUp")
        check("second-factor", SetupTaskPresentation.Tone.warning)
        assertEquals("setup.task.requiredHere", byID.getValue("second-factor").detail)
        check("resume", SetupTaskPresentation.Tone.due, "setup.value.continue")
        assertEquals(2, SetupCard.doneCount(rows))
    }

    @Test
    fun `the Coach without a provider is the task to add a key, and a word counts only on its own row`() {
        val addKey = checkNotNull(row("coach", TaskStatus.todo, "add-key"))
        assertEquals(SetupTaskPresentation.Tone.open, addKey.tone)
        assertEquals("setup.value.addKey", addKey.value)
        assertEquals(SetupTaskRoute.Assistant, addKey.route)
        fun value(id: String, status: TaskStatus, word: String? = null) = row(id, status, word)?.value
        assertEquals("setup.value.on", value("coach", TaskStatus.done, "on"))
        assertEquals("setup.value.notSetUp", value("coach", TaskStatus.todo))
        assertEquals("setup.value.passkey", value("second-factor", TaskStatus.done, "passkey"))
        assertEquals("setup.value.authenticator", value("second-factor", TaskStatus.done, "authenticator"))
        for ((id, word) in listOf("coach" to "central-account", "coach" to "passkey", "second-factor" to "on", "medication" to "on")) {
            assertEquals("$id $word", "setup.value.done", value(id, TaskStatus.done, word))
        }
        assertEquals("setup.value.notSetUp", value("reading", TaskStatus.todo, "add-key"))
    }

    @Test
    fun `a deadline further out is to do and not a warning, and a count reads as a count`() {
        val later = SetupState.TaskRow("second-factor", TaskStatus.todo, deadline = Instant.ofEpochSecond(1_800_000_000))
        assertEquals(SetupTaskPresentation.Tone.due, SetupTaskPresentation.tone(later))
        val group = SetupState.TaskRow("source", TaskStatus.todo, count = SetupState.TaskRow.Count(done = 1, total = 3))
        val counted = SetupTaskPresentation.value(group) { "" }
        assertFalse(counted, counted == "setup.value.notSetUp")
    }

    @Test
    fun `a deadline is its day in the zone of the profile, not in the one of the phone`() {
        // Half past eleven at night in Berlin is the next day in Tokyo and the same in New York.
        val instant = Instant.parse("2026-12-01T22:30:00Z")
        val phone = ZoneId.of("America/New_York")
        fun day(zone: String) = SetupTaskPresentation.profileDay(of = instant, timeZone = ZoneId.of(zone), device = phone).atZone(phone).toLocalDate()
        assertEquals(LocalDate.of(2026, 12, 1), day("Europe/Berlin"))
        assertEquals(LocalDate.of(2026, 12, 2), day("Asia/Tokyo"))
        assertEquals(LocalDate.of(2026, 12, 1), day("America/Los_Angeles"))
    }

    @Test
    fun `the day the server sent is shown, whatever the moment and the phone say`() {
        val phone = ZoneId.of("Pacific/Auckland")
        val task = SetupState.TaskRow(
            "second-factor", TaskStatus.warning, deadline = Instant.parse("2026-12-01T22:30:00Z"), deadlineDate = "2026-12-01", deadlineTimeZone = "Europe/Berlin",
        )
        assertEquals(LocalDate.of(2026, 12, 1), SetupTaskPresentation.deadlineDay(task, device = phone)?.atZone(phone)?.toLocalDate())
        // The day alone, without the moment: still a deadline.
        val dayOnly = SetupState.TaskRow("second-factor", TaskStatus.todo, deadlineDate = "2026-12-24")
        assertEquals(SetupTaskPresentation.Tone.due, SetupTaskPresentation.tone(dayOnly))
        assertEquals("setup.task.requiredHere", SetupTaskPresentation.detail(dayOnly))
        // Not a day: never a guess.
        for (wrong in listOf("2026-13-40", "soon")) assertNull(wrong, SetupTaskPresentation.calendarDay(wrong))
    }

    @Test
    fun `every task leads to where it is done`() {
        val routes = mapOf(
            "resume" to SetupTaskRoute.ResumeFlow, "medication" to SetupTaskRoute.Medications, "second-factor" to SetupTaskRoute.Security,
            "about-you" to SetupTaskRoute.AboutMe, "reading" to SetupTaskRoute.Capture, "source" to SetupTaskRoute.Integrations,
            "second-channel" to SetupTaskRoute.Notifications, "coach" to SetupTaskRoute.Assistant, "managed-profile" to SetupTaskRoute.Web("/settings/access"),
        )
        for ((id, route) in routes) {
            assertEquals(id, route, SetupTaskRoute.resolve(taskID = id, resumesNatively = true))
            assertEquals(id, route, row(id, TaskStatus.todo)?.route)
        }
        // It stands on a page this app does not have: the setup in the browser.
        assertEquals(SetupTaskRoute.Web("/onboarding"), SetupTaskRoute.resolve(taskID = "resume", resumesNatively = false))
    }

    @Test
    fun `a task or a status this build does not know is no row`() {
        assertNull(row("new-task", TaskStatus.todo))
        assertNull(row("reading", TaskStatus.unknown))
        assertNull(SetupTaskRoute.resolve(taskID = "new-task", resumesNatively = true))
    }

    @Test
    fun `settled rows fold away, and a waiting row and a warning are a status word`() {
        assertEquals(listOf("resume", "second-factor", "about-you", "reading", "source", "second-channel"), SetupCard.visibleRows(rows, showsDone = false).map { it.id })
        assertEquals(8, SetupCard.visibleRows(rows, showsDone = true).size)
        val warning = byID.getValue("second-factor")
        assertEquals(HLRowStatus(warning.value, icon = "exclamationmark.triangle.fill", tone = HLBadge.Tone.warning), SetupCard.status(warning))
        assertEquals(HLRowStatus("setup.value.notSetUp"), SetupCard.status(byID.getValue("reading")))
        assertNull(SetupCard.status(byID.getValue("medication")))
        assertFalse(SetupCard.showsValueAsText(SetupTaskPresentation.Tone.warning))
        assertTrue(SetupCard.showsValueAsText(SetupTaskPresentation.Tone.settled) && SetupCard.showsValueAsText(SetupTaskPresentation.Tone.due))
    }

    @Test
    fun `continue setting up opens the app's own page only where there is one`() {
        fun person(current: String, vararg segments: Pair<String, List<String>>) = SetupState.Person(
            status = SetupState.FlowStatus.pending,
            currentStep = current,
            segments = segments.map { (id, screens) -> SetupState.Segment(id, screens.map { SetupState.Screen(it, SetupState.ScreenStatus.pending) }) },
        )
        val you = "you" to listOf("who", "areas", "units")
        assertTrue(SetupCardHost.resumesNatively(person("units", you), includesHealthKit = true))
        assertTrue(SetupCardHost.resumesNatively(person("profile", you, "profile" to listOf("profile")), includesHealthKit = true))
        assertFalse(SetupCardHost.resumesNatively(person("consent-2027", "legal" to listOf("consent-2027")), includesHealthKit = true))
    }
}
