package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.LabeledContent
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.cycle.CycleGoal
import dev.healthlog.android.models.cycle.CyclePrefsPatch
import dev.healthlog.android.models.cycle.CycleSecondarySymptom
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.stores.CycleStore
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

internal object CycleAdvancedSettingsSheet {
    val cycleRange = 15..60
    val periodRange = 1..15
    val lutealRange = 10..16

    /** Empty lets the server find it out. Null is a number it does not take. */
    fun patchField(text: String, range: IntRange): RecordPatchField<Int>? {
        val trimmed = text.trimmingWhitespacesAndNewlines()
        if (trimmed.isEmpty()) return RecordPatchField.Clear
        return trimmed.swiftInt()?.takeIf { it in range }?.let { RecordPatchField.Set(it) }
    }

    fun goalLabel(value: CycleGoal): String = when (value) {
        CycleGoal.generalHealth -> "cycle.settings.goal.generalHealth"
        CycleGoal.avoidPregnancy -> "cycle.settings.goal.avoidPregnancy"
        CycleGoal.tryingToConceive -> "cycle.settings.goal.tryingToConceive"
        CycleGoal.perimenopause -> "cycle.settings.goal.perimenopause"
        CycleGoal.off -> "cycle.settings.goal.off"
    }

    fun secondarySymptomLabel(value: CycleSecondarySymptom): String = when (value) {
        CycleSecondarySymptom.mucus -> "cycle.settings.secondarySymptom.mucus"
        CycleSecondarySymptom.cervix -> "cycle.settings.secondarySymptom.cervix"
    }
}

/** The `@State` of the sheet, filled from the profile. */
private class CycleAdvancedSettingsState(private val store: CycleStore) {
    private val profile = store.profile
    var goal by mutableStateOf(profile?.goalValue ?: CycleGoal.generalHealth)
    var predictionEnabled by mutableStateOf(profile?.predictionEnabled ?: true)
    var rawChartMode by mutableStateOf(profile?.rawChartMode ?: false)
    var typicalCycleLength by mutableStateOf(profile?.typicalCycleLength?.toString().orEmpty())
    var typicalPeriodLength by mutableStateOf(profile?.typicalPeriodLength?.toString().orEmpty())
    var lutealPhaseLength by mutableStateOf(profile?.lutealPhaseLength?.toString().orEmpty())
    var secondarySymptom by mutableStateOf(profile?.secondarySymptomValue ?: CycleSecondarySymptom.mucus)
    var sensitiveCategoryEncryption by mutableStateOf(profile?.sensitiveCategoryEncryption ?: false)
    var discreetNotifications by mutableStateOf(profile?.discreetNotifications ?: false)
    var error: String? by mutableStateOf(null)

    /** True when the sheet may close. */
    suspend fun save(): Boolean {
        val cycle = CycleAdvancedSettingsSheet.patchField(typicalCycleLength, CycleAdvancedSettingsSheet.cycleRange)
        val period = CycleAdvancedSettingsSheet.patchField(typicalPeriodLength, CycleAdvancedSettingsSheet.periodRange)
        val luteal = CycleAdvancedSettingsSheet.patchField(lutealPhaseLength, CycleAdvancedSettingsSheet.lutealRange)
        if (cycle == null || period == null || luteal == null) {
            error = localized("cycle.settings.validation.error")
            return false
        }
        error = null
        val patch = CyclePrefsPatch(
            goal = goal,
            rawChartMode = rawChartMode,
            typicalCycleLength = cycle,
            typicalPeriodLength = period,
            lutealPhaseLength = luteal,
            predictionEnabled = predictionEnabled,
            discreetNotifications = discreetNotifications,
            sensitiveCategoryEncryption = sensitiveCategoryEncryption,
            secondarySymptom = secondarySymptom,
        )
        if (store.updatePreferences(patch)) return true
        error = store.lastError ?: localized("cycle.settings.save.error")
        return false
    }
}

/**
 * What the forecast is made for and from, what counts as a sign, and how much
 * a notification may say: with the discreet notifications the server writes
 * its messages without a word about the cycle.
 */
