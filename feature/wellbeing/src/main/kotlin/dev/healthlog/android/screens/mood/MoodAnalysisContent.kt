package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLContainerGap
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.LocalHlContainerGap
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.stores.MoodRelationsStore
import dev.healthlog.android.stores.MoodStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/** What the analysis is asked: about the chosen period, and for a page whose calendar does not follow it about the whole history. */
private data class RenderKey(val windowed: MoodAnalysisKey, val fullHistory: MoodAnalysisKey?)

/**
 * What the entries say, in the order of every detail page: today, how steady,
 * the trend, the calendar, the tags, the patterns and the last entries. The
 * page around it owns the period, the sheet and the way to the history.
 */
@Composable
fun MoodAnalysisContent(
    store: MoodStore,
    relationsStore: MoodRelationsStore,
    catalog: MoodTagCatalog,
    period: MoodPeriod,
    onEdit: (MoodEntry) -> Unit,
    onShowFullHistory: () -> Unit,
    /** The calendar shows the period of the page, not always the last twelve weeks. */
    heatmapDrivenByPeriod: Boolean = false,
    showsRecentSection: Boolean = true,
    analysis: MoodAnalysisEngine = MoodAnalysisEngine.live,
) {
    val presenter = rememberPageStore("mood.analysis") { MoodAnalysisPresenter() }
    val calendar = Calendar.current
    fun key(scope: MoodAnalysisRequest.Scope, periodDays: Int?) =
        MoodAnalysisKey(store.entriesRevision, scope, periodDays, dayStart = calendar.startOfDay(HLClock.now()), calendar = calendar, enrichment = store.dailySeries)
    val key = RenderKey(
        windowed = key(MoodAnalysisRequest.Scope.windowed, period.rawValue),
        fullHistory = if (heatmapDrivenByPeriod) null else key(MoodAnalysisRequest.Scope.fullHistory, null),
    )
    LaunchedEffect(key) { presenter.load(key.windowed, key.fullHistory, store.entries, analysis, store.analysisCache) }
    // The day means and the stability of the server, again when the entries change.
    LaunchedEffect(store.entriesRevision) {
        store.loadDailySeries()
        if (relationsStore.response == null) relationsStore.load()
    }
    LaunchedEffect(period) {
        delay(300.milliseconds)
        relationsStore.loadStability(days = period.rawValue)
    }

    val insights = presenter.windowed?.insights ?: MoodInsights.empty
    val patterns = relationsStore.patterns(forDays = period.rawValue)
    for (section in MoodAnalysisSection.order(hasPatterns = patterns != null, showsRecent = showsRecentSection)) {
        when (section) {
            MoodAnalysisSection.hero -> TitledSection(localizedString("Mood today")) { MoodHeroSummary(insights) }
            MoodAnalysisSection.stability ->
                MoodStabilitySection(relationsStore.stability(forDays = period.rawValue), insights.entryCount, MoodAnalysisSection.windowLabel(period))
            MoodAnalysisSection.trend -> if (MoodTrendPresence.isShown(presenter.windowed?.trend.orEmpty())) {
                TitledSection(localizedString("Trend")) { HLCard { MoodTrendChart(presenter.windowed?.trendSeries ?: MoodTrendSeries.empty) } }
            }
            MoodAnalysisSection.heatmap -> MoodHeatmapSection(
                dailyAverages = if (heatmapDrivenByPeriod) insights.dailyAverages else (presenter.fullHistory?.insights ?: MoodInsights.empty).dailyAverages,
                onSelectDay = { day ->
                    // One entry opens itself, several open the history.
                    val dayEntries = store.entries.filter { calendar.isDate(it.recordedAt, inSameDayAs = day) }
                    dayEntries.singleOrNull()?.let(onEdit) ?: if (dayEntries.isNotEmpty()) onShowFullHistory() else Unit
                },
                period = if (heatmapDrivenByPeriod) period else null,
            )
            MoodAnalysisSection.tags -> MoodTagInsightSection(insights.tagDeltas)
            MoodAnalysisSection.patterns -> MoodPatternSection(patterns.orEmpty())
            MoodAnalysisSection.recent -> MoodRecentSection(store.recents(limit = 7), store.totalCount, catalog, onEdit, onShowFullHistory)
        }
    }
}

@Composable
private fun TitledSection(title: String, content: @Composable () -> Unit) = MoodSectionGap {
    Column(Modifier.fillMaxWidth()) {
        HLSectionHeader(title, rank = HLSectionRank.area)
        content()
    }
}

/** A section with its header is one element of the page: the header knows the gap of the page above it and [after] below it. */
@Composable
internal fun MoodSectionGap(after: Dp = 0.dp, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalHlContainerGap provides HLContainerGap(before = HLLayout.cardGap, after = after), content = content)

/** The sections in the order of the page. */
internal enum class MoodAnalysisSection {
    hero,
    stability,
    trend,
    heatmap,
    tags,
    patterns,
    recent,
    ;

    companion object {
        fun order(hasPatterns: Boolean, showsRecent: Boolean): List<MoodAnalysisSection> = entries.filter {
            when (it) {
                patterns -> hasPatterns
                recent -> showsRecent
                else -> true
            }
        }

        /** Under the count of the entries. */
        fun windowLabel(`for`: MoodPeriod): String = when (`for`) {
            HLTimeRange.day -> localized("Today")
            HLTimeRange.week -> localized("mood.window.week")
            HLTimeRange.month -> localized("in 30 days")
            HLTimeRange.sixMonths -> localized("mood.window.sixMonths")
            HLTimeRange.year -> localized("in 1 year")
            HLTimeRange.all -> localized("All data")
        }
    }
}

internal object MoodTrendPresence {
    /** A line needs two days. */
    fun isShown(entries: List<MoodTrendChart.Entry>, calendar: Calendar = Calendar.current): Boolean = entries.mapTo(mutableSetOf()) { calendar.day(it.date) }.size >= 2
}

// omitted: section, position, recentIndex: the entrance of the host's sections one after another, which both hosts of iOS leave out
// omitted: briefingStore: the verdict of the start page comes with it, until then the arrow is grey as on a server without one
// inlined: editing, showFullHistory: onEdit and onShowFullHistory
// inlined: windowLabel, heroSection, trendSection, stabilitySection, heatmapSection, recentSection, selectDay, loadAnalysis: in the list of the sections
