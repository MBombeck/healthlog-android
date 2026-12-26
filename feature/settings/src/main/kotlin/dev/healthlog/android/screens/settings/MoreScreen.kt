package dev.healthlog.android.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.repositories.SeizuresModule
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MeasurementsRoute
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.RecordSearchAvailability
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.VaccinationsAvailability
import dev.healthlog.android.stores.VisitsAvailability
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.stores.activeSharedRecord
import dev.healthlog.android.stores.openTimelineFromMore
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.observed

/** The More tab: every area behind one row, the share sign and the settings beside the title. */
@Composable
fun MoreScreen(container: AppContainer) = HLNavigationPage(onBack = null) {
    val openURL = LocalUriHandler.current
    val server = container.configuredServer
    HLForm {
        HLTabHeader(localizedString(MoreScreen.Layout.navigationTitle), actions = barActions(container))
        Section(header = { HLSectionHeader(localizedString(MoreScreen.Layout.clinicalSectionTitle)) }) { ClinicalSectionRows(container) }
        Section(header = { HLSectionHeader(localizedString(MoreScreen.Layout.recordsSectionTitle)) }) {
            if (MoreScreen.isTimelineAvailable(serverVersion = KnownServerVersion.observed.value)) {
                MoreRow(MoreScreen.Layout.timelineRow, HLSettingsActionRow.Presents.push) { container.appRouter.openTimelineFromMore() }
            }
            MoreRow(MoreScreen.Layout.personalRecordsRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.personalRecords }
            if (container.moduleGate.isEnabled(ModuleKey.achievements)) {
                MoreRow(MoreScreen.Layout.achievementsRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.achievements }
            }
            if (container.moduleGate.isEnabled(ModuleKey.workouts)) {
                MoreRow(MoreScreen.Layout.workoutsRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.workouts }
            }
            MoreRow(MoreScreen.Layout.measurementsRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MeasurementsRoute.picker }
        }
    }
}

/** The share sign while the module of the doctor's report is on, the search while the server has one, and the gear. */
@Composable
private fun barActions(container: AppContainer): HLTabHeaderActions {
    val items = mutableListOf<HLTabHeaderAction>()
    if (container.moduleGate.isEnabled(ModuleKey.doctorReport)) {
        items += HLTabHeaderAction.button(
            HLTabHeaderAction.Role.share, HLTabHeaderAction.shareSymbol, localizedString(MoreScreen.Layout.shareToolbarAccessibilityLabel),
            MoreScreen.Layout.shareToolbarAccessibilityIdentifier,
        ) { container.appRouter.morePath += MoreRoute.shareWithDoctor }
    }
    if (
        RecordSearchAvailability.isAvailable(
            serverVersion = KnownServerVersion.observed.value, active = container.authStore.activeSharedRecord, isRefused = container.recordSearchStore.isRefused,
        )
    ) {
        items += HLTabHeaderAction.search(localizedString("search.title"), "more.toolbar.search") { container.appRouter.morePath += MoreRoute.search }
    }
    items += HLTabHeaderAction.button(
        HLTabHeaderAction.Role.more, "gearshape", localizedString(MoreScreen.Layout.gearToolbarAccessibilityLabel),
        MoreScreen.Layout.gearToolbarAccessibilityIdentifier,
    ) { container.appRouter.morePath += SettingsRoute.root }
    return HLTabHeaderActions(items)
}

/** Swift: `clinicalSectionRows` in `MoreScreen+ClinicalSection.swift`, with the order and the gates of iOS. */
@Composable
private fun ClinicalSectionRows(container: AppContainer) {
    val openURL = LocalUriHandler.current
    val server = container.configuredServer
    val gate = container.moduleGate
    MoreRow(MoreScreen.Layout.aboutMeRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.aboutMe }
    if (container.cycleGate.isCycleTrackingAvailable) MoreRow(MoreScreen.Layout.cycleRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += WellbeingRoute.cycle }
    if (gate.isEnabled(ModuleKey.labs)) MoreRow(MoreScreen.Layout.labsRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.labs }
    if (MoreScreen.isImagingAvailable(gate.modules, featureKeys = ServerFeatureKeys.observed.value)) {
        MoreRow(MoreScreen.Layout.imagingRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.imaging }
    }
    if (VisitsAvailability.isAvailable(serverVersion = KnownServerVersion.observed.value, routeMissing = container.visitsStore.isRouteMissing)) {
        MoreRow(MoreScreen.Layout.visitsRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.visits }
    }
    if (gate.isEnabled(ModuleKey.illness)) MoreRow(MoreScreen.Layout.illnessRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.illness }
    // Off until the server says on.
    if (SeizuresModule.isAvailable(gate.modules)) MoreRow(MoreScreen.Layout.seizuresRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.seizures }
    if (
        VaccinationsAvailability.isAvailable(
            moduleEnabled = gate.isEnabled(ModuleKey.vaccinations), serverVersion = KnownServerVersion.observed.value, routeMissing = container.vaccinationsStore.isRouteMissing,
        )
    ) {
        MoreRow(MoreScreen.Layout.vaccinationsRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.vaccinations }
    }
    if (gate.isEnabled(ModuleKey.inboundDocuments)) MoreRow(MoreScreen.Layout.documentsRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.documents }
    if (gate.isEnabled(ModuleKey.nutrients)) MoreRow(MoreScreen.Layout.nutritionRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.nutrients }
    if (gate.isEnabled(ModuleKey.environment)) MoreRow(MoreScreen.Layout.environmentRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.environment }
    if (gate.isEnabled(ModuleKey.mentalHealth)) MoreRow(MoreScreen.Layout.mentalWellbeingRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += WellbeingRoute.mentalWellbeing }
    MoreRow(MoreScreen.Layout.vorsorgeRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += SettingsRoute.checkups }
    MoreRow(MoreScreen.Layout.medicalSourcesRow, HLSettingsActionRow.Presents.push) { container.appRouter.morePath += MoreRoute.medicalSources }
}

/** A row leaves the app while its area is not in it, and says so with its sign. */
@Composable
private fun MoreRow(row: MoreScreen.Layout.Row, presents: HLSettingsActionRow.Presents = HLSettingsActionRow.Presents.external, action: () -> Unit) =
    HLSettingsActionRow(
        localizedString(row.title), presents, Modifier.testTag(row.accessibilityIdentifier), icon = row.icon, subtitle = row.subtitle?.let { localizedString(it) },
        action = action,
    )

/** From `TimelineRepository.swift`: an unknown version counts as new enough. */
@Suppress("UnusedReceiverParameter")
internal fun MoreScreen.isTimelineAvailable(serverVersion: String?): Boolean = serverVersion == null || ServerVersionInfo(serverVersion).isAtLeast("1.42.0")

/** From `ImagingExam.swift`: the server names the area, and the module is not off. */
@Suppress("UnusedReceiverParameter")
internal fun MoreScreen.isImagingAvailable(modules: Map<String, Boolean>?, featureKeys: String?): Boolean =
    ServerFeatureKeys.isOpen(ServerFeatureKey.recordsImaging, stored = featureKeys) && modules?.get(ModuleKey.imaging.wireKey) != false

// omitted: DemoEndSection: the way out of the demonstration, with its package
// omitted: listsRow: a wide window moves rows into its side bar, there is none here
// omitted: serverVersion: read in place
// inlined: HLSettingsRow, hlMoreDestinations, hlTabHeaderListRow: MoreRow draws the rows, the shell hands the destinations to the stack, and the header stands in the page
