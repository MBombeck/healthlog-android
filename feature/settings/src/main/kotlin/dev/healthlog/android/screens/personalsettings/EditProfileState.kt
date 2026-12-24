package dev.healthlog.android.screens.personalsettings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.InsuranceNumberCountry
import dev.healthlog.android.models.ProfilePatch
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.stores.SettingsStore
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.observed
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

data class ProfileFormState(
    val displayName: String = "",
    val dateOfBirth: Instant? = null,
    val gender: GenderOption = GenderOption.unspecified,
    val heightCm: String = "",
    val fullName: String = "",
    val insurerName: String = "",
    val insuranceNumber: String = "",
    val insurerIkNumber: String = "",
    val insuranceCountry: String = InsuranceNumberCountry.fallback,
    val insuranceGroupNumber: String = "",
) {
    companion object {
        val empty = ProfileFormState()
    }
}

/** The `@State` of `EditProfileScreen`. Every change is kept by itself a moment after the last keystroke; there is no save button. */
class EditProfileState(internal val settings: SettingsStore) {
    /** Compose replaces it as a whole; a field is changed with `copy`. */
    internal var form by mutableStateOf(ProfileFormState.empty)
        private set
    internal var hasDateOfBirth by mutableStateOf(false)
        private set

    /** The date the wheel stands on while no birthday is set. */
    internal var dateOfBirth: Instant by mutableStateOf(defaultBirthDate)
        private set
    internal var baseline = ProfileFormState.empty
        private set
    internal var hasUserEditedDisplayName by mutableStateOf(false)
        private set
    internal var isSaving by mutableStateOf(false)
        private set
    internal var showSavedCue by mutableStateOf(false)
        private set

    /** Counts the saves, for the tick. */
    internal var saves by mutableIntStateOf(0)
        private set
    private var isLoaded = false
    private var commitTask: Job? = null
    private var savedCueTask: Job? = null

    internal val offersInsuranceCountry: Boolean
        get() = ServerFeatureKeys.isOpen(ServerFeatureKey.profileInsuranceNumberCountry, stored = ServerFeatureKeys.observed.value)

    internal fun loadBaseline() {
        val profile = settings.profile ?: return
        if (isLoaded) return
        isLoaded = true
        val snapshot = formState(from = profile)
        baseline = snapshot
        form = snapshot
        hasDateOfBirth = snapshot.dateOfBirth != null
        dateOfBirth = snapshot.dateOfBirth ?: defaultBirthDate
    }

    internal fun edit(change: (ProfileFormState) -> ProfileFormState) {
        val changed = change(form)
        if (changed == form) return
        if (changed.displayName != form.displayName) hasUserEditedDisplayName = true
        form = changed
        scheduleCommit()
    }

    internal fun setBirthday(isSet: Boolean, date: Instant = dateOfBirth) {
        hasDateOfBirth = isSet
        dateOfBirth = date
        scheduleCommit()
    }

    private fun scheduleCommit() {
        commitTask?.cancel()
        commitTask = Task {
            delay(COMMIT_DEBOUNCE)
            commitNow()
        }
    }

    /** The page goes: what is typed is kept now. */
    internal fun leave() {
        commitTask?.cancel()
        savedCueTask?.cancel()
        commitNow()
    }

    private fun commitNow() {
        val patch = buildPatch() ?: return
        Task {
            isSaving = true
            val success = settings.updateProfile(patch)
            isSaving = false
            if (!success) return@Task
            settings.profile?.let { baseline = formState(from = it) }
            signalSaved()
        }
    }

    internal fun signalSaved() {
        saves += 1
        showSavedCue = true
        savedCueTask?.cancel()
        savedCueTask = Task {
            delay(SAVED_CUE_LINGER)
            showSavedCue = false
        }
    }

    /**
     * What differs and can be sent. A field that says what is wrong with it
     * stays in the form and keeps none of the others waiting: on iOS 1.7 one of
     * them stops the whole page, without a word.
     */
    internal fun buildPatch(): ProfilePatch? {
        var patch = ProfilePatch()
        val name = form.displayName.trimmingWhitespacesAndNewlines()
        if (name != baseline.displayName && EditProfileFormValidator.displayNameError(`for` = name) == null) patch = patch.copy(displayName = ProfilePatch.text(name))
        val birthday = if (hasDateOfBirth) dateOfBirth else null
        if (!sameDay(birthday, baseline.dateOfBirth)) patch = patch.copy(dateOfBirth = birthday?.let { RecordPatchField.Set(it) } ?: RecordPatchField.Clear)
        if (form.gender != baseline.gender) patch = patch.copy(gender = form.gender.serverValue?.let { RecordPatchField.Set(it) } ?: RecordPatchField.Clear)
        val height = form.heightCm.trim()
        if (height != baseline.heightCm && heightValidationError == null) patch = patch.copy(heightCm = height.toIntOrNull()?.let { RecordPatchField.Set(it) } ?: RecordPatchField.Clear)
        val fullName = form.fullName.trimmingWhitespacesAndNewlines()
        if (fullName != baseline.fullName && EditProfileFormValidator.fullNameError(`for` = fullName) == null) patch = patch.copy(fullName = ProfilePatch.text(fullName))
        val insurer = form.insurerName.trimmingWhitespacesAndNewlines()
        if (insurer != baseline.insurerName && EditProfileFormValidator.insurerNameError(`for` = insurer) == null) patch = patch.copy(insurerName = ProfilePatch.text(insurer))
        // Number, country and group are judged together, so they go together.
        if (insuranceValidationError == null) patch = insuranceDiff(form.insuranceNumber, form.insuranceCountry, form.insuranceGroupNumber, baseline, offersInsuranceCountry, into = patch)
        val ik = form.insurerIkNumber.trimmingWhitespacesAndNewlines()
        if (ik != baseline.insurerIkNumber && EditProfileFormValidator.insurerIkNumberError(`for` = ik) == null) patch = patch.copy(insurerIkNumber = ProfilePatch.text(ik))
        return patch.takeUnless { it.isEmpty }
    }

