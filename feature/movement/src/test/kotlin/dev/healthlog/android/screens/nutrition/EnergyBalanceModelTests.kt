package dev.healthlog.android.screens.nutrition

import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.models.EnergyBalanceDTO
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The energy balance of `CatchupBServerTests.swift`. */
class EnergyBalanceModelTests : RuleTest(Locale.GERMANY) {
    private fun decode(json: String) = hlJson.decodeFromString(EnergyBalanceDTO.serializer(), json)

    private fun day(day: String, intake: Int?, resting: Int?, active: Int?, used: Int?, balance: Int?, trend: Int?, estimated: Boolean = false, partial: Boolean = false) =
        """{"day":"$day","intakeKcal":$intake,"restingKcal":$resting,"restingEstimated":$estimated,"activeKcal":$active,"expenditureKcal":$used,"balanceKcal":$balance,"trendKcal":$trend,"partial":$partial}"""

    private val body = """{"windowDays":8,"days":[${listOf(
        day("2026-11-14", 2100, 1650, 400, 2050, 50, null),
        day("2026-11-15", 2150, 1600, 450, 2050, 100, null, estimated = true),
        day("2026-11-16", null, 1650, 300, 1950, null, null),
        day("2026-11-17", 2100, 1650, 500, 2150, -50, null),
        day("2026-11-18", 2000, 1650, 250, 1900, 100, 63),
        day("2026-11-19", 2200, null, 350, null, null, 63),
        day("2026-11-20", 2050, 1650, 500, 2150, -100, 30),
        day("2026-11-21", 900, 1650, 120, 1770, -870, null, partial = true),
    ).joinToString(",")}],"summary":{"daysWithBalance":5,"meanIntakeKcal":2080,"meanExpenditureKcal":2060,"meanBalanceKcal":30},"estimateGaps":[]}"""

    private fun empty(gaps: String, resting: Int?) = decode(
        """{"windowDays":7,"days":[${day("2026-11-20", 2000, resting, null, null, null, null)}],"summary":{"daysWithBalance":0,"meanIntakeKcal":null,"meanExpenditureKcal":null,"meanBalanceKcal":null},"estimateGaps":$gaps}""",
    )

    @Test
    fun `a day without a figure has none, and today is still running`() {
        val balance = decode(body)
        assertEquals(8, balance.days.size)
        assertNull(balance.days[2].intakeKcal)
        assertNull(balance.days[2].balanceKcal)
        assertEquals("2026-11-21", balance.runningDay?.day)
        assertEquals(7, balance.completeDays.size)
        assertTrue(balance.days[1].restingEstimated)
    }

    @Test
    fun `the figure at the top is the trend of the last closed day, else the mean`() {
        val balance = decode(body)
        assertEquals(30.0, balance.headlineKcal)
        assertTrue(balance.headlineIsTrend)
        assertEquals(localized("nutrients.energyBalance.trendMeta"), EnergyBalanceFormat.headlineMeta(balance))
        val mean = decode(body.replace("\"trendKcal\":63", "\"trendKcal\":null").replace("\"trendKcal\":30", "\"trendKcal\":null"))
        assertEquals(30.0, mean.headlineKcal)
        assertFalse(mean.headlineIsTrend)
        assertTrue("5" in EnergyBalanceFormat.headlineMeta(mean))
    }

    @Test
    fun `the days with a balance are listed, the newest first, without today`() {
        assertEquals(listOf("2026-11-20", "2026-11-18", "2026-11-17", "2026-11-15", "2026-11-14"), decode(body).listedDays().map { it.day })
        assertEquals(listOf("2026-11-20", "2026-11-18"), decode(body).listedDays(limit = 2).map { it.day })
    }

