package dev.healthlog.android.screens.insights.sub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.ErrorBanner
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.healthScore
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.HealthScore
import dev.healthlog.android.models.HealthScorePillar
import dev.healthlog.android.models.HealthScorePillarReport
import dev.healthlog.android.models.HealthScoreTension
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.displayName
import dev.healthlog.android.screens.dashboard.HealthScorePresentation
import dev.healthlog.android.screens.dashboard.displayName
import dev.healthlog.android.screens.insights.InsightsDoors
import dev.healthlog.android.screens.insights.WellnessScorePresentation
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ModuleGate
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observed
import dev.healthlog.android.util.rounded

/** The page of the health score, in the sheet its tile opens. */
@Composable
fun InsightsHealthScoreSheet(container: AppContainer, doors: InsightsDoors) {
    val store = container.overview.healthScoreStore
    val dismiss = LocalDismiss.current
    val title = localizedString("Health score")
    val showsTimeline = ScoreTimelineModel.serves("HEALTH_SCORE", contract = ServerFeatureKeys.isOpen(ServerFeatureKey.scoreDetailV2, stored = ServerFeatureKeys.observed.value))
    val retry: () -> Unit = { Task { store.loadPillars(force = true) } }
    HLSheetScaffold(title, size = if (showsTimeline) HLSheetSize.Wide else HLSheetSize.Standard) {
        val stack = LocalHlSheetStack.current
        val isCovered = stack?.isCovered == true
        // Once more when a page over it has gone: the settings may have changed what counts.
        LaunchedEffect(isCovered) {
            if (isCovered) return@LaunchedEffect
            store.loadPillars()
            store.loadHistory()
        }
        val score = store.score ?: return@HLSheetScaffold
        val openMentalWellbeing = { stack?.pushPage(doors.mentalWellbeing) ?: Unit }
        val openSettings = { stack?.pushPage(doors.healthScoreSettings) ?: Unit }
        val failure = @Composable { ErrorBanner(InsightsHealthScoreContent.failure(store.pillarReport, error = store.pillarError), retry = retry) }
        if (showsTimeline) {
            ScoreTimelineHost(
                "HEALTH_SCORE", title, MedicalSourceTopic.HealthScore, container.overview.derivedInsightsStore,
                partBands = InsightsHealthScoreContent.pillarBands(store.pillarReport),
                onSelect = { target ->
                    // The way to a metric leads through the closed sheet, or its page would open under it.
                    if (target is ScoreDetailModel.Target.Metric) {
                        dismiss()
                        doors.openMetric(target.kind)
                    }
                },
                withheldRow = { InsightsHealthScoreWithheldRow(openMentalWellbeing) },
                notes = failure,
                methodExtras = { InsightsHealthScoreSettingsLink(openSettings) },
            )
        } else {
            val model = ScoreDetailModel.health(score, store.pillarReport, restModeLine(score, container.moduleGate), store.history)
            ScoreDetailPage(model, MedicalSourceTopic.HealthScore) {
                failure()
                if (InsightsHealthScoreContent.withheldLine(store.pillarReport) != null) InsightsHealthScoreWithheldRow(openMentalWellbeing)
                score.confidence?.let { confidence ->
                    HLCard { HLFactRow(HealthScorePresentation.label(confidence.band), HLNumberFormat.percent(confidence.score)) }
                }
                InsightsHealthScoreSettingsLink(openSettings)
            }
        }
    }
}

/** Only while the server says so and the module of the illnesses is on. */
private fun restModeLine(score: HealthScore, moduleGate: ModuleGate): String? =
    score.activeRestMode?.takeIf { moduleGate.isEnabled(ModuleKey.illness) }?.let { HealthScorePresentation.restModeLine(it.since) { day -> HLDateFormat.dayMonth(day) } }

/** The way to what counts. */
@Composable
fun InsightsHealthScoreSettingsLink(open: () -> Unit) = HLCard(layout = HLCardLayout.rows) {
    HLSettingsActionRow(
        localizedString("Health Score"), HLSettingsActionRow.Presents.push, Modifier.testTag("insights.healthScoreSheet.settings"),
        icon = "slider.horizontal.3", subtitle = localizedString("Which pillars count"), action = open,
    )
}

/** A part held back after the last self-check: one calm row that leads to the page with the numbers to call. */
@Composable
fun InsightsHealthScoreWithheldRow(open: () -> Unit) = HLCard(layout = HLCardLayout.rows) {
    HLSettingsActionRow(
        localizedString("insights.healthScore.crisisSupportLink"), HLSettingsActionRow.Presents.push, Modifier.testTag("insights.healthScoreSheet.crisisSupport"),
        icon = "brain.head.profile", subtitle = localizedString("insights.healthScore.crisisWithheld"), action = open,
    )
}

