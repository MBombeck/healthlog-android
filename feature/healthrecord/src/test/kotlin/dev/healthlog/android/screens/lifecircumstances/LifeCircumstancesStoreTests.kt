package dev.healthlog.android.screens.lifecircumstances

import dev.healthlog.android.models.AnamnesisFactFailure
import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.models.ModuleAccessState
import dev.healthlog.android.models.lifecircumstances.LifeFactKind
import dev.healthlog.android.models.lifecircumstances.LifeFactValue
import dev.healthlog.android.models.lifecircumstances.LifeFreeWeekdays
import dev.healthlog.android.models.lifecircumstances.LifeHealthGoal
import dev.healthlog.android.models.lifecircumstances.LifeHealthGoals
import dev.healthlog.android.models.lifecircumstances.LifeLatestCaffeine
import dev.healthlog.android.models.lifecircumstances.LifeSectionDraft
import dev.healthlog.android.models.lifecircumstances.LifeSectionKey
import dev.healthlog.android.models.lifecircumstances.LifeTobaccoProduct
import dev.healthlog.android.models.lifecircumstances.LifeWeekday
import dev.healthlog.android.models.lifecircumstances.LifeWorkContext
import dev.healthlog.android.models.lifecircumstances.LifeYearMonth
import dev.healthlog.android.repositories.LifeCircumstancesRepository
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.LifeCircumstancesFixtures
import dev.healthlog.android.stores.LifeCircumstancesStore
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `LifeCircumstancesStoreTests.swift`, against a server whose reads follow its writes. */
class LifeCircumstancesStoreTests : HealthRecordTest() {
    private val page = "GET /api/anamnesis/life-circumstances"
    private val switches = "/api/anamnesis/life-circumstances/ai-sections"
    private val sections = LifeSectionKey.entries - LifeSectionKey.alcohol
    private var world: HealthRecordWorld? = null

    @After
    fun close() {
        world?.close()
    }

    private fun onServer(body: suspend (LifeServerStub, () -> LifeCircumstancesStore) -> Unit) {
        val world = HealthRecordWorld().also { this.world = it }
        val server = LifeServerStub(world)
        onMain { body(server) { LifeCircumstancesStore(LifeCircumstancesRepository(world.container.api)) } }
    }

    private fun LifeCircumstancesStore.edit(key: LifeSectionKey, change: (LifeSectionDraft) -> LifeSectionDraft) {
        drafts[key] = change(checkNotNull(draft(key)))
    }

    /** What was written. The page also reads the facts. */
    private fun writes(server: LifeServerStub) = server.requests.filter { it.path.startsWith("/api/anamnesis/facts") && it.method != "GET" }

    @Test
    fun `a former smoker with a month of quitting is saved and comes back`() = onServer { server, store ->
        val first = store()
        first.load()
        assertEquals(LifeCircumstancesStore.Phase.Loaded, first.phase)
        first.edit(LifeSectionKey.tobacco) {
            it.copy(
                smokingStatus = AnamnesisFactValue.former,
                tobacco = it.tobacco.copy(products = listOf(LifeTobaccoProduct.cigarettes), cigarettesPerDay = 15, startYear = 1995, quitMonth = LifeYearMonth(2019, 3)),
            )
        }
        assertTrue(first.draft(LifeSectionKey.tobacco)?.asksQuitMonth == true)
        assertTrue(first.hasChanges(LifeSectionKey.tobacco))
        assertTrue(first.save(LifeSectionKey.tobacco))
        val posted = writes(server)
        assertEquals(listOf("POST", "POST"), posted.map { it.method })
        assertEquals("SMOKING_STATUS" to "FORMER", posted.first().body.text("kind") to posted.first().body.text("value"))
        assertEquals("TOBACCO_DETAIL", posted.last().body.text("kind"))
        val detail = posted.last().body.getValue("value").jsonObject
        assertEquals("2019-03", detail.text("quitMonth"))
        assertEquals(1995, detail.getValue("startYear").jsonPrimitive.int)

        val reopened = store()
        reopened.load()
        val tobacco = checkNotNull(reopened.payload?.section(LifeSectionKey.tobacco))
        assertEquals(LifeFactValue.SmokingStatus(AnamnesisFactValue.former), tobacco.fact(LifeFactKind.smokingStatus)?.value)
        val saved = (tobacco.fact(LifeFactKind.tobaccoDetail)?.value as LifeFactValue.Tobacco).value
        assertEquals(LifeYearMonth(2019, 3) to 15, saved.quitMonth to saved.cigarettesPerDay)
        assertFalse(reopened.hasChanges(LifeSectionKey.tobacco))
    }

