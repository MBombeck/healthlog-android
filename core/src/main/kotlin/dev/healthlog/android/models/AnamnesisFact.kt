package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// The answers about smoking, alcohol and shift work, `/api/anamnesis/facts`.
//
// Two things set them apart from a setting. That nobody ever answered is not
// the answer "none". And every answer holds from a day on: a correction writes
// a new revision and closes the old one, so what was true before stays
// readable. The id of a revision is also the token of a change: an old id is
// answered with 404, and then the answers are read again.

@Serializable
enum class AnamnesisFactKind(override val rawValue: String) : RawRepresentable {
    @SerialName("SMOKING_STATUS")
    smokingStatus("SMOKING_STATUS"),

    @SerialName("ALCOHOL_PATTERN")
    alcoholPattern("ALCOHOL_PATTERN"),

    @SerialName("SHIFT_SCHEDULE")
    shiftSchedule("SHIFT_SCHEDULE"),
    ;

    val id: String get() = rawValue

    /** What the server takes for this kind, in its order. */
    val allowedValues: List<AnamnesisFactValue>
        get() = when (this) {
            smokingStatus -> listOf(AnamnesisFactValue.never, AnamnesisFactValue.former, AnamnesisFactValue.current)
            alcoholPattern -> listOf(AnamnesisFactValue.declaredNone, AnamnesisFactValue.occasional, AnamnesisFactValue.weekly, AnamnesisFactValue.mostDays)
            shiftSchedule -> listOf(AnamnesisFactValue.declaredNone, AnamnesisFactValue.fixedShift, AnamnesisFactValue.rotating)
        }

    fun allows(value: AnamnesisFactValue): Boolean = value in allowedValues
}

/** An answer. One this app does not know keeps its word. */
@Serializable
@JvmInline
value class AnamnesisFactValue(val rawValue: String) {
    val isUnknown: Boolean get() = this !in known

    companion object {
        val never = AnamnesisFactValue("NEVER")
        val former = AnamnesisFactValue("FORMER")
        val current = AnamnesisFactValue("CURRENT")

        /** Said to be none, for alcohol and for shift work. */
        val declaredNone = AnamnesisFactValue("NONE")
        val occasional = AnamnesisFactValue("OCCASIONAL")
        val weekly = AnamnesisFactValue("WEEKLY")
        val mostDays = AnamnesisFactValue("MOST_DAYS")
        val fixedShift = AnamnesisFactValue("FIXED_SHIFT")
        val rotating = AnamnesisFactValue("ROTATING")
        private val known = setOf(never, former, current, declaredNone, occasional, weekly, mostDays, fixedShift, rotating)
    }
}

/** Whether the person said it for the first time or corrected it. */
@Serializable
@JvmInline
value class AnamnesisFactProvenance(val rawValue: String) {
    companion object {
        val userReported = AnamnesisFactProvenance("USER_REPORTED")
        val userCorrection = AnamnesisFactProvenance("USER_CORRECTION")
    }
}

/** One answer and the time it held. */
@Serializable
data class AnamnesisFactRevision(
    val id: String,
    val kind: AnamnesisFactKind,
    /** Null exactly when it is [unreadable]. */
    val value: AnamnesisFactValue? = null,
    val unreadable: Boolean,
    val validFrom: WireDate,
    /** Null while it holds. */
    val validUntil: WireDate? = null,
    val provenance: AnamnesisFactProvenance,
    val supersededByRevisionId: String? = null,
    val createdAt: WireDate,
) {
    val isCurrent: Boolean get() = validUntil == null && supersededByRevisionId == null
    val isCorrection: Boolean get() = provenance == AnamnesisFactProvenance.userCorrection
}

/** What is known about one kind. */
sealed interface AnamnesisFactState {
    /** Nobody ever answered. That is not the answer "none". */
    data object NeverRecorded : AnamnesisFactState
    data class Unreadable(override val revision: AnamnesisFactRevision) : AnamnesisFactState
    data class Recorded(override val revision: AnamnesisFactRevision, override val value: AnamnesisFactValue) : AnamnesisFactState

    val revision: AnamnesisFactRevision? get() = null
    val value: AnamnesisFactValue? get() = null
    val isRecorded: Boolean get() = revision != null
}

/** `GET /api/anamnesis/facts` */
@Serializable(with = AnamnesisFactsPayload.Serializer::class)
data class AnamnesisFactsPayload(val current: Map<AnamnesisFactKind, AnamnesisFactRevision>, val history: List<AnamnesisFactRevision>) {
    fun state(`for`: AnamnesisFactKind): AnamnesisFactState {
        val revision = current[`for`] ?: return AnamnesisFactState.NeverRecorded
        val value = revision.value
        return if (value == null || revision.unreadable) AnamnesisFactState.Unreadable(revision) else AnamnesisFactState.Recorded(revision, value)
    }

    /** The newest first, whatever order the server has. */
    fun history(`for`: AnamnesisFactKind): List<AnamnesisFactRevision> = history.filter { it.kind == `for` }.sortedByDescending { it.validFrom }

    /** The kinds that were ever answered. */
    val recordedKinds: List<AnamnesisFactKind> get() = AnamnesisFactKind.entries.filter { it in current }

    companion object {
        val empty = AnamnesisFactsPayload(current = emptyMap(), history = emptyList())
    }

    internal object Serializer : HandWrittenCodable<AnamnesisFactsPayload>("AnamnesisFactsPayload") {
        override fun init(c: KeyedDecodingContainer): AnamnesisFactsPayload {
            val slots = c.decodeIfPresent<JsonObject>("current").orEmpty()
            val current = slots.mapNotNull { (rawKind, slot) ->
                val kind = AnamnesisFactKind.entries.fromRawValue(rawKind) ?: return@mapNotNull null
                tryOrNull { c.json.decodeFromJsonElement(AnamnesisFactRevision.serializer(), slot) }?.let { kind to it }
            }
            return AnamnesisFactsPayload(current = current.toMap(), history = c.decodeLossyArray<AnamnesisFactRevision>("history"))
        }
    }
}

/** `POST /api/anamnesis/facts` */
@Serializable
data class AnamnesisFactCreate(val kind: AnamnesisFactKind, val value: AnamnesisFactValue)

/** `PATCH /api/anamnesis/facts/{id}` */
@Serializable
data class AnamnesisFactCorrection(val value: AnamnesisFactValue)

/** The answer of a removal. [removedAt] is the end the revision got. */
@Serializable
data class RemovedAnamnesisFact(val id: String, val kind: AnamnesisFactKind, val removedAt: WireDate) {
    val endedAt: Instant get() = removedAt
}
// inlined: unknown: a word outside the known ones, `isUnknown`
// inlined: neverRecorded, recorded: `NeverRecorded` and `Recorded`, cases of an interface
// inlined: LossyAnamnesisRevision: decodeLossyArray
