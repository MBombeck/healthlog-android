package dev.healthlog.android.screens.lifecircumstances

import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.models.ServerFeatures
import dev.healthlog.android.models.lifecircumstances.LifeActivityHabit
import dev.healthlog.android.models.lifecircumstances.LifeDerived
import dev.healthlog.android.models.lifecircumstances.LifeDietSpecific
import dev.healthlog.android.models.lifecircumstances.LifeFactKind
import dev.healthlog.android.models.lifecircumstances.LifeFactValue
import dev.healthlog.android.models.lifecircumstances.LifeFreeWeekdays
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
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.LifeCircumstancesFixtures
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `LifeCircumstancesDecodingTests.swift`: what is unknown is skipped, and what is half read stays away from the form. */
class LifeCircumstancesDecodingTests : HealthRecordTest() {
    @Test
    fun `every kind is read, an unknown kind and an unknown section are skipped`() {
        val payload = LifeCircumstancesFixtures.decode(LifeCircumstancesFixtures.full())
        fun value(section: LifeSectionKey, kind: LifeFactKind) = payload.section(section)?.fact(kind)?.value
        assertEquals(LifeSectionKey.entries.toList(), payload.sections.map { it.key })
        assertEquals("the kind of tomorrow is skipped", 2, payload.section(LifeSectionKey.tobacco)?.facts?.size)
        assertEquals(LifeFactValue.SmokingStatus(AnamnesisFactValue.former), value(LifeSectionKey.tobacco, LifeFactKind.smokingStatus))
        assertEquals(
            LifeFactValue.Tobacco(LifeTobaccoDetail(listOf(LifeTobaccoProduct.cigarettes), cigarettesPerDay = 10, startYear = 1998, quitMonth = LifeYearMonth(2019, 3))),
            value(LifeSectionKey.tobacco, LifeFactKind.tobaccoDetail),
        )
        assertEquals(true, payload.section(LifeSectionKey.activity)?.reviewDue)
        assertEquals(LifeFactValue.Activity(LifeActivityHabit(3, 40, 7.5)), value(LifeSectionKey.activity, LifeFactKind.activityHabit))
        assertEquals(LifeFactValue.ShiftSchedule(AnamnesisFactValue.rotating), value(LifeSectionKey.work, LifeFactKind.shiftSchedule))
        assertEquals(
            LifeFactValue.Work(LifeWorkContext(LifeWorkSituation.indoor, LifeWorkPhysicalNature.mostlySitting, nightWork = true, listOf(LifeWorkExposure.noise))),
            value(LifeSectionKey.work, LifeFactKind.workContext),
        )
        assertEquals(LifeFactValue.FreeWeekdays(LifeFreeWeekdays(listOf(LifeWeekday.sunday, LifeWeekday.saturday))), value(LifeSectionKey.work, LifeFactKind.freeWeekdays))
        val habits = (value(LifeSectionKey.habits, LifeFactKind.habits) as LifeFactValue.Habits).value
        assertEquals(LifeLatestCaffeine.noonTo15, habits.latestCaffeine)
        assertEquals(listOf(LifeDietSpecific.lowCarb), habits.dietSpecifics)
        assertEquals(LifeFactValue.Goals(LifeHealthGoals(listOf(LifeHealthGoal.sleep, LifeHealthGoal.fitness))), value(LifeSectionKey.goals, LifeFactKind.healthGoals))
        val alcohol = checkNotNull(payload.section(LifeSectionKey.alcohol))
        assertEquals("ALCOHOL_PATTERN", alcohol.aiSection)
        assertFalse(alcohol.aiIncluded)
        assertNull(alcohol.lastConfirmedAt)
        assertEquals(false, payload.shiftScheduleAIIncluded)
    }

