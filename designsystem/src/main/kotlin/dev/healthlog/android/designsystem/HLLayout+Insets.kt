package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.PaddingValues

/** Page insets as one value. The measures themselves are generated: HLLayout.kt. */
val HLLayout.pageInsets: PaddingValues
    get() = PaddingValues(start = pageMargin, top = pageTop, end = pageMargin, bottom = pageBottom)
