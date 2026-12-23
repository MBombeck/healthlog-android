package dev.healthlog.android.models

import androidx.compose.ui.graphics.Color
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.util.localized

/**
 * How a metric looks and is named wherever it appears. The texts are keys of
 * the string catalogue, the properties read them in the language of the moment.
 */
class MetricKindDescriptor(
    val kind: MetricKind,
    val sfSymbol: String,
    title: String,
    unitLabel: String,
    val trendPolarity: TrendPolarity,
    val renderHint: TileRenderHint,
    val supportsDrillDown: Boolean,
    val formatStyle: FormatStyle,
    emptyStateCopy: String,
    titleCompact: String = title,
    secondaryHint: String? = null,
) {
    /** Which way is better, where that is the same for everyone. */
    enum class TrendPolarity { higherIsBetter, lowerIsBetter, neutral }

    enum class TileRenderHint { scalar, dualValue, sleepDuration, audioExposure }

    enum class FormatStyle { integer, decimal1, decimal2, bloodPressureCompound, durationHM, groupedInteger, signedDecimal1 }

    private val titleKey = title
    private val titleCompactKey = titleCompact
    private val unitLabelKey = unitLabel
    private val emptyStateCopyKey = emptyStateCopy
    private val secondaryHintKey = secondaryHint

    /** Every kind stands on the same surface; the fallback of an unknown one is quiet. */
    val tint: Color get() = if (sfSymbol == "questionmark.circle") HLText.tertiary else HLSurface.secondary
    val title: String get() = localized(titleKey)
    val titleCompact: String get() = localized(titleCompactKey)
    val unitLabel: String get() = if (unitLabelKey.isEmpty()) "" else localized(unitLabelKey)
    val emptyStateCopy: String get() = localized(emptyStateCopyKey)
    val secondaryHint: String? get() = secondaryHintKey?.let { localized(it) }

    companion object
}