@Composable
internal fun CycleAdvancedSettingsSheet(store: CycleStore, calendarPage: String?) {
    val openURL = LocalUriHandler.current
    val state = remember { CycleAdvancedSettingsState(store) }
    HLSheetScaffold(localizedString("cycle.settings.title"), action = HLSheetAction.save { state.save() }) {
        HLForm {
            Section(header = { HLSectionHeader(localizedString("cycle.settings.goal.header")) }) {
                HLFormPicker(localizedString("cycle.settings.goal.label"), state.goal, { state.goal = it }, CycleGoal.entries) { localizedString(CycleAdvancedSettingsSheet.goalLabel(it)) }
                Toggle(state.predictionEnabled, { state.predictionEnabled = it }) { HLRowTitle(localizedString("cycle.settings.prediction.label")) }
                Toggle(state.rawChartMode, { state.rawChartMode = it }) { HLRowTitle(localizedString("cycle.settings.rawMode.label")) }
            }
            Section(header = { HLSectionHeader(localizedString("cycle.settings.priors.header")) }) {
                NumberField("cycle.settings.typicalCycleLength.label", state.typicalCycleLength, { state.typicalCycleLength = it }, CycleAdvancedSettingsSheet.cycleRange)
                NumberField("cycle.settings.typicalPeriodLength.label", state.typicalPeriodLength, { state.typicalPeriodLength = it }, CycleAdvancedSettingsSheet.periodRange)
                NumberField("cycle.settings.lutealPhaseLength.label", state.lutealPhaseLength, { state.lutealPhaseLength = it }, CycleAdvancedSettingsSheet.lutealRange)
            }
            Section(
                header = { HLSectionHeader(localizedString("cycle.settings.secondarySymptom.header")) },
                footer = { Text(localizedString("cycle.settings.secondarySymptom.footer")) },
            ) {
                HLAdaptiveSegmentedPicker(
                    localizedString("cycle.settings.secondarySymptom.label"), CycleSecondarySymptom.entries, state.secondarySymptom, { state.secondarySymptom = it },
                    { localizedString(CycleAdvancedSettingsSheet.secondarySymptomLabel(it)) },
                )
            }
            Section(header = { HLSectionHeader(localizedString("cycle.settings.privacy.header")) }) {
                Toggle(state.sensitiveCategoryEncryption, { state.sensitiveCategoryEncryption = it }) { HLRowTitle(localizedString("cycle.settings.sensitiveEncryption.label")) }
                Toggle(state.discreetNotifications, { state.discreetNotifications = it }) { HLRowTitle(localizedString("cycle.settings.discreetNotifications.label")) }
            }
            if (calendarPage != null) {
                Section {
                    HLSettingsActionRow(
                        localizedString("cycle.settings.calendar.title"), HLSettingsActionRow.Presents.external, Modifier.testTag("cycle.settings.calendar"),
                        icon = "calendar", subtitle = localizedString("cycle.settings.calendar.hint"),
                    ) { openURL.openUri(calendarPage) }
                }
            }
            state.error?.let { Section { HLFormErrorText(it) } }
        }
    }
}

/** The label at the leading edge, the number at the trailing one. An empty field says that the server finds it out. */
@Composable
private fun NumberField(title: String, text: String, onChange: (String) -> Unit, range: IntRange) {
    val label = localizedString(title)
    val hint = localizedString("cycle.settings.range.hint", range.first, range.last)
    val automatic = localizedString("cycle.settings.priors.automatic")
    LabeledContent({ HLRowTitle(label) }) {
        TextField(
            automatic, text, { typed -> onChange(typed.filter { it.isDigit() }) },
            Modifier.semantics {
                contentDescription = label
                stateDescription = text.ifEmpty { automatic } + ", " + hint
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            multilineTextAlignment = TextAlign.End,
        )
    }
}

// omitted: AppleHealthIntegrationDetailScreen, heart.text.square, t_apple_health_a2ea, cycle.settings.appleHealth: the way to the health data of the phone, with the sync module
// omitted: size 120: the number takes what its label leaves over
// inlined: loadProfile, numberField: the state is made from the profile
// inlined: CycleCalendarPage, authStore: WellbeingDestinations.kt hands the address in
