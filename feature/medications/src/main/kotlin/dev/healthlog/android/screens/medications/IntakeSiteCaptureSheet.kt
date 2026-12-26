package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSlotDose
import dev.healthlog.android.models.plannedDose
import dev.healthlog.android.screens.glp1.InjectionBodyMap
import dev.healthlog.android.screens.glp1.InjectionSiteRotation
import dev.healthlog.android.screens.settings.sub.SettingsInjectionSites
import dev.healthlog.android.stores.InjectionSitePrefsStore
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.recentInjectionSites
import java.time.Instant

/**
 * Asks for the site before a dose of an injection is written. Without an answer
 * nothing is written; "Skip" writes it without a site.
 */
@Composable
fun IntakeSiteCaptureSheet(
    store: MedicationsStore,
    injectionPrefs: InjectionSitePrefsStore,
    medication: Medication,
    slot: Instant? = null,
    onConfirm: (InjectionSite?) -> Unit,
) {
    var selectedSite: InjectionSite? by remember { mutableStateOf(null) }
    var recentSites by remember { mutableStateOf(emptyList<InjectionSite>()) }
    val allowed = injectionPrefs.offeredSites(medication)
    val suggested = InjectionSiteRotation.suggestNext(recentSites)?.takeIf { it in allowed }
    LaunchedEffect(Unit) {
        injectionPrefs.refresh()
        recentSites = store.recentInjectionSites(medicationID = medication.id)
    }
    HLSheetScaffold(
        localizedString("Injektionsstelle"),
        size = HLSheetSize.Standard,
        action = HLSheetAction.confirm(localizedString("meds.quick.commit")) {
            onConfirm(selectedSite)
            true
        },
        confirmIdentifier = "meds.quick.site.commit",
    ) {
        val stack = LocalHlSheetStack.current
        val manageTitle = localizedString("Injection sites")
        HLPage {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
                Image("pills.fill", font = HLTextRole.footnote.font, foregroundStyle = HLTextRole.footnote.color)
                val doseText = (slot?.let { medication.plannedDose(it, store.profileTimeZone) } ?: MedicationSlotDose.unplanned(medication)).text
                Text(if (doseText.isEmpty()) medication.name else "${medication.name}, $doseText", HLTextRole.factLabel)
            }
            HLCard {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                    HLCardLabel(localizedString("Injektionsstelle"))
                    if (suggested != null) RotationSuggestion(suggested)
                    InjectionBodyMap(allowed, recentSites.firstOrNull(), suggested, selectedSite) { site ->
                        if (site in allowed) selectedSite = if (selectedSite == site) null else site
                    }
                }
            }
            HLButton(localizedString("meds.quick.site.skip"), Modifier.testTag("meds.quick.site.skip"), variant = HLButton.Variant.secondary) { onConfirm(null) }
            HLButton(localizedString("Manage sites"), Modifier.testTag("meds.quick.site.manage"), "circle.grid.cross", HLButton.Variant.secondary) {
                stack?.push(manageTitle) { SettingsInjectionSites(injectionPrefs) }
            }
        }
    }
}

/** The site that follows in the rotation, over the sites to choose from. */
@Composable
internal fun RotationSuggestion(site: InjectionSite) = Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
    Image("arrow.triangle.2.circlepath", font = HLTextRole.footnote.font, foregroundStyle = HLText.secondary)
    Text(localizedString("Vorschlag laut Rotationsplan: %@", site.localizedLabel), HLTextRole.footnote)
}

// omitted: onCancel: the sheet closes itself
// inlined: summaryCard, bodyMapCard, effectiveAllowedSites, suggestedSite, lastUsedSite: in the sheet
// inlined: SettingsInjectionSitesScreen: SettingsInjectionSites is its content, pushed inside the sheet
// omitted: t_double_tap_to_select_36b0: TalkBack says itself how a row is chosen
