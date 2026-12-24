package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import java.util.Locale

object HLEmptyValuesRow {
    /** Whether a grid this wide sums its empty metrics up: from two modules on. */
    fun stands(contentWidth: Dp): Boolean = HLLayout.stage(contentWidth) > HLLayoutStage.single

    /** How many names the line shows before it counts the rest. */
    const val shownNames = 3

    /** The names as one phrase, each once. With [more] a long list names the first [shownNames] and counts the others; a single one left over is named. */
    fun phrase(names: List<String>, locale: Locale = Locale.getDefault(), more: ((Int) -> String)? = null): String {
        val parts = names.distinct()
        val shown = if (more != null && parts.size > shownNames + 1) parts.take(shownNames) + more(parts.size - shownNames) else parts
        return LocaleFormats.current.list(shown, locale)
    }
}

/**
 * The metrics of a grid that have nothing to show, in one quiet line at its end
 * with the way to log one. A grid wide enough for two cards uses it
 * ([HLEmptyValuesRow.stands]); on the phone the grid stays as it is.
 *
 * @param names already localized, in the grid's order
 */
@Composable
fun HLEmptyValuesRow(names: List<String>, modifier: Modifier = Modifier, onLog: () -> Unit) {
    if (names.isEmpty()) return
    val line = localizedString("emptyValues.line %@", HLEmptyValuesRow.phrase(names) { localized("emptyValues.more %lld", it) })
    // Read in full: the count stands for names one cannot see.
    val spoken = localizedString("emptyValues.line %@", HLEmptyValuesRow.phrase(names))
    val text = @Composable { at: Modifier -> Text(line, HLTextRole.footnote, at.testTag("emptyValues.line").semantics { contentDescription = spoken }) }
    val log = @Composable { at: Modifier -> Box(at) { HLLinkButton(localizedString("Log"), Modifier.testTag("emptyValues.log"), alignment = HLLinkButton.Alignment.leading, action = onLog) } }
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
            text(Modifier)
            log(Modifier)
        }
    } else {
        Row(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
            text(Modifier.weight(1f).alignByBaseline())
            log(Modifier.width(IntrinsicSize.Max).alignByBaseline())
        }
    }
}
// omitted: HLAdaptiveStack: the row and the stack of it, above
