// Written by port/tokens.py from Tokens.swift. Do not edit.
package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object HLColor {
    val cyan: Color get() = Color(hex = 0x8BE9FD)
    val green: Color get() = Color(hex = 0x50FA7B)
    val orange: Color get() = Color(hex = 0xFFB86C)
    val red: Color get() = Color(hex = 0xFF5555)
    val yellow: Color get() = Color(hex = 0xF1FA8C)
    val inkGraphite: Color get() = HLColorAssets.InkGraphite.color
    val inkScrim: Color get() = HLColorAssets.InkScrim.color
    val aiHeroInk: Color get() = Color.White
    val aiHeroScrim: Color get() = Color.Black
    // omitted: aiHeroGradient: a list of colours in Tokens+Gradients.kt
    val recordHeroInk: Color get() = Color.White
    val recordHeroScrim: Color get() = Color.Black
    val wellnessGradientLight: Color get() = Color(hex = 0xFBF5EC)
    val wellnessGradientDark: Color get() = Color(hex = 0x23262F)
    val wellnessTileGlow: Color get() = Color.White.opacity(0.06)
    val wellnessTileBorder: Color get() = Color.White.opacity(0.10)
    val wellnessTagesformHue: Color get() = Color(hex = 0x2FA85A)
    val wellnessSchlafHue: Color get() = Color(hex = 0x1E3A8A)
    val wellnessBelastungHue: Color get() = Color(hex = 0x6D4AC4)
    val wellnessCardioHue: Color get() = Color(hex = 0x0E8C82)
    val wellnessRecoveryHue: Color get() = Color(hex = 0xE0A94F)
    val wellnessStressHue: Color get() = Color(hex = 0xC65B5B)
    val wellnessVascularHue: Color get() = Color(hex = 0x9A6BC4)
    val wellnessHrvBalanceHue: Color get() = Color(hex = 0x4A8FB0)
    val wellnessRingInk: Color get() = Color(hex = 0x2C2C2E)
    val background: Color get() = HLColorAssets.Background.color
    val backgroundEleva: Color get() = HLColorAssets.BackgroundElevated.color
    val surface: Color get() = HLColorAssets.Surface.color
    val surfaceElevated: Color get() = HLColorAssets.SurfaceElevated.color
    val separator: Color get() = HLColorAssets.Separator.color
    val surfaceCanonicalDracula: Color get() = Color(hex = 0x282A36)
    const val useCanonicalDraculaBackground = false
    val canvasBackground: Color get() = if (useCanonicalDraculaBackground) surfaceCanonicalDracula else background
    val textPrimary: Color get() = HLColorAssets.TextPrimary.color
    val textSecondary: Color get() = HLColorAssets.TextSecondary.color
    val textTertiary: Color get() = HLColorAssets.TextTertiary.color
    val statusOK: Color get() = HLColorAssets.StatusOK.color
    val statusWarn: Color get() = HLColorAssets.StatusWarn.color
    val statusBad: Color get() = HLColorAssets.StatusBad.color
    val statusBadFill: Color get() = HLColorAssets.StatusBadFill.color
    val statusBadFillControl: Color get() = Color.Black.opacity(0.18)
    val skipBeam: Color get() = Color(red = 0.71f, green = 0.40f, blue = 0.11f)
    val sleepStageAwake: Color get() = HLColorAssets.SleepStageAwake.color
    val sleepStageREM: Color get() = HLColorAssets.SleepStageREM.color
    val sleepStageCore: Color get() = HLColorAssets.SleepStageCore.color
    val sleepStageDeep: Color get() = HLColorAssets.SleepStageDeep.color
    val sleepStageInBed: Color get() = HLColorAssets.SleepStageInBed.color
    val sleepStageAsleep: Color get() = HLColorAssets.SleepStageAsleep.color
}

object HLIconSize {
    val xs: Dp = 11.dp
    val sm: Dp = 13.dp
    val md: Dp = 15.dp
    val lg: Dp = 20.dp
    val hero: Dp = 28.dp
    val display: Dp = 36.dp
    val cover: Dp = 56.dp
    val rowAction: Dp = md
    val chip: Dp = sm
    val statusDot: Dp = xs
}