    @Test
    fun `another month corrects the revision, from the chosen day on`() = onServer { server, store ->
        server.seed("SMOKING_STATUS", "\"FORMER\"", "s1")
        server.seed("TOBACCO_DETAIL", LifeCircumstancesFixtures.tobaccoValue, "t1")
        val first = store()
        first.load()
        first.edit(LifeSectionKey.tobacco) { it.copy(tobacco = it.tobacco.copy(quitMonth = LifeYearMonth(2021, 7))) }
        assertTrue(first.save(LifeSectionKey.tobacco, validFrom = Instant.parse("2026-10-02T07:00:00Z")))
        val patch = writes(server).single()
        assertEquals("PATCH /api/anamnesis/facts/t1", "${patch.method} ${patch.path}")
        assertEquals("2026-10-02", patch.body.text("validFrom"))
        assertEquals("2021-07", patch.body.getValue("value").jsonObject.text("quitMonth"))
    }

    @Test
    fun `every kind is written, corrected and deleted`() = onServer { server, store ->
        val first = store()
        first.load()
        first.edit(LifeSectionKey.tobacco) { it.copy(smokingStatus = AnamnesisFactValue.current, tobacco = it.tobacco.copy(secondhandSmoke = true)) }
        first.edit(LifeSectionKey.activity) { it.copy(activity = it.activity.copy(moderateDaysPerWeek = 4, sittingHoursWorkday = 6.5)) }
        first.edit(LifeSectionKey.work) {
            it.copy(shiftSchedule = AnamnesisFactValue.fixedShift, work = it.work.copy(nightWork = true), freeWeekdays = LifeFreeWeekdays(listOf(LifeWeekday.sunday)))
        }
        first.edit(LifeSectionKey.habits) { it.copy(habits = it.habits.copy(latestCaffeine = LifeLatestCaffeine.after18)) }
        first.edit(LifeSectionKey.goals) { it.copy(goals = LifeHealthGoals(listOf(LifeHealthGoal.weight, LifeHealthGoal.sleep))) }
        for (key in sections) assertTrue("first save of $key", first.save(key))
        for (kind in LifeFactKind.entries) assertTrue("$kind", first.payload?.sections.orEmpty().any { it.fact(kind) != null })
        assertEquals(LifeFactValue.Work(LifeWorkContext(nightWork = true)), first.payload?.section(LifeSectionKey.work)?.fact(LifeFactKind.workContext)?.value)

        first.edit(LifeSectionKey.tobacco) { it.copy(smokingStatus = AnamnesisFactValue.former) }
        first.edit(LifeSectionKey.activity) { it.copy(activity = it.activity.copy(moderateDaysPerWeek = 5)) }
        first.edit(LifeSectionKey.work) { it.copy(freeWeekdays = LifeFreeWeekdays(listOf(LifeWeekday.saturday, LifeWeekday.sunday))) }
        first.edit(LifeSectionKey.habits) { it.copy(habits = it.habits.copy(latestCaffeine = LifeLatestCaffeine.before12)) }
        first.edit(LifeSectionKey.goals) { it.copy(goals = LifeHealthGoals(listOf(LifeHealthGoal.fitness))) }
        for (key in sections) assertTrue("correction of $key", first.save(key))
        assertEquals(LifeFactValue.SmokingStatus(AnamnesisFactValue.former), first.payload?.section(LifeSectionKey.tobacco)?.fact(LifeFactKind.smokingStatus)?.value)
        assertTrue(writes(server).any { it.method == "PATCH" })

        for (key in sections) {
            first.drafts[key] = LifeSectionDraft(key = key)
            assertTrue("clearing $key", first.save(key))
        }
        assertTrue(first.payload?.sections.orEmpty().all { it.facts.isEmpty() })
        assertTrue(writes(server).any { it.method == "DELETE" })
    }

