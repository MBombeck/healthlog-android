package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color

/** The four colours of a cycle, one set for paper and a lifted one for the dark. */
object CyclePhasePalette {
    enum class Phase { menstrual, follicular, ovulatory, luteal }

    /** The edge of the fertile window on light paper. */
    val fertileEdgeLight: Color get() = Color(hex = 0xA87623)

    fun tint(phase: Phase, scheme: ColorScheme): Color {
        val dark = scheme == ColorScheme.dark
        return when (phase) {
            Phase.menstrual -> Color(hex = if (dark) 0xD98069 else 0xC2674F)
            Phase.follicular -> Color(hex = if (dark) 0xE0B669 else 0xD2A24C)
            Phase.ovulatory -> Color(hex = if (dark) 0xE88B8F else 0xD96F73)
            Phase.luteal -> Color(hex = if (dark) 0xBBA0B5 else 0xA98BA0)
        }
    }

    fun soft(phase: Phase, scheme: ColorScheme, opacity: Double = 0.30): Color = tint(phase, scheme).opacity(opacity)
}
