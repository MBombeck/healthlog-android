package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * Several visits that belong together, like six sessions of physiotherapy. How
 * far it is gone says the server; nothing is counted here. Beyond the id
 * everything may be missing.
 */
@Serializable(with = TreatmentSeriesDTO.Serializer::class)
data class TreatmentSeriesDTO(
    val id: String,
    val title: String?,
    /** What kind of visit the sessions are. */
    val kind: String? = "THERAPY",
    /** Null without an end. */
    val plannedSessions: Int?,
    val startsOn: String?,
    /** The last day it holds for. */
    val validUntil: String? = null,
    /** Set when it was ended by hand. */
    val endedOn: String? = null,
    val status: TreatmentSeriesStatus,
    val sessions: TreatmentSeriesSessions?,
    val firstSessionAt: Instant? = null,
    val lastSessionAt: Instant? = null,
    val nextSessionAt: Instant? = null,
    val prescriber: SeriesPractitioner? = null,
    val performer: SeriesPractitioner? = null,
    /** What it treats. A server before 1.51 names one at most, and it stands here as well. */
    val conditions: List<SeriesLinkedCondition> = emptyList(),
    val note: String? = null,
    /** Only when one series is read, the oldest first. */
    val visits: List<EncounterDTO> = emptyList(),
) {
    /** The first of [conditions], for a server that takes only one. */
    val condition: SeriesLinkedCondition?
        get() = conditions.firstOrNull()

    /** It runs or is yet to begin. */
    val isOpen: Boolean
        get() = status == TreatmentSeriesStatus.Planned || status == TreatmentSeriesStatus.Active

    internal object Serializer : HandWrittenCodable<TreatmentSeriesDTO>("TreatmentSeriesDTO") {
        override fun init(c: KeyedDecodingContainer) = TreatmentSeriesDTO(
            id = c.decode<String>("id"),
            title = tryOrNull { c.decodeIfPresent<String>("title") },
            kind = tryOrNull { c.decodeIfPresent<String>("kind") },
            plannedSessions = tryOrNull { c.decodeIfPresent<Int>("plannedSessions") },
            startsOn = tryOrNull { c.decodeIfPresent<String>("startsOn") },
            validUntil = tryOrNull { c.decodeIfPresent<String>("validUntil") },
            endedOn = tryOrNull { c.decodeIfPresent<String>("endedOn") },
            status = TreatmentSeriesStatus.of(tryOrNull { c.decodeIfPresent<String>("status") }),
            sessions = tryOrNull { c.decodeIfPresent<TreatmentSeriesSessions>("sessions") },
            firstSessionAt = tryOrNull { c.decodeDateIfPresent("firstSessionAt") },
            lastSessionAt = tryOrNull { c.decodeDateIfPresent("lastSessionAt") },
            nextSessionAt = tryOrNull { c.decodeDateIfPresent("nextSessionAt") },
            prescriber = tryOrNull { c.decodeIfPresent<SeriesPractitioner>("prescriber") },
            performer = tryOrNull { c.decodeIfPresent<SeriesPractitioner>("performer") },
            conditions = conditions(c),
            note = tryOrNull { c.decodeIfPresent<String>("note") },
            visits = tryOrNull { c.decodeLossyArray<EncounterDTO>("visits") }.orEmpty(),
        )

        private fun conditions(c: KeyedDecodingContainer): List<SeriesLinkedCondition> {
            val list = if (c.contains("conditions") && !c.decodeNil("conditions")) {
                tryOrNull { c.decodeLossyArray<SeriesLinkedCondition>("conditions") }
            } else {
                null
            }
            return list ?: listOfNotNull(tryOrNull { c.decodeIfPresent<SeriesLinkedCondition>("condition") })
        }
    }
}

/** Worked out by the server. A word nobody knows is kept and shown without a label. */
sealed interface TreatmentSeriesStatus {
    data object Planned : TreatmentSeriesStatus
    data object Active : TreatmentSeriesStatus
    data object Completed : TreatmentSeriesStatus
    data object Expired : TreatmentSeriesStatus
    data class Unknown(val raw: String) : TreatmentSeriesStatus

    companion object {
        fun of(raw: String?): TreatmentSeriesStatus = when (raw) {
            "PLANNED" -> Planned
            "ACTIVE" -> Active
            "COMPLETED" -> Completed
            "EXPIRED" -> Expired
            else -> Unknown(raw.orEmpty())
        }
    }
}

