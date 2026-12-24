package dev.healthlog.android.screens.settings.sub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsRow
import dev.healthlog.android.designsystem.HLStatusPill
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.IntegrationOverview
import dev.healthlog.android.models.IntegrationOverviewItem
import dev.healthlog.android.screens.settings.HubRow
import dev.healthlog.android.screens.settings.IntegrationOverviewPresentation

/** The connections of the account as the server groups them: where readings come from, where messages go, and what can be added. */
@Composable
internal fun IntegrationOverviewList(overview: IntegrationOverview, deviceConnectsAppleHealth: Boolean = false, open: (HubRow.Destination) -> Unit) {
    val sources = overview.setUp(IntegrationOverviewItem.Group.source)
    val channels = overview.setUp(IntegrationOverviewItem.Group.channel)
    val addable = overview.addable
    if (sources.isNotEmpty()) {
        HLCard(
            localizedString("integration.overview.sources"), Modifier.testTag("settings.integrations.overview.sources"),
            footer = if (IntegrationOverviewPresentation.showsDeviceNote(sources)) localizedString("integration.overview.appleHealth.deviceCannotConnect") else null,
        ) { for (item in sources) key(item.id) { SetUpRow(item, deviceConnectsAppleHealth, open) } }
    }
    if (channels.isNotEmpty()) {
        HLCard(localizedString("integration.overview.channels"), Modifier.testTag("settings.integrations.overview.channels")) {
            for (item in channels) key(item.id) { SetUpRow(item, deviceConnectsAppleHealth, open) }
        }
    }
    if (addable.isNotEmpty()) {
        HLCard(localizedString("integration.overview.add"), Modifier.testTag("settings.integrations.overview.add")) {
            for (item in addable) key(item.id) { AddRow(item, deviceConnectsAppleHealth, open) }
        }
    }
}

@Composable
private fun SetUpRow(item: IntegrationOverviewItem, deviceConnectsAppleHealth: Boolean, open: (HubRow.Destination) -> Unit) = OverviewRow(
    item, deviceConnectsAppleHealth, IntegrationOverviewPresentation.metaLine(item), "settings.integrations.overview.row.${item.key}",
    IntegrationOverviewPresentation.route(item, deviceConnectsAppleHealth), open,
    trailing = { IntegrationOverviewPresentation.pill(item)?.let { HLStatusPill(it, form = HLBadge.Form.text) } },
)

@Composable
private fun AddRow(item: IntegrationOverviewItem, deviceConnectsAppleHealth: Boolean, open: (HubRow.Destination) -> Unit) = OverviewRow(
    item, deviceConnectsAppleHealth, IntegrationOverviewPresentation.addLine(item, deviceConnectsAppleHealth).ifEmpty { null }, "settings.integrations.overview.add.${item.key}",
    IntegrationOverviewPresentation.addRoute(item, deviceConnectsAppleHealth), open,
)

/** A row with a page behind it is a way there; one without only says how things are. */
@Composable
private fun OverviewRow(
    item: IntegrationOverviewItem, deviceConnectsAppleHealth: Boolean, subtitle: String?, identifier: String, destination: HubRow.Destination?,
    open: (HubRow.Destination) -> Unit, trailing: (@Composable () -> Unit)? = null,
) {
    val icon = IntegrationOverviewPresentation.icon(item.key, deviceConnectsAppleHealth)
    val title = IntegrationOverviewPresentation.name(item.key, deviceConnectsAppleHealth)
    if (destination == null) {
        HLSettingsRow(icon, title, Modifier.testTag(identifier), subtitle = subtitle, trailing = trailing)
    } else {
        HLSettingsActionRow(title, destination.presents, Modifier.testTag(identifier), icon = icon, subtitle = subtitle, trailing = trailing) { open(destination) }
    }
}

// inlined: setUpRow, addRow, statusText, deviceNote: the parts above
