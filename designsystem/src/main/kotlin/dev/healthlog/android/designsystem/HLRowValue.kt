package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign

object HLRowValue {
    /** Which kind of value the row shows. Only the ink tells them apart. */
    enum class Emphasis {
        /** A reading the row is about: primary ink. */
        reading,

        /** A setting or a fact about the app: secondary ink. */
        setting,
        ;

        val font: Font get() = Font.hlSubhead.weight(Font.Weight.semibold)
        val tint: Color
            get() = when (this) {
                reading -> HLText.primary
                setting -> HLText.secondary
            }
    }
}

/**
 * The value at the right edge of a row, for values that arrive as text: as
 * large as the row title and one weight heavier, with digits of equal width. A
 * status stands under it as text. Each takes one line; at the accessibility
 * sizes, where the row puts them under its title, they wrap.
 */
@Composable
fun HLRowValue(
    value: String?,
    modifier: Modifier = Modifier,
    emphasis: HLRowValue.Emphasis = HLRowValue.Emphasis.reading,
    status: HLRowStatus? = null,
    tint: Color = emphasis.tint,
    note: String? = null,
) {
    val leading = LocalDynamicTypeSize.current.isAccessibilitySize
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(HLSpace.xxs),
        horizontalAlignment = if (leading) Alignment.Start else Alignment.End,
    ) {
        if (value != null) {
            val language = LocalSpokenLanguage.current
            val quiet = SpanStyle(HLText.secondary, fontWeight = FontWeight.Normal)
            Text(
                if (note == null) spoken(value, language) else spoken(value, language) + AnnotatedString(" $note", quiet),
                font = emphasis.font.monospacedDigit(),
                foregroundStyle = tint,
                lineLimit = if (leading) null else 1,
                multilineTextAlignment = if (leading) TextAlign.Start else TextAlign.End,
            )
        }
        if (status != null) status.Badge()
    }
}
