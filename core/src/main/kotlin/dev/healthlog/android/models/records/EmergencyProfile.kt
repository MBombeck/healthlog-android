package dev.healthlog.android.models.records

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.serialization.Serializable

// The emergency profile: the facts the emergency card and the first page of the
// doctor report are made of. The words and the lengths are the server's.

@Serializable(with = EmergencyBloodType.Serializer::class)
enum class EmergencyBloodType(override val rawValue: String) : RawRepresentable {
    aPositive("A_POS"),
    aNegative("A_NEG"),
    bPositive("B_POS"),
    bNegative("B_NEG"),
    abPositive("AB_POS"),
    abNegative("AB_NEG"),
    oPositive("O_POS"),
    oNegative("O_NEG"),
    unknown("UNKNOWN"),

    /** A value this app does not know. Shown as not readable, never sent. */
    unrecognized("__UNRECOGNIZED__"),
    ;

    companion object {
        val choices: List<EmergencyBloodType> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<EmergencyBloodType>(entries, unknownFallback = unrecognized, wireVocabulary = "emergency blood type")
}

@Serializable(with = OrganDonorStatus.Serializer::class)
enum class OrganDonorStatus(override val rawValue: String) : RawRepresentable {
    yes("YES"),
    no("NO"),
    unknown("UNKNOWN"),
    unrecognized("__UNRECOGNIZED__"),
    ;

    companion object {
        val choices: List<OrganDonorStatus> = entries - unrecognized
    }

    object Serializer : TolerantServerEnum<OrganDonorStatus>(entries, unknownFallback = unrecognized, wireVocabulary = "organ donor status")
}

@Serializable(with = AdvanceDirectiveStatus.Serializer::class)
enum class AdvanceDirectiveStatus(override val rawValue: String) : RawRepresentable {
    exists("EXISTS"),
    noDirective("NONE"),
    unknown("UNKNOWN"),
    unrecognized("__UNRECOGNIZED__"),
    ;

    companion object {
        val choices: List<AdvanceDirectiveStatus> = entries - unrecognized
    }

    object Serializer :
        TolerantServerEnum<AdvanceDirectiveStatus>(entries, unknownFallback = unrecognized, wireVocabulary = "advance directive status")
}

/**
 * One free text as the server read it. A stored text it cannot decrypt is told
 * apart from an empty field, so the app never shows it as missing.
 */
sealed interface EmergencyText {
    data object Empty : EmergencyText
    data object Unreadable : EmergencyText
    data class Text(val value: String) : EmergencyText

    /** The text to edit; an unreadable one starts as an empty field. */
    val editable: String
        get() = (this as? Text)?.value.orEmpty()