@Serializable(with = TreatmentSeriesSessions.Serializer::class)
data class TreatmentSeriesSessions(
    val done: Int,
    /** Still ahead. */
    val booked: Int,
    /** Called off or missed. They use nothing up. */
    val cancelled: Int,
    /** Null without an end. */
    val remaining: Int?,
) {
    internal object Serializer : HandWrittenCodable<TreatmentSeriesSessions>("TreatmentSeriesSessions") {
        override fun init(c: KeyedDecodingContainer) = TreatmentSeriesSessions(
            done = tryOrNull { c.decodeIfPresent<Int>("done") } ?: 0,
            booked = tryOrNull { c.decodeIfPresent<Int>("booked") } ?: 0,
            cancelled = tryOrNull { c.decodeIfPresent<Int>("cancelled") } ?: 0,
            remaining = tryOrNull { c.decodeIfPresent<Int>("remaining") },
        )
    }
}

/** Who ordered it, or who gives it. */
@Serializable(with = SeriesPractitioner.Serializer::class)
data class SeriesPractitioner(val id: String, val name: String?, val specialty: String? = null, val practice: String? = null) {
    /** The name, else the practice. */
    val displayName: String?
        get() = listOfNotNull(name, practice).map { it.trimmingWhitespacesAndNewlines() }.firstOrNull { it.isNotEmpty() }

    internal object Serializer : HandWrittenCodable<SeriesPractitioner>("SeriesPractitioner") {
        override fun init(c: KeyedDecodingContainer) = SeriesPractitioner(
            id = c.decode<String>("id"),
            name = tryOrNull { c.decodeIfPresent<String>("name") },
            specialty = tryOrNull { c.decodeIfPresent<String>("specialty") },
            practice = tryOrNull { c.decodeIfPresent<String>("practice") },
        )
    }
}

/** An illness the series treats. Redacted and without a name where the record is shared without its illnesses. */
@Serializable(with = SeriesLinkedCondition.Serializer::class)
data class SeriesLinkedCondition(
    val id: String,
    val label: String?,
    /** The day it began. */
    val date: String? = null,
    val redacted: Boolean = false,
) {
    val visibleLabel: String?
        get() = if (redacted) null else label?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    internal object Serializer : HandWrittenCodable<SeriesLinkedCondition>("SeriesLinkedCondition") {
        override fun init(c: KeyedDecodingContainer) = SeriesLinkedCondition(
            id = c.decode<String>("id"),
            label = tryOrNull { c.decodeIfPresent<String>("label") },
            date = tryOrNull { c.decodeIfPresent<String>("date") },
            redacted = tryOrNull { c.decodeIfPresent<Boolean>("redacted") } == true,
        )
    }
}

/** The series a visit is a session of: "session 3 of 6". */
@Serializable(with = EncounterSeriesRef.Serializer::class)
data class EncounterSeriesRef(
    val id: String,
    val title: String?,
    /** From one on. Null for a session that was called off or missed. */
    val sessionNumber: Int?,
    val plannedSessions: Int?,
) {
    internal object Serializer : HandWrittenCodable<EncounterSeriesRef>("EncounterSeriesRef") {
        override fun init(c: KeyedDecodingContainer) = EncounterSeriesRef(
            id = c.decode<String>("id"),
            title = tryOrNull { c.decodeIfPresent<String>("title") },
            sessionNumber = tryOrNull { c.decodeIfPresent<Int>("sessionNumber") },
            plannedSessions = tryOrNull { c.decodeIfPresent<Int>("plannedSessions") },
        )
    }
}

/** `GET /api/treatment-series` */
@Serializable(with = TreatmentSeriesList.Serializer::class)
data class TreatmentSeriesList(val series: List<TreatmentSeriesDTO>) {
    internal object Serializer : HandWrittenCodable<TreatmentSeriesList>("TreatmentSeriesList") {
        override fun init(c: KeyedDecodingContainer) =
            TreatmentSeriesList(tryOrNull { c.decodeLossyArray<TreatmentSeriesDTO>("series") }.orEmpty())
    }
}

// MARK: - Writes

/** In the order of the server. */
object TreatmentSeriesKind {
    val all = listOf("THERAPY", "ROUTINE", "SPECIALIST", "PREVENTIVE", "ACUTE", "EMERGENCY", "HOSPITAL", "PROCEDURE", "OTHER")
}

