package dev.healthlog.android.screens.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.localizedString

object SetupAreasStep {
    /** One area of the server's list with its symbol and the key of its name. */
    data class Area(val id: String, val symbol: String, val title: String)

    /** The server's area keys, in its order. */
    val areas = listOf(
        Area(id = "blood-pressure", symbol = "heart.text.square", title = "setup.areas.bloodPressure"),
        Area(id = "weight-body", symbol = "scalemass", title = "setup.areas.weightBody"),
        Area(id = "glucose", symbol = "drop", title = "setup.areas.glucose"),
        Area(id = "sleep", symbol = "moon", title = "setup.areas.sleep"),
        Area(id = "mood", symbol = "brain.head.profile", title = "setup.areas.mood"),
        Area(id = "cycle", symbol = "calendar", title = "setup.areas.cycle"),
        Area(id = "activity", symbol = "figure.walk", title = "setup.areas.activity"),
        Area(id = "labs", symbol = "flask", title = "setup.areas.labs"),
        Area(id = "illness", symbol = "thermometer.medium", title = "setup.areas.illness"),
    )

    /** The chosen areas in the server's order, known keys only. */
    fun ordered(selection: Set<String>): List<String> = areas.map { it.id }.filter { it in selection }
}

/** What to keep an eye on: the areas decide which modules are switched on. Any number; "Skip" keeps the defaults. */
@Composable
internal fun SetupAreasStep(answered: List<String>, isWorking: Boolean, onContinue: (List<String>) -> Unit, onSkip: () -> Unit) {
    var selection by rememberSaveable { mutableStateOf(answered) }
    SetupStepScaffold(
        symbol = "square.grid.2x2",
        title = localizedString("setup.areas.title"),
        message = localizedString("setup.areas.body"),
        isWorking = isWorking,
        canContinue = selection.isNotEmpty(),
        onContinue = { onContinue(SetupAreasStep.ordered(selection.toSet())) },
        onSkip = onSkip,
    ) {
        HLCard(layout = HLCardLayout.rows) {
            for (area in SetupAreasStep.areas) {
                key(area.id) {
                    HLChoiceRow(
                        localizedString(area.title),
                        modifier = Modifier.testTag("setup.areas.${area.id}"),
                        isSelected = area.id in selection,
                        mode = HLChoiceRow.Mode.multiple,
                    ) { selection = if (area.id in selection) selection - area.id else selection + area.id }
                }
            }
        }
    }
}

// omitted: seeded: the selection starts with the answer and is kept over a new page
