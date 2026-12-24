package dev.healthlog.android.screens.personalsettings

import dev.healthlog.android.models.ProfilePatch
import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.screens.settings.SettingsWorld
import dev.healthlog.android.util.localized
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EditProfileScreenValidationTests {
    private val tooLong = localized("50 characters max.")

    @Test
    fun displayName() {
        assertNull("nobody has to have one", EditProfileFormValidator.displayNameError(`for` = ""))
        assertNull(EditProfileFormValidator.displayNameError(`for` = "   "))
        assertNull(EditProfileFormValidator.displayNameError(`for` = "Anna"))
        assertEquals(tooLong, EditProfileFormValidator.displayNameError(`for` = "a".repeat(51)))
    }

    @Test
    fun `the footer is silent until someone typed`() {
        assertNull(EditProfileState.displayNameFooterError("", hasUserEdited = false))
        assertNull(EditProfileState.displayNameFooterError("a".repeat(80), hasUserEdited = false))
        assertNull(EditProfileState.displayNameFooterError("", hasUserEdited = true))
        assertEquals(tooLong, EditProfileState.displayNameFooterError("a".repeat(75), hasUserEdited = true))
        assertNull(EditProfileState.displayNameFooterError("Anna", hasUserEdited = true))
    }

    /** On iOS 1.7 one such field, an empty display name above all, keeps the whole page from being saved, and nothing says so. */
    @Test
    fun `a field that cannot be sent keeps no other one waiting`() = runBlocking {
        val state = EditProfileState(SettingsWorld().container.settingsStore)
        state.settings.load()
        state.loadBaseline()
        state.edit { it.copy(displayName = "  ", heightCm = "17", fullName = "R. Example", insurerIkNumber = "12") }
        assertEquals(ProfilePatch(displayName = RecordPatchField.Clear, fullName = RecordPatchField.Set("R. Example")), state.buildPatch())
        state.edit { it.copy(heightCm = "180") }
        assertEquals(RecordPatchField.Set(180), state.buildPatch()?.heightCm)
    }

    @Test
    fun `numbers of the insurance and the height`() {
        assertNull(EditProfileFormValidator.heightError(`for` = ""))
        assertNull(EditProfileFormValidator.heightError(`for` = " 178 "))
        assertEquals(localized("Please enter a whole number."), EditProfileFormValidator.heightError(`for` = "1,78"))
        assertEquals(localized("Value between 50 and 300 cm."), EditProfileFormValidator.heightError(`for` = "17"))
        assertNull(EditProfileFormValidator.insurerIkNumberError(`for` = "101 575 519"))
        assertEquals(localized("The insurer ID must be 9 digits."), EditProfileFormValidator.insurerIkNumberError(`for` = "10157551"))
        // A Swiss number is long with its dots, and still one.
        assertNull(EditProfileFormValidator.insuranceNumberError(`for` = "756.1234.5678.97", country = "CH"))
        assertEquals(localized("Please check the insurance number."), EditProfileFormValidator.insuranceNumberError(`for` = "1".repeat(17), country = "DE"))
        assertNull(EditProfileFormValidator.insuranceNumberError(`for` = "1".repeat(17), country = "US"))
    }

    @Test
    fun `another country sends the group number again`() {
        val baseline = ProfileFormState(insuranceNumber = "A123456780", insuranceCountry = "DE", insuranceGroupNumber = "G-1")
        fun diff(number: String, country: String, group: String, offers: Boolean) =
            EditProfileState.insuranceDiff(number, country, group, baseline, offersCountry = offers, into = ProfilePatch())
        assertEquals(ProfilePatch(), diff("A123456780", "DE", "G-1", offers = true))
        assertEquals(
            ProfilePatch(insuranceNumberCountry = RecordPatchField.Set("US"), insuranceGroupNumber = RecordPatchField.Set("G-1")),
            diff("A123456780", "US", "G-1", offers = true),
        )
        assertEquals(ProfilePatch(insuranceNumber = RecordPatchField.Clear), diff(" ", "US", "G-1", offers = false))
    }

    @Test
    fun `the form shows the stored profile`() {
        val form = EditProfileState.formState(from = UserProfile(displayName = "Anna", gender = "female", heightCm = 177.8, insuranceNumber = "A1", insuranceNumberDisplay = "A 1"))
        assertEquals("Anna" to GenderOption.female, form.displayName to form.gender)
        assertEquals("178" to "A 1", form.heightCm to form.insuranceNumber)
    }
}
