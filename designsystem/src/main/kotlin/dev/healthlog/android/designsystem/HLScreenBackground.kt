package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier

/** `.hlScreenBackground()`: the one canvas every page stands on. */
fun Modifier.hlScreenBackground(): Modifier = background(HLSurface.primary)

// omitted: HLScreenBackground: the modifier hlScreenBackground