    @Test
    fun `what follows from the answers comes as the server says it`() {
        val derived = LifeCircumstancesFixtures.decode(LifeCircumstancesFixtures.full()).derived
        assertEquals(LifeDerived.PackYears(value = 10.5, status = LifeDerived.PackYears.Status.computed), derived.packYears)
        assertEquals(LifeDerived.ActivityMinutes(value = 120, meetsWho150 = false, measuredStepsAvailable = true), derived.activityMinutesPerWeek)
        assertEquals(false, derived.freeWeekdays?.isDefault)
        val hint = derived.screeningHints.single()
        assertEquals("lung_ldct", hint.id.rawValue)
        assertEquals(LifeDerived.ScreeningHint.Status.notEligible, hint.status)
        assertEquals(listOf("pack_years_below_15", "a_reason_from_tomorrow"), hint.reasonKeys)
        assertTrue(hint.sourceURL.orEmpty().startsWith("https://www.g-ba.de/"))
        assertNotNull(LifeCopy.screeningReason("pack_years_below_15"))
        assertNull("a reason without words is left out", LifeCopy.screeningReason("a_reason_from_tomorrow"))
    }

    @Test
    fun `another schema, an unknown option and a wrong kind of value are not dropped`() {
        val fact = LifeCircumstancesFixtures::fact
        val payload = LifeCircumstancesFixtures.decode(
            LifeCircumstancesFixtures.payload(
                listOf(
                    LifeCircumstancesFixtures.section(
                        "tobacco", "SMOKING_STATUS",
                        listOf(fact("a", "SMOKING_STATUS", "\"SOMETIMES\"", false), fact("b", "TOBACCO_DETAIL", """{"schema":2,"products":[]}""", false)),
                    ),
                    LifeCircumstancesFixtures.section("goals", "GOALS", listOf(fact("c", "HEALTH_GOALS", """{"schema":1,"goals":["happiness"]}""", false))),
                    LifeCircumstancesFixtures.section("work", "WORK", listOf(fact("d", "FREE_WEEKDAYS", "null", true))),
                ),
            ),
        )
        assertEquals(LifeFactValue.Unsupported, payload.section(LifeSectionKey.tobacco)?.fact(LifeFactKind.smokingStatus)?.value)
        assertEquals(LifeFactValue.Unsupported, payload.section(LifeSectionKey.tobacco)?.fact(LifeFactKind.tobaccoDetail)?.value)
        assertEquals(LifeFactValue.Unsupported, payload.section(LifeSectionKey.goals)?.fact(LifeFactKind.healthGoals)?.value)
        assertEquals(LifeFactValue.Unreadable, payload.section(LifeSectionKey.work)?.fact(LifeFactKind.freeWeekdays)?.value)
        assertNull("nothing readable, so no day it holds since", payload.section(LifeSectionKey.tobacco)?.validSince)
    }

    @Test
    fun `without what follows from the answers nothing is invented`() {
        val payload = LifeCircumstancesFixtures.decode("""{"sections":[],"extraAiSections":{},"auditC":{},"takeOver":[]}""")
        assertTrue(payload.sections.isEmpty())
        assertEquals(LifeDerived.none, payload.derived)
        assertNull(payload.shiftScheduleAIIncluded)
    }

    @Test
    fun `a month is four digits, a line and two digits`() {
        assertEquals(LifeYearMonth(2019, 3), LifeYearMonth.of(wire = "2019-03"))
        for (broken in listOf("2019-3", "2019-13", "2019-03-01", "19-03")) assertNull(broken, LifeYearMonth.of(wire = broken))
        val month = LifeYearMonth(2019, 3)
        assertEquals("2019-03", month.wire)
        assertEquals("what the picker shows comes back", month, LifeYearMonth.of(date = month.date()))
    }

    @Test
    fun `the wheels never keep a month after this one`() {
        val now = LifeYearMonth(2026, 11)
        assertEquals(now, LifeMonthPickerRow.clamped(year = 2026, month = 12, now = now))
        assertEquals(LifeYearMonth(2026, 3), LifeMonthPickerRow.clamped(year = 2026, month = 3, now = now))
        assertEquals(LifeYearMonth(2019, 3), LifeMonthPickerRow.clamped(year = 2019, month = 3, now = now))
    }

    @Test
    fun `the row on About me follows the feature of the server`() {
        fun features(json: String) = hlJson.decodeFromString(ServerFeatures.serializer(), json)
        assertTrue(LifeCircumstancesEntryRow.isOffered(features("""{"lifeCircumstances":true}""")))
        for (json in listOf("""{"lifeCircumstances":false}""", "{}", """{"lifeCircumstances":"yes"}""")) assertFalse(json, LifeCircumstancesEntryRow.isOffered(features(json)))
        assertFalse("an older server", LifeCircumstancesEntryRow.isOffered(null))
    }
}
