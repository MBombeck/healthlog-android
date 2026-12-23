// Written by port/tokens.py from Tokens+Surfaces.swift. Do not edit.
package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color

object HLSurface {
    val primary: Color get() = HLColorAssets.SurfacePrimary.color
    val secondary: Color get() = HLColorAssets.SurfaceSecondary.color
    val tertiary: Color get() = HLColorAssets.SurfaceTertiary.color
}

object HLAccent {
    val primary: Color get() = HLText.primary
    val pressed: Color get() = HLText.primary.opacity(0.7)
    val userBrandTint: Color get() = HLText.primary
}

object HLText {
    val primary: Color get() = HLColorAssets.TextPrimaryMono.color
    val secondary: Color get() = HLColorAssets.TextSecondaryMono.color
    val tertiary: Color get() = HLColorAssets.TextTertiaryMono.color
}

// omitted: hlBackground, hlBackgroundElevated, hlSurface, hlSurfaceElevated: second names of values in HLColor
