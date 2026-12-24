package dev.healthlog.android.designsystem

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.floor

/** `.font(_:)` on a container: what texts and symbols below it are set in. */
val LocalFont = compositionLocalOf { Font.body }

/** `.foregroundStyle(_:)` on a container. Unspecified is the system's label colour. */
val LocalForegroundStyle = compositionLocalOf { Color.Unspecified }

/** The language a screen reader reads the texts below in, `languageIdentifier` on iOS. Null: that of the app. */
val LocalSpokenLanguage = compositionLocalOf<String?> { null }

/** Tells a screen reader which language to read [text] in. */
fun spoken(text: String, language: String?): AnnotatedString =
    if (language == null) AnnotatedString(text) else AnnotatedString(text, SpanStyle(localeList = LocaleList(language)))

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
) = Text(spoken(text, LocalSpokenLanguage.current), modifier, font, foregroundStyle, lineLimit, minimumScaleFactor, multilineTextAlignment, onTextLayout, truncationMode)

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

/**
 * A [Text] with something behind or before it. In SwiftUI a text that wraps is as wide as its longest line, in
 * Compose as wide as it was allowed to be: the arrow of a link would stand at the edge of the card, away from its words,
 * and a centred row would not be centred.
 */
@Composable
internal fun HuggingText(
    text: String,
    modifier: Modifier = Modifier,
    font: Font = LocalFont.current,
    foregroundStyle: Color = dev.healthlog.android.designsystem.foregroundStyle,
    multilineTextAlignment: TextAlign = TextAlign.Start,
) {
    // The text says how its lines fell while it is measured, right before the room it takes is asked for.
    val lines = remember { arrayOfNulls<TextLayoutResult>(1) }
    Text(
        text,
        modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val laid = lines[0]?.takeIf { it.lineCount > 1 }
            val left = if (laid == null) 0 else floor((0 until laid.lineCount).minOf { laid.getLineLeft(it) }).toInt()
            val right = if (laid == null) placeable.width else ceil((0 until laid.lineCount).maxOf { laid.getLineRight(it) }).toInt()
            val hugs = right - left in constraints.minWidth until placeable.width
            layout(if (hugs) right - left else placeable.width, placeable.height) { placeable.place(if (hugs) -left else 0, 0) }
        },
        font, foregroundStyle, multilineTextAlignment = multilineTextAlignment, onTextLayout = { lines[0] = it },
    )
}
