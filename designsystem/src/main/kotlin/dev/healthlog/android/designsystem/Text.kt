package dev.healthlog.android.designsystem

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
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
    val broken = buildAnnotatedString {
        var start = 0
        for (end in ends) {
            append(whole.subSequence(start, end))
            // A zero-width space.
            append('\u200B')
            start = end
        }
        append(whole.subSequence(start, whole.length))
    }
    if (paragraphStyles.isEmpty()) return broken
    // Cut into pieces, a paragraph would start anew behind every hyphen.
    val paragraphs = paragraphStyles.map { it.copy(start = it.start + ends.count { end -> end <= it.start }, end = it.end + ends.count { end -> end < it.end }) }
    return AnnotatedString(broken.text, broken.spanStyles, paragraphs)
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
    val shown = if (lineLimit == 1 || LocalTextIsSelectable.current) text else text.breakingAfterHyphens()
    val digits = LocalRollingDigits.current
    val lines = remember { arrayOfNulls<TextLayoutResult>(1) }
    // Only a word too long for its line is divided, and then between its syllables. Every other stays whole.
    var breaksAWord by remember(shown, style) { mutableStateOf(false) }
    BasicText(
        text = shown,
        // Read, found and compared is the text itself.
        modifier = (if (shown === text) modifier else modifier.semantics { this.text = text })
            .then(if (digits == null) Modifier else Modifier.drawWithContent { drawRolling(digits, lines[0]) }),
        style = style.copy(color = foregroundStyle, hyphens = if (breaksAWord) Hyphens.Auto else Hyphens.None),
        onTextLayout = {
            if (digits != null) lines[0] = it
            if (it.breaksAWord()) breaksAWord = true
            onTextLayout?.invoke(it)
        },
        overflow = if (lineLimit == null) TextOverflow.Clip else truncationMode,
        maxLines = lineLimit ?: Int.MAX_VALUE,
        autoSize = if (lineLimit == null || minimumScaleFactor >= 1f) {
            null
        } else {
            // Measured, not counted: from Android 14 on a large size grows less than a small one, so half of 28 sp can be 70 % of its height.
            val smallest = with(LocalDensity.current) { (style.fontSize.toPx() * minimumScaleFactor).toSp() }
            WholeWords(smallest, largest = style.fontSize)
        },
    )
}

/**
 * `.minimumScaleFactor(_:)`: the largest size the lines have room for. A word that would lose its last letters to the
 * next line shrinks as well, where SwiftUI breaks it; "Genesungsabstan" over "d" is no label.
 */
internal data class WholeWords(private val smallest: TextUnit, private val largest: TextUnit) : TextAutoSize {
    private val step = 0.25f

    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        val fitting = with(TextAutoSize.StepBased(smallest, largest, step.sp)) { getFontSize(constraints, text) }
        var size = fitting
        while (performLayout(constraints, text, size).breaksAWord()) {
            size = (size.value - step).sp
            // Broken even at the smallest: then it may as well be read.
            if (size.value < smallest.value) return fitting
        }
        return size
    }
}

/** Whether a line ends between two letters. Scripts without spaces between their words may do that. */
private fun TextLayoutResult.breaksAWord(): Boolean = (0 until lineCount - 1).any { line ->
    val end = getLineEnd(line)
    val text = layoutInput.text
    end in 1 until text.length && text[end - 1].isOfAWord() && text[end].isOfAWord()
}

private fun Char.isOfAWord(): Boolean = isLetterOrDigit() && Character.UnicodeScript.of(code) !in setOf(
    Character.UnicodeScript.HAN, Character.UnicodeScript.HANGUL, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
)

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
