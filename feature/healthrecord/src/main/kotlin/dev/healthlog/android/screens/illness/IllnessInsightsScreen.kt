package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatCell
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monthYear
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.models.illness.IllnessInsightsDTO
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.stores.IllnessStore
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.splitOmittingEmpty
import java.util.Locale

object IllnessInsightsScreen {
    /** A failure with nothing to show is an error, never "no episodes yet". */
    enum class Phase { loading, failed, empty, loaded }

    fun phase(hasEpisodes: Boolean, hasLoaded: Boolean, isLoading: Boolean, loadFailed: Boolean): Phase = when {
        hasEpisodes -> Phase.loaded
        !hasLoaded || isLoading -> Phase.loading
        loadFailed -> Phase.failed
        else -> Phase.empty
    }

    /** Episodes, how many are over, and the usual gap once there are enough to tell. */
    fun summaryCells(insights: IllnessInsightsDTO): List<HLStatCell> = listOfNotNull(
        HLStatCell(localized("illness.insights.stat.episodes"), HLValueFormat.number(insights.episodeCount.toDouble(), fractionDigits = 0..0)),
        HLStatCell(localized("illness.status.resolved"), HLValueFormat.number(insights.resolvedCount.toDouble(), fractionDigits = 0..0)),
        insights.typicalRecoveryGapDays?.let {
            HLStatCell(localized("illness.correlation.recoveryGap.title"), HLValueFormat.number(it, fractionDigits = 0..1), localized("illness.insights.stat.days"))
        },
    )

    /** `2026-10` as "October 2026". */
    fun monthLabel(key: String, locale: Locale = Locale.getDefault()): String {
        if (key.splitOmittingEmpty('-').size != 2) return key
        val month = ProfileDay.anchor(forKey = "$key-01") ?: return key
        return HLDateFormat.monthYear(month, locale = locale, calendar = ProfileDay.utcCalendar)
    }

    /** Small at the beginning, the rest as it is written: "HRV" stays. */
    fun midSentence(label: String): String = label.take(1).lowercase() + label.drop(1)
}

/** The look back over every episode. */
@Composable
fun IllnessInsightsScreen(store: IllnessStore, onBack: () -> Unit) {
    val load: suspend () -> Unit = { store.loadInsights(includeRecoveryGap = true) }
    val phase = IllnessInsightsScreen.phase(
        hasEpisodes = (store.insights?.episodeCount ?: 0) > 0,
        hasLoaded = store.hasLoadedInsights,
        isLoading = store.isLoadingInsights,
        loadFailed = store.insightsError != null,
    )
    LaunchedEffect(Unit) { load() }
    HLNavigationPage(onBack, title = localizedString("illness.insights.title")) {
        // A refresh that fails over a summary keeps it and says so.
        HlErrorBannerOverlay(store.insightsError.takeIf { phase == IllnessInsightsScreen.Phase.loaded }, retry = { Task { load() } }) {
            HlPullToRefresh(load) {
                HLPage {
                    HLStateContainer(
                        when (phase) {
                            IllnessInsightsScreen.Phase.loading -> HLLoadPhase.Loading
                            IllnessInsightsScreen.Phase.failed -> HLLoadPhase.Error(load)
                            IllnessInsightsScreen.Phase.empty -> HLLoadPhase.Empty
                            IllnessInsightsScreen.Phase.loaded -> HLLoadPhase.Loaded
                        },
                        skeleton = {
                            HLCard {
                                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                                    HLSkeleton(HLSkeleton.Shape.capsule, width = 200.dp, height = 20.dp)
                                    HLSkeleton(HLSkeleton.Shape.capsule, width = 140.dp, height = 14.dp)
                                }
                            }
                        },
                        empty = { HLEmptyState("chart.bar.xaxis", localizedString("illness.insights.empty.title")) },
                    ) {
                        val insights = store.insights ?: return@HLStateContainer
                        SummaryCard(insights)
                        if (insights.byType.isNotEmpty()) ByTypeCard(insights)
                        if (insights.byMonth.isNotEmpty()) ByMonthCard(insights)
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(insights: IllnessInsightsDTO) = HLCard(localizedString("Overview")) {
    HLStatGrid(IllnessInsightsScreen.summaryCells(insights))
    if (insights.typicalRecoveryGapDays != null) typicalGapDriverText(insights.gapDriverType)?.let { Text(it, HLTextRole.rowSubtitle) }
    // The usual gap is the one figure here that looks medical, so its method stands beside it.
    HLSourcesLink(MedicalSourceTopic.IllnessRecovery)
}

@Composable
private fun ByTypeCard(insights: IllnessInsightsDTO) = HLCard(localizedString("illness.insights.byType.title"), layout = HLCardLayout.rows) {
    val pairs = insights.byType.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
    for ((type, count) in pairs) key(type) { HLRow(typeLabel(type), value = HLNumberFormat.decimal(count.toDouble(), fractionDigits = 0)) }
}

@Composable
private fun ByMonthCard(insights: IllnessInsightsDTO) = HLCard(localizedString("illness.insights.byMonth.title"), layout = HLCardLayout.rows) {
    for ((month, count) in insights.byMonth.entries.sortedByDescending { it.key }) {
        key(month) { HLRow(IllnessInsightsScreen.monthLabel(month), value = HLNumberFormat.decimal(count.toDouble(), fractionDigits = 0)) }
    }
}

/** The type is the person's choice; the count keeps its row. */
private fun typeLabel(key: String): String = IllnessType.entries.fromRawValue(key)?.localizedLabel ?: ServerName.readable(key)

/** The name stands inside a sentence. English writes it small there, German keeps the noun large. */
@Composable
private fun typicalGapDriverText(type: String?): String? {
    if (type.isNullOrEmpty()) return null
    if (type.uppercase() == "FUNCTIONAL_IMPACT") return localizedString("illness.insights.typicalGap.driver.symptom")
    val label = IllnessVitalLabel.label(type) ?: return null
    return localizedString("illness.insights.typicalGap.driver", if (AppLanguage.current == AppLanguage.de) label else IllnessInsightsScreen.midSentence(label))
}

// inlined: hlRefresh: HlPullToRefresh
