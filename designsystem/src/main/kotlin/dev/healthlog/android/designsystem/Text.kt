package dev.healthlog.android.designsystem

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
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

/** Where a text can be marked and copied, it holds nothing but its own letters. */
private val LocalTextIsSelectable = compositionLocalOf { false }

/** `.textSelection(.enabled)` */
@Composable
fun TextSelection(content: @Composable () -> Unit) =
    SelectionContainer { CompositionLocalProvider(LocalTextIsSelectable provides true, content = content) }

private val hyphenBetweenLetters = Regex("(?<=\\p{L})-(?=\\p{L})")

/**
 * This text with leave to break behind each hyphen between two letters. iOS
 * breaks "Zwei-Faktor-Authentifizierung" there; Android takes it for one word
 * and breaks it in the middle of the last part.
 */
internal fun AnnotatedString.breakingAfterHyphens(): AnnotatedString {
    val ends = hyphenBetweenLetters.findAll(text).map { it.range.last + 1 }.toList()
    if (ends.isEmpty()) return this
    val whole = this
    return buildAnnotatedString {
        var start = 0
        for (end in ends) {
            append(whole.subSequence(start, end))
            // A zero-width space.
            append('\u200B')
            start = end
        }
        append(whole.subSequence(start, whole.length))
    }
}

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
    val shown = if (lineLimit == 1 || LocalTextIsSelectable.current) text else text.breakingAfterHyphens()
    BasicText(
        text = shown,
        // Read, found and compared is the text itself.
        modifier = if (shown === text) modifier else modifier.semantics { this.text = text },
        style = style.copy(color = foregroundStyle),
        onTextLayout = onTextLayout,
        overflow = if (lineLimit == null) TextOverflow.Clip else truncationMode,
        maxLines = lineLimit ?: Int.MAX_VALUE,
        autoSize = if (lineLimit == null || minimumScaleFactor >= 1f) {
            null
        } else {
            TextAutoSize.StepBased(minFontSize = style.fontSize * minimumScaleFactor, maxFontSize = style.fontSize, stepSize = 0.25.sp)
        },
    )
}
