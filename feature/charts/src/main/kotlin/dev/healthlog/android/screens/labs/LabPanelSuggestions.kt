package dev.healthlog.android.screens.labs

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.services.vision.LabSpecimen
import dev.healthlog.android.util.trimmingWhitespaces

/**
 * The person's own panels as chips under the field for one. They narrow while
 * the person types; a tap takes the spelling of the server, so one panel is
 * never written two ways.
 */
@Composable
fun LabPanelSuggestionChips(panels: List<String>, text: String, onChange: (String) -> Unit) {
    val shown = LabPanelSuggestions.matches(text, panels)
    if (shown.isEmpty()) return
    val title = localizedString("biomarker.editor.panelSuggestions")
    HLFlowLayout(Modifier.semantics { contentDescription = title }) {
        for (panel in shown) HLChip(panel, LabPanelSuggestions.same(text, panel), Modifier.testTag("biomarker.editor.panelSuggestion")) { onChange(panel) }
    }
}

object LabPanelSuggestions {
    /** More chips than this turn the form into a wall. */
    const val limit = 8

    /** All of them while the field is empty, else those that hold what was typed, the ones that begin with it first. */
    fun matches(typed: String, panels: List<String>, limit: Int = LabPanelSuggestions.limit): List<String> {
        val needle = typed.trimmingWhitespaces()
        val unique = panels.distinctBy { it.lowercase() }
        if (needle.isEmpty()) return unique.take(limit)
        val hits = unique.filter { LabSpecimen.fold(needle) in LabSpecimen.fold(it) }
        return hits.sortedByDescending { it.startsWith(needle, ignoreCase = true) }.take(limit)
    }

    fun same(typed: String, panel: String): Boolean = typed.trimmingWhitespaces().equals(panel, ignoreCase = true)
}
