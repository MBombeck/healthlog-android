package dev.healthlog.android.screens.labs

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.labs.LabsListLayout
import dev.healthlog.android.repositories.listLayout
import dev.healthlog.android.stores.LabGroupsOpen
import dev.healthlog.android.stores.LabMarkerSection

/** The markers of one category. Without a title they are one list. */
internal fun LazyListScope.markerSection(section: LabMarkerSection, state: LabsScreenState, open: (Any) -> Unit) {
    val title = section.title
    val layout = state.store.listLayout
    val isOpen = title == null || LabGroupsOpen.isOpen(section, layout, toggled = state.openGroups)
    hlSection(
        if (isOpen) section.entries else emptyList(), key = { it.id }, headerKey = "group.${section.id}",
        header = { if (title == null) SectionGap() else GroupHeader(title, section, isOpen, layout) { state.openGroups = state.openGroups + (section.id to !isOpen) } },
    ) { entry ->
        HlRowLink({ open(LabMarkerRoute(entry)) }, Modifier.testTag("labs.byType.item")) { BiomarkerIndexRow(entry.name, entry.latest, entry.count, state.store.referenceUnit(entry.latest)) }
    }
}

/** Where the server keeps the layout of the list its categories fold. */
@Composable
private fun GroupHeader(title: String, section: LabMarkerSection, isOpen: Boolean, layout: LabsListLayout?, toggle: () -> Unit) {
    if (layout == null) return HLSectionHeader(title, rank = HLSectionRank.group)
    val value = localizedString(if (isOpen) "labs.group.open" else "labs.group.closed")
    HLLinkButton(
        title, Modifier.testTag("labs.group.${section.id}").semantics { stateDescription = value }, alignment = HLLinkButton.Alignment.leading, isExpanded = isOpen, action = toggle,
    )
}

// omitted: markerRowContent, LabMarkerTableRow, columns: the table of a wide window
// omitted: accessibilityHint: TalkBack says by itself what a double tap does
// omitted: hlPaneRow: the page beside the list of a wide window
// inlined: markerRow, HLRowButton, hlFormRowSurface: HlRowLink and hlSection
