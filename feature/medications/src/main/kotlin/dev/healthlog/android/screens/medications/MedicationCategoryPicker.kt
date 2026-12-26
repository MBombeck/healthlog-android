package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.displayName
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.categoryLabelLimit
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.prefixCharacters

/** The category row of both forms, and the name of a new category under it. */
@Composable
fun MedicationCategoryPicker(pick: MedicationCategoryPick, onPick: (MedicationCategoryPick) -> Unit, model: MedicationCategoriesModel, repo: MedicationsRepository?) {
    LaunchedEffect(Unit) { model.load(repo) }
    HLFormPicker(
        localizedString("Category"), pick, onPick, MedicationCategoryPick.options(own = model.own, current = pick), Modifier.testTag("med.form.category"),
    ) { it.displayName }
    if (pick != MedicationCategoryPick.new) return
    HLFormField(localizedString("medications.category.name.label")) {
        TextField(
            localizedString("medications.category.name.placeholder"),
            model.newName,
            { model.newName = it.prefixCharacters(MedicationsRepository.categoryLabelLimit) },
            Modifier.testTag("med.form.category.name"),
        )
    }
}
