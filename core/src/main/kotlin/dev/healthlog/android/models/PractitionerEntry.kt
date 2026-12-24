package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder

/** One entry of the record's own address book: a doctor or a practice, chosen on visits, vaccinations and treatment series. */
@Serializable(with = PractitionerEntry.Serializer::class)
data class PractitionerEntry(
    val id: String,
    val name: String?,
    val specialty: String? = null,
    val practice: String? = null,
    val location: String? = null,
    val phone: String? = null,
    val note: String? = null,
) {
    /** The short form the forms of a series and a vaccination know. */
    val reference: SeriesPractitioner
        get() = SeriesPractitioner(id = id, name = name, specialty = specialty, practice = practice)

    companion object {
        /**
         * The choice once [afterDeleting] has left the address book. The record
         * that already names the entry keeps it: sent unchanged, the server
         * leaves the name where it is, and clearing it here would take it off.
         * Anywhere else the entry can no longer be filed.
         */
        fun choice(chosen: String?, afterDeleting: String, original: String?): String? =
            if (chosen == afterDeleting && original != afterDeleting) null else chosen
    }

    internal object Serializer : HandWrittenCodable<PractitionerEntry>("PractitionerEntry") {
        override fun init(c: KeyedDecodingContainer) = PractitionerEntry(
            id = c.decode<String>("id"),
            name = c.tryDecode<String>("name"),
            specialty = c.tryDecode<String>("specialty"),
            practice = c.tryDecode<String>("practice"),
            location = c.tryDecode<String>("location"),
            phone = c.tryDecode<String>("phone"),
            note = c.tryDecode<String>("note"),
        )

        override fun encode(value: PractitionerEntry, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encodeIfPresent(value.name, "name")
            c.encodeIfPresent(value.specialty, "specialty")
            c.encodeIfPresent(value.practice, "practice")
            c.encodeIfPresent(value.location, "location")
            c.encodeIfPresent(value.phone, "phone")
            c.encodeIfPresent(value.note, "note")
        }
    }
}

/** `data` of `GET /api/practitioners`; one unreadable entry drops alone. */
@Serializable(with = PractitionerEntryPage.Serializer::class)
data class PractitionerEntryPage(
    val entries: List<PractitionerEntry>,
    /** The rows the server sent, the unreadable ones too: the next page starts behind them. */
    val rowCount: Int,
) {
    internal object Serializer : KSerializer<PractitionerEntryPage> {
        override val descriptor = buildClassSerialDescriptor("PractitionerEntryPage")

        override fun deserialize(decoder: Decoder): PractitionerEntryPage {
            val input = decoder as JsonDecoder
            val rows = input.decodeJsonElement() as JsonArray
            return PractitionerEntryPage(
                entries = rows.mapNotNull { tryOrNull { input.json.decodeFromJsonElement(PractitionerEntry.serializer(), it) } },
                rowCount = rows.size,
            )
        }

        override fun serialize(encoder: Encoder, value: PractitionerEntryPage): Unit = error("only read")
    }
}

/** `POST /api/practitioners` and `PATCH /api/practitioners/{id}`: a create names what is filled, an edit what changed (null clears). */
@Serializable(with = PractitionerWrite.Serializer::class)
data class PractitionerWrite(
    val name: RecordPatchField<String> = RecordPatchField.Unchanged,
    val specialty: RecordPatchField<String> = RecordPatchField.Unchanged,
    val practice: RecordPatchField<String> = RecordPatchField.Unchanged,
    val location: RecordPatchField<String> = RecordPatchField.Unchanged,
    val phone: RecordPatchField<String> = RecordPatchField.Unchanged,
    val note: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    val isEmpty: Boolean
        get() = this == PractitionerWrite()

    internal object Serializer : HandWrittenCodable<PractitionerWrite>("PractitionerWrite") {
        override fun init(c: KeyedDecodingContainer): PractitionerWrite = error("only sent")

        override fun encode(value: PractitionerWrite, c: KeyedEncodingContainer) {
            value.name.encode(into = c, forKey = "name")
            value.specialty.encode(into = c, forKey = "specialty")
            value.practice.encode(into = c, forKey = "practice")
            value.location.encode(into = c, forKey = "location")
            value.phone.encode(into = c, forKey = "phone")
            value.note.encode(into = c, forKey = "note")
        }
    }
}

