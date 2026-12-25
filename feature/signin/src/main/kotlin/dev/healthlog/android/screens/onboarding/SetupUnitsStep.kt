package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLTextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.SetupLedger
import dev.healthlog.android.util.DeviceLocale
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.Locale

object SetupUnitsStep {
    /** What the screen sends on "Continue". */
    data class Answer(
        val displayName: String,
        val unitPreference: HLUnitPreference,
        /** Null when glucose is not one of the areas. */
        val glucoseUnit: GlucoseUnit?,
        val timezone: String,
    )

    fun asksGlucose(areas: List<String>): Boolean = "glucose" in areas

    /** The answer given before, else what the region of the device measures in. */
    fun unitPreference(answered: String?, locale: Locale): HLUnitPreference =
        HLUnitPreference.entries.fromRawValue(answered) ?: if (measuresMetric(locale)) HLUnitPreference.metric else HLUnitPreference.imperial

    /** `Locale.measurementSystem == .metric`. The United Kingdom has a system of its own there. The setting of the phone in the language tag comes first. */
    private fun measuresMetric(locale: Locale): Boolean = when (locale.getUnicodeLocaleType("ms").orEmpty()) {
        "metric" -> true
        "ussystem", "uksystem" -> false
        else -> locale.country !in setOf("US", "LR", "MM", "GB")
    }
}

/** The display name, the time zone of this device and the units, on one screen. Every field arrives filled, so "Continue" confirms them. */
@Composable
internal fun SetupUnitsStep(needs: SetupLedger.Needs, displayName: String, isWorking: Boolean, onContinue: (SetupUnitsStep.Answer) -> Unit, onSkip: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(displayName) }
    var unitPreference by rememberSaveable { mutableStateOf(SetupUnitsStep.unitPreference(answered = needs.units.unitPreference, locale = DeviceLocale.current)) }
    var glucoseUnit by rememberSaveable { mutableStateOf(if (needs.units.glucoseUnit == GlucoseUnit.mmolL.serverValue) GlucoseUnit.mmolL else GlucoseUnit.mgdL) }
    val asksGlucose = SetupUnitsStep.asksGlucose(areas = needs.areas)
    val timezone = HLClock.deviceZone().id
    SetupStepScaffold(
        symbol = "globe",
        title = localizedString("setup.units.title"),
        message = localizedString("setup.units.body"),
        isWorking = isWorking,
        onContinue = {
            onContinue(
                SetupUnitsStep.Answer(
                    displayName = name.trimmingWhitespacesAndNewlines(),
                    unitPreference = unitPreference,
                    glucoseUnit = if (asksGlucose) glucoseUnit else null,
                    timezone = timezone,
                ),
            )
        },
        onSkip = onSkip,
    ) {
        HLCard {
            Column(verticalArrangement = Arrangement.spacedBy(HLLayout.rowSpacing)) {
                HLTextField(localizedString("Display name"), name, { name = it }, HLTextField.Kind.text, Modifier.testTag("setup.units.name"))
                HLAdaptiveSegmentedPicker(
                    localizedString("setup.units.system"),
                    listOf(HLUnitPreference.metric, HLUnitPreference.imperial),
                    unitPreference,
                    { unitPreference = it },
                    { localizedString(if (it == HLUnitPreference.metric) "setup.units.metric" else "setup.units.imperial") },
                    Modifier.testTag("setup.units.system"),
                )
                if (asksGlucose) {
                    HLAdaptiveSegmentedPicker(
                        localizedString("setup.units.glucose"),
                        listOf(GlucoseUnit.mgdL, GlucoseUnit.mmolL),
                        glucoseUnit,
                        { glucoseUnit = it },
                        { localizedString(if (it == GlucoseUnit.mgdL) "setup.units.glucose.mgdl" else "setup.units.glucose.mmol") },
                        Modifier.testTag("setup.units.glucose"),
                    )
                }
            }
        }
        HLCard(footer = localizedString("setup.units.timezone.hint"), layout = HLCardLayout.rows) {
            HLRow(localizedString("setup.units.timezone"), value = timezone)
        }
    }
}

// omitted: seeded: the fields start with the answers and are kept over a new page
