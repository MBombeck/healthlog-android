package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

object HLInsightProse {
    /** `.lineSpacing(5)`: this much more than the line of the font. */
    internal const val lineSpacing = 5f

    private val emphasis = Regex("""\*\*(.+?)\*\*|(?<![*\w])\*(?!\s)(.+?)(?<!\s)\*(?!\w)|(?<![_\w])_(?!\s)(.+?)(?<!\s)_(?!\w)""")

    /** Bold and italic of Markdown; every line break stays as it was written. A sign without its partner is a sign. */
    fun attributed(text: String): AnnotatedString = buildAnnotatedString {
        var end = 0
        for (match in emphasis.findAll(text)) {
            append(text.substring(end, match.range.first))
            val bold = match.groups[1]?.value
            if (bold != null) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(attributed(bold)) }
            } else {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(attributed(match.groups[2]?.value ?: match.groups[3]?.value.orEmpty())) }
            }
            end = match.range.last + 1
        }
        append(text.substring(end))
    }
}

/** A text the server wrote, so that it reads: its paragraphs, its emphasis, and room between the lines. */
@Composable
fun HLInsightProse(text: String, modifier: Modifier = Modifier, font: Font = Font.hlBody, color: Color = HLText.secondary) {
    // Both in parts of the text size, so they grow together.
    val line = font.textStyle().lineHeight.value + HLInsightProse.lineSpacing / font.shownSize.value
    val spaced = buildAnnotatedString {
        withStyle(ParagraphStyle(lineHeight = line.em)) { append(HLInsightProse.attributed(text)) }
    }
    Text(spaced, modifier, font, color)
}
