package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRawIfPresent
import dev.healthlog.android.util.encodeRawIfPresent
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
    /** Where on the body, for a procedure. */
    val bodySite: String? = null,
    val laterality: VisitSide? = null,
    /** The treatment series this visit is a session of. */
    val series: EncounterSeriesRef? = null,
    /**
     * What is filed against the visit; null when the answer did not say (a fresh
     * create, a list an older app cached), and then an edit reads the visit
     * first instead of unfiling anything.
     */
    val links: VisitLinks? = null,
    /** Every related record, resolved by the server; only the read of one visit carries it. */
    val related: RelatedLinks? = null,
    /** The questions for the visit, see [VisitQuestionsContract]; null from a server without them. */
    val questions: List<VisitQuestion>? = null,
) {
    /** This row with what only the read of one visit knows. */
    fun adopting(detail: Visit?): Visit {
        if (detail == null || detail.id != id) return this
        return copy(links = links ?: detail.links, related = related ?: detail.related, questions = questions ?: detail.questions)
    }

    /** The ids of the related records of one kind. */
    fun relatedIDs(kind: RelatedLink.Kind): List<String> = related?.items.orEmpty().filter { it.kind == kind }.map { it.recordID }

    @Serializable(with = Practitioner.Serializer::class)
    data class Practitioner(val id: String? = null, val name: String?, val specialty: String?, val practice: String?) {
        internal object Serializer : HandWrittenCodable<Practitioner>("Visit.Practitioner") {
            override fun init(c: KeyedDecodingContainer) = Practitioner(
                id = tryOrNull { c.decodeIfPresent<String>("id") },
                name = tryOrNull { c.decodeIfPresent<String>("name") },
                specialty = tryOrNull { c.decodeIfPresent<String>("specialty") },
                practice = tryOrNull { c.decodeIfPresent<String>("practice") },
            )

            override fun encode(value: Practitioner, c: KeyedEncodingContainer) {
                c.encodeIfPresent(value.id, "id")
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
            bodySite = tryOrNull { c.decodeIfPresent<String>("bodySite") },
            laterality = tryOrNull { c.decodeRawIfPresent<VisitSide>("laterality") },
            series = tryOrNull { c.decodeIfPresent<EncounterSeriesRef>("series") },
            links = tryOrNull { c.decodeIfPresent<VisitLinks>("links") },
            related = if (c.contains("related")) tryOrNull { c.decode<RelatedLinks>("related") } else null,
            questions = tryOrNull { c.decodeIfPresent<List<VisitQuestion>>(VisitQuestionsContract.field) },
        )

        override fun encode(value: Visit, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encodeDate(value.occurredAt, "occurredAt")
            c.encodeIfPresent(value.status, "status")
            c.encodeIfPresent(value.kind, "kind")
            c.encodeIfPresent(value.practitioner, "practitioner")
            c.encodeIfPresent(value.reason, "reason")
            c.encodeIfPresent(value.outcome, "outcome")
            c.encodeIfPresent(value.bodySite, "bodySite")
            c.encodeRawIfPresent(value.laterality, "laterality")
            c.encodeIfPresent(value.series, "series")
            c.encodeIfPresent(value.links, "links")
            c.encodeIfPresent(value.related, "related")
            c.encodeIfPresent(value.questions, VisitQuestionsContract.field)
        }
    }
}

/** The side of the body site of a procedure, as the server names it. */
enum class VisitSide(override val rawValue: String) : RawRepresentable {
    left("LEFT"),
    right("RIGHT"),
    both("BOTH"),
}

/** What was filed against a visit, resolved by the server. A record the grant does not cover keeps its id and loses its label. */
@Serializable(with = VisitLinks.Serializer::class)
data class VisitLinks(
    val documents: List<Target> = emptyList(),
    val labResults: List<Target> = emptyList(),
    val conditions: List<Target> = emptyList(),
) {
    companion object

    @Serializable(with = Target.Serializer::class)
    data class Target(val id: String, val label: String? = null, val date: String? = null) {
        internal object Serializer : HandWrittenCodable<Target>("VisitLinks.Target") {
            override fun init(c: KeyedDecodingContainer) = Target(
                id = c.decode<String>("id"),
                label = tryOrNull { c.decodeIfPresent<String>("label") },
                date = tryOrNull { c.decodeIfPresent<String>("date") },
            )

            override fun encode(value: Target, c: KeyedEncodingContainer) {
                c.encode(value.id, "id")
                c.encodeIfPresent(value.label, "label")
                c.encodeIfPresent(value.date, "date")
            }
        }
    }

    /** The same links as rows, for a server that sends no `related`. A target without a label is one the grant withholds. */
    val rows: List<RelatedLink>
        get() {
            fun rows(targets: List<Target>, kind: RelatedLink.Kind): List<RelatedLink> = targets.mapNotNull { target ->
                target.label?.let { RelatedLink(kind = kind, recordID = target.id, label = it, date = target.date) }
            }
            return rows(documents, RelatedLink.Kind.document) + rows(labResults, RelatedLink.Kind.labResult) +
                rows(conditions, RelatedLink.Kind.conditionEpisode)
        }

    internal object Serializer : HandWrittenCodable<VisitLinks>("VisitLinks") {
        override fun init(c: KeyedDecodingContainer) = VisitLinks(
            documents = c.decode<List<Target>>("documents"),
            labResults = c.decode<List<Target>>("labResults"),
            conditions = c.decode<List<Target>>("conditions"),
        )

        override fun encode(value: VisitLinks, c: KeyedEncodingContainer) {
            c.encode(value.documents, "documents")
            c.encode(value.labResults, "labResults")
            c.encode(value.conditions, "conditions")
        }
    }
}
