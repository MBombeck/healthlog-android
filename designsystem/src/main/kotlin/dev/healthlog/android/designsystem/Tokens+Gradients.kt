package dev.healthlog.android.designsystem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush

// The part of Tokens.swift that is no plain value. The rest is generated: Tokens.kt.
// omitted: hlIcon, hlMetric: in the companion of Font, with hlLargeTitle and the other text tokens
// omitted: hlLargeTitle, hlTitle1, hlTitle2, hlTitle3, hlHeadline, hlBody, hlCallout, hlSubhead, hlFootnote, hlCaption, hlCaption2: in Font.kt

/** The one colourful gradient of the app, for the coach. The same in light and dark. */
val HLColor.aiHeroGradient: List<Color>
    get() = listOf(Color(hex = 0x4C1D95), Color(hex = 0x7C3AED), Color(hex = 0xF59E0B))

/**
 * The gradients of the wellness cards: each hue sits in the outer corner of
 * its card and runs into the shared dark base at the corner nearest the middle
 * of the grid.
 */
enum class WellnessGradient {
    tagesform,
    schlaf,
    belastung,
    cardio,
    recovery,
    stress,
    vascular,
    hrvBalance,
    ;

    /** The corner that holds the shared end; the hue starts in the opposite one. */
    enum class LightCorner {
        topLeading,
        topTrailing,
        bottomLeading,
        bottomTrailing,
        ;

        /** Start and end as parts of width and height. */
        internal val gradientPoints: Pair<Offset, Offset>
            get() = when (this) {
                bottomTrailing -> Offset(0f, 0f) to Offset(1f, 1f)
                bottomLeading -> Offset(1f, 0f) to Offset(0f, 1f)
                topTrailing -> Offset(0f, 1f) to Offset(1f, 0f)
                topLeading -> Offset(1f, 1f) to Offset(0f, 0f)
            }
    }

    val lightCorner: LightCorner
        get() = when (this) {
            tagesform, recovery -> LightCorner.bottomTrailing
            schlaf, stress -> LightCorner.bottomLeading
            belastung, vascular -> LightCorner.topTrailing
            cardio, hrvBalance -> LightCorner.topLeading
        }

    val hue: Color
        get() = when (this) {
            tagesform -> HLColor.wellnessTagesformHue
            schlaf -> HLColor.wellnessSchlafHue
            belastung -> HLColor.wellnessBelastungHue
            cardio -> HLColor.wellnessCardioHue
            recovery -> HLColor.wellnessRecoveryHue
            stress -> HLColor.wellnessStressHue
            vascular -> HLColor.wellnessVascularHue
            hrvBalance -> HLColor.wellnessHrvBalanceHue
        }

    /** The hue, most of the way towards the dark card base. */
    val darkenedHue: Color
        get() = hue.blended(HLColor.wellnessGradientDark, darkenTowardBase)

    val linearGradient: Brush
        get() {
            val (start, end) = lightCorner.gradientPoints
            val tinted = darkenedHue
            val colors = listOf(tinted, tinted.blended(HLColor.wellnessGradientDark, 0.5), HLColor.wellnessGradientDark)
            return object : ShaderBrush() {
                override fun createShader(size: Size): Shader = LinearGradientShader(
                    from = Offset(start.x * size.width, start.y * size.height),
                    to = Offset(end.x * size.width, end.y * size.height),
                    colors = colors,
                    colorStops = listOf(0f, 0.5f, 1f),
                )
            }
        }

    companion object {
        internal const val darkenTowardBase = 0.72

        fun forMetricID(id: String): WellnessGradient? = when (id) {
            "READINESS" -> tagesform
            "SLEEP_SCORE" -> schlaf
            "STRAIN_SCORE" -> belastung
            "FITNESS_AGE" -> cardio
            "RECOVERY_SCORE" -> recovery
            "STRESS_SCORE" -> stress
            "VASCULAR_AGE_DELTA" -> vascular
            "HRV_BALANCE" -> hrvBalance
            else -> null
        }
    }
}