    @Test
    fun `without a balance it says what is missing`() {
        val profile = empty("""["height","sex"]""", resting = null)
        assertTrue(profile.hasIntake)
        assertNull(profile.headlineKcal)
        assertEquals(EnergyBalanceDTO.MissingReason.needsProfile, profile.missingReason)
        assertEquals(EnergyBalanceDTO.MissingReason.needsExpenditure, empty("[]", resting = 1600).missingReason)
        assertEquals(2, EnergyBalanceDTO.MissingReason.entries.map(EnergyBalanceFormat::missing).toSet().size)
    }

    @Test
    fun `a day nobody can read costs that day alone`() {
        val balance = decode("""{"windowDays":7,"days":[{"intakeKcal":5},{"day":"2026-11-20","intakeKcal":"x","balanceKcal":12}]}""")
        assertEquals(listOf("2026-11-20"), balance.days.map { it.day })
        assertNull(balance.days.first().intakeKcal)
        assertEquals(12.0, balance.days.first().balanceKcal)
        assertEquals(0, balance.summary.daysWithBalance)
        assertEquals(EnergyBalanceModel.State.Hidden, EnergyBalanceModel.state(balance))
    }

    @Test
    fun `switched off or an older server hides the row, anything else can be tried again`() {
        val hidden = listOf(HLError.ModuleDisabled("nutrients"), HLError.Server(403, "module.disabled", "off"), HLError.Server(404, null, "Not found"))
        for (error in hidden) assertEquals("$error", EnergyBalanceModel.State.Hidden, EnergyBalanceModel.state(after = error))
        assertEquals(EnergyBalanceModel.State.Failed, EnergyBalanceModel.state(after = HLError.Server(500, null, "boom")))
        assertNull(EnergyBalanceModel.state(after = HLError.Canceled))
    }

    @Test
    fun `the page asks again the way the list asked`() = runTest {
        val model = EnergyBalanceModel()
        assertEquals(EnergyBalanceModel.State.Idle, model.state)
        model.reload()
        assertEquals(EnergyBalanceModel.State.Idle, model.state)
        var asked = 0
        model.load { if (asked++ == 0) throw HLError.Server(500, null, "boom") else decode(body) }
        assertEquals(EnergyBalanceModel.State.Failed, model.state)
        model.reload()
        assertEquals(EnergyBalanceModel.State.Loaded(decode(body)), model.state)
        assertEquals(2, asked)
    }

    @Test
    fun `a balance has its sign, and a day its line and its mark`() {
        assertEquals("+120 kcal", EnergyBalanceFormat.signedKcal(120.0))
        assertTrue("340" in EnergyBalanceFormat.signedKcal(-340.0) && "+" !in EnergyBalanceFormat.signedKcal(-340.0))
        val balance = decode(body)
        assertEquals(localized("nutrients.energyBalance.estimated.one"), EnergyBalanceFormat.estimatedNote(balance))
        assertNull(EnergyBalanceFormat.dayLine(balance.days[2]))
        assertEquals(HLRowStatus(localized("nutrients.energyBalance.running")), EnergyBalanceScreen.status(balance.days[7]))
        assertEquals(HLRowStatus(localized("nutrients.energyBalance.restingEstimated")), EnergyBalanceScreen.status(balance.days[1]))
        assertNull(EnergyBalanceScreen.status(balance.days[0]))
    }

    @Test
    fun `today and yesterday are those of the account`() {
        val balance = decode(body)
        fun title(index: Int, now: String, zone: String) = EnergyBalanceFormat.dayTitle(balance.days[index], Instant.parse(now), ZoneId.of(zone))
        assertEquals("Heute", title(7, "2026-11-21T09:00:00Z", "Europe/Berlin"))
        assertEquals("Gestern", title(6, "2026-11-21T09:00:00Z", "Europe/Berlin"))
        assertTrue("14" in title(0, "2026-11-21T09:00:00Z", "Europe/Berlin"))
        // Late in the evening in New York the day in Berlin has changed already.
        assertEquals("Heute", title(6, "2026-11-21T03:00:00Z", "America/New_York"))
    }
}
