package dev.healthlog.android.models

import dev.healthlog.android.models.imaging.ImagingExamDocument
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject

/** The planned booster of one antigen: the date of the reminder the person confirmed, never one the app works out. */
@Serializable
data class VaccinationRenewal(
    val antigen: String,
    /** The day the reminder is due, an ISO instant. */
    val dueAt: String,
)

/**
 * One dose with the documents filed against it. [documents] is null when the
 * answer has none of its own (the list and a new dose), which means "not
 * known", never "none".
 */
@Serializable(with = VaccinationDetail.Serializer::class)
data class VaccinationDetail(val dose: Vaccination, val documents: List<ImagingExamDocument>?) {
    internal object Serializer : KSerializer<VaccinationDetail> {
        override val descriptor = buildClassSerialDescriptor("VaccinationDetail")

        override fun deserialize(decoder: Decoder): VaccinationDetail {
            val input = decoder as JsonDecoder
            val element = input.decodeJsonElement()
            val c = KeyedDecodingContainer(element as? JsonObject ?: JsonObject(emptyMap()), input.json)
            return VaccinationDetail(
                dose = input.json.decodeFromJsonElement(Vaccination.serializer(), element),
                documents = if (!c.contains("documents") || c.decodeNil("documents")) null else tryOrNull { c.decodeLossyArray("documents") },
            )
        }

        override fun serialize(encoder: Encoder, value: VaccinationDetail): Unit = error("only read")
    }
}

/** `POST /api/vaccinations/{id}/booster`. The server reads the antigen from the dose; the interval and the name of the reminder are the person's. */
@ConsistentCopyVisibility
@Serializable
data class VaccinationBoosterPlan private constructor(val intervalMonths: Int, val label: String) {
    companion object {
        const val labelLimit = 120
        val monthRange = 1..600

        fun of(intervalMonths: Int, label: String) = VaccinationBoosterPlan(
            intervalMonths = intervalMonths.coerceIn(monthRange),
            label = label.trimmingWhitespacesAndNewlines().prefixCharacters(labelLimit),
        )
    }
}

/** `POST /api/vaccinations/custom` and `PATCH .../custom/{id}`: the whole definition each time, an empty number as null. */
@ConsistentCopyVisibility
@Serializable(with = CustomVaccineWrite.Serializer::class)
data class CustomVaccineWrite private constructor(
    val name: String,
    val components: List<String>,
    val typicalSeriesDoses: Int?,
    val boosterIntervalMonths: Int?,
) {
    /** Whether [stored] says exactly this. */
    fun describes(stored: Vaccination.CustomVaccineRef): Boolean = stored.name == name && stored.components.toSet() == components.toSet() &&
        stored.typicalSeriesDoses == typicalSeriesDoses && stored.boosterIntervalMonths == boosterIntervalMonths

    companion object {
        const val nameLimit = 100

        /** Null while the server would refuse it: it needs a name and at least one disease. */
        fun of(name: String, components: Set<String>, typicalSeriesDoses: Int?, boosterIntervalMonths: Int?): CustomVaccineWrite? {
            val trimmed = name.trimmingWhitespacesAndNewlines()
            // In the order of the catalogue: the first one is the one a booster is kept under.
            val ordered = VaccineAntigen.slugs.filter { it in components }
            if (trimmed.isEmpty() || trimmed.characterCount > nameLimit || ordered.isEmpty()) return null
            return CustomVaccineWrite(trimmed, ordered, typicalSeriesDoses, boosterIntervalMonths)
        }
    }

    internal object Serializer : HandWrittenCodable<CustomVaccineWrite>("CustomVaccineWrite") {
        override fun init(c: KeyedDecodingContainer): CustomVaccineWrite = error("only sent")

        override fun encode(value: CustomVaccineWrite, c: KeyedEncodingContainer) {
            c.encode(value.name, "name")
            c.encode(value.components, "components")
            if (value.typicalSeriesDoses == null) c.encodeNil("typicalSeriesDoses") else c.encode(value.typicalSeriesDoses, "typicalSeriesDoses")
            if (value.boosterIntervalMonths == null) {
                c.encodeNil("boosterIntervalMonths")
            } else {
                c.encode(value.boosterIntervalMonths, "boosterIntervalMonths")
            }
        }
    }
}

