package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLRowValue
import dev.healthlog.android.designsystem.HLSettingsIconChip
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.lifecircumstances.LifeCircumstances
import dev.healthlog.android.models.lifecircumstances.LifeFactValue
import dev.healthlog.android.models.lifecircumstances.LifeSection
import dev.healthlog.android.models.lifecircumstances.LifeSectionDraft
import dev.healthlog.android.models.lifecircumstances.LifeSectionKey
import dev.healthlog.android.stores.LifeCircumstancesStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import java.time.Instant

/** One section: a row that says when it was last confirmed, and unfolds into its questions. */
@Suppress("DEPRECATION") // announceForAccessibility: that something was saved or removed stands nowhere a live region could be
@Composable
internal fun LifeSectionCard(section: LifeSection, payload: LifeCircumstances, store: LifeCircumstancesStore, canSave: Boolean) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    // Both outlive the fold: a day that was picked is not lost when the section is closed over it.
    val showsAdvanced = rememberSaveable { mutableStateOf(false) }
    val validFrom = rememberPageStore("life.validFrom.${section.key.rawValue}") { mutableStateOf(HLClock.now()) }
    val view = LocalView.current
    // As long as the page, also while another tab is in front: the answers, and the identity a second try of the same entry needs.
    val auditCModel = rememberPageStore("life.auditC.${section.key.rawValue}") { AuditCModel() }
    DisposableEffect(auditCModel, view) {
        auditCModel.announce = view::announceForAccessibility
        onDispose { auditCModel.announce = {} }
    }
    val folded = localizedString(if (isExpanded) "Expanded" else "Collapsed")
    Column(Modifier.fillMaxWidth().testTag("life.section.${section.key.rawValue}")) {
        HLRowButton({ isExpanded = !isExpanded }, Modifier.testTag("life.section.${section.key.rawValue}.header").semantics { stateDescription = folded }) {
            HLRow(
                LifeCopy.title(section.key),
                detail = section.lastConfirmedAt?.let { localizedString("life.lastConfirmed %@", HLDateFormat.date(it, HLDateFormat.Style.long)) }
                    ?: localizedString("life.notAnswered"),
                accessory = HLRowAccessory.Expand(isExpanded),
                leading = { HLSettingsIconChip(LifeCopy.symbol(section.key), HLAccent.userBrandTint) },
            )
        }
        LifeFold(isExpanded) {
            Column(Modifier.fillMaxWidth().padding(vertical = HLSpace.md), Arrangement.spacedBy(elementGap)) {
                ExpandedBody(section, payload, store, canSave, auditCModel, showsAdvanced, validFrom)
            }
        }
    }
}

/**
 * Between two elements of an open section: the 12 of the stack and 12 more. iOS puts the space under the section on a
 * list of views, and SwiftUI gives it to every one of them.
 */
private val elementGap = HLSpace.md * 2

@Composable
private fun ExpandedBody(
    section: LifeSection,
    payload: LifeCircumstances,
    store: LifeCircumstancesStore,
    canSave: Boolean,
    auditCModel: AuditCModel,
    advanced: MutableState<Boolean>,
    validFrom: MutableState<Instant>,
) {
    val identifier = "life.section.${section.key.rawValue}"
    var showsAdvanced by advanced
    if (section.reviewDue) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            LifeDerivedLine(localizedString("life.review.question"))
            HLLinkButton(
                localizedString("life.review.confirm"), Modifier.testTag("$identifier.confirm"), alignment = HLLinkButton.Alignment.leading,
                enabled = !store.isUpdatingSettings && canSave,
            ) { Task { store.confirm(section.key) } }
        }
    }
    if (section.facts.any { it.value == LifeFactValue.Unreadable }) LifeDerivedLine(localizedString("life.unreadable"), secondary = true)
    if (section.facts.any { it.value == LifeFactValue.Unsupported }) LifeDerivedLine(localizedString("life.unsupported"), secondary = true)
    Disabled(!canSave || store.savingSection != null) {
        LifeSectionFields(section, payload.derived, store.draft(section.key) ?: LifeSectionDraft(section), { store.drafts[section.key] = it }) {
            val auditC = payload.auditC
            if (section.key == LifeSectionKey.alcohol && auditC != null) AuditCSection(auditC, store, auditCModel)
        }
    }
    if (section.key.kinds.isNotEmpty()) SaveRows(section, store, canSave, identifier, validFrom)
    Column(Modifier.fillMaxWidth()) {
        HLLinkButton(localizedString("Advanced"), Modifier.testTag("$identifier.advanced"), isExpanded = showsAdvanced) { showsAdvanced = !showsAdvanced }
        LifeFold(showsAdvanced, duration = 0.25) {
            Column(Modifier.fillMaxWidth().padding(top = elementGap), Arrangement.spacedBy(elementGap)) { AISwitches(section, payload, store, canSave) }
        }
    }
}

