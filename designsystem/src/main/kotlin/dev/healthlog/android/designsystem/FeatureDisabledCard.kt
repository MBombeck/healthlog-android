package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics

object FeatureDisabledCard {
    enum class Variant { hero, `inline` }
}

/** Stands where an area is switched off. Only the server's own reason is shown; without one the title stands alone. */
@Composable
fun FeatureDisabledCard(modifier: Modifier = Modifier, variant: FeatureDisabledCard.Variant = FeatureDisabledCard.Variant.inline, reason: String? = null) {
    HLCard(modifier = modifier.semantics(mergeDescendants = true) {}, style = HLCardStyle.ghost) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
            val font = when (variant) {
                FeatureDisabledCard.Variant.hero -> Font.hlTitle1
                FeatureDisabledCard.Variant.inline -> Font.hlTitle2
            }
            Image("moon.zzz", Modifier.clearAndSetSemantics {}, font.weight(Font.Weight.regular), HLText.tertiary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                Text(localizedString("feature_disabled.title"), font = Font.hlHeadline, foregroundStyle = HLText.secondary)
                if (reason != null) Text(reason, font = Font.hlSubhead, foregroundStyle = HLText.secondary)
            }
        }
    }
}