/** The pure readings of the page. */
object InsightsHealthScoreContent {
    /** Only where the server did not say it in a line of its own. */
    fun namesColourSetter(pillar: HealthScorePillar, `in`: HealthScore): Boolean = pillar == `in`.bandSetter && `in`.bandSetterLine == null

    fun pillarDetail(pillar: HealthScorePillar, `in`: HealthScore, report: HealthScorePillarReport?): String? {
        val weight = report?.pillars?.firstOrNull { it.id == pillar }?.weight?.let { localized("Weight · %@", HLNumberFormat.percent((it * 100).rounded().toInt())) }
        val setter = localized("insights.healthScore.setsColour").takeIf { namesColourSetter(pillar, `in`) }
        return listOfNotNull(weight, setter).joinToString(", ").ifEmpty { null }
    }

    /** "+3 vs. last week", or the short reason there is no comparison. */
    fun comparisonLine(score: HealthScore): String? =
        score.delta?.let { localized("insights.healthScore.delta %@", HLValueFormat.signedNumber(it.toDouble(), fractionDigits = 0..0)) } ?: score.deltaReason?.let { HealthScorePresentation.shortLabel(it) }

    /** What pulls the score up and what pulls it down. The snapshot sends keys alone; one the app cannot name is left out. */
    fun tensionLine(tension: HealthScoreTension?): String? {
        if (tension?.isShown != true) return null
        fun names(keys: List<String>) = keys.mapNotNull { WellnessScorePresentation.Contributor.name(it, label = null) }.joinToString(", ")
        val positive = names(tension.positive)
        val negative = names(tension.negative)
        return if (positive.isEmpty() || negative.isEmpty()) null else localized("insights.healthScore.tension %@ %@", positive, negative)
    }

    fun pillarTitle(pillar: HealthScorePillar, `in`: HealthScorePillarReport?): String =
        `in`?.pillars?.firstOrNull { it.id == pillar }?.displayName ?: HealthScorePresentation.label(pillar)

    /** The band the server gave each part that counted. */
    fun pillarBands(report: HealthScorePillarReport?): Map<String, String> =
        report?.pillars.orEmpty().filter { it.score != null }.mapNotNull { pillar -> pillar.band?.let { pillar.id.rawValue to it } }.toMap()

    fun pillarValue(pillar: HealthScorePillar, `in`: HealthScorePillarReport?): String? = `in`?.pillars?.firstOrNull { it.id == pillar }?.score?.rounded()?.toInt()?.toString()

    /** The parts the server could not read, else the read that failed. */
    fun failure(report: HealthScorePillarReport?, error: HLError?): HLError? =
        readFailedLine(report)?.let { HLError.Server(status = 200, code = "health_score_pillar_read_failed", message = it) } ?: error

    fun withheldLine(report: HealthScorePillarReport?): String? = if (report?.safetyRows.isNullOrEmpty()) null else localized("insights.healthScore.crisisWithheld")

    fun readFailedLine(report: HealthScorePillarReport?): String? {
        val failed = report?.pillars.orEmpty().filter { it.reason == "read_failed" }
        if (failed.isEmpty()) return null
        return "${failed.joinToString(", ") { it.displayName }}: ${failed.firstNotNullOfOrNull { it.reasonText } ?: localized("insights.healthScore.reason.readFailed")}"
    }

    /** What changed in the parts, the person's own choice, and a score without a measured value. */
    fun pillarNotes(score: HealthScore): List<String> = buildList {
        score.compositionNotice?.let { addAll(HealthScorePresentation.noticeLines(it)) }
        if (score.runsOnChosenComposition) add(HealthScorePresentation.chosenCompositionExplanation)
        if (score.scoreBasis?.physiological == false) add(HealthScorePresentation.basisWithoutPhysiology)
    }
}

// inlined: InsightsHealthScoreExtras, showsMethod, showsWithheld, onRetry, pillars, method: the two pages above say themselves what they add
// omitted: pageHeight, hlPageSheetHeight: a sheet as wide as its page on the iPad
// inlined: onSelectMetric, SettingsHealthScoreScreen, MentalWellbeingScreen: InsightsDoors
// inlined: reportError: read of the score store
// inlined: InsightsHealthScoreExtras: the composables above
// inlined: insights_healthscore_reason_readfailed: failureLine above, with the words of the server where it sent some
