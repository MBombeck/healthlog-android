package dev.healthlog.android.screens.insights.sub

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

/** Why there is no sleep score yet. */
enum class SleepScoreGap(override val rawValue: String) : RawRepresentable {
    fewNights("few_nights"),
    noMainSleep("no_main_sleep"),
    ;

    fun reasonLine(nights: Int?, minimum: Int?): String = when (this) {
        fewNights ->
            if (nights == null || minimum == null || nights < 0 || minimum <= nights) localized("sleep.score.gap.fewNightsPlain") else localized("sleep.score.gap.fewNights %lld %lld", minimum, nights)
        noMainSleep -> localized("sleep.score.gap.noMainSleep")
    }
}
