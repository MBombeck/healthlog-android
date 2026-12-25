package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.screens.glp1.SideEffectChoices
import dev.healthlog.android.screens.glp1.SideEffectKind
import dev.healthlog.android.screens.glp1.SideEffectLogSheet
import dev.healthlog.android.screens.glp1.SideEffectsLogbookSection
import dev.healthlog.android.screens.glp1.SideEffectsLogbookStore

/** The logbook of side effects for a medication outside the GLP-1 class, asked about what fits it. */
@Composable
fun MedicationSideEffectsBlock(store: SideEffectsLogbookStore, medication: Medication) {
    var isAdding by remember { mutableStateOf(false) }
    SideEffectsLogbookSection(store) { isAdding = true }
    Sheet(isAdding, { isAdding = false }) {
        SideEffectLogSheet(
            SideEffectChoices.offered(store.taxonomy, builtIn = SideEffectKind.Category.offered(medication), featureKeys = ServerFeatureKeys.storedValue()),
            onSave = store::log,
        )
    }
}
