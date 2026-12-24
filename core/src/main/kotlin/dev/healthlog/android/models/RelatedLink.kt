package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder

/** One record related to the one shown. The server resolves it, the app never infers a relation. */
@Serializable
data class RelatedLink(
    val kind: Kind,
    @SerialName("id") val recordID: String,
    val label: String,
    /** `YYYY-MM-DD` or an instant, as the record carries it. */
    val date: String? = null,
) {
    /** A kind the app does not know is skipped while decoding, never shown as a dead row. */
    @Serializable(with = Kind.Serializer::class)
    enum class Kind(override val rawValue: String) : RawRepresentable {
        labResult("labResult"),
        encounter("encounter"),
        document("document"),
        conditionEpisode("conditionEpisode"),
        medication("medication"),
        vaccination("vaccination"),
        ;

        /** Kinds whose row opens a page. A vaccination's does not yet, so it stands as a plain row. */
        val opensInApp: Boolean
            get() = when (this) {
                labResult, document, conditionEpisode, medication, encounter -> true
                vaccination -> false
            }

        val icon: String
            get() = when (this) {
                labResult -> "testtube.2"
                encounter -> "stethoscope"
                document -> "doc.text"
                conditionEpisode -> "bandage"
                medication -> "pills"
                vaccination -> "syringe"
            }

        object Serializer : KSerializer<Kind> {
            override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.RelatedLink.Kind", PrimitiveKind.STRING)
            override fun deserialize(decoder: Decoder): Kind = decoder.decodeString().let {
                entries.fromRawValue(it) ?: throw SerializationException("Unknown related kind $it")
            }

            override fun serialize(encoder: Encoder, value: Kind) = encoder.encodeString(value.rawValue)
        }
    }

    val id: String
        get() = "${kind.rawValue}:$recordID"
}

/** The `related` list. A broken entry is left out and anything that is no list is empty, so it never fails its record. */
@Serializable(with = RelatedLinks.Serializer::class)
data class RelatedLinks(val items: List<RelatedLink>) {
    companion object {
        /** The document page shows its episodes in a card of their own already. */
        fun excludingEpisodes(links: List<RelatedLink>, linkedOn: Set<String>): List<RelatedLink> =
            links.filter { !(it.kind == RelatedLink.Kind.conditionEpisode && it.recordID in linkedOn) }
    }

    object Serializer : KSerializer<RelatedLinks> {
        private val list = ListSerializer(RelatedLink.serializer())
        override val descriptor = list.descriptor
        override fun deserialize(decoder: Decoder): RelatedLinks {
            val input = decoder as JsonDecoder
            val rows = input.decodeJsonElement() as? JsonArray ?: return RelatedLinks(emptyList())
            return RelatedLinks(
                rows.mapNotNull { tryOrNull { input.json.decodeFromJsonElement(RelatedLink.serializer(), it) } }
                    .filter { it.recordID.isNotEmpty() },
            )
        }

        override fun serialize(encoder: Encoder, value: RelatedLinks) = list.serialize(encoder, value.items)
    }
}
// omitted: Lossy: a JSON tree has no read position to move past a broken element
// omitted: link: the property of the Lossy wrapper
