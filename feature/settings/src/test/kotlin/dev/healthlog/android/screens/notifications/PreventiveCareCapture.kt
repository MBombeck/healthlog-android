package dev.healthlog.android.screens.notifications

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.screens.settings.SettingsWorld
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Preventive care: the list with the next visit and the series, one check-up, its form, and one series. */
class PreventiveCareCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private fun page(
        name: String,
        answers: Map<String, String> = answered,
        silent: Set<String> = emptySet(),
        awaits: String = "vorsorge.card.openDetail.weight",
        moment: Instant = MOMENT,
        before: ComposeContentTestRule.(SettingsWorld) -> Unit = {},
    ): Pair<Set<String?>, SettingsWorld> {
        val world = SettingsWorld(SettingsWorld.account + answers, silent)
        ServerFeatureKeys.record(listOf(ServerFeatureKey.treatmentSeriesConditions.rawValue))
        val screen = capture(name, moment, before = {
            waitForTag(awaits)
            before(world)
        }) { world.Stack(SettingsRoute.checkups) }
        world.silent.clear()
        return screen.elements.map { it.id }.toSet() to world
    }

    private fun ComposeContentTestRule.waitForTag(tag: String) =
        waitUntil(30_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeContentTestRule.tap(tag: String) {
        onAllNodesWithTag(tag).onFirst().performScrollTo().performClick()
        waitForIdle()
    }

    /** The next visit stands above the cards and comes with an answer of its own. A tap at that moment hits what has moved under it. */
    private fun ComposeContentTestRule.openDetail(id: String) {
        waitForTag("visit.next")
        tap("vorsorge.card.openDetail.$id")
    }

    /** Stands in the bar, which does not scroll. */
    private fun ComposeContentTestRule.openForm() {
        onNodeWithTag("MeasurementRemindersScreen.create").performClick()
        waitForIdle()
    }

    @Test
    fun list() {
        val (seen, _) = page("checkups") { waitForTag("visit.next") }
        assertTrue("visit.next" in seen)
    }

    @Test
    fun listEnd() {
        val (seen, _) = page("checkups-end") {
            waitForTag("series.card.series-1")
            onNodeWithTag("series.card.series-2").performScrollTo()
        }
        assertTrue("series.card.series-1" in seen)
    }

    @Test
    fun empty() {
        val (seen, _) = page(
            "checkups-empty",
            answers = mapOf("GET /api/measurement-reminders" to "[]", "GET /api/treatment-series" to """{"series":[]}""", "GET /api/encounters" to """{"upcoming":[]}"""),
            awaits = "MeasurementRemindersScreen.empty.create",
        )
        assertTrue("no visit, no card", seen.none { it?.startsWith("visit.next") == true })
    }

    @Test
    fun loading() = page("checkups-loading", silent = answered.keys, awaits = "MeasurementRemindersScreen.create").discard()

    @Test
    fun refused() = page("checkups-refused", answers = emptyMap(), awaits = "MeasurementRemindersScreen.create").discard()

    @Test
    fun detailOfAMetric() = detail("weight")

    @Test
    fun detailOfAScreening() = detail("mood")

    @Test
    fun detailOfOnesOwn() = detail("teeth")

    @Test
    fun detailHistory() = page("checkups-detail-history") {
        openDetail("teeth")
        waitForTag("vorsorge.detail.history")
        settle()
        onNodeWithTag("vorsorge.detail.history").performScrollTo()
    }.discard()

    private fun detail(id: String) = page("checkups-detail-$id") {
        openDetail("$id")
        waitForTag("vorsorge.detail.skip")
    }.discard()

    @Test
    fun create() = page("checkups-create") { openForm() }.discard()

    @Test
    fun createAdvanced() = page("checkups-create-advanced") {
        openForm()
        onAllNodesWithText(localized("reminders.create.cadence.rrule")).onFirst().performScrollTo().performClick()
        waitForTag("MeasurementReminderCreateSheet.advanced")
        tap("MeasurementReminderCreateSheet.advanced")
        onNodeWithTag("MeasurementReminderCreateSheet.location").performScrollTo()
    }.discard()

    @Test
    fun `marked as done is one write to that check-up and no other`() {
        val (_, world) = page("checkups-done") {
            openDetail("teeth")
            waitForTag("vorsorge.detail.markDone")
            tap("vorsorge.detail.markDone")
        }
        val writes = world.asked.filter { it.method != "GET" && "measurement-reminders" in it.path }
        assertEquals(1, writes.size)
        assertTrue(writes.single().path.startsWith("/api/measurement-reminders/teeth/"))
    }

    /** Nine in the evening on the 29th in New York, the 30th already in Berlin where the phone is. */
    @Test
    fun `a check-up is postponed to the day of the profile`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        val inNewYork = SettingsWorld.account.filterValues { "Europe/Berlin" in it }.mapValues { it.value.replace("Europe/Berlin", "America/New_York") }
        check(inNewYork.size == 2)
        val before = ProfileTimeZoneBox.shared
        // Its own box: the container takes the shared one, and the other captures live in the zone that stands there.
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults())
        try {
            val (_, world) = page("checkups-postpone", answers = answered + inNewYork, moment = Instant.parse("2026-11-30T02:00:00Z")) { world ->
                world.container.profileTimeZoneBox.update(ZoneId.of("America/New_York"))
                openDetail("teeth")
                waitForTag("vorsorge.detail.snooze")
                tap("vorsorge.detail.snooze")
                tap("vorsorge.detail.snooze.confirm")
                waitUntil(30_000) { world.asked.any { it.path.endsWith("/teeth/snooze") } }
            }
            assertEquals("""{"until":"2026-11-30"}""", world.asked.single { it.path.endsWith("/teeth/snooze") }.body)
        } finally {
            ProfileTimeZoneBox.shared = before
        }
    }

    @Test
    fun series() {
        val (seen, _) = page("series-detail") {
            waitForTag("series.card.series-1")
            tap("series.card.series-1")
            waitForTag("series.detail.sessions")
            val shown = onAllNodesWithText("Migräne", substring = true, useUnmergedTree = true).fetchSemanticsNodes().flatMap { it.config[SemanticsProperties.Text] }.map { it.text }
            if (variant.name.startsWith("german")) assertEquals(listOf("Rückenschmerzen und Migräne"), shown) else assertTrue("$shown", shown.none { ", " in it })
        }
        assertTrue("series.detail.summary" in seen)
    }

    @Test
    fun seriesGone() = page("series-failed", answers = answered - "GET /api/treatment-series/series-1") {
        waitForTag("series.card.series-1")
        tap("series.card.series-1")
    }.discard()

    @Test
    fun seriesForm() = page("series-form") {
        waitForTag("series.add")
        tap("series.add")
        waitForTag("series.form.title")
    }.discard()

    private fun Any.discard() = Unit

    private companion object {
        const val CHECKED =
            """{"id":"teeth","label":"Zahnkontrolle","measurementType":null,"intervalDays":180,"origin":"VORSORGE","notifyHour":9,"nextDueAt":"2027-05-29T08:00:00Z","lastSatisfiedAt":"2026-11-30T08:00:00Z","enabled":true}"""
        val treatments = listOf(
            """{"id":"series-1","title":"Rücken","kind":"THERAPY","plannedSessions":6,"startsOn":"2026-11-02","validUntil":"2027-02-28","status":"ACTIVE",
            "sessions":{"done":2,"booked":1,"cancelled":1,"remaining":3},"nextSessionAt":"2026-12-02T09:30:00.000Z","prescriber":{"id":"a","name":"Dr. A"},"performer":{"id":"b","practice":"Praxis B"},
            "conditions":[{"id":"ep-1","label":"Rückenschmerzen","date":"2026-10-01","redacted":false},{"id":"ep-2","label":"Migräne","date":"2026-09-01","redacted":false}],"note":"Morgens",
            "visits":[{"id":"v1","kind":"THERAPY","occurredAt":"2026-11-09T09:30:00.000Z","status":"DONE","series":{"id":"series-1","title":"Rücken","sessionNumber":1,"plannedSessions":6}},{"id":"v2","kind":"THERAPY","occurredAt":"2026-11-16T09:30:00.000Z","status":"CANCELLED"},
            {"id":"v3","kind":"THERAPY","occurredAt":"2026-11-23T09:30:00.000Z","status":"DONE","series":{"id":"series-1","title":"Rücken","sessionNumber":2,"plannedSessions":6}},{"id":"v4","kind":"THERAPY","occurredAt":"2026-12-02T09:30:00.000Z","status":"PLANNED","series":{"id":"series-1","title":"Rücken","sessionNumber":3,"plannedSessions":6}}]}""",
            """{"id":"series-2","title":"Lymphdrainage","kind":"THERAPY","plannedSessions":null,"startsOn":"2026-05-04","endedOn":"2026-09-01","status":"COMPLETED","sessions":{"done":12,"booked":0,"cancelled":0,"remaining":null}}""",
        )
        val answered = mapOf(
            "GET /api/measurement-reminders" to """[
                {"id":"weight","label":"Weight","measurementType":"WEIGHT","intervalDays":7,"origin":"VORSORGE","notifyHour":8,"nextDueAt":"2026-12-02T07:00:00Z","lastSatisfiedAt":"2026-11-25T07:00:00Z","enabled":true},
                {"id":"teeth","label":"Zahnkontrolle","measurementType":null,"intervalDays":180,"origin":"VORSORGE","notifyHour":9,"location":"Praxis A","nextDueAt":"2026-11-20T08:00:00Z","lastSatisfiedAt":"2026-05-20T08:00:00Z","lastSkippedAt":"2026-05-01T08:00:00Z","skipCount":2,"enabled":true},
                {"id":"mood","label":"PHQ-9","measurementType":"PHQ9_SCORE","rrule":"FREQ=MONTHLY","origin":"COACH","notifyHour":18,"nextDueAt":"2026-12-10T17:00:00Z","snoozedUntil":"2026-12-10T17:00:00Z","enabled":false}
            ]""",
            "GET /api/measurement-reminders/teeth/history" to """{"events":[
                {"id":"e1","kind":"SATISFIED","occurredAt":"2026-05-20T08:00:00.000Z","onTime":true,"source":"manual","createdAt":"2026-05-20T08:00:00.000Z"},
                {"id":"e2","kind":"SKIPPED","occurredAt":"2026-05-01T08:00:00.000Z","onTime":false,"source":"skip","createdAt":"2026-05-01T08:00:00.000Z"}],"meta":{"total":2,"limit":50,"offset":0}}""",
            "GET /api/measurement-reminders/weight/history" to """{"events":[],"meta":{"total":0,"limit":50,"offset":0}}""",
            "GET /api/treatment-series" to treatments.joinToString(",", """{"series":[""", "]}"),
            "GET /api/treatment-series/series-1" to treatments.first(),
            "GET /api/encounters" to """{"upcoming":[{"id":"v9","kind":"CHECKUP","occurredAt":"2026-12-08T09:30:00.000Z","status":"PLANNED","practitioner":{"name":"Dr. A","specialty":"Innere Medizin","practice":"Praxis A"},
                "preparation":{"from":"2026-08-01","to":"2026-12-08","basis":"practitioner","capped":false,"since":{"kind":"CHECKUP","occurredAt":"2026-08-01T08:00:00.000Z","practitionerName":"Dr. A"}}}]}""",
            "GET /api/day/notable" to """{"from":"2026-08-01","to":"2026-11-30","anchor":"nextVisit","observations":[{"date":"2026-11-12","kind":"extremeHigh","type":"BLOOD_PRESSURE_SYS","params":{"since":"2026-08-14","value":152}}],
                "changes":[{"id":"m1","date":"2026-11-02","kind":"doseChange","section":"medications","title":"Lisinopril","count":1}]}""",
            "POST /api/measurement-reminders/teeth/satisfy" to CHECKED,
            "POST /api/measurement-reminders/teeth/snooze" to """{"reminder":$CHECKED}""",
            "POST /api/measurement-reminders/teeth/complete" to """{"completed":true,"reminder":$CHECKED}""",
        )
    }
}
