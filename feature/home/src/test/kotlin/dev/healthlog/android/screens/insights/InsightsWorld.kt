package dev.healthlog.android.screens.insights

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.stores.AppContainer
import java.time.LocalDate

/** The insights as the shell puts them together. A page of another module stands there by its name. */
@Composable
fun InsightsStack(container: AppContainer, model: InsightsPagerModel = remember { InsightsPagerModel() }) = Box {
    val path = remember { mutableStateListOf<Any>() }
    val doors = remember {
        InsightsDoors(
            openMetric = { path += it.rawValue }, openMood = { path += "mood" }, openCycle = { path += "cycle" }, openTimeline = { path += "timeline" },
            mentalWellbeing = { InSheet("check-in") }, healthScoreSettings = { InSheet("health score") }, openCustomization = { path += "customize" }, openLabs = { path += "labs" },
        )
    }
    NavigationStack(
        path,
        root = {
            InsightsContainerScreen(
                container, doors, routes = { InsightsMetricRoutes(openMeasurements = { path += "readings" }) },
                specialPage = { page -> InsightsPageHead(onBack = null, head = { HLTabHeader(page.slug) }) {} },
                model = model,
            )
        },
        destination = { route -> HLNavigationPage(onBack = { path.removeAt(path.lastIndex) }, title = "$route") {} },
    )
}

/** A page of another module inside the sheet of the health score, by its name. */
@Composable
private fun InSheet(title: String) = HLNavigationPage(LocalDismiss.current, title = title) {}

/** What the server says to the insights of the account of [HomeWorld]. */
object InsightsAnswers {
    fun of(path: String, query: String): String? = when (path) {
        "/api/insights/layout" -> LAYOUT
        "/api/analytics" -> if ("summaries" in query) SUMMARIES else """{"healthScore":$PILLARS}"""
        "/api/insights/derived/batch" -> """{"metrics":{${SCORES.joinToString(",") { "\"${name(it)}\":$it" }}}}"""
        "/api/insights/derived" -> Regex("metric=([A-Z_0-9]+)").find(query)?.groupValues?.get(1)?.let(::derived)
        "/api/insights/score-history" -> """{"band":null,"days":30,"score":"HEALTH_SCORE","points":[${days { 72.0 + it % 7 }}]}"""
        "/api/insights/comprehensive" -> COMPREHENSIVE
        "/api/insights/targets" -> TARGETS
        "/api/insights/correlations" -> CORRELATIONS
        "/api/insights/health-status" -> HEALTH_STATUS
        "/api/insights/breathing-screening" -> """{"classification":"elevated","eventCount":2,"generatedAt":"2026-11-30T06:00:00.000Z","nights":21,"present":true,"recentMeanIndex":3.4,"trend":"up"}"""
        "/api/insights/labs-changes" -> LABS
        "/api/insights/narrative" -> """{"period":"week","locale":"de","narrative":null,"revalidating":false}"""
        else -> null
    }

    /** The same account while everything is still to come. */
    fun nothing(path: String): String? = when (path) {
        "/api/insights/layout" -> LAYOUT
        "/api/analytics" -> """{"summaries":{}}"""
        "/api/insights/derived/batch" -> """{"metrics":{}}"""
        "/api/insights/comprehensive" -> """{"summaries":{},"hasProvider":false}"""
        "/api/insights/targets" -> """{"targets":[],"pageSummary":{"targetsMetThisWeek":1,"totalTargets":1}}"""
        "/api/insights/correlations" -> """{"discovered":[],"pairsTested":0,"fdrQ":0.05,"minPairs":14}"""
        else -> null
    }