/** A new series with everything the form holds, or a change with only what changed. */
@Serializable(with = TreatmentSeriesWrite.Serializer::class)
data class TreatmentSeriesWrite(
    val title: RecordPatchField<String> = RecordPatchField.Unchanged,
    val kind: RecordPatchField<String> = RecordPatchField.Unchanged,
    val plannedSessions: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val startsOn: RecordPatchField<String> = RecordPatchField.Unchanged,
    val validUntil: RecordPatchField<String> = RecordPatchField.Unchanged,
    val endedOn: RecordPatchField<String> = RecordPatchField.Unchanged,
    val prescriberId: RecordPatchField<String> = RecordPatchField.Unchanged,
    val performerId: RecordPatchField<String> = RecordPatchField.Unchanged,
    /** For a server that takes one condition. Never together with [episodeIds]. */
    val episodeId: RecordPatchField<String> = RecordPatchField.Unchanged,
    /** All of them, and an empty list for none. */
    val episodeIds: RecordPatchField<List<String>> = RecordPatchField.Unchanged,
    val note: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    /** The server refuses it, so it is not sent. */
    val isEmpty: Boolean
        get() = this == TreatmentSeriesWrite()

    internal object Serializer : HandWrittenCodable<TreatmentSeriesWrite>("TreatmentSeriesWrite") {
        override fun init(c: KeyedDecodingContainer): TreatmentSeriesWrite = throw SerializationException("TreatmentSeriesWrite is only written")

        override fun encode(value: TreatmentSeriesWrite, c: KeyedEncodingContainer) {
            value.title.encode(into = c, forKey = "title")
            value.kind.encode(into = c, forKey = "kind")
            value.plannedSessions.encode(into = c, forKey = "plannedSessions")
            value.startsOn.encode(into = c, forKey = "startsOn")
            value.validUntil.encode(into = c, forKey = "validUntil")
            value.endedOn.encode(into = c, forKey = "endedOn")
            value.prescriberId.encode(into = c, forKey = "prescriberId")
            value.performerId.encode(into = c, forKey = "performerId")
            value.episodeId.encode(into = c, forKey = "episodeId")
            value.episodeIds.encode(into = c, forKey = "episodeIds")
            value.note.encode(into = c, forKey = "note")
        }
    }
}

/** `POST /api/encounters`. [seriesId] only for a server that knows series: an older one refuses the key. */
@Serializable
data class SeriesVisitCreate(val occurredAt: WireDate, val status: String, val kind: String? = null, val seriesId: String? = null)

/** `PATCH /api/encounters/{id}`. Clearing [seriesId] takes the visit out of its series. */
@Serializable(with = SeriesVisitUpdate.Serializer::class)
data class SeriesVisitUpdate(
    val occurredAt: RecordPatchField<Instant> = RecordPatchField.Unchanged,
    val status: RecordPatchField<String> = RecordPatchField.Unchanged,
    val seriesId: RecordPatchField<String> = RecordPatchField.Unchanged,
) {
    val isEmpty: Boolean
        get() = this == SeriesVisitUpdate()

    internal object Serializer : HandWrittenCodable<SeriesVisitUpdate>("SeriesVisitUpdate") {
        override fun init(c: KeyedDecodingContainer): SeriesVisitUpdate = throw SerializationException("SeriesVisitUpdate is only written")

        override fun encode(value: SeriesVisitUpdate, c: KeyedEncodingContainer) {
            when (val at = value.occurredAt) {
                is RecordPatchField.Unchanged -> Unit
                is RecordPatchField.Clear -> c.encodeNil("occurredAt")
                is RecordPatchField.Set -> c.encodeDate(at.newValue, "occurredAt")
            }
            value.status.encode(into = c, forKey = "status")
            value.seriesId.encode(into = c, forKey = "seriesId")
        }
    }
}

/** What a write names may be gone, deleted on the web while the sheet was open. Then nothing was written. */
object TreatmentSeriesRefusal {
    const val seriesNotFoundCode = "encounter.series-not-found"
    const val conditionNotFoundCode = "treatment_series.condition-not-found"

    fun isConditionNotFound(error: Throwable): Boolean = isNotFound(error, conditionNotFoundCode)

    fun isSeriesNotFound(error: Throwable): Boolean = isNotFound(error, seriesNotFoundCode)

    private fun isNotFound(error: Throwable, code: String): Boolean = error is HLError.Server && error.status == 404 && error.code == code
}
