package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.designsystem.HLScoreBandPalette
import dev.healthlog.android.models.DashboardSnapshotBriefing
import dev.healthlog.android.models.DashboardTileComparison
import dev.healthlog.android.models.DashboardTileComparison.Band
import dev.healthlog.android.models.DashboardTileComparison.Side
import dev.healthlog.android.models.DashboardTileComparison.Verdict
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.HomeDFixtures.replacing
import dev.healthlog.android.screens.dashboard.tiles.DashboardTileDeviation
import dev.healthlog.android.screens.dashboard.tiles.token
import dev.healthlog.android.stores.IntegrationRoute
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the server says about a tile: its order, the bands of its means and the one line. */
class TileAttentionTests : RuleTest() {
    private val json = """{"briefingState":"ready","tiles":{"order":["steps","bp","weight","pulse","sleep"],
       "attention":{"bp":"range","weight":"range","pulse":"change","steps":"today"},
       "comparison":{
         "bp":{"avg7":{"band":"fair","side":"above"},"avg30":{"band":"good","side":null},"line":"Above the target range"},
         "weight":{"avg7":{"band":"good","side":null},"avg30":{"band":"low","side":"below"},"line":"Below the target range"},
         "pulse":{"avg7":{"band":"low","side":"above"},"avg30":{"band":"purple","side":"sideways"},"line":null},
         "steps":{"avg7":{"band":null,"side":null}},
         "sleep":"unreadable"}}}"""
    private val snapshot get() = snapshot(json)
    private fun snapshot(json: String) = hlJson.decodeFromString<DashboardSnapshotBriefing>(json)
    private fun deviation(kind: MetricKind, snapshot: DashboardSnapshotBriefing? = this.snapshot, isOpen: Boolean = true) = DashboardTileDeviation.resolve(kind, snapshot, isOpen)

    @Test
    fun `each widget is read alone, and what nobody knows falls away alone`() {
        val comparison = snapshot.tileComparison
        assertEquals(DashboardTileComparison(Verdict(Band.fair, Side.above), Verdict(Band.good), "Above the target range"), comparison["bp"])
        assertEquals(Verdict(Band.low, Side.below), comparison["weight"]?.avg30)
        assertEquals(Verdict(), comparison["pulse"]?.avg30)
        assertEquals(DashboardTileComparison(avg7 = Verdict()), comparison["steps"])
        assertNull(comparison["sleep"])
    }

    @Test
    fun `without the field or without the key nothing is coloured`() {
        val old = snapshot("""{"briefingState":"ready","tiles":{"order":["bp"]}}""")
        assertEquals(DashboardTileDeviation.none, deviation(MetricKind.bloodPressure, old))
        assertEquals(DashboardTileDeviation.none, deviation(MetricKind.bloodPressure, null))
        for (kind in listOf(MetricKind.bloodPressure, MetricKind.weight, MetricKind.restingHeartRate, MetricKind.steps)) assertEquals(DashboardTileDeviation.none, deviation(kind, isOpen = false))
        val attentionAlone = snapshot(json.replacing(""""comparison":{""", """"other":{"""))
        assertEquals("the attention orders and draws nothing", DashboardTileDeviation.none, deviation(MetricKind.bloodPressure, attentionAlone))
    }

    @Test
    fun `the line stands word for word, and the band is the token of the rings`() {
        assertEquals("Above the target range", deviation(MetricKind.bloodPressure).line)
        assertEquals("Below the target range", deviation(MetricKind.weight).line)
        val resting = deviation(MetricKind.restingHeartRate)
        assertEquals(null to Verdict(Band.low, Side.above), resting.line to resting.avg7)
        assertNull(deviation(MetricKind.bloodPressure, snapshot(json.replacing("Above the target range", ""))).line)
        assertEquals(listOf(HLScoreBandPalette.good, HLScoreBandPalette.fair, HLScoreBandPalette.low), Band.entries.map { it.token })
    }

    @Test
    fun `the line takes the band of the mean whose side it names, the week before the month`() {
        fun band(week: Verdict?, month: Verdict?) = DashboardTileDeviation(week, month, "x").lineBand
        assertEquals(Band.fair, band(Verdict(Band.fair, Side.above), Verdict(Band.low, Side.above)))
        assertEquals(Band.low, band(Verdict(Band.good), Verdict(Band.low, Side.below)))
        assertEquals(Band.good, band(Verdict(Band.good), Verdict(Band.fair)))
        assertEquals(Band.fair, band(Verdict(), Verdict(Band.fair)))
        assertNull(band(Verdict(side = Side.above), Verdict(Band.fair)))
        assertNull(band(null, null))
    }

    @Test
    fun `the row stands in the order of the server`() = assertEquals(
        listOf("steps", "bp", "weight", "pulse", "sleep"), DashboardTileRow.ordered(listOf("weight", "bp", "pulse", "sleep", "steps"), { it }, snapshot.tileOrder, emptySet()),
    )

    @Test
    fun `an ask of a later server stands without a symbol and runs the ways this app knows`() {
        val ask = HomeDFixtures.asks(
            """[{"kind":"sync_stalled","tier":"due","itemKey":"sync_stalled:oura","title":"Oura has gone quiet","body":"No data for three days.","subject":"Oura",
              "actions":[{"labelKey":"daily.action.reconnect","intent":"sync.reconnect","href":"/settings/integrations#oura"},
                {"labelKey":"daily.action.later","intent":"ask.later:ask-later:2026-11-28:sync_stalled:oura"},
                {"labelKey":"daily.action.brandNew","intent":"sync.somethingNew"}],"learnMore":null}]""",
        ).single()
        assertNull(ask.kindToken)
        val routes = ask.actions.map { TodayAskRoute.resolve(it) }
        assertEquals(TodayAskRoute.Navigate(TodayHeroActionRoute.Integration(checkNotNull(IntegrationRoute.of("oura")))), routes[0])
        assertEquals(TodayAskRoute.Later("ask-later:2026-11-28:sync_stalled:oura") to TodayAskRoute.None, routes[1] to routes[2])
        assertTrue(ask.actions.all { TodayAsksPresentation.label(it).isNotEmpty() })
    }
}
