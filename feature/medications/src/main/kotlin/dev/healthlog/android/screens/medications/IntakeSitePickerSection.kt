package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.screens.glp1.InjectionSiteRotation

/** The sites as chips, on the page that confirms one dose. */
@Composable
fun IntakeSitePickerSection(allowed: List<InjectionSite>, recentSites: List<InjectionSite>, selected: InjectionSite?, onSelect: (InjectionSite?) -> Unit) {
    val suggested = InjectionSiteRotation.suggestNext(recentSites)?.takeIf { it in allowed }
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
            HLCardLabel(localizedString("Injektionsstelle"))
            if (suggested != null) RotationSuggestion(suggested)
            val recommended = localizedString("Empfohlene Stelle laut Rotationsplan")
            HLFlowLayout {
                for (site in allowed) key(site) {
                    HLChip(
                        site.localizedLabel,
                        isSelected = selected == site,
                        modifier = Modifier.testTag("meds.quick.site.${site.rawValue}"),
                        spokenTitle = if (suggested == site) "${site.localizedLabel}, $recommended" else null,
                        systemImage = if (suggested == site) "arrow.triangle.2.circlepath" else null,
                    ) { onSelect(if (selected == site) null else site) }
                }
            }
        }
    }
}
