package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.designsystem.TrendChip
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.TrendDirectionSentiment
import dev.healthlog.android.models.TrendIndicator
import dev.healthlog.android.models.TrendSentiment
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.WeightUnit
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.tiles.HLDashboardTile
import dev.healthlog.android.screens.dashboard.tiles.TileTrendVerdicts
import dev.healthlog.android.screens.dashboard.tiles.spokenDirection
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Test

/** The colour of an arrow is the server's: against the person's own target first, then its general word, then the card's. */
class TrendVerdictSourcesTests : RuleTest() {
    private val above = """{"direction":"up-bad","targetPosition":"above","basis":"personal_target"}"""
    private val below = """{"direction":"up-good","targetPosition":"below","basis":"personal_target"}"""

    private fun card(kind: MetricKind, sentiment: TrendSentiment? = null) = DashboardMetric(
        id = kind.rawValue, kind = kind, title = "x", latestValue = 1.0, secondaryValue = null, unit = "", trend = TrendIndicator.up, sparkline = emptyList(), updatedAt = null, trendSentiment = sentiment,
    )

    private fun targets(type: String, verdict: String): InsightsTargetsResponseDTO = hlJson.decodeFromString(
        """{"targets":[{"type":"$type","label":"x","current":126,"average30":124,"trend":"up","unit":"mmHg","range":{"min":100,"max":120},"classification":null,"source":"personal",
          "daysInRange7d":2,"daysLogged7d":7,"daysInRange30d":11,"daysLogged30d":30,"lastMetGoalAt":null,"streakDays":0,"insufficientData":false,"consistency7d":["in",null,"out"],
          "direction":$verdict,"trendSentiment":"negative"}],"pageSummary":{"targetsMetThisWeek":0,"totalTargets":1,"streakHighlight":null},"bpDiastolic":null}""",
    )

    private fun snapshot(directions: String): DashboardSnapshotBriefing = hlJson.decodeFromString("""{"briefingState":"ready","tiles":{"directions":$directions}}""")

    private fun role(kind: MetricKind, verdicts: TileTrendVerdicts, sentiment: TrendSentiment? = null) = verdicts.mode(card(kind, sentiment)).colorRole(TrendIndicator.up)

    @Test
    fun `blood pressure rising above its own target is bad, below it is good`() {
        assertEquals(TrendChip.ColorRole.statusBad, role(MetricKind.bloodPressure, TileTrendVerdicts(targets("BLOOD_PRESSURE", above), null)))
        assertEquals(TrendChip.ColorRole.statusOK, role(MetricKind.bloodPressure, TileTrendVerdicts(targets("BLOOD_PRESSURE", below), null)))
    }

    @Test
    fun `the target outranks the directions, which outrank the word of the card`() {
        val directions = snapshot("""{"BLOOD_PRESSURE_SYS":$below}""")
        val rising = card(MetricKind.bloodPressure, TrendSentiment.positive)
        assertEquals(TrendChip.Mode.ServerSentiment(TrendDirectionSentiment.upBad), TileTrendVerdicts(targets("BLOOD_PRESSURE", above), directions).mode(rising))
        assertEquals(TrendChip.Mode.ServerSentiment(TrendDirectionSentiment.upGood), TileTrendVerdicts(null, directions).mode(rising))
        assertEquals(TrendChip.Mode.ServerVerdict(TrendSentiment.positive), TileTrendVerdicts.none.mode(rising))
        assertEquals(TrendChip.Mode.Neutral, TileTrendVerdicts.none.mode(card(MetricKind.bloodPressure)))
    }

    @Test
    fun `the target of the resting pulse colours its tile, never the raw pulse`() {
        val verdicts = TileTrendVerdicts(targets("PULSE", above), null)
        assertEquals(TrendChip.Mode.ServerSentiment(TrendDirectionSentiment.upBad), verdicts.mode(card(MetricKind.restingHeartRate)))
        assertEquals(TrendChip.Mode.Neutral, verdicts.mode(card(MetricKind.pulse)))
    }

    @Test
    fun `a word nobody knows colours nothing`() {
        val unknown = mapOf("WEIGHT" to TrendDirectionSentiment.unknown)
        assertEquals(TrendChip.Mode.Neutral, TileTrendVerdicts(unknown, unknown, TrendDirectionSentiment.unknown).mode(card(MetricKind.weight)))
    }

    /** What the tile says about the direction, for the card of a month that rose. */
    private fun direction(kind: MetricKind, summaries: String, units: UnitPreferences = UnitPreferences.standard): String {
        val digest: ComprehensiveDigest = hlJson.decodeFromString("""{"summaries":$summaries}""")
        val spoken = HLDashboardTile(card(kind), trendVerdicts = TileTrendVerdicts(null, null, digest, units), units = units).spokenLabel()
        return (TrendIndicator.entries.mapNotNull { it.spokenDirection } + localized("Trend unknown")).single { it in spoken }
    }

    @Test
    fun `the arrow follows the last seven days, as in the web app, and not the month of the card`() {
        assertEquals(localized("Trend falling"), direction(MetricKind.weight, """{"WEIGHT":{"slope7":{"slope":-0.1,"direction":"down","confidence":0.9},"slope30":{"slope":0.2}}}"""))
        assertEquals(localized("Trend rising"), direction(MetricKind.weight, """{"WEIGHT":{"slope7":null,"slope30":{"slope":0.02}}}"""))
    }

    @Test
    fun `a change that rounds to nothing in the unit of the account is flat`() {
        // 0.049 kg in seven days are 0.0 kg, but 0.1 lb.
        val summaries = """{"WEIGHT":{"slope7":{"slope":0.007}},"RESTING_HEART_RATE":{"slope7":{"slope":-0.07}}}"""
        assertEquals(localized("Trend stable"), direction(MetricKind.weight, summaries))
        assertEquals(localized("Trend rising"), direction(MetricKind.weight, summaries, UnitPreferences(weight = WeightUnit.lb)))
        // Half a beat is less than the tile shows.
        assertEquals(localized("Trend stable"), direction(MetricKind.restingHeartRate, summaries))
    }

    @Test
    fun `too few days for a slope have no arrow, and a server without summaries keeps the one of the card`() {
        assertEquals(localized("Trend unknown"), direction(MetricKind.weight, """{"WEIGHT":{"count":1,"latest":78.4,"slope7":null,"slope30":null}}"""))
        assertEquals(localized("Trend rising"), direction(MetricKind.weight, "null"))
    }

    @Test
    fun `the word of the month does not colour an arrow of the week`() {
        val digest: ComprehensiveDigest = hlJson.decodeFromString("""{"summaries":{"PULSE":{"slope7":{"slope":-1}}}}""")
        assertEquals(TrendChip.Mode.Neutral, TileTrendVerdicts(null, null, digest).mode(card(MetricKind.pulse, TrendSentiment.negative)))
    }
}
