package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.MenuPicker
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ProfilePatch
import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.screens.personalsettings.GenderOption
import dev.healthlog.android.screens.personalsettings.ProfileRejectedFieldsNotice
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SettingsStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.trimmingWhitespaces
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

object BaselineProfileStep {
    /** What the height field holds. */
    sealed interface HeightEntry {
        /** Nothing was typed. The step can be left out. */
        data object Blank : HeightEntry

        /** In centimetres. */
        data class Valid(val centimetres: Int) : HeightEntry

        /** Something was typed, and it is no height. */
        data object Invalid : HeightEntry
    }

    /** The bounds are the server's. */
    fun validateHeight(raw: String): HeightEntry {
        val trimmed = raw.trimmingWhitespaces()
        if (trimmed.isEmpty()) return HeightEntry.Blank
        val parsed = trimmed.swiftInt()?.takeIf { it in 50..300 } ?: return HeightEntry.Invalid
        return HeightEntry.Valid(parsed)
    }
}

/** The `@State` of `BaselineProfileStep` and what it does with it. */
internal class BaselineProfileStepState(private val store: SettingsStore) {
    private val profile: UserProfile? = store.profile
    var displayName by mutableStateOf(profile?.displayName.orEmpty())
    private var height by mutableStateOf(profile?.heightCmRounded?.toString().orEmpty())

    /** The message describes what is in the field, so it goes the moment the field stops saying it. */
    var heightCm: String
        get() = height
        set(value) {
            height = value
            invalidHeight = false
        }
    var hasDateOfBirth by mutableStateOf(profile?.dateOfBirth != null)
    var dateOfBirth: Instant by mutableStateOf(
        profile?.dateOfBirth?.let { CalendarDate.birthDay(ofStored = it, accountTimeZone = store.resolvedProfileTimeZone) }
            ?: HLClock.now().atZone(HLClock.zone()).minusYears(30).toInstant(),
    )
    var gender by mutableStateOf(GenderOption(serverValue = profile?.gender))
    var isSaving by mutableStateOf(false)
        private set
    var saveFailed by mutableStateOf(false)
        private set
    var invalidHeight by mutableStateOf(false)
        private set

    val minBirthDate: Instant = CalendarDate.earliestAccepted(Calendar(HLClock.zone()))

    /** Sends the fields that hold something, the same way as the profile page does. True when the setup may go on. */
    suspend fun save(): Boolean {
        // A new try starts without a verdict of the last one.
        saveFailed = false
        invalidHeight = false
        var patch = ProfilePatch()
        val trimmedName = displayName.trimmingWhitespacesAndNewlines()
        if (trimmedName.isNotEmpty()) patch = patch.copy(displayName = RecordPatchField.Set(trimmedName))
        when (val entry = BaselineProfileStep.validateHeight(heightCm)) {
            BaselineProfileStep.HeightEntry.Blank -> Unit
            is BaselineProfileStep.HeightEntry.Valid -> patch = patch.copy(heightCm = RecordPatchField.Set(entry.centimetres))
            BaselineProfileStep.HeightEntry.Invalid -> {
                invalidHeight = true
                return false
            }
        }
        if (hasDateOfBirth) patch = patch.copy(dateOfBirth = RecordPatchField.Set(dateOfBirth))
        gender.serverValue?.let { patch = patch.copy(gender = RecordPatchField.Set(it)) }
        if (patch.isEmpty) return true
        isSaving = true
        val ok = store.updateProfile(patch)
        isSaving = false
        saveFailed = !ok
        return ok
    }
}

/** Name, height, day of birth and gender. Can be left out and changed later in the profile. */
@Composable
internal fun BaselineProfileStep(container: AppContainer, onNext: () -> Unit, onSkip: () -> Unit) {
    val store = container.settingsStore
    val state = remember(store) { BaselineProfileStepState(store) }
    SetupQuestionPage(
        icon = "person.text.rectangle",
        title = localizedString("onboarding.baselineProfile.title"),
        subtitle = localizedString("onboarding.baselineProfile.subtitle"),
        name = "onboarding.baselineProfile",
        isLoading = state.isSaving,
        // The keyboard for the height has no return key.
        notices = {
            if (state.invalidHeight) SetupProblemLine(localizedString("onboarding.baselineProfile.invalidHeight"), "onboarding.baselineProfile.invalidHeight")
            val rejected = store.rejectedProfileFields
            if (state.saveFailed && rejected.isNotEmpty()) {
                // Part of it was saved: names what was not.
                ProfileRejectedFieldsNotice(rejected)
            } else if (state.saveFailed) {
                SetupProblemLine(localizedString("onboarding.save.failed"), "onboarding.baselineProfile.saveFailed")
            }
        },
        onContinue = { Task { if (state.save()) onNext() } },
        onSkip = onSkip,
    ) {
        HLCard {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                Field(
                    label = localizedString("Display name"), prompt = localizedString("onboarding.baselineProfile.name.prompt"),
                    text = state.displayName, onChange = { state.displayName = it }, keyboard = KeyboardType.Text, identifier = "onboarding.baselineProfile.name",
                )
                Divider(opacity = 0.4f)
                Field(
                    label = localizedString("Height (cm)"), prompt = localizedString("Optional"),
                    text = state.heightCm, onChange = { state.heightCm = it }, keyboard = KeyboardType.Number, identifier = "onboarding.baselineProfile.height",
                )
                Divider(opacity = 0.4f)
                Toggle(state.hasDateOfBirth, { state.hasDateOfBirth = it }, Modifier.testTag("onboarding.baselineProfile.hasDateOfBirth")) { Label(localizedString("Set date of birth")) }
                if (state.hasDateOfBirth) {
                    DatePicker(
                        state.dateOfBirth, { state.dateOfBirth = it }, Modifier.testTag("onboarding.baselineProfile.dateOfBirth"),
                        displayedComponents = setOf(DatePickerComponent.date), earliest = state.minBirthDate, latest = HLClock.now(),
                        spokenLabel = localizedString("Date of birth"),
                    ) { Label(localizedString("Date of birth")) }
                }
                Divider(opacity = 0.4f)
                // `Picker` outside of a form shows its value alone.
                MenuPicker(
                    localizedString("Gender"), GenderOption.entries, state.gender, { state.gender = it }, { localizedString(it.label) },
                    Modifier.testTag("onboarding.baselineProfile.gender"),
                )
            }
        }
        Text(localizedString("onboarding.baselineProfile.footer"), font = Font.hlCaption, foregroundStyle = HLText.tertiary)
    }
}

@Composable
private fun Label(text: String) = Text(text, font = Font.hlBody, foregroundStyle = HLText.primary)

@Composable
private fun Field(label: String, prompt: String, text: String, onChange: (String) -> Unit, keyboard: KeyboardType, identifier: String) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label(label)
        TextField(
            prompt, text, onChange, Modifier.weight(1f).padding(start = HLSpace.md).testTag(identifier), Font.hlBody,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard), multilineTextAlignment = TextAlign.End,
        )
    }

// omitted: hydrated, prepareStore: the fields start with what the profile holds
// omitted: appeared, entranceOffset, cardAnimation: entrance in WelcomeStep.kt
// inlined: header, card, saveThenContinue, defaultBirthDate: SetupQuestionPage and the state above
// inlined: onboarding.baselineProfile.continue, onboarding.baselineProfile.skip: SetupQuestionPage puts them together
// inlined: hlBottomBar, HLLayout.onboardingColumnWidth 0 of 1: SetupQuestionPage
