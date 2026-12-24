package dev.healthlog.android.screens.lifecircumstances

import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.models.lifecircumstances.LifeFactKind
import dev.healthlog.android.models.lifecircumstances.LifeFactWireValue
import dev.healthlog.android.models.lifecircumstances.LifeFactWrite
import dev.healthlog.android.models.lifecircumstances.LifeFreeWeekdays
import dev.healthlog.android.models.lifecircumstances.LifeHealthGoal
import dev.healthlog.android.models.lifecircumstances.LifeHealthGoals
import dev.healthlog.android.models.lifecircumstances.LifeSection
import dev.healthlog.android.models.lifecircumstances.LifeSectionDraft
import dev.healthlog.android.models.lifecircumstances.LifeTobaccoDetail
import dev.healthlog.android.models.lifecircumstances.LifeTobaccoProduct
import dev.healthlog.android.models.lifecircumstances.LifeWeekday
import dev.healthlog.android.models.lifecircumstances.LifeYearMonth
import dev.healthlog.android.screens.LifeCircumstancesFixtures
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `LifeSectionDraftTests.swift`: a save is exactly the writes it needs. */
class LifeSectionDraftTests {
    private fun section(key: String, ai: String, vararg facts: String): LifeSection =
        LifeCircumstancesFixtures.decode(LifeCircumstancesFixtures.payload(listOf(LifeCircumstancesFixtures.section(key, ai, facts.toList())))).sections.single()

    private fun json(value: LifeFactWireValue): JsonObject = hlJson.encodeToJsonElement(LifeFactWireValue.serializer(), value).jsonObject

    private fun former() = LifeCircumstancesFixtures.fact("s1", "SMOKING_STATUS", "\"FORMER\"")
    private fun detail() = LifeCircumstancesFixtures.fact("t1", "TOBACCO_DETAIL", LifeCircumstancesFixtures.tobaccoValue)

    @Test
    fun `first answers are one request each`() {
        val empty = section("tobacco", "SMOKING_STATUS")
        val untouched = LifeSectionDraft(empty)
        assertTrue(untouched.writes(against = empty, validFrom = null).isEmpty())
        val draft = untouched.copy(smokingStatus = AnamnesisFactValue.former, tobacco = LifeTobaccoDetail(quitMonth = LifeYearMonth(2019, 3)))
        val writes = draft.writes(against = empty, validFrom = "2026-10-01")
        assertEquals(LifeFactWrite.Create(LifeFactKind.smokingStatus, LifeFactWireValue.Text("FORMER"), "2026-10-01"), writes.first())
        val second = writes[1] as LifeFactWrite.Create
        assertEquals(2, writes.size)
        assertEquals(LifeFactKind.tobaccoDetail, second.kind)
        val body = json(second.value)
        assertEquals(1, body.getValue("schema").jsonPrimitive.int)
        assertEquals("2019-03", body.text("quitMonth"))
        assertEquals("every key is sent", setOf("schema", "products", "cigarettesPerDay", "startYear", "quitMonth", "secondhandSmoke"), body.keys)
        assertEquals(JsonNull, body["cigarettesPerDay"])
        assertEquals(JsonNull, body["secondhandSmoke"])
    }

    @Test
    fun `a changed answer corrects its revision, an unchanged one sends nothing`() {
        val current = section("tobacco", "SMOKING_STATUS", former(), detail())
        val draft = LifeSectionDraft(current)
        assertFalse(draft.hasChanges(against = current))
        val changed = draft.copy(tobacco = draft.tobacco.copy(quitMonth = LifeYearMonth(2020, 11)))
        val write = changed.writes(against = current, validFrom = null).single() as LifeFactWrite.Correct
        assertEquals("t1" to LifeFactKind.tobaccoDetail, write.revisionID to write.kind)
        assertNull(write.validFrom)
        assertEquals("2020-11", json(write.value).text("quitMonth"))
    }

    @Test
    fun `no answer deletes the revision`() {
        val current = section("goals", "GOALS", LifeCircumstancesFixtures.fact("g1", "HEALTH_GOALS", LifeCircumstancesFixtures.goalsValue))
        val draft = LifeSectionDraft(current).copy(goals = LifeHealthGoals.empty)
        assertEquals(listOf(LifeFactWrite.Remove("g1")), draft.writes(against = current, validFrom = null))
    }

