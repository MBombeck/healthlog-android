package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** Booked visits, the soonest first, and past ones, the newest first. A row without an id or a date is left out. */
@Serializable(with = VisitList.Serializer::class)
data class VisitList(val upcoming: List<Visit> = emptyList(), val past: List<Visit> = emptyList()) {
    internal object Serializer : HandWrittenCodable<VisitList>("VisitList") {
        override fun init(c: KeyedDecodingContainer) = VisitList(
            upcoming = tryOrNull { c.decodeLossyArray<Visit>("upcoming") }.orEmpty(),
            past = tryOrNull { c.decodeLossyArray<Visit>("past") }.orEmpty(),
        )

        override fun encode(value: VisitList, c: KeyedEncodingContainer) {
            c.encode(value.upcoming, "upcoming")
            c.encode(value.past, "past")
        }
    }
}

/** One visit. Everything but its id and its date may be missing, and a word this app does not know stays as it came. */
@Serializable(with = Visit.Serializer::class)
data class Visit(
    val id: String,
    val occurredAt: Instant,
    /** `PLANNED`, `DONE`, `CANCELLED`, `NO_SHOW`, or something newer. */
    val status: String? = null,
    val kind: String? = null,
    val practitioner: Practitioner? = null,
    /** In the person's own words. */
    val reason: String? = null,
    val outcome: String? = null,
) {
    @Serializable(with = Practitioner.Serializer::class)
    data class Practitioner(val name: String?, val specialty: String?, val practice: String?) {
        internal object Serializer : HandWrittenCodable<Practitioner>("Visit.Practitioner") {
            override fun init(c: KeyedDecodingContainer) = Practitioner(
                name = tryOrNull { c.decodeIfPresent<String>("name") },
                specialty = tryOrNull { c.decodeIfPresent<String>("specialty") },
                practice = tryOrNull { c.decodeIfPresent<String>("practice") },
            )

            override fun encode(value: Practitioner, c: KeyedEncodingContainer) {
                c.encodeIfPresent(value.name, "name")
                c.encodeIfPresent(value.specialty, "specialty")
                c.encodeIfPresent(value.practice, "practice")
            }
        }
    }

    internal object Serializer : HandWrittenCodable<Visit>("Visit") {
        override fun init(c: KeyedDecodingContainer) = Visit(
            id = c.decode<String>("id"),
            occurredAt = c.decodeDate("occurredAt"),
            status = tryOrNull { c.decodeIfPresent<String>("status") },
            kind = tryOrNull { c.decodeIfPresent<String>("kind") },
            practitioner = tryOrNull { c.decodeIfPresent<Practitioner>("practitioner") },
            reason = tryOrNull { c.decodeIfPresent<String>("reason") },
            outcome = tryOrNull { c.decodeIfPresent<String>("outcome") },
        )

        override fun encode(value: Visit, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encodeDate(value.occurredAt, "occurredAt")
            c.encodeIfPresent(value.status, "status")
            c.encodeIfPresent(value.kind, "kind")
            c.encodeIfPresent(value.practitioner, "practitioner")
            c.encodeIfPresent(value.reason, "reason")
            c.encodeIfPresent(value.outcome, "outcome")
        }
    }
}
