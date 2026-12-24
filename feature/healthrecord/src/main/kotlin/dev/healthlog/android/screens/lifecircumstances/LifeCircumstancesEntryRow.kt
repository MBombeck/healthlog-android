package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ServerFeatures

object LifeCircumstancesEntryRow {
    /** A server that does not name it has no such page. */
    fun isOffered(features: ServerFeatures?): Boolean = features?.lifeCircumstances == true
}

/** The door to the life circumstances under "About me". */
@Composable
fun LifeCircumstancesEntryRow(features: ServerFeatures?, open: () -> Unit) {
    if (!LifeCircumstancesEntryRow.isOffered(features)) return
    HLSettingsActionRow(
        localizedString("life.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("aboutMe.row.lifeCircumstances"), icon = "figure.walk.motion",
        subtitle = localizedString("life.aboutMe.subtitle"), action = open,
    )
}
// inlined: AboutMeRouteDestination, route, LifeCircumstancesScreen, AboutMeScreen: HealthRecordDestinations