    @Test
    fun `a question is only asked, and its answer only kept, where it applies`() {
        val draft = LifeSectionDraft(section("tobacco", "SMOKING_STATUS", former(), detail()))
        assertTrue(draft.asksQuitMonth && draft.asksCigarettesPerDay)
        val smokes = draft.copy(smokingStatus = AnamnesisFactValue.current)
        assertFalse(smokes.asksQuitMonth)
        assertNull(smokes.normalized.tobacco.quitMonth)
        assertEquals(10, smokes.normalized.tobacco.cigarettesPerDay)
        val vapes = smokes.copy(tobacco = smokes.tobacco.copy(products = listOf(LifeTobaccoProduct.eCigarette)))
        assertFalse(vapes.asksCigarettesPerDay)
        assertNull(vapes.normalized.tobacco.cigarettesPerDay)
        val never = vapes.copy(smokingStatus = AnamnesisFactValue.never, tobacco = vapes.tobacco.copy(secondhandSmoke = true))
        assertEquals("smoke of others is asked of everyone", LifeTobaccoDetail(secondhandSmoke = true), never.normalized.tobacco)
        val open = never.copy(smokingStatus = null)
        assertTrue(open.asksTobaccoDetails && !open.asksQuitMonth)
    }

    @Test
    fun `night work only with shift work`() {
        val current = section(
            "work", "WORK", LifeCircumstancesFixtures.fact("s1", "SHIFT_SCHEDULE", "\"ROTATING\""),
            LifeCircumstancesFixtures.fact("w1", "WORK_CONTEXT", LifeCircumstancesFixtures.workValue),
        )
        val draft = LifeSectionDraft(current)
        assertTrue(draft.asksNightWork)
        val writes = draft.copy(shiftSchedule = AnamnesisFactValue.declaredNone).writes(against = current, validFrom = null)
        assertEquals(2, writes.size)
        val last = writes.last() as LifeFactWrite.Correct
        assertEquals(LifeFactKind.workContext, last.kind)
        assertEquals(JsonNull, json(last.value)["nightWork"])
    }

    @Test
    fun `an answer this version cannot read is never written over`() {
        val current = section("goals", "GOALS", LifeCircumstancesFixtures.fact("g1", "HEALTH_GOALS", """{"schema":2,"goals":[]}"""))
        val draft = LifeSectionDraft(current)
        assertTrue(draft.writes(against = current, validFrom = null).isEmpty())
        assertTrue(draft.copy(goals = LifeHealthGoals(listOf(LifeHealthGoal.sleep))).writes(against = current, validFrom = null).isEmpty())
    }

    @Test
    fun `an answer nobody can read is only replaced on purpose`() {
        val current = section("goals", "GOALS", LifeCircumstancesFixtures.fact("g1", "HEALTH_GOALS", "null", unreadable = true))
        val draft = LifeSectionDraft(current)
        assertTrue(draft.writes(against = current, validFrom = null).isEmpty())
        val write = draft.copy(goals = LifeHealthGoals(listOf(LifeHealthGoal.fitness))).writes(against = current, validFrom = null).single()
        assertEquals("g1", (write as LifeFactWrite.Correct).revisionID)
    }

    @Test
    fun `free days are a set, whatever their order`() {
        val current = section("work", "WORK", LifeCircumstancesFixtures.fact("f1", "FREE_WEEKDAYS", LifeCircumstancesFixtures.freeValue))
        val draft = LifeSectionDraft(current)
        assertFalse("the order of the server is the same answer", draft.hasChanges(against = current))
        assertFalse(draft.copy(freeWeekdays = LifeFreeWeekdays(listOf(LifeWeekday.saturday, LifeWeekday.sunday))).hasChanges(against = current))
        val more = draft.copy(freeWeekdays = LifeFreeWeekdays(listOf(LifeWeekday.friday, LifeWeekday.saturday, LifeWeekday.sunday)))
        assertEquals(1, more.writes(against = current, validFrom = null).size)
    }

    @Test
    fun `an answer from the older page is where the section begins`() {
        val current = section("tobacco", "SMOKING_STATUS", LifeCircumstancesFixtures.fact("old", "SMOKING_STATUS", "\"CURRENT\""))
        val draft = LifeSectionDraft(current)
        assertEquals(AnamnesisFactValue.current, draft.smokingStatus)
        assertEquals(LifeTobaccoDetail.empty, draft.tobacco)
        val more = draft.copy(tobacco = draft.tobacco.copy(products = listOf(LifeTobaccoProduct.cigarettes), cigarettesPerDay = 5))
        val write = more.writes(against = current, validFrom = null).single()
        assertEquals("the old answer stays untouched", LifeFactKind.tobaccoDetail, (write as LifeFactWrite.Create).kind)
    }
}
