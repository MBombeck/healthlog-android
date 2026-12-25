package dev.healthlog.android.designsystem.reorder

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.localizedString

/** The grid is on the page and nothing is chosen for it. */
@Composable
fun TileGridEmptyState(modifier: Modifier = Modifier, onAddTiles: () -> Unit) = HLEmptyState(
    "square.grid.2x2",
    localizedString("No tiles shown"),
    modifier.testTag("tileGrid.emptyState"),
    actions = { HLButton(localizedString("Add tiles"), systemImage = "plus", variant = HLButton.Variant.secondary, action = onAddTiles) },
)
