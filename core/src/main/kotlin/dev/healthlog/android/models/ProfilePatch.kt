package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import java.time.Instant
import kotlinx.serialization.Serializable

/**
 * What changed in the profile, and nothing else. Every field has three
 * answers: unchanged stays out of the body, cleared goes as null. Swift
 * declares it in `DashboardRepository.swift` with double optionals.
 */
@Serializable(with = ProfilePatchSerializer::class)
data class ProfilePatch(
    val displayName: RecordPatchField<String> = RecordPatchField.Unchanged,
    /** The day as picked. It goes over the wire as a day, without a clock. */
    val dateOfBirth: RecordPatchField<Instant> = RecordPatchField.Unchanged,
    val gender: RecordPatchField<String> = RecordPatchField.Unchanged,
    val heightCm: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val locale: RecordPatchField<String> = RecordPatchField.Unchanged,
    val moodReminderEnabled: Boolean? = null,
    val fullName: RecordPatchField<String> = RecordPatchField.Unchanged,
    val insurerName: RecordPatchField<String> = RecordPatchField.Unchanged,
    val insuranceNumber: RecordPatchField<String> = RecordPatchField.Unchanged,
    val insurerIkNumber: RecordPatchField<String> = RecordPatchField.Unchanged,
    val timeFormat: RecordPatchField<String> = RecordPatchField.Unchanged,
    val dateFormat: RecordPatchField<String> = RecordPatchField.Unchanged,
    val insuranceNumberCountry: RecordPatchField<String> = RecordPatchField.Unchanged,
    val insuranceGroupNumber: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    val touchesInsuranceNumber: Boolean
        get() = listOf(insuranceNumber, insuranceNumberCountry, insuranceGroupNumber).any { it != RecordPatchField.Unchanged }
    val isEmpty: Boolean
        get() = this == ProfilePatch()

    companion object {
        /** A text that is empty clears the field. */
        fun text(value: String): RecordPatchField<String> = if (value.isEmpty()) RecordPatchField.Clear else RecordPatchField.Set(value)
    }
}

internal object ProfilePatchSerializer : HandWrittenCodable<ProfilePatch>("ProfilePatch") {
    override fun init(c: KeyedDecodingContainer): ProfilePatch = error("only written")

    override fun encode(value: ProfilePatch, c: KeyedEncodingContainer) {
        c.put(value.displayName, "displayName")
        c.put(value.dateOfBirth.map { CalendarDate.key(forPicked = it) }, "dateOfBirth")
        c.put(value.gender, "gender")
        c.put(value.heightCm, "heightCm")
        c.put(value.locale, "locale")
        c.encodeIfPresent(value.moodReminderEnabled, "moodReminderEnabled")
        c.put(value.fullName, "fullName")
        c.put(value.insurerName, "insurerName")
        c.put(value.insuranceNumber, "insuranceNumber")
        c.put(value.insurerIkNumber, "insurerIkNumber")
        c.put(value.timeFormat, "timeFormat")
        c.put(value.dateFormat, "dateFormat")
        c.put(value.insuranceNumberCountry, "insuranceNumberCountry")
        c.put(value.insuranceGroupNumber, "insuranceGroupNumber")
    }

    private fun <A : Any, B : Any> RecordPatchField<A>.map(transform: (A) -> B): RecordPatchField<B> = when (this) {
        is RecordPatchField.Unchanged -> RecordPatchField.Unchanged
        is RecordPatchField.Clear -> RecordPatchField.Clear
        is RecordPatchField.Set -> RecordPatchField.Set(transform(newValue))
    }

    private inline fun <reified T : Any> KeyedEncodingContainer.put(field: RecordPatchField<T>, key: String) = when (field) {
        is RecordPatchField.Unchanged -> Unit
        is RecordPatchField.Clear -> encodeNil(key)
        is RecordPatchField.Set -> encode(field.newValue, key)
    }
}
