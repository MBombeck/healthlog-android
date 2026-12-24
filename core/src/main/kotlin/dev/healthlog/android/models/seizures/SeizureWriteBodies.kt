package dev.healthlog.android.models.seizures

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespaces
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import kotlinx.serialization.Serializable

/** A rescue dose as the timer or the page of a seizure sends it. */
@Serializable
data class SeizureRescueDoseCreate(
    val medicationId: String? = null,
    val medicationName: String? = null,
    val doseAmount: Double? = null,
    val doseUnit: String? = null,
    val route: SeizureRescueRoute? = null,
    val givenAt: String,
    val givenBy: SeizureObserverRole? = null,
    val effect: SeizureRescueEffect? = null,
    val seizureEndedAt: String? = null,
) {
    companion object {
        /** The dose the plan of the type names, given at [givenAt]. */
        fun fromPlan(type: SeizureTypeDTO, givenAt: Instant) = SeizureRescueDoseCreate(
            medicationId = type.rescueMedicationId,
            medicationName = type.rescueMedicationName,
            doseAmount = type.rescueDoseAmount,
            doseUnit = type.rescueDoseUnit,
            route = type.rescueRoute,
            givenAt = SeizureDateFormat.wire(givenAt),
        )
    }
}

@Serializable(with = SeizureRescueDosePatch.Serializer::class)
data class SeizureRescueDosePatch(
    val effect: SeizureRescueEffect? = null,
    val givenBy: RecordPatchField<SeizureObserverRole> = RecordPatchField.Unchanged,
    val route: RecordPatchField<SeizureRescueRoute> = RecordPatchField.Unchanged,
) {
    internal object Serializer : HandWrittenCodable<SeizureRescueDosePatch>("SeizureRescueDosePatch") {
        override fun init(c: KeyedDecodingContainer): SeizureRescueDosePatch = error("only sent")

        override fun encode(value: SeizureRescueDosePatch, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.effect, "effect")
            value.givenBy.encode(into = c, forKey = "givenBy")
            value.route.encode(into = c, forKey = "route")
        }
    }
}

/** A seizure as the form sends it. A change always names every field: null clears it. */
@Serializable(with = SeizureEventWrite.Serializer::class)
data class SeizureEventWrite(
    val mode: Mode,
    val typeProfileId: String? = null,
    val onsetAt: String,
    val onsetPrecision: SeizureOnsetPrecision = SeizureOnsetPrecision.exact,
    val durationSec: Int? = null,
    val durationSource: SeizureDurationSource = SeizureDurationSource.unknown,
    val count: Int = 1,
    val certainty: SeizureCertainty = SeizureCertainty.confirmed,
    val sleepState: SeizureSleepState = SeizureSleepState.unknown,
    val semiology: List<SeizureSemiology> = emptyList(),
    val triggers: List<SeizureTrigger> = emptyList(),
    val postictal: List<SeizurePostictal> = emptyList(),
    val injuries: List<SeizureInjury> = emptyList(),
    val emergency: SeizureEmergency = SeizureEmergency.noneNoted,
    val witnessed: Boolean? = null,
    val witnessRole: SeizureObserverRole? = null,
    val note: String = "",
    /** Written along with a new seizure. */
    val rescueDoses: List<SeizureRescueDoseCreate> = emptyList(),
) {
    enum class Mode { create, update }

    /** What the server insists on: without a duration it is unknown, with one it is not. */
    val resolvedDurationSource: SeizureDurationSource
        get() = when {
            durationSec == null -> SeizureDurationSource.unknown
            durationSource == SeizureDurationSource.unknown || durationSource == SeizureDurationSource.unrecognized -> SeizureDurationSource.estimated
            else -> durationSource
        }

    companion object {
        const val maxRescueDoses = 5
        const val maxDurationSec = 86400
        val countRange = 1..500
    }

    internal object Serializer : HandWrittenCodable<SeizureEventWrite>("SeizureEventWrite") {
        override fun init(c: KeyedDecodingContainer): SeizureEventWrite = error("only sent")

        private inline fun <reified T : Any> KeyedEncodingContainer.encodeOrNil(value: T?, name: String) = if (value == null) encodeNil(name) else encode(value, name)

        override fun encode(value: SeizureEventWrite, c: KeyedEncodingContainer) {
            val note = value.note.trimmingWhitespacesAndNewlines()
            c.encode(value.onsetAt, "onsetAt")
            c.encode(value.onsetPrecision, "onsetPrecision")
            c.encode(value.count.coerceIn(countRange), "count")
            c.encode(value.certainty, "certainty")
            c.encode(value.sleepState, "sleepState")
            c.encode(value.semiology, "semiology")
            c.encode(value.triggers, "triggers")
            c.encode(value.postictal, "postictal")
            c.encode(value.injuries, "injuries")
            c.encode(value.emergency, "emergency")
            c.encode(value.resolvedDurationSource, "durationSource")
            val duration = value.durationSec?.coerceIn(0, maxDurationSec)
            when (value.mode) {
                Mode.create -> {
                    c.encodeIfPresent(value.typeProfileId, "typeProfileId")
                    c.encodeIfPresent(duration, "durationSec")
                    c.encodeIfPresent(value.witnessed, "witnessed")
                    c.encodeIfPresent(value.witnessRole, "witnessRole")
                    if (note.isNotEmpty()) c.encode(note, "note")
                    if (value.rescueDoses.isNotEmpty()) c.encode(value.rescueDoses.take(maxRescueDoses), "rescueDoses")
                }
                Mode.update -> {
                    c.encodeOrNil(value.typeProfileId, "typeProfileId")
                    c.encodeOrNil(duration, "durationSec")
                    c.encodeOrNil(value.witnessed, "witnessed")
                    c.encodeOrNil(value.witnessRole, "witnessRole")
                    c.encode(note, "note")
                }
            }
        }
    }
}

