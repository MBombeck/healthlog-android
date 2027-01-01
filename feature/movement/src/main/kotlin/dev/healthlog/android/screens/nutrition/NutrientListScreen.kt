package dev.healthlog.android.screens.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAfter
import dev.healthlog.android.designsystem.HLAsyncListPhase
import dev.healthlog.android.designsystem.HLAsyncListScreen
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonRow
import dev.healthlog.android.designsystem.HLButtonRowSize
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HLValueSize
import dev.healthlog.android.designsystem.HLValueText
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.EnergyBalanceDTO
import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.NutrientDisplay
import dev.healthlog.android.models.NutrientOverviewRowDTO
import dev.healthlog.android.models.displayName
import dev.healthlog.android.stores.NutrientStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.Task

/** Vitamins, minerals, the macros and water: the newest day of each, water to add with one tap, and above them the balance of energy. */
@Composable
fun NutrientListScreen(
    store: NutrientStore,
    /** Kept by the caller, so the page behind the row shows what the row shows. */
    energyBalance: EnergyBalanceModel,
    readEnergyBalance: suspend () -> EnergyBalanceDTO,
    onBack: () -> Unit,
    openEnergyBalance: () -> Unit,
    openNutrient: (NutrientCode) -> Unit,
) {
    val reload = suspend {
        store.load()
        // The route refuses while the module is off.
        if (store.isModuleEnabled && !store.isDisabled) energyBalance.load(readEnergyBalance)
    }
    LaunchedEffect(store) {
        reload()
        // The switch is kept on the server: it can be on although this phone never asked for the health data.
        store.prepareHealthKitAccessIfNeeded()
    }
    HLNavigationPage(onBack, title = localizedString("nutrients.list.title")) {
        val state = NutrientListScreen.emptyState(store)
        HLAsyncListScreen(
            NutrientListScreen.phase(store, retry = reload),
            refresh = reload,
            empty = { NutrientEmptyStateView(state, NutrientListScreen.windowDays(store)) { store.enableModuleAndPrepare() } },
        ) {
            WaterSection(store)
            EnergyBalanceSection(energyBalance, openEnergyBalance)
            HLAfter(energyBalance.state != EnergyBalanceModel.State.Idle) {
                Section(header = { HLSectionHeader(localizedString("nutrients.list.section.today")) }) {
                    for (row in store.rows) key(row.id) { NutrientRow(row, openNutrient) }
                }
            }
            HLSyncStatusFooter(screenLoading = store.isLoading)
        }
    }
}

object NutrientListScreen {
    /** The module that is off comes before every row: those were read while it was on. */
    fun phase(store: NutrientStore, retry: suspend () -> Unit): HLAsyncListPhase {
        val state = emptyState(store)
        return when {
            state == NutrientEmptyState.moduleOff -> HLLoadPhase.Empty
            store.rows.isNotEmpty() -> HLLoadPhase.Loaded
            store.isLoading -> HLLoadPhase.Loading
            store.lastError != null -> HLLoadPhase.Error(retry)
            state == NutrientEmptyState.preparing -> HLLoadPhase.Loading
            else -> HLLoadPhase.Empty
        }
    }

    fun emptyState(store: NutrientStore): NutrientEmptyState =
        NutrientEmptyState.resolve(isModuleEnabled = store.isModuleEnabled && !store.isDisabled, isPreparingHealthKitAccess = store.isPreparingHealthKitAccess)

    /** The server leaves out what has no value in the window, so "nothing here" speaks of the window alone. */
    fun windowDays(store: NutrientStore): Int? = store.windowDays.takeIf { emptyState(store) == NutrientEmptyState.noData && it > 0 }
}

@Composable
private fun WaterSection(store: NutrientStore) = Section(header = { HLSectionHeader(localizedString("nutrients.water.section")) }) {
    Column(Modifier.fillMaxWidth().padding(vertical = HLSpace.xs), Arrangement.spacedBy(HLSpace.sm)) {
        HLValueText(store.waterLatestAmountMl, HLUnit.Milliliters, Modifier.testTag("nutrients.water.total"), HLValueSize.tile, fractionDigits = 0..0)
        HLButtonRow(size = HLButtonRowSize.small) {
            for (amount in NutrientStore.waterQuickAddAmountsMl) {
                HLButton("+${amount.toInt()} ml", Modifier.testTag("nutrients.water.add.${amount.toInt()}"), variant = HLButton.Variant.secondary) { Task { store.addWater(amount) } }
            }
        }
    }
}

/** A nutrient this app cannot name has no page: the route behind it takes only codes it knows. */
@Composable
private fun NutrientRow(row: NutrientOverviewRowDTO, open: (NutrientCode) -> Unit) {
    if (row.nutrient == NutrientCode.unknown) {
        NutrientOverviewRowView(row, Modifier.testTag("nutrients.row.${row.id}"))
    } else {
        HlRowLink({ open(row.nutrient) }, Modifier.testTag("nutrients.row.${row.nutrient.rawValue}")) { NutrientOverviewRowView(row) }
    }
}

@Composable
private fun NutrientOverviewRowView(row: NutrientOverviewRowDTO, modifier: Modifier = Modifier) = HLRow(
    row.displayName,
    modifier,
    detail = localizedString("nutrients.row.daysWithData %lld", row.daysWithData),
    value = NutrientDisplay.formatted(row.latestAmount, wireUnit = row.unit),
)

// inlined: loadedRows, waterSection, emptyRows, onAppear, reload, reloadEnergyBalance: in the page
// inlined: HLAsyncListSkeletonRows, NutrientDetailScreen: the skeleton of the list state, and `openNutrient`
