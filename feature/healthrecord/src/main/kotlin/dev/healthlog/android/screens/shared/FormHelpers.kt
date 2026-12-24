package dev.healthlog.android.screens.shared

import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** `$isOn.animation()`: the rows a switch brings make room for themselves instead of standing there at once. */
@Composable
internal fun Modifier.animatesRows(): Modifier = animateContentSize(hlAnimation(swiftUISmooth()))

/** What a free text sends: nothing instead of an empty one. */
internal fun cleaned(text: String): String? = text.trimmingWhitespacesAndNewlines().ifEmpty { null }
