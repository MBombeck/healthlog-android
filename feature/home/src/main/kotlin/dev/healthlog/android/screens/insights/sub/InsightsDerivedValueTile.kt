package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTileHeaderRow
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.screens.insights.InsightsDerivedCopy
import dev.healthlog.android.screens.insights.WellnessScorePresentation
import dev.healthlog.android.screens.timeline.symbol
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import kotlin.math.abs

/** A score that is no ring: a value with its unit in words. */
data class InsightsDerivedValueTileModel(val id: String, val symbol: String, val title: String, val value: String, val unit: String?, val spokenLabel: String) {
    companion object {
        /** Null where there is nothing to show. */
        fun make(dto: DerivedMetricDTO): InsightsDerivedValueTileModel? {
            val title = InsightsDerivedCopy.title(dto.metric)
            return when (dto.metric) {
                InsightsScoreCardsBlock.gaugeID -> dto.value?.let { value ->
                    val years = value.fitnessAgeDeltaYears
                    InsightsDerivedValueTileModel(
                        dto.metric, MetricKind.vo2Max.descriptor.sfSymbol, title, wholeYears(years), fitnessUnit(years), "$title, ${InsightsDerivedCopy.fitnessHeadline(years)}",
                    )
                }
                InsightsScoreCardsBlock.vascularID -> dto.value?.takeIf { InsightsScoreCardsBlock.isRenderableScore(dto) }?.let { value ->
                    val years = value.deltaYears
                    InsightsDerivedValueTileModel(
                        dto.metric, MetricKind.vascularAge.descriptor.sfSymbol, title, wholeYears(years), vascularUnit(years), "$title, ${InsightsDerivedCopy.vascularHeadline(years)}",
                    )
                }
                InsightsScoreCardsBlock.hrvBalanceID -> WellnessScorePresentation.hrvBalanceValueText(dto)?.takeIf { InsightsScoreCardsBlock.isRenderableScore(dto) }?.let { band ->
                    InsightsDerivedValueTileModel(
                        dto.metric, MetricKind.hrv.descriptor.sfSymbol, title, band, unit = null, "$title, ${InsightsDerivedCopy.hrvHeadline(dto.value?.band) ?: band}",
                    )
                }
                else -> null
            }
        }

        private fun isLevel(years: Double?): Boolean = years == null || years.rounded() == 0.0

        fun wholeYears(years: Double?): String = if (years == null || isLevel(years)) "0" else abs(years).toInt().toString()

        fun fitnessUnit(years: Double?): String = localized(if (years == null || isLevel(years)) "yr on par" else if (years < 0) "yr younger" else "yr older")

        fun vascularUnit(years: Double?): String = localized(if (years == null || isLevel(years)) "yr in line" else if (years < 0) "yr below" else "yr above")
    }
}

@Composable
fun InsightsDerivedValueTile(model: InsightsDerivedValueTileModel, modifier: Modifier = Modifier, onTap: () -> Unit) {
    val hint = localizedString("Double-tap for the breakdown")
    Button(onTap, modifier.clearAndSetSemantics {
        contentDescription = model.spokenLabel
        role = Role.Button
        testTag = "insights.scoreCard.${model.id}"
        onClick(hint) { onTap(); true }
    }, style = hlPressable(HLPressableButtonStyle.Hover.lift)) {
        HLCard(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                HLTileHeaderRow(model.symbol, model.title) {}
                Column {
                    Text(model.value, HLTextRole.tileValue, lineLimit = 1, minimumScaleFactor = 0.75f)
                    model.unit?.let { Text(it, HLTextRole.valueUnit, lineLimit = 1) }
                }
            }
        }
    }
}
