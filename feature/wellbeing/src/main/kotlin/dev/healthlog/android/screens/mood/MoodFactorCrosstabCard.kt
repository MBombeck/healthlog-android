package dev.healthlog.android.screens.mood

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.FactorMetricCrosstabRow
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagCatalogL10n
import dev.healthlog.android.models.MoodTagSFSymbol
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.localized
import java.util.Locale

/** What a value did on the days a factor was rated low: said as a coincidence, never as a cause. */
@Composable
fun MoodFactorCrosstabCard(rows: List<FactorMetricCrosstabRow>, catalog: MoodTagCatalog) = RelationsCard(
    rows = rows,
    collapsedCap = 4,
    title = localizedString("mood.factorCrosstab.title"),
    subtitle = localizedString("mood.factorCrosstab.caption"),
    identifier = "insights.mood.factorCrosstab",
    id = { it.id },
) {
    MoodFactorCrosstabRowView(
        it,
        resolvedLabel = catalog.label(forTagKey = it.factor) ?: MoodTagCatalogL10n.resolve(it.labelKey),
        resolvedSymbol = MoodTagSFSymbol.symbol(forLucide = it.icon) ?: "slider.horizontal.3",
    )
}

internal object MoodFactorCrosstabRowView {
    fun associationSentence(`for`: FactorMetricCrosstabRow): String {
        val key = if (`for`.delta >= 0) "On your worse %@ days, your %@ tended to run higher." else "On your worse %@ days, your %@ tended to run lower."
        return localized(key, labelKeyHumanFallback(`for`), metricLabel(`for`.metricKey))
    }

    /** Inside a sentence only German keeps the capital. */
    private fun labelKeyHumanFallback(row: FactorMetricCrosstabRow): String {
        val label = MoodTagCatalogL10n.resolve(row.labelKey)
        return if (AppLanguage.current == AppLanguage.de) label else label.lowercase(Locale.getDefault())
    }

    fun accessibilityValue(row: FactorMetricCrosstabRow, label: String): String = localized(
        "On worse %@ days your %@ averaged %@; on better days %@. Based on %lld days each side. %@ confidence.",
        label,
        metricLabel(row.metricKey),
        formatted(row.lowAvg, row.display),
        formatted(row.highAvg, row.display),
        row.minGroupDays,
        MoodConfidencePill.label(row.confidence),
    )

    fun formatted(value: Double, display: String): String = HLValueFormat.number(value, fractionDigits = if (display == "steps") 0..0 else 1..1)

    fun metricLabel(`for`: String): String = when (`for`) {
        "sleepDuration" -> localized("sleep duration")
        "steps" -> localized("step count")
        "restingHeartRate" -> localized("resting heart rate")
        "heartRateVariability" -> localized("heart-rate variability")
        "weight" -> localized("weight")
        "bloodPressureSystolic" -> localized("blood pressure")
        else -> MoodBetterDayRowView.spelledOut(`for`)
    }
}

@Composable
internal fun MoodFactorCrosstabRowView(row: FactorMetricCrosstabRow, resolvedLabel: String, resolvedSymbol: String) = RelationRow(
    resolvedLabel, resolvedSymbol, MoodFactorCrosstabRowView.accessibilityValue(row, resolvedLabel), row.confidence, detail = MoodFactorCrosstabRowView.associationSentence(row),
)
// omitted: higherOnLowDays: nothing reads it on iOS
// inlined: visibleRows, expanded, symbol, HLCard, HLRowGlyph, MoodShowMoreLink, hlText, insights.mood.factorCrosstab.toggle: RelationsCard and RelationRow in MoodInfluenceCard.kt
// omitted: size 22: gone in iOS 1.7.3, the symbol stands in the column of HLRowGlyph
// inlined: HLSpace.md 0 of 1, HLSpace.sm 0 of 2, HLSpace.hair 0 of 1, role prose 0 of 1, role footnote 0 of 1: RelationsCard and RelationRow in MoodInfluenceCard.kt
// omitted: role factLabel 0 of 1: gone in iOS 1.7.3