    private fun name(score: String) = checkNotNull(Regex(""""metric":"([^"]+)"""").find(score)).groupValues[1]

    private fun days(value: (Int) -> Double) = (0..29).joinToString(",") { """{"day":"${LocalDate.parse("2026-11-01").plusDays(it.toLong())}","value":${value(it)}}""" }

    private fun score(metric: String, value: String, windowDays: Int = 30, reason: String = "null") =
        """{"metric":"$metric","status":"ok","value":{$value},"coverage":{"requiredInputs":2,"presentInputs":2,"historyDays":30,"missing":[]},"confidence":{"score":80,"band":"high"},
            "provenance":{"inputs":["RESTING_HEART_RATE"],"source":"DAY","windowDays":$windowDays,"computedAt":"2026-11-30T06:00:00Z"},"reason":$reason}"""

    private val SCORES = listOf(
        score("READINESS", """"score":81,"band":"green","fresh":true,"asOfDay":"2026-11-30","shortLabel":"Bereit","components":[{"key":"hrv","value":82,"weight":0.35},{"key":"rhr","value":74,"weight":0.25},{"key":"sleep","value":64,"weight":0.25},{"key":"mood","value":60,"weight":0.15}],"series":[74,76,71,79,80,81]"""),
        score("SLEEP_SCORE", """"score":64,"band":"yellow","fresh":true,"asOfDay":"2026-11-30","shortLabel":"Schlaf","subScores":[{"key":"sufficiency","value":58,"weight":0.4},{"key":"efficiency","value":81,"weight":0.6}]"""),
        score("RECOVERY_SCORE", """"score":77,"band":"green","fresh":false,"asOfDay":"2026-11-28","origin":"device","deviceSource":"WHOOP""""),
        score("STRESS_SCORE", """"score":38,"band":"green","origin":"estimate""""),
        score("STRAIN_SCORE", """"score":59,"band":"yellow","device":{"value":12.4,"scaleMax":21},"origin":"device","deviceSource":"WHOOP""""),
        score("FITNESS_AGE", """"score":41,"fitnessAgeDeltaYears":-3.2,"vo2Max":42.1,"band":"green""""),
        score("HRV_BALANCE", """"center":46,"low":40,"high":54,"score":48,"band":"green","unit":"ms""""),
        score(
            "COINCIDENT_DEVIATION",
            """"day":"2026-11-30","fired":true,"contributing":[{"type":"RESTING_HEART_RATE","value":72,"center":60,"low":54,"high":66,"outside":true,"direction":"above"},{"type":"RESPIRATORY_RATE","value":18,"center":14,"low":12,"high":16,"outside":true,"direction":"above"}],
                "vitals":[{"type":"RESTING_HEART_RATE","value":72,"center":60,"low":54,"high":66,"outside":true,"direction":"above"},{"type":"RESPIRATORY_RATE","value":18,"center":14,"low":12,"high":16,"outside":true,"direction":"above"},{"type":"OXYGEN_SATURATION","value":97,"center":97,"low":95,"high":99,"outside":false,"direction":"in"}]""",
        ),
    )

    private const val PILLARS = """{"composite":{"status":"ok","value":{"band":"green","composition":["BLOOD_PRESSURE","ACTIVITY","SLEEP","WELLBEING"],"score":78,
        "weights":[{"id":"BLOOD_PRESSURE","weight":0.25},{"id":"ACTIVITY","weight":0.25},{"id":"SLEEP","weight":0.25},{"id":"WELLBEING","weight":0.25}]}},
        "pillars":[{"id":"BLOOD_PRESSURE","result":{"status":"ok","value":{"score":84}}},{"id":"ACTIVITY","result":{"status":"ok","value":{"score":91}}},
            {"id":"SLEEP","result":{"status":"ok","value":{"score":64}}},{"id":"WELLBEING","result":{"status":"ok","value":{"score":73}}}]}"""

    /** The page of a score with its days; [metric] decides nothing but the name. */
    private fun derived(metric: String): String {
        val detail = """{"metric":"$metric","day":"2026-11-30","today":"2026-11-30","score":81,"band":"green","coverage":{"present":4,"required":5},"comparison":{"mean30":76},"withheld":[],
            "components":[{"key":"rhr","value":74,"weight":0.25,"observed":{"value":54,"unit":"bpm","asOf":"2026-11-30","label":null},"usual":{"value":58},"valuesRoute":"/insights/resting-pulse"},
                {"key":"hrv","value":82,"weight":0.35,"observed":{"value":48,"unit":"ms","asOf":"2026-11-30","label":null},"usual":{"value":46},"valuesRoute":"/insights/hrv"},
                {"key":"sleep","value":64,"weight":0.25,"observed":{"value":64,"unit":"score","asOf":"2026-11-30","label":null},"usual":{"value":75},"valuesRoute":null},
                {"key":"mood","value":45,"weight":0.15,"observed":null,"usual":null,"valuesRoute":null}],
            "days":[${days { 68.0 + (it * 5) % 21 }}],
            "method":{"origin":"computed","inputs":[{"key":"hrv","weight":0.35,"window":{"unit":"night","count":1,"against":30}},{"key":"rhr","weight":0.25,"window":{"unit":"night","count":1,"against":30}},
                {"key":"sleep","weight":0.25,"window":{"unit":"night","count":1,"against":null}},{"key":"mood","weight":0.15,"window":{"unit":"day","count":7,"against":null}}],
                "criteria":[{"range":{"min":70,"max":100},"band":"green"},{"range":{"min":50,"max":69},"band":"yellow"},{"range":{"min":0,"max":49},"band":"red"}],
                "minimum":{"count":2,"of":5},"standard":{"name":"HealthLog 1.50","url":"https://healthlog.dev/scores"}}}"""
        return (SCORES.firstOrNull { name(it) == metric } ?: score(metric, """"score":78,"band":"green"""")).trimEnd().removeSuffix("}") + ""","detail":${if (metric == "HEALTH_SCORE") pillars(detail) else detail}}"""
    }

    /** The same page with the parts of the health score, which come without the values behind them. */
    private fun pillars(detail: String): String =
        mapOf("rhr" to "BLOOD_PRESSURE", "hrv" to "ACTIVITY", "sleep" to "SLEEP", "mood" to "WELLBEING").entries
            .fold(detail) { text, (part, pillar) -> text.replace(""""key":"$part"""", """"key":"$pillar"""") }
            .replace(Regex(""""observed":\{[^}]*\},"usual":\{[^}]*\}"""), """"observed":null,"usual":null""")
            .replace(Regex(""""window":\{[^}]*\}"""), """"window":{"unit":"day","count":30,"against":null}""")

    private val LAYOUT = listOf("overview", "blood-pressure", "weight", "pulse", "sleep", "mood", "medications", "resting-pulse", "steps").withIndex().joinToString(
        ",", """{"version":1,"tiles":[""", "]}",
    ) { (order, id) -> """{"id":"$id","order":$order,"visible":true}""" }

    private val SUMMARIES = listOf("BLOOD_PRESSURE_SYS", "BLOOD_PRESSURE_DIA", "WEIGHT", "PULSE", "RESTING_HEART_RATE", "SLEEP_DURATION", "ACTIVITY_STEPS").joinToString(",", """{"summaries":{""", "}}") {
        """"$it":{"count":40,"latest":64,"avg7":63,"avg30":64,"min":50,"max":90,"mean":64,"latestAt":"2026-11-30T06:30:00.000Z","lastSeenAt":"2026-11-30T06:30:00.000Z"}"""
    }

    private const val COMPREHENSIVE = """{"hasProvider":false,"totalMeasurements":640,"dataSpanDays":92,"bmi":24.2,"bmiClassification":"normal","bpClassification":"high_normal","bpPctInTarget":71,
        "bpTargets":{"diaHigh":79,"diaLow":70,"sysHigh":129,"sysLow":120},"summaries":{"BLOOD_PRESSURE_SYS":{"count":92,"latest":128,"avg30":129},"BLOOD_PRESSURE_DIA":{"count":92,"latest":82,"avg30":82}},
        "scatterData":[],"alerts":[]}"""

    private const val TARGETS = """{"targets":[{"type":"WEIGHT","label":"Gewicht","current":78.4,"average30":79.1,"trend":"down","unit":"kg","range":{"min":70,"max":80},
            "classification":{"category":"Im Zielbereich","color":"var(--success)"},"source":"x","daysInRange7d":7,"daysLogged7d":7,"daysInRange30d":27,"daysLogged30d":30,"lastMetGoalAt":null,"streakDays":9,"insufficientData":false,"consistency7d":[]}],
        "pageSummary":{"targetsMetThisWeek":1,"totalTargets":1}}"""

    private const val CORRELATIONS = """{"pairsTested":42,"fdrQ":0.05,"minPairs":14,"discovered":[
        {"behaviour":"ACTIVITY_STEPS","outcome":"SLEEP_DURATION","n":60,"r":0.34,"pValue":0.004,"qValue":0.03,"interpretation":"","lagDays":1,"tier":"moderate","patternId":"p1","canonicalKey":"a","dismissed":false},
        {"behaviour":"ALCOHOL","outcome":"HEART_RATE_VARIABILITY","n":31,"r":-0.52,"pValue":0.001,"qValue":0.01,"interpretation":"","lagDays":0,"tier":"high","patternId":"p2","canonicalKey":"b","dismissed":false}]}"""

    /** Day 12 of 28, before the ovulation. */
    const val CYCLE = """{"profile":{"goal":"GENERAL_HEALTH","rawChartMode":false,"predictionEnabled":true,"cyclesObserved":3},"days":[],
        "prediction":{"method":"CALENDAR","nextPeriodStart":"2026-12-17","nextPeriodStartLow":"2026-12-15","nextPeriodStartHigh":"2026-12-19","fertileWindowStart":"2026-11-28","fertileWindowEnd":"2026-12-04",
            "predictedOvulation":"2026-12-03","ovulationConfirmed":false,"confidence":0.74,"cyclesObserved":3,"stillLearning":false,"disclaimer":""},
        "verdict":{"state":"IN_CYCLE","dayOfCycle":12,"cycleLength":28,"phase":"FOLLICULAR","spans":[],"cycleStartDate":"2026-11-19","daysUntilNext":17,"fertileWindow":{"start":"2026-11-28","end":"2026-12-04","active":true}},
        "projection":[],"projectionState":"OK","meta":{"generatedAt":"2026-11-30T09:40:00.000Z"}}"""

    private const val HEALTH_STATUS = """{"present":true,"shifts":[],"deviations":[{"type":"PULSE","value":92,"center":64,"low":56,"high":74,"direction":"above"},
        {"type":"WEIGHT","value":80,"center":78,"low":77,"high":79,"direction":"above"}]}"""

    private const val LABS = """{"present":true,"generatedAt":"2026-11-28T06:00:00.000Z","latestDate":"2026-11-20","previousDate":"2026-06-05","changes":[
        {"analyte":"HbA1c","delta":-0.3,"direction":"down","latest":5.6,"previous":5.9,"status":"in-range","unit":"%"},{"analyte":"LDL","delta":12,"direction":"up","latest":130,"previous":118,"status":"above","unit":"mg/dL"}]}"""
}

/** The account with everything the insights show. */
internal fun insightsWorld(mode: HomeWorld.Mode = HomeWorld.Mode.asks) =
    HomeWorld(mode) { path, query -> if (mode == HomeWorld.Mode.empty) InsightsAnswers.nothing(path) else InsightsAnswers.of(path, query) }
