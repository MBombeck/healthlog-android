package dev.healthlog.android.screens.sharing

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.services.pdf.ReportLocale
import dev.healthlog.android.stores.UnifiedSharingStore
import dev.healthlog.android.util.AppLanguage

/** Few people print for a doctor in another language, so the choice folds out below a line. It stands open while it differs from the language of the app. */
@Composable
internal fun UnifiedSharingReportLanguageSection(store: UnifiedSharingStore) {
    var isExpanded by rememberSaveable { mutableStateOf(store.reportLanguage != ReportLocale.of(AppLanguage.current)) }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterHorizontally) {
        HLLinkButton(localizedString("Advanced"), Modifier.testTag("sharing.unified.advanced"), isExpanded = isExpanded) { isExpanded = !isExpanded }
        AnimatedVisibility(isExpanded) {
            HLCard {
                HLFormPicker(
                    localizedString("sharing.unified.reportLanguage.label"), store.reportLanguage, { store.reportLanguage = it }, ReportLocale.offered,
                    Modifier.testTag("sharing.unified.reportLanguage"),
                ) { it.endonym }
            }
        }
    }
}

// inlined: rowLayout, advancedToggle, HLRowTitle: HLFormPicker and the link above
// inlined: easeInOut 0.25: AnimatedVisibility
// inlined: HLSpace.xs 0 of 1, HLSpace.sm 0 of 1: HLFormPicker
