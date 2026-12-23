package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.unit.Dp

/** `@ScaledMetric(relativeTo:)`: a length that grows like a text of [relativeTo]. */
@Composable
@ReadOnlyComposable
fun scaledMetric(value: Dp, relativeTo: Font.TextStyle = Font.TextStyle.body): Dp = value * (Font.system(relativeTo).shownSize.value / relativeTo.size)
