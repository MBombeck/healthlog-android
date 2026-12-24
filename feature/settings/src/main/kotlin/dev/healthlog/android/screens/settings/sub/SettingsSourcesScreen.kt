package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.settings.CenteredProgress
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.SourcePriorityRow

/** Which source wins where several measure the same thing. */
@Composable
fun SettingsSourcesScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.sourcePriorityStore
    val path = LocalNavigationPath.current
    val edit: () -> Unit = { path?.add(SettingsRoute.sourcePriorityEditor) }
    LaunchedEffect(Unit) { if (store.ladder == null) store.load() }
    HLNavigationPage(onBack, title = localizedString("Source priority")) {
        HLPage {
            if (!store.isLoading && store.metricEntries.isEmpty()) {
                HLEmptyState(
                    "list.number", localizedString("settings.sources.priority.empty.title"), Modifier.testTag("settings.sources.priority.empty"),
                    localizedString("settings.sources.priority.empty.message"),
                ) {
                    HLButton(
                        localizedString("Edit order"), Modifier.testTag("settings.sources.priority.edit"), systemImage = "slider.horizontal.3",
                        variant = HLButton.Variant.secondary, action = edit,
                    )
                }
                return@HLPage
            }
            HLCard(localizedString("Source priority")) {
                if (store.isLoading && store.ladder == null) {
                    CenteredProgress(Modifier.padding(vertical = HLSpace.sm))
                    return@HLCard
                }
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                    for (row in store.metricEntries) key(row.metricKey) { PriorityRow(row) }
                    HLSettingsActionRow(
                        localizedString("Edit order"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.sources.priority.edit"),
                        icon = "slider.horizontal.3", action = edit,
                    )
                }
            }
        }
    }
}

@Composable
private fun PriorityRow(row: SourcePriorityRow) {
    val title = localizedString(row.label)
    val spoken = "$title: ${row.sources.joinToString(", ") { SourcePriorityRow.localizedLabel(forSource = it) }}"
    Column(Modifier.clearAndSetSemantics { contentDescription = spoken }, Arrangement.spacedBy(HLSpace.xs)) {
        HLRowTitle(title)
        row.sources.forEachIndexed { index, source ->
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                RankText(index + 1)
                HLRowGlyph(SourcePriorityRow.iconName(forSource = source))
                Text(SourcePriorityRow.localizedLabel(forSource = source), HLTextRole.prose, Modifier.weight(1f))
            }
        }
    }
}

/** "3." in digits of one width, so the names under each other begin in one line. */
@Composable
internal fun RankText(rank: Int) =
    Text("$rank.", Modifier.widthIn(min = 20.dp), HLTextRole.rowTitle.font.monospacedDigit(), HLText.tertiary, lineLimit = 1)

// inlined: priorityLadderCard, priorityRow, HLButtonLabel, ProgressView: the parts above
// inlined: SourcePriorityEditorScreen: pushed as a route, HlMoreDestinations opens it
// inlined: hlPressable: HLButton
// inlined: HLSpace.xs 1 of 2: the name and its sources stand in one column, both gaps are the same
