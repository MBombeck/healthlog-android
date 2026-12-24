package dev.healthlog.android.designsystem

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp

/** `.font(_:)` on a container: what texts and symbols below it are set in. */
val LocalFont = compositionLocalOf { Font.body }

/** `.foregroundStyle(_:)` on a container. Unspecified is the system's label colour. */
val LocalForegroundStyle = compositionLocalOf { Color.Unspecified }

/** The colour a text or symbol without a colour of its own takes. */
val foregroundStyle: Color
    @Composable @ReadOnlyComposable
    get() = LocalForegroundStyle.current.takeOrElse { SystemColor.label }

/** `.font(_:)` and `.foregroundStyle(_:)` for everything in [content]. */
@Composable
fun TextEnvironment(font: Font = LocalFont.current, foregroundStyle: Color = LocalForegroundStyle.current, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalFont provides font, LocalForegroundStyle provides foregroundStyle, content = content)

/**
 * SwiftUI's `Text`. The modifiers that only make sense on a text are
 * parameters: `.font`, `.foregroundStyle`, `.lineLimit`, `.minimumScaleFactor`,
 * `.multilineTextAlignment`. A text with a role is `Text(text, HLTextRole.rowTitle)`.
 */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    font: Font = LocalFont.current,
    foregroundStyle: Color = dev.healthlog.android.designsystem.foregroundStyle,
    lineLimit: Int? = null,
    minimumScaleFactor: Float = 1f,
    multilineTextAlignment: TextAlign = TextAlign.Start,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    /** Where a line that does not fit is cut, `.truncationMode(_:)`. */
    truncationMode: TextOverflow = TextOverflow.Ellipsis,
) = Text(AnnotatedString(text), modifier, font, foregroundStyle, lineLimit, minimumScaleFactor, multilineTextAlignment, onTextLayout, truncationMode)

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    font: Font = LocalFont.current,
    foregroundStyle: Color = dev.healthlog.android.designsystem.foregroundStyle,
    lineLimit: Int? = null,
    minimumScaleFactor: Float = 1f,
    multilineTextAlignment: TextAlign = TextAlign.Start,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    /** Where a line that does not fit is cut, `.truncationMode(_:)`. */
    truncationMode: TextOverflow = TextOverflow.Ellipsis,
) {
    val style = font.textStyle(multilineTextAlignment)
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = foregroundStyle),
        onTextLayout = onTextLayout,
        overflow = if (lineLimit == null) TextOverflow.Clip else truncationMode,
        maxLines = lineLimit ?: Int.MAX_VALUE,
        autoSize = if (lineLimit == null || minimumScaleFactor >= 1f) {
            null
        } else {
            // Measured, not counted: from Android 14 on a large size grows less than a small one, so half of 28 sp can be 70 % of its height.
            val smallest = with(LocalDensity.current) { (style.fontSize.toPx() * minimumScaleFactor).toSp() }
            TextAutoSize.StepBased(minFontSize = smallest, maxFontSize = style.fontSize, stepSize = 0.25.sp)
        },
    )
}
