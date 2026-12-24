package dev.healthlog.android.models.cycle

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.serialization.Serializable

/** A symptom a person made. */
@Serializable(with = CycleCustomSymptomDTO.Serializer::class)
data class CycleCustomSymptomDTO(val key: String, val label: String?, val icon: String?, val isActive: Boolean, val custom: Boolean) {
    val id: String
        get() = key
    val displayLabel: String?
        get() = label?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    /** The names of the server's icons; one it adds later is a tag. */
    val safeSystemImage: String
        get() = systemImage(forIcon = icon)

    companion object {
        /** Shared with the symptoms of an illness, which draw from the same list of icons. */
        fun systemImage(forIcon: String?): String = systemImages[forIcon] ?: "tag"

        private val systemImages: Map<String, String> = mapOf(
            "Activity" to "figure.run",
            "Heart" to "heart",
            "HeartPulse" to "waveform.path.ecg",
            "Brain" to "brain.head.profile",
            "Zap" to "bolt",
            "Flame" to "flame",
            "Snowflake" to "snowflake",
            "Droplet" to "drop",
            "CircleDot" to "circle.circle",
            "BatteryLow" to "battery.25percent",
            "MoonStar" to "moon.stars",
            "PersonStanding" to "figure.stand",
            "Drama" to "theatermasks",
            "Frown" to "face.dashed",
            "Cookie" to "birthday.cake",
            "Soup" to "takeoutbag.and.cup.and.straw",
            "Pill" to "pill",
            "Thermometer" to "thermometer.medium",
            "Stethoscope" to "stethoscope",
            "Tag" to "tag",
        )
    }

    internal object Serializer : HandWrittenCodable<CycleCustomSymptomDTO>("CycleCustomSymptomDTO") {
        override fun init(c: KeyedDecodingContainer) = CycleCustomSymptomDTO(
            key = c.decodeIfPresent<String>("key").orEmpty(),
            label = c.decodeIfPresent<String>("label"),
            icon = c.decodeIfPresent<String>("icon"),
            isActive = c.decodeIfPresent<Boolean>("isActive") ?: true,
            custom = c.decodeIfPresent<Boolean>("custom") ?: true,
        )

        override fun encode(value: CycleCustomSymptomDTO, c: KeyedEncodingContainer) {
            c.encode(value.key, "key")
            c.encodeIfPresent(value.label, "label")
            c.encodeIfPresent(value.icon, "icon")
            c.encode(value.isActive, "isActive")
            c.encode(value.custom, "custom")
        }
    }
}

@Serializable(with = CycleCustomSymptomsResponse.Serializer::class)
data class CycleCustomSymptomsResponse(val symptoms: List<CycleCustomSymptomDTO>) {
    internal object Serializer : HandWrittenCodable<CycleCustomSymptomsResponse>("CycleCustomSymptomsResponse") {
        override fun init(c: KeyedDecodingContainer) = CycleCustomSymptomsResponse(c.decodeIfPresent<List<CycleCustomSymptomDTO>>("symptoms").orEmpty())

        override fun encode(value: CycleCustomSymptomsResponse, c: KeyedEncodingContainer) = c.encode(value.symptoms, "symptoms")
    }
}

@Serializable
data class CycleCustomSymptomCreate(val label: String, val icon: String? = null, val categoryKey: String = "custom")

@Serializable(with = CycleCustomSymptomPatch.Serializer::class)
data class CycleCustomSymptomPatch(
    val label: String? = null,
    val icon: RecordPatchField<String> = RecordPatchField.Unchanged,
    val isActive: Boolean? = null,
) {
    internal object Serializer : HandWrittenCodable<CycleCustomSymptomPatch>("CycleCustomSymptomPatch") {
        override fun init(c: KeyedDecodingContainer) = CycleCustomSymptomPatch(
            label = c.decodeIfPresent<String>("label"),
            icon = RecordPatchField.decode<String>(c, "icon"),
            isActive = c.decodeIfPresent<Boolean>("isActive"),
        )

        override fun encode(value: CycleCustomSymptomPatch, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.label, "label")
            value.icon.encode(c, "icon")
            c.encodeIfPresent(value.isActive, "isActive")
        }
    }
}

@Serializable(with = CycleCustomSymptomDeleteResponse.Serializer::class)
data class CycleCustomSymptomDeleteResponse(val key: String, val purged: Boolean) {
    internal object Serializer : HandWrittenCodable<CycleCustomSymptomDeleteResponse>("CycleCustomSymptomDeleteResponse") {
        override fun init(c: KeyedDecodingContainer) =
            CycleCustomSymptomDeleteResponse(key = c.decodeIfPresent<String>("key").orEmpty(), purged = c.decodeIfPresent<Boolean>("purged") ?: false)
    }
}
