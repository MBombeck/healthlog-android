package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color

/**
 * The one place that turns an intake rate into a band and a colour. A healthy
 * rate carries no green: it is the baseline, not an achievement. Colour appears
 * only as a warning.
 */
enum class ComplianceBand {
    /** 70 % and more. */
    good,

    /** 40 to 69 %. */
    warn,

    /** Below 40 %. */
    bad,
    ;

    val color: Color
        get() = when (this) {
            good -> HLText.primary
            warn -> HLColor.statusWarn
            bad -> HLColor.statusBad
        }

    companion object {
        fun band(forPercent: Int): ComplianceBand = when {
            forPercent >= 70 -> good
            forPercent >= 40 -> warn
            else -> bad
        }

        /** Through the same whole percent, so a ratio and a percent never disagree at a boundary. Swift: `band(forRatio:)`. */
        fun bandForRatio(ratio: Double): ComplianceBand = band(forPercent = (ratio * 100).toInt())
    }
}