/** `GET /api/practitioners/suggestions`: what the address book already holds, the newest first. */
@Serializable(with = PractitionerSuggestions.Serializer::class)
data class PractitionerSuggestions(val practices: List<Practice>, val specialties: List<String>) {
    @Serializable
    data class Practice(val practice: String, val location: String? = null, val phone: String? = null)

    companion object {
        val none = PractitionerSuggestions(practices = emptyList(), specialties = emptyList())
    }

    internal object Serializer : HandWrittenCodable<PractitionerSuggestions>("PractitionerSuggestions") {
        override fun init(c: KeyedDecodingContainer) = PractitionerSuggestions(
            practices = c.lenientList("practices"),
            specialties = tryOrNull { c.decode<List<String>>("specialties") }.orEmpty(),
        )
    }
}

/** What the form of the address book edits: one draft for adding and editing. A name or a practice is enough, as on the web. */
data class PractitionerDraft(
    val name: String = "",
    val specialty: String = "",
    val practice: String = "",
    val location: String = "",
    val phone: String = "",
    val note: String = "",
) {
    object Limit {
        const val name = 160
        const val specialty = 120
        const val practice = 160
        const val location = 300
        const val phone = 60
        const val note = 2000
    }

    val canSave: Boolean
        get() = cleaned(name) != null || cleaned(practice) != null

    /** Without a person's name the practice becomes the name and is not repeated beside it, as on the web. */
    private val resolved: Pair<String?, String?>
        get() = cleaned(name)?.let { it to cleaned(practice) } ?: (cleaned(practice) to null)

    /** The practice as typed or picked: a known one fills its address and phone into the fields still empty. */
    fun settingPractice(value: String, known: List<PractitionerSuggestions.Practice>): PractitionerDraft {
        val typed = copy(practice = value)
        val key = cleaned(value) ?: return typed
        val match = known.firstOrNull { it.practice.equals(key, ignoreCase = true) } ?: return typed
        return typed.copy(
            location = if (cleaned(location) == null) match.location ?: location else location,
            phone = if (cleaned(phone) == null) match.phone ?: phone else phone,
        )
    }

    fun createBody(): PractitionerWrite? = if (canSave) patch(from = PractitionerDraft()) else null

    fun patch(from: PractitionerDraft): PractitionerWrite {
        val (resolvedName, resolvedPractice) = resolved
        return PractitionerWrite(
            name = VisitPatch.field(resolvedName, cleaned(from.name)),
            practice = VisitPatch.field(resolvedPractice, cleaned(from.practice)),
            specialty = VisitPatch.field(cleaned(specialty), cleaned(from.specialty)),
            location = VisitPatch.field(cleaned(location), cleaned(from.location)),
            phone = VisitPatch.field(cleaned(phone), cleaned(from.phone)),
            note = VisitPatch.field(cleaned(note), cleaned(from.note)),
        )
    }

    companion object {
        fun of(entry: PractitionerEntry?): PractitionerDraft = PractitionerDraft(
            name = entry?.name.orEmpty(),
            specialty = entry?.specialty.orEmpty(),
            practice = entry?.practice.orEmpty(),
            location = entry?.location.orEmpty(),
            phone = entry?.phone.orEmpty(),
            note = entry?.note.orEmpty(),
        )

        /** Trimmed; empty becomes null. */
        fun cleaned(text: String): String? = text.trimmingWhitespacesAndNewlines().ifEmpty { null }
    }
}

// inlined: setPractice: `settingPractice`, a draft is a value here
