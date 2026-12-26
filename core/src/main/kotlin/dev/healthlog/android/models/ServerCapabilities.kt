package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.stringValue
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject

/** What this build of the server can do, `GET /api/meta/capabilities`. Every part is read on its own; one that is missing is empty. */
@Serializable(with = ServerCapabilities.Serializer::class)
data class ServerCapabilities(
    val apiContractVersion: String = "",
    val derivedMetricIds: List<String> = emptyList(),
    val vitalsBaselineTypes: List<String> = emptyList(),
    val layoutTileIds: List<String> = emptyList(),
    val metricStatusIds: List<String> = emptyList(),
    val ingest: Ingest = Ingest(),
    val fhir: FHIR = FHIR(),
    val share: Share = Share(),
) {
    internal object Serializer : HandWrittenCodable<ServerCapabilities>("ServerCapabilities") {
        override fun init(c: KeyedDecodingContainer) = ServerCapabilities(
            apiContractVersion = c.tryDecode<String>("apiContractVersion").orEmpty(),
            derivedMetricIds = c.words("derivedMetricIds"),
            vitalsBaselineTypes = c.words("vitalsBaselineTypes"),
            layoutTileIds = c.words("layoutTileIds"),
            metricStatusIds = c.words("metricStatusIds"),
            ingest = c.tryDecode<Ingest>("ingest") ?: Ingest(),
            fhir = c.tryDecode<FHIR>("fhir") ?: FHIR(),
            // `shareLinks` is its older name.
            share = c.tryDecode<Share>("share") ?: c.tryDecode<Share>("shareLinks") ?: Share(),
        )
    }

    /** The words the writing routes take. */
    @Serializable(with = Ingest.Serializer::class)
    data class Ingest(
        val quantityTypes: List<QuantityType> = emptyList(),
        val eventTypes: List<String> = emptyList(),
        /** Written by the server alone. */
        val computedScores: List<String> = emptyList(),
        val writeAllowlist: List<String> = emptyList(),
    ) {
        @Serializable
        data class QuantityType(val type: String, val hk: String, val unit: String)

        internal object Serializer : HandWrittenCodable<Ingest>("ServerCapabilities.Ingest") {
            override fun init(c: KeyedDecodingContainer) = Ingest(
                quantityTypes = c.lossy<QuantityType>("quantityTypes"),
                eventTypes = c.words("eventTypes"),
                computedScores = c.words("computedScores"),
                writeAllowlist = c.words("writeAllowlist"),
            )
        }
    }

    @Serializable(with = FHIR.Serializer::class)
    data class FHIR(
        val atcSystem: String = "",
        val snomedRoute: String = "",
        val germanAtcDefaultLocales: List<String> = emptyList(),
        val restBaseUrl: String = "",
        /** Whether a narrow token for it can be had. */
        val scopeMintable: Boolean = false,
        val resourceTypes: List<String> = emptyList(),
        val operations: List<String> = emptyList(),
        val searchParams: List<String> = emptyList(),
    ) {
        internal object Serializer : HandWrittenCodable<FHIR>("ServerCapabilities.FHIR") {
            override fun init(c: KeyedDecodingContainer) = FHIR(
                atcSystem = c.tryDecode<String>("atcSystem").orEmpty(),
                snomedRoute = c.tryDecode<String>("snomedRoute").orEmpty(),
                germanAtcDefaultLocales = c.words("germanAtcDefaultLocales"),
                restBaseUrl = c.tryDecode<String>("restBaseUrl").orEmpty(),
                scopeMintable = c.tryDecode<Boolean>("scopeMintable") ?: false,
                resourceTypes = c.words("resourceTypes"),
                operations = c.words("operations"),
                searchParams = c.words("searchParams"),
            )
        }
    }

    /** The links for a doctor, and every name a report may choose from. */
    @Serializable(with = Share.Serializer::class)
    data class Share(
        val supported: Boolean = false,
        /** No link lives for ever. */
        val maxDays: Int = 0,
        val reportDownload: List<String> = emptyList(),
        val selectionVersion: Int = 0,
        /** In the order in which they are shown. */
        val groupDescriptors: List<Group> = emptyList(),
        val leaves: List<String> = emptyList(),
        /** The server's name of each part, by its id, in the language of the app. Only shown: what is kept and sent is the id. Empty from an older server. */
        val labels: Map<String, String> = emptyMap(),
    ) {
        /** The ids alone. */
        val groups: List<String> = groupDescriptors.map { it.id }

        val leafVocabulary: Set<String>
            get() = leaves.toSet()

        /** The server names some, in the grammar this app speaks. Otherwise the page says so and offers nothing. */
        val hasSelectionVocabulary: Boolean
            get() = leaves.isNotEmpty() && selectionVersion == ReportSelection.currentVersion

        /** An older server sends its id alone. */
        @Serializable(with = Group.Serializer::class)
        data class Group(
            val id: String,
            val leaves: List<String> = emptyList(),
            val declaredSensitive: Boolean? = null,
            /** Its name in the language of the app. */
            val label: String? = null,
        ) {
            /** Unless the server says that it is not. */
            val isSensitive: Boolean
                get() = declaredSensitive != false

            internal object Serializer : KSerializer<Group> {
                override val descriptor = PrimitiveSerialDescriptor("ServerCapabilities.Share.Group", PrimitiveKind.STRING)

                override fun deserialize(decoder: Decoder): Group {
                    val input = decoder as JsonDecoder
                    val element = input.decodeJsonElement()
                    element.stringValue?.let { return Group(id = it) }
                    val c = KeyedDecodingContainer(element as? JsonObject ?: throw SerializationException("a group is a word or an object"), input.json)
                    return Group(
                        id = c.decode<String>("id"),
                        leaves = c.words("leaves"),
                        declaredSensitive = c.tryDecode<Boolean>("sensitive"),
                        label = c.tryDecode<String>("label").shown(),
                    )
                }

                override fun serialize(encoder: Encoder, value: Group) = throw SerializationException("only read")
            }
        }

        internal object Serializer : HandWrittenCodable<Share>("ServerCapabilities.Share") {
            override fun init(c: KeyedDecodingContainer) = Share(
                supported = c.tryDecode<Boolean>("supported") ?: false,
                maxDays = c.tryDecode<Int>("maxDays") ?: 0,
                reportDownload = c.words("reportDownload"),
                selectionVersion = c.tryDecode<Int>("selectionVersion") ?: 0,
                groupDescriptors = c.lossy<Group>("groups"),
                leaves = c.words("leaves"),
                labels = c.names("labels"),
            )
        }
    }
}

/** One without words is none. */
private fun String?.shown(): String? = this?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

/** A broken name costs itself and never the others. */
private fun KeyedDecodingContainer.names(forKey: String): Map<String, String> =
    (values[forKey] as? JsonObject).orEmpty().mapNotNull { (id, name) -> name.stringValue.shown()?.let { id to it } }.toMap()

private fun KeyedDecodingContainer.words(forKey: String): List<String> = tryDecode<List<String>>(forKey).orEmpty()

// inlined: Lossy: `lossy` reads such a list everywhere
