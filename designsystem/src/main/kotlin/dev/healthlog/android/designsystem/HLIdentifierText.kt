package dev.healthlog.android.designsystem

import android.content.ClipData
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign

object HLIdentifierText {
    val breakAfter: Set<Char> = setOf('/', '.', '_', '-', '?', '&', '=', ':', '@')

    /** Takes no room and may end a line. */
    const val breakMark = '​'

    /** A line ends only behind a sign that parts the identifier, never with a hyphen that is not in it. */
    fun breakable(identifier: String): String = buildString(identifier.length * 2) {
        identifier.forEachIndexed { index, character ->
            append(character)
            if (character in breakAfter && index < identifier.lastIndex) append(breakMark)
        }
    }

    /** What is copied is the identifier, without the marks. */
    fun copied(shown: String): String = shown.replace(breakMark.toString(), "")
}

/**
 * An address, a token, a code: something a person types off or copies. It can
 * be selected, and it is read as it is.
 */
@Composable
fun HLIdentifierText(
    identifier: String,
    modifier: Modifier = Modifier,
    style: Font.TextStyle = Font.TextStyle.subheadline,
    monospaced: Boolean = false,
    alignment: TextAlign = TextAlign.Start,
    ink: Color = HLText.primary,
) {
    val clipboard = LocalClipboard.current
    CompositionLocalProvider(LocalClipboard provides remember(clipboard) { WithoutMarks(clipboard) }) {
        SelectionContainer {
            Text(
                HLIdentifierText.breakable(identifier),
                modifier.semantics { contentDescription = identifier },
                font = Font.system(style, weight = Font.Weight.regular).let { if (monospaced) it.monospaced() else it },
                foregroundStyle = ink,
                multilineTextAlignment = alignment,
            )
        }
    }
}

private class WithoutMarks(private val clipboard: Clipboard) : Clipboard by clipboard {
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val shown = clipEntry?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
        clipboard.setClipEntry(if (shown == null) clipEntry else ClipEntry(ClipData.newPlainText("", HLIdentifierText.copied(shown.toString()))))
    }
}

// inlined: trailing: the parameter `alignment`
// omitted: paragraphStyle, HLIdentifierTextView, HLIdentifierUITextView, makeUIView, updateUIView, copy: UITextView; Compose breaks at the mark and nowhere else by itself
