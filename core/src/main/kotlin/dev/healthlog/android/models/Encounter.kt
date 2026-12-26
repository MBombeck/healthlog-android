package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

// The booked visits, as far as the page for check-ups shows them. Everything
// beyond the id and the time may be missing, and every word is kept as it came,
// so an older and a newer server both fill the list.

/** `GET /api/encounters`: what lies ahead, the soonest first. */
@Serializable(with = UpcomingEncounters.Serializer::class)
data class UpcomingEncounters(val upcoming: List<EncounterDTO>) {
    internal object Serializer : HandWrittenCodable<UpcomingEncounters>("UpcomingEncounters") {
        override fun init(c: KeyedDecodingContainer) =
            UpcomingEncounters(tryOrNull { c.decodeLossyArray<EncounterDTO>("upcoming") }.orEmpty())
    }
}

@Serializable(with = EncounterDTO.Serializer::class)
data class EncounterDTO(
    val id: String,
    val occurredAt: Instant,
    /** `PLANNED`, `DONE`, `CANCELLED`, `NO_SHOW`. */
    val status: String? = "PLANNED",
    val kind: String? = null,
    val practitioner: Practitioner? = null,
    /** Only on a booked visit. */
    val preparation: EncounterPreparation? = null,
    /** The series it is a session of. */
    val series: EncounterSeriesRef? = null,
    /** See [VisitQuestionsContract]. Null from a server without them. */
    val questions: List<VisitQuestion>? = null,
) {
    /** From `UnifiedSharingStore+VisitWindow.swift`. */
    val hasOpenQuestions: Boolean
        get() = questions?.any { !it.done } == true

    @Serializable
    data class Practitioner(val name: String? = null, val specialty: String? = null, val practice: String? = null)

    internal object Serializer : HandWrittenCodable<EncounterDTO>("EncounterDTO") {
        override fun init(c: KeyedDecodingContainer) = EncounterDTO(
            id = c.decode<String>("id"),
            occurredAt = c.decodeDate("occurredAt"),
            status = tryOrNull { c.decodeIfPresent<String>("status") },
            kind = tryOrNull { c.decodeIfPresent<String>("kind") },
            practitioner = tryOrNull { c.decodeIfPresent<Practitioner>("practitioner") },
            preparation = tryOrNull { c.decodeIfPresent<EncounterPreparation>("preparation") },
            series = tryOrNull { c.decodeIfPresent<EncounterSeriesRef>("series") },
            questions = tryOrNull { c.decodeIfPresent<List<VisitQuestion>>(VisitQuestionsContract.field) },
        )
    }
}

/** From which day to which a visit is prepared, and why from there. The days are those of the record's calendar and no moments. */
@Serializable(with = EncounterPreparation.Serializer::class)
data class EncounterPreparation(
    val from: String,
    /** The day of the visit. */
    val to: String,
    val basis: Basis,
    val since: Since?,
    /** The last visit lies further back than a report reaches. */
    val capped: Boolean? = null,
) {
    sealed interface Basis {
        data object Practitioner : Basis
        data object Specialty : Basis
        data object Kind : Basis
        data object Default : Basis

        /** A rule this app does not know. Shown like [Default]. */
        data class Unknown(val raw: String) : Basis

        companion object {
            fun of(raw: String): Basis = when (raw) {
                "practitioner" -> Practitioner
                "specialty" -> Specialty
                "kind" -> Kind
                "default" -> Default
                else -> Unknown(raw)
            }
        }
    }

    /** The visit it starts at. */
    @Serializable(with = Since.Serializer::class)
    data class Since(val occurredAt: Instant?, val kind: String?, val practitionerName: String?, val specialty: String?) {
        internal object Serializer : HandWrittenCodable<Since>("EncounterPreparation.Since") {
            override fun init(c: KeyedDecodingContainer) = Since(
                occurredAt = tryOrNull { c.decodeDateIfPresent("occurredAt") },
                kind = tryOrNull { c.decodeIfPresent<String>("kind") },
                practitionerName = tryOrNull { c.decodeIfPresent<String>("practitionerName") },
                specialty = tryOrNull { c.decodeIfPresent<String>("specialty") },
            )
        }
    }

    internal object Serializer : HandWrittenCodable<EncounterPreparation>("EncounterPreparation") {
        override fun init(c: KeyedDecodingContainer) = EncounterPreparation(
            from = c.decode<String>("from"),
            to = c.decode<String>("to"),
            basis = Basis.of(c.decodeIfPresent<String>("basis") ?: "default"),
            since = tryOrNull { c.decodeIfPresent<Since>("since") },
            capped = tryOrNull { c.decodeIfPresent<Boolean>("capped") },
        )
    }
}

// omitted: Lenient, value: `decodeLossyArray` skips what it cannot read