/** Since when the answers hold, from when the new ones shall, and the save. */
@Composable
private fun SaveRows(section: LifeSection, store: LifeCircumstancesStore, canSave: Boolean, identifier: String, picked: MutableState<Instant>) {
    var validFrom by picked
    val hasChanges = store.hasChanges(section.key)
    section.validSince?.let { since ->
        LifeAdaptiveRow(localizedString("life.validSince"), Modifier.semantics(mergeDescendants = true) {}) {
            HLRowValue(HLDateFormat.date(since, HLDateFormat.Style.long), emphasis = HLRowValue.Emphasis.setting)
        }
    }
    if (hasChanges) {
        DatePicker(
            validFrom, { validFrom = it }, Modifier.testTag("$identifier.validFrom"), displayedComponents = setOf(DatePickerComponent.date), latest = HLClock.now(),
        ) { HLRowTitle(localizedString("life.newValidFrom")) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        store.sectionErrors[section.key]?.let { HLFormErrorText(it) }
        HLButton(
            localizedString("life.save"), Modifier.testTag("$identifier.save"), variant = HLButton.Variant.secondary, isLoading = store.savingSection == section.key,
            enabled = canSave && hasChanges && store.savingSection == null,
        ) {
            Task {
                val day = validFrom.takeUnless { Calendar.current.isDate(it, inSameDayAs = HLClock.now()) }
                if (store.save(section.key, validFrom = day)) validFrom = HLClock.now()
            }
        }
    }
}

@Composable
private fun AISwitches(section: LifeSection, payload: LifeCircumstances, store: LifeCircumstancesStore, canSave: Boolean) {
    val isEnabled = canSave && !store.isUpdatingSettings
    HLSettingsToggleRow(
        localizedString("life.ai.label"), description = if (section.key == LifeSectionKey.work) null else localizedString("life.ai.hint"), isOn = section.aiIncluded,
        onChange = { on -> Task { store.setAI(section.aiSection, included = on) } }, isBusy = store.isUpdatingSettings, isEnabled = isEnabled,
        accessibilityID = "life.section.${section.key.rawValue}.ai",
    )
    val shift = payload.shiftScheduleAIIncluded
    if (section.key == LifeSectionKey.work && shift != null) {
        HLSettingsToggleRow(
            localizedString("life.ai.shiftLabel"), description = localizedString("life.ai.hint"), isOn = shift,
            onChange = { on -> Task { store.setAI(LifeCircumstancesScreen.shiftAISection, included = on) } }, isBusy = store.isUpdatingSettings, isEnabled = isEnabled,
            accessibilityID = "life.section.work.aiShift",
        )
    }
}
// inlined: header, statusLine, expandedBody, reviewRow, validityRows, saveRow, advancedToggle, aiSwitches: the parts of the row
// inlined: easeInOut 0.2, easeInOut 0.25, LifeRowLabel: LifeFold and HLRowTitle
