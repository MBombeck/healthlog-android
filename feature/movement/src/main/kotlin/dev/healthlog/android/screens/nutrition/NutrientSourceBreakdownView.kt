package dev.healthlog.android.screens.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.upperLimitNote
import dev.healthlog.android.stores.NutrientLatestBreakdown

/** Where the amount of the newest day came from, and the upper limit where the server says the day is over it. Nothing is added up here. */
@Composable
fun NutrientSourceBreakdownView(breakdown: NutrientLatestBreakdown) {
    if (breakdown.isEmpty) return
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
        for (part in breakdown.parts) HLFactRow(part.source.displayName, part.amountText, Modifier.testTag("nutrients.detail.source.${part.source.rawValue}"))
        breakdown.upperLimitNote?.let {
            Text(it, Modifier.padding(top = if (breakdown.parts.isEmpty()) 0.dp else HLSpace.xxs).testTag("nutrients.detail.upperLimit"), Font.hlCaption, HLText.secondary)
        }
    }
}
