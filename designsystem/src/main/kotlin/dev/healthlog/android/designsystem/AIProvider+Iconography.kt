package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color
import dev.healthlog.android.models.AIProvider

/** One colour for every provider. The symbol tells them apart. */
val AIProvider.iconTint: Color
    get() = if (this == AIProvider.unconfigured) HLText.tertiary else HLText.primary