    @Test
    fun `a refused write keeps what was typed and names the reason`() = onServer { server, store ->
        val first = store()
        first.load()
        server.override("POST /api/anamnesis/facts", 422, """{"data":null,"error":"bad","meta":{"errorCode":"anamnesis.fact.invalidValue"}}""")
        first.edit(LifeSectionKey.goals) { it.copy(goals = LifeHealthGoals(listOf(LifeHealthGoal.sleep))) }
        assertFalse(first.save(LifeSectionKey.goals))
        assertEquals(AnamnesisFactFailure.InvalidValue.userFacingDescription, first.sectionErrors[LifeSectionKey.goals])
        assertEquals(listOf(LifeHealthGoal.sleep), first.drafts[LifeSectionKey.goals]?.goals?.goals)
        assertTrue(first.hasChanges(LifeSectionKey.goals))
    }

    @Test
    fun `the switch for the assistant goes with the token and follows the server`() = onServer { server, store ->
        val first = store()
        first.load()
        first.setAI("HABITS", included = false)
        val patch = server.requests.last { it.path == switches }
        assertEquals("PATCH", patch.method)
        assertEquals("""{"HABITS":false}""", patch.body.getValue("sections").toString())
        assertEquals("2026-11-01T08:00:00.000Z", patch.body.text("baseUpdatedAt"))
        assertEquals(false, first.payload?.section(LifeSectionKey.habits)?.aiIncluded)
        first.setAI("SHIFT_SCHEDULE", included = true)
        assertEquals(true, first.payload?.shiftScheduleAIIncluded)
        assertNotNull("the token travels on every switch", server.requests.last { it.path == switches }.body.text("baseUpdatedAt"))
    }

    @Test
    fun `without a token the switch goes without one, never as null`() = onServer { server, store ->
        server.aboutMeToken = null
        val first = store()
        first.load()
        first.setAI("GOALS", included = false)
        assertFalse("baseUpdatedAt" in server.requests.last { it.path == switches }.body)
    }

    @Test
    fun `a conflict reads the page again and says so, without a second try`() = onServer { server, store ->
        val first = store()
        first.load()
        server.override("PATCH $switches", 409, """{"data":null,"error":"Self-context changed since it was loaded","meta":{"errorCode":"about_me_conflict"}}""")
        fun reads() = server.requests.count { "${it.method} ${it.path}" == page }
        val before = reads()
        first.setAI("WORK", included = false)
        assertEquals(localized("life.ai.conflict"), first.notice)
        assertEquals("not tried again", 1, server.requests.count { it.path == switches })
        assertEquals("read again", before + 1, reads())
        assertEquals(true, first.payload?.section(LifeSectionKey.work)?.aiIncluded)
    }

    @Test
    fun `still true confirms the section`() = onServer { server, store ->
        val first = store()
        first.load()
        first.confirm(LifeSectionKey.activity)
        val post = server.requests.last { it.path.endsWith("/confirm") }
        assertEquals("POST", post.method)
        assertEquals("activity", post.body.text("section"))
        assertNull(first.notice)
    }

    @Test
    fun `a module that is off is no error`() = onServer { server, store ->
        server.override(page, 403, """{"data":null,"error":"Module disabled","meta":{"errorCode":"module.disabled","module":"profile"}}""")
        val first = store()
        first.load()
        assertEquals(LifeCircumstancesStore.Phase.Disabled(null), first.phase)
        assertNull(first.payload)
    }

    @Test
    fun `a record somebody may not see says why`() = onServer { server, store ->
        server.override(page, 403, """{"data":null,"error":"Forbidden"}""")
        val first = store()
        first.load()
        assertEquals(LifeCircumstancesStore.Phase.Disabled(ModuleAccessState.notGranted.offReason), first.phase)
    }

    @Test
    fun `a first read that fails offers another, a later one keeps the answers and marks them old`() = onServer { server, store ->
        val refusal = """{"data":null,"error":"boom"}"""
        server.override(page, 422, refusal)
        val first = store()
        first.load()
        assertTrue("${first.phase}", first.phase is LifeCircumstancesStore.Phase.Failed)
        server.clearOverride(page)
        server.seed("HEALTH_GOALS", LifeCircumstancesFixtures.goalsValue, "g1")
        first.load()
        assertEquals(LifeCircumstancesStore.Phase.Loaded, first.phase)
        assertFalse(first.isStale)
        server.override(page, 422, refusal)
        first.load()
        assertEquals(LifeCircumstancesStore.Phase.Loaded, first.phase)
        assertTrue(first.isStale)
        assertNotNull("the last answers stay", first.payload?.section(LifeSectionKey.goals)?.fact(LifeFactKind.healthGoals))
    }
}