/** A type as the app sends it. The plan and its medication are not among the fields: they are set on the web. */
@Serializable(with = SeizureTypeWrite.Serializer::class)
data class SeizureTypeWrite(
    val label: String? = null,
    val ilaeType: SeizureIlaeType? = null,
    val usualDurationSec: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val archived: Boolean? = null,
    val rescuePlan: RecordPatchField<String> = RecordPatchField.Unchanged,
    val rescueMedicationId: RecordPatchField<String> = RecordPatchField.Unchanged,
    val rescueDoseAmount: RecordPatchField<Double> = RecordPatchField.Unchanged,
    val rescueDoseUnit: RecordPatchField<String> = RecordPatchField.Unchanged,
    val rescueRoute: RecordPatchField<SeizureRescueRoute> = RecordPatchField.Unchanged,
) {
    companion object {
        const val labelMax = 40
    }

    internal object Serializer : HandWrittenCodable<SeizureTypeWrite>("SeizureTypeWrite") {
        override fun init(c: KeyedDecodingContainer): SeizureTypeWrite = error("only sent")

        override fun encode(value: SeizureTypeWrite, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.label?.trimmingWhitespaces()?.prefixCharacters(labelMax), "label")
            c.encodeIfPresent(value.ilaeType, "ilaeType")
            value.usualDurationSec.encode(into = c, forKey = "usualDurationSec")
            c.encodeIfPresent(value.archived, "archived")
            value.rescuePlan.encode(into = c, forKey = "rescuePlan")
            value.rescueMedicationId.encode(into = c, forKey = "rescueMedicationId")
            value.rescueDoseAmount.encode(into = c, forKey = "rescueDoseAmount")
            value.rescueDoseUnit.encode(into = c, forKey = "rescueDoseUnit")
            value.rescueRoute.encode(into = c, forKey = "rescueRoute")
        }
    }
}

/** `PATCH /api/seizures/settings`. */
@Serializable
data class SeizureSettingsPatch(val clusterCount: Int, val clusterWindowHours: Int) {
    companion object {
        operator fun invoke(rule: SeizureClusterRule) = SeizureSettingsPatch(
            clusterCount = rule.count.coerceIn(SeizureClusterRule.countRange),
            clusterWindowHours = rule.windowHours.coerceIn(SeizureClusterRule.windowRange),
        )
    }
}