    companion object {
        fun of(value: String?, unreadable: Boolean): EmergencyText {
            val trimmed = value?.trimmingWhitespacesAndNewlines().orEmpty()
            return when {
                unreadable -> Unreadable
                trimmed.isEmpty() -> Empty
                else -> Text(trimmed)
            }
        }
    }
}

/** The answer of the read and of the write. */
@Serializable(with = EmergencyProfile.Serializer::class)
data class EmergencyProfile(
    val bloodType: EmergencyBloodType? = null,
    val organDonor: OrganDonorStatus? = null,
    val advanceDirective: AdvanceDirectiveStatus? = null,
    val contacts: EmergencyText = EmergencyText.Empty,
    val implants: EmergencyText = EmergencyText.Empty,
    val note: EmergencyText = EmergencyText.Empty,
) {
    internal object Serializer : HandWrittenCodable<EmergencyProfile>("EmergencyProfile") {
        override fun init(c: KeyedDecodingContainer): EmergencyProfile {
            fun text(value: String, unreadable: String) =
                EmergencyText.of(value = c.decodeIfPresent<String>(value), unreadable = c.decodeIfPresent<Boolean>(unreadable) ?: false)
            return EmergencyProfile(
                bloodType = c.decodeIfPresent<EmergencyBloodType>("bloodType"),
                organDonor = c.decodeIfPresent<OrganDonorStatus>("organDonor"),
                advanceDirective = c.decodeIfPresent<AdvanceDirectiveStatus>("advanceDirective"),
                contacts = text("contacts", "contactsUnreadable"),
                implants = text("implants", "implantsUnreadable"),
                note = text("note", "noteUnreadable"),
            )
        }
    }
}

/**
 * `PATCH /api/anamnesis/emergency`: only what changed is sent. The web sends all
 * three texts on every save; that would clear a stored text the server could
 * not read. An untouched field stays out of this body.
 */
@Serializable(with = EmergencyProfilePatch.Serializer::class)
data class EmergencyProfilePatch(
    val bloodType: RecordPatchField<EmergencyBloodType> = RecordPatchField.Unchanged,
    val organDonor: RecordPatchField<OrganDonorStatus> = RecordPatchField.Unchanged,
    val advanceDirective: RecordPatchField<AdvanceDirectiveStatus> = RecordPatchField.Unchanged,
    val contacts: RecordPatchField<String> = RecordPatchField.Unchanged,
    val implants: RecordPatchField<String> = RecordPatchField.Unchanged,
    val note: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    val isEmpty: Boolean
        get() = this == EmergencyProfilePatch()

    internal object Serializer : HandWrittenCodable<EmergencyProfilePatch>("EmergencyProfilePatch") {
        override fun init(c: KeyedDecodingContainer): EmergencyProfilePatch = error("only sent")

        override fun encode(value: EmergencyProfilePatch, c: KeyedEncodingContainer) {
            value.bloodType.encodeRaw(into = c, forKey = "bloodType")
            value.organDonor.encodeRaw(into = c, forKey = "organDonor")
            value.advanceDirective.encodeRaw(into = c, forKey = "advanceDirective")
            value.contacts.encode(into = c, forKey = "contacts")
            value.implants.encode(into = c, forKey = "implants")
            value.note.encode(into = c, forKey = "note")
        }
    }
}

/** What the sheet edits. */
data class EmergencyProfileDraft(
    val bloodType: EmergencyBloodType?,
    val organDonor: OrganDonorStatus?,
    val advanceDirective: AdvanceDirectiveStatus?,
    val contacts: String,
    val implants: String,
    val note: String,
) {
    /** What differs from the stored profile. */
    fun patch(from: EmergencyProfile): EmergencyProfilePatch {
        val stored = of(from)
        return EmergencyProfilePatch(
            bloodType = change(bloodType, from = stored.bloodType),
            organDonor = change(organDonor, from = stored.organDonor),
            advanceDirective = change(advanceDirective, from = stored.advanceDirective),
            contacts = change(contacts, from = stored.contacts, max = contactsMax),
            implants = change(implants, from = stored.implants, max = implantsMax),
            note = change(note, from = stored.note, max = noteMax),
        )
    }

    companion object {
        const val contactsMax = 2000
        const val implantsMax = 1000
        const val noteMax = 2000

        fun of(profile: EmergencyProfile) = EmergencyProfileDraft(
            bloodType = profile.bloodType,
            organDonor = profile.organDonor,
            advanceDirective = profile.advanceDirective,
            contacts = profile.contacts.editable,
            implants = profile.implants.editable,
            note = profile.note.editable,
        )

        private fun <Value : Any> change(value: Value?, from: Value?): RecordPatchField<Value> = when (value) {
            from -> RecordPatchField.Unchanged
            null -> RecordPatchField.Clear
            else -> RecordPatchField.Set(value)
        }

        private fun change(text: String, from: String, max: Int): RecordPatchField<String> {
            val trimmed = text.trimmingWhitespacesAndNewlines().prefixCharacters(max)
            return when {
                trimmed == from -> RecordPatchField.Unchanged
                trimmed.isEmpty() -> RecordPatchField.Clear
                else -> RecordPatchField.Set(trimmed)
            }
        }
    }
}
