package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import kotlinx.serialization.Serializable

/**
 * `PUT /api/measurements/{id}`. A key that is missing keeps what is there.
 * [diastolic] never goes out with it: the repository writes the other half of a
 * blood pressure with a request of its own.
 */
@ConsistentCopyVisibility
@Serializable(with = MeasurementPatch.Serializer::class)
data class MeasurementPatch private constructor(
    val value: Double?,
    val measuredAt: Instant?,
    val notes: String?,
    /** The note was emptied. Without a word the old one would come back. */
    val clearsNotes: Boolean,
    val diastolic: Double?,
    /** Shown at once. Sent only with [sendsGlucoseContext]. */
    val glucoseContext: GlucoseContext?,
    /** It changed, and the server takes it. Then null clears it. */
    val sendsGlucoseContext: Boolean,
) {
    internal object Serializer : HandWrittenCodable<MeasurementPatch>("MeasurementPatch") {
        /** For a patch that waits in the outbox. A null that is there is a wish and goes out again. */
        override fun init(c: KeyedDecodingContainer): MeasurementPatch {
            val notes = c.decodeIfPresent<String>("notes")
            val sendsContext = c.contains("glucoseContext")
            return MeasurementPatch(
                value = c.decodeIfPresent<Double>("value"),
                measuredAt = c.decodeDateIfPresent("measuredAt"),
                notes = notes,
                clearsNotes = notes == null && c.contains("notes"),
                diastolic = null,
                glucoseContext = if (sendsContext) c.decodeIfPresent<GlucoseContext>("glucoseContext") else null,
                sendsGlucoseContext = sendsContext,
            )
        }

        override fun encode(value: MeasurementPatch, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.value, "value")
            value.measuredAt?.let { c.encodeDate(it, "measuredAt") }
            if (value.notes != null) c.encode(value.notes, "notes") else if (value.clearsNotes) c.encodeNil("notes")
            if (value.sendsGlucoseContext) {
                if (value.glucoseContext != null) c.encode(value.glucoseContext, "glucoseContext") else c.encodeNil("glucoseContext")
            }
        }
    }

    companion object {
        fun of(
            value: Double? = null,
            measuredAt: Instant? = null,
            notes: String? = null,
            clearsNotes: Boolean = false,
            diastolic: Double? = null,
            glucoseContext: GlucoseContext? = null,
            sendsGlucoseContext: Boolean = false,
        ) = MeasurementPatch(
            value = value,
            measuredAt = measuredAt,
            notes = notes,
            clearsNotes = notes == null && clearsNotes,
            diastolic = diastolic,
            glucoseContext = glucoseContext,
            sendsGlucoseContext = sendsGlucoseContext,
        )

        /** What the sheet of a reading changed. */
        fun edit(
            row: Measurement,
            to: MeasurementValue,
            at: Instant,
            notes: String?,
            context: GlucoseContext?,
            serverTakesContext: Boolean,
        ): MeasurementPatch {
            val edited = context.takeIf { row.kind == MetricKind.glucose }
            return of(
                value = to.primaryComponent,
                measuredAt = at,
                notes = notes,
                clearsNotes = notes == null && !row.note.isNullOrEmpty(),
                diastolic = (to as? MeasurementValue.BloodPressure)?.diastolic,
                glucoseContext = edited,
                sendsGlucoseContext =
                GlucoseContextEdit.sends(kind = row.kind, initial = row.glucoseContext, edited = edited, supported = serverTakesContext),
            )
        }
    }
}

/** An older server dropped a changed context without a word, so there it is not offered. */
object GlucoseContextEdit {
    const val minimumServerVersion = "1.48.0"

    fun isSupported(defaults: UserDefaults = UserDefaults.standard): Boolean = KnownServerVersion.isAtLeast(minimumServerVersion, defaults = defaults)

    fun sends(kind: MetricKind, initial: GlucoseContext?, edited: GlucoseContext?, supported: Boolean): Boolean =
        kind == MetricKind.glucose && supported && edited != initial
}

/** `DELETE /api/measurements/by-external-ids`, for what was deleted in the health store. */
@Serializable
data class ExternalIDBatch(val externalIds: List<String>)

// omitted: WireCodingKeys: the keys stand where they are read