    internal val heightValidationError: String?
        get() = EditProfileFormValidator.heightError(`for` = form.heightCm)

    internal val identityValidationError: String?
        get() = EditProfileFormValidator.fullNameError(`for` = form.fullName)
            ?: EditProfileFormValidator.insurerNameError(`for` = form.insurerName)
            ?: insuranceValidationError
            ?: EditProfileFormValidator.insurerIkNumberError(`for` = form.insurerIkNumber)

    private val insuranceValidationError: String?
        get() {
            if (!offersInsuranceCountry) return EditProfileFormValidator.insuranceNumberError(`for` = form.insuranceNumber)
            return EditProfileFormValidator.insuranceNumberError(`for` = form.insuranceNumber, country = form.insuranceCountry)
                ?: if (InsuranceNumberCountry.hasGroupNumber(form.insuranceCountry)) EditProfileFormValidator.groupNumberError(`for` = form.insuranceGroupNumber) else null
        }

    companion object {
        private const val COMMIT_DEBOUNCE = 600L
        private const val SAVED_CUE_LINGER = 1_600L

        val minBirthDate: Instant
            get() = noon(LocalDate.of(1900, 1, 1))

        private val defaultBirthDate: Instant
            get() = noon(HLClock.now().atZone(HLClock.zone()).toLocalDate().minusYears(30))

        private fun noon(day: LocalDate): Instant = day.atTime(LocalTime.NOON).atZone(HLClock.zone()).toInstant()

        private fun sameDay(lhs: Instant?, rhs: Instant?): Boolean =
            if (lhs == null || rhs == null) lhs == rhs else lhs.atZone(HLClock.zone()).toLocalDate() == rhs.atZone(HLClock.zone()).toLocalDate()

        fun formState(from: UserProfile): ProfileFormState = ProfileFormState(
            displayName = from.displayName.orEmpty(),
            dateOfBirth = from.dateOfBirth?.let { CalendarDate.birthDay(ofStored = it, accountTimeZone = ProfileDay.timeZone) },
            gender = GenderOption(serverValue = from.gender),
            heightCm = from.heightCmRounded?.toString().orEmpty(),
            fullName = from.fullName.orEmpty(),
            insurerName = from.insurerName.orEmpty(),
            insuranceNumber = from.insuranceNumberForDisplay.orEmpty(),
            insurerIkNumber = from.insurerIkNumber.orEmpty(),
            insuranceCountry = InsuranceNumberCountry.resolve(from.insuranceNumberCountry),
            insuranceGroupNumber = from.insuranceGroupNumber.orEmpty(),
        )

        /** Another country sends the group number again: the server clears it with the country. */
        fun insuranceDiff(number: String, country: String, groupNumber: String, baseline: ProfileFormState, offersCountry: Boolean, into: ProfilePatch): ProfilePatch {
            var patch = into
            val trimmedNumber = number.trimmingWhitespacesAndNewlines()
            if (trimmedNumber != baseline.insuranceNumber) patch = patch.copy(insuranceNumber = ProfilePatch.text(trimmedNumber))
            if (!offersCountry) return patch
            val countryChanged = country != baseline.insuranceCountry
            if (countryChanged) patch = patch.copy(insuranceNumberCountry = RecordPatchField.Set(country))
            if (InsuranceNumberCountry.hasGroupNumber(country)) {
                val trimmedGroup = groupNumber.trimmingWhitespacesAndNewlines()
                if (trimmedGroup != baseline.insuranceGroupNumber || (countryChanged && trimmedGroup.isNotEmpty())) {
                    patch = patch.copy(insuranceGroupNumber = ProfilePatch.text(trimmedGroup))
                }
            }
            return patch
        }

        fun isInsurancePath(path: String): Boolean = path == "insuranceNumber" || path == "insuranceNumberCountry" || path == "insuranceGroupNumber"

        /** Silent until someone typed: an empty name is no mistake of the person who just opened the page. */
        fun displayNameFooterError(displayName: String, hasUserEdited: Boolean): String? =
            if (hasUserEdited) EditProfileFormValidator.displayNameError(`for` = displayName) else null

        /** These say what was wrong right under their field; the others are listed at the end of the page. */
        fun showsRejectionAtField(path: String): Boolean = isInsurancePath(path) || path == "dateOfBirth"

        fun showsInsurerIK(appLanguage: String?): Boolean = appLanguage?.startsWith("de") == true

        fun capitalizes(country: String, offersCountry: Boolean): Boolean = !offersCountry || country in InsuranceNumberCountry.checkedCountries

        /** A key of the catalogue. */
        fun numberLabel(`for`: String): String = when (`for`) {
            "DE" -> "editProfile.insurance.number.DE"
            "AT" -> "editProfile.insurance.number.AT"
            "CH" -> "editProfile.insurance.number.CH"
            "NL" -> "editProfile.insurance.number.NL"
            "FR" -> "editProfile.insurance.number.FR"
            "US" -> "editProfile.insurance.number.US"
            else -> "Insurance number"
        }

        private var cachedOptions: Pair<AppLanguage, List<InsuranceNumberCountry.Option>>? = null

        fun countryOptions(): List<InsuranceNumberCountry.Option> {
            val language = AppLanguage.current
            cachedOptions?.let { (cached, list) -> if (cached == language) return list }
            return InsuranceNumberCountry.options(locale = language.locale).also { cachedOptions = language to it }
        }
    }
}