/** The single antigens of the server's catalogue, in its order. */
object VaccineAntigen {
    val slugs: List<String> = listOf(
        "tetanus", "diphtheria", "pertussis", "polio", "measles", "mumps", "rubella", "varicella", "hib",
        "hepatitis-a", "hepatitis-b", "influenza", "pneumococcal", "herpes-zoster", "rsv", "covid-19", "fsme",
        "hpv", "meningococcal-acwy", "meningococcal-b", "rotavirus", "typhoid", "rabies", "yellow-fever",
        "japanese-encephalitis", "cholera", "dengue", "tuberculosis",
    )
}

/**
 * Whether a dose can carry the reminder of a booster, and at which interval the
 * form starts. The intervals are those of the server's catalogue or of the
 * person's own vaccine; a vaccine without one is never offered.
 */
data class VaccinationBoosterOffer(val antigen: String, val months: Int) {
    companion object {
        /** The entries with an interval: the antigen the server keeps the reminder under (the first component of the entry), and the months. */
        private val catalog: Map<String, VaccinationBoosterOffer> = mapOf(
            "tetanus" to VaccinationBoosterOffer(antigen = "tetanus", months = 120),
            "diphtheria" to VaccinationBoosterOffer(antigen = "diphtheria", months = 120),
            "covid-19" to VaccinationBoosterOffer(antigen = "covid-19", months = 12),
            "influenza" to VaccinationBoosterOffer(antigen = "influenza", months = 12),
            "fsme" to VaccinationBoosterOffer(antigen = "fsme", months = 60),
            "typhoid" to VaccinationBoosterOffer(antigen = "typhoid", months = 36),
            "japanese-encephalitis" to VaccinationBoosterOffer(antigen = "japanese-encephalitis", months = 12),
            "cholera" to VaccinationBoosterOffer(antigen = "cholera", months = 24),
            "td" to VaccinationBoosterOffer(antigen = "tetanus", months = 120),
            "tdap" to VaccinationBoosterOffer(antigen = "tetanus", months = 120),
            "tdap-ipv" to VaccinationBoosterOffer(antigen = "tetanus", months = 120),
        )

        /** The entry behind a slug or an own vaccine, planned or not. */
        fun entry(slug: String?, custom: Vaccination.CustomVaccineRef?): VaccinationBoosterOffer? {
            if (slug != null) return catalog[slug]
            val antigen = custom?.components?.firstOrNull() ?: return null
            return VaccinationBoosterOffer(antigen = antigen, months = custom.boosterIntervalMonths ?: return null)
        }

        /**
         * What the form offers: nothing when a booster for the antigen is
         * already planned (a second one would only move it), or when the answer
         * held the plans back (null, a grant without the measurements).
         */
        fun resolve(slug: String?, custom: Vaccination.CustomVaccineRef?, renewals: List<VaccinationRenewal>?): VaccinationBoosterOffer? {
            if (renewals == null) return null
            val entry = entry(slug = slug, custom = custom) ?: return null
            return entry.takeIf { renewals.none { it.antigen == entry.antigen } }
        }

        /** The intervals of the web's list, with the vaccine's own among them. */
        fun monthChoices(including: Int): List<Int> = setOf(6, 12, 24, 36, 60, 120, including).sorted()

        /**
         * The planned day the page of a dose shows: only on the newest dose of
         * its antigen, because that is the one the server counts from. [doses]
         * are the newest first.
         */
        fun renewal(`for`: Vaccination, `in`: List<VaccinationRenewal>?, doses: List<Vaccination>): VaccinationRenewal? {
            fun antigen(dose: Vaccination): String? = entry(slug = dose.antigenSlug, custom = dose.customVaccine)?.antigen
            val own = antigen(`for`) ?: return null
            if (doses.firstOrNull { antigen(it) == own }?.id != `for`.id) return null
            return `in`?.firstOrNull { it.antigen == own }
        }
    }
}
