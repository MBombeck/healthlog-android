package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.models.records.encodeDate
import dev.healthlog.android.models.records.encodeRaw
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.encodeRawIfPresent
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** The bounds of the server on a visit, so the form refuses what the server would. */
object VisitLimit {
    const val reason = 2000
    const val outcome = 4000
    const val bodySite = 200

    /** Per family of filed records. */
    const val links = 100
}

/** What a server knows about visits, by its version. A server without the field refuses it, so the form neither shows nor sends it. */
object VisitServerSupport {
    /** Procedures with their body site and side, and their history. */
    const val proceduresVersion = "1.40.0"

    /** `related` on one visit, and medications on its links route. */
    const val relatedVersion = "1.43.0"

    fun procedures(defaults: UserDefaults = UserDefaults.standard): Boolean = KnownServerVersion.isAtLeast(proceduresVersion, defaults = defaults)

    fun related(defaults: UserDefaults = UserDefaults.standard): Boolean = KnownServerVersion.isAtLeast(relatedVersion, defaults = defaults)
}

/** The kinds and states of a visit, in the order of the web. */
object VisitChoices {
    val statuses: List<String> = listOf("PLANNED", "DONE", "CANCELLED", "NO_SHOW")
    val kinds: List<String> =
        listOf("ROUTINE", "ACUTE", "SPECIALIST", "PREVENTIVE", "EMERGENCY", "HOSPITAL", "THERAPY", "PROCEDURE", "OTHER")

    /** What the picker offers: no procedure on a server that does not know it, and always what the visit already is. */
    fun kinds(keeping: String?, procedures: Boolean): List<String> {
        val out = if (procedures) kinds else kinds - "PROCEDURE"
        return if (keeping != null && keeping !in out) out + keeping else out
    }
}

/** `POST /api/encounters`. Only the time is required; what is empty is left out, so an older server never meets a key it refuses. */
@Serializable(with = VisitCreate.Serializer::class)
data class VisitCreate(
    val occurredAt: Instant,
    val status: String,
    val kind: String? = null,
    val practitionerId: String? = null,
    val reason: String? = null,
    val outcome: String? = null,
    val bodySite: String? = null,
    val laterality: VisitSide? = null,
    val seriesId: String? = null,
    val documentIds: List<String>? = null,
    val labResultIds: List<String>? = null,
    val episodeIds: List<String>? = null,
) {
    internal object Serializer : HandWrittenCodable<VisitCreate>("VisitCreate") {
        override fun init(c: KeyedDecodingContainer): VisitCreate = error("only sent")

        override fun encode(value: VisitCreate, c: KeyedEncodingContainer) {
            c.encodeDate(value.occurredAt, "occurredAt")
            c.encode(value.status, "status")
            c.encodeIfPresent(value.kind, "kind")
            c.encodeIfPresent(value.practitionerId, "practitionerId")
            c.encodeIfPresent(value.reason, "reason")
            c.encodeIfPresent(value.outcome, "outcome")
            c.encodeIfPresent(value.bodySite, "bodySite")
            c.encodeRawIfPresent(value.laterality, "laterality")
            c.encodeIfPresent(value.seriesId, "seriesId")
            c.encodeIfPresent(value.documentIds, "documentIds")
            c.encodeIfPresent(value.labResultIds, "labResultIds")
            c.encodeIfPresent(value.episodeIds, "episodeIds")
        }
    }
}

/** What a new visit was filed with. */
fun VisitLinks.Companion.filed(body: VisitCreate): VisitLinks {
    fun targets(ids: List<String>?): List<VisitLinks.Target> = ids.orEmpty().map { VisitLinks.Target(id = it) }
    return VisitLinks(documents = targets(body.documentIds), labResults = targets(body.labResultIds), conditions = targets(body.episodeIds))
}

/** `PATCH /api/encounters/{id}`: only what changed; null clears a field, a list replaces the whole family. */
@Serializable(with = VisitPatch.Serializer::class)
data class VisitPatch(
    val occurredAt: RecordPatchField<Instant> = RecordPatchField.Unchanged,
    val status: RecordPatchField<String> = RecordPatchField.Unchanged,
    val kind: RecordPatchField<String> = RecordPatchField.Unchanged,
    val practitionerId: RecordPatchField<String> = RecordPatchField.Unchanged,
    val reason: RecordPatchField<String> = RecordPatchField.Unchanged,
    val outcome: RecordPatchField<String> = RecordPatchField.Unchanged,
    val bodySite: RecordPatchField<String> = RecordPatchField.Unchanged,
    val laterality: RecordPatchField<VisitSide> = RecordPatchField.Unchanged,
    val seriesId: RecordPatchField<String> = RecordPatchField.Unchanged,
    val documentIds: List<String>? = null,
    val labResultIds: List<String>? = null,
    val episodeIds: List<String>? = null,
) {
    /** A body that names nothing is refused; the form does not send one. */
    val isEmpty: Boolean
        get() = this == VisitPatch()

    companion object {
        /** The change of a field from [old] to [new]. */
        fun <V : Any> field(new: V?, old: V?): RecordPatchField<V> = when (new) {
            old -> RecordPatchField.Unchanged
            null -> RecordPatchField.Clear
            else -> RecordPatchField.Set(new)
        }
    }

    internal object Serializer : HandWrittenCodable<VisitPatch>("VisitPatch") {
        override fun init(c: KeyedDecodingContainer): VisitPatch = error("only sent")

        override fun encode(value: VisitPatch, c: KeyedEncodingContainer) {
            value.occurredAt.encodeDate(into = c, forKey = "occurredAt")
            value.status.encode(into = c, forKey = "status")
            value.kind.encode(into = c, forKey = "kind")
            value.practitionerId.encode(into = c, forKey = "practitionerId")
            value.reason.encode(into = c, forKey = "reason")
            value.outcome.encode(into = c, forKey = "outcome")
            value.bodySite.encode(into = c, forKey = "bodySite")
            value.laterality.encodeRaw(into = c, forKey = "laterality")
            value.seriesId.encode(into = c, forKey = "seriesId")
            c.encodeIfPresent(value.documentIds, "documentIds")
            c.encodeIfPresent(value.labResultIds, "labResultIds")
            c.encodeIfPresent(value.episodeIds, "episodeIds")
        }
    }
}

/** `POST` and `DELETE /api/encounters/{id}/links`: files records against a visit or takes them off. Both may be repeated without harm. */
@Serializable
data class VisitLinkWrite(val targetKind: RelatedLink.Kind, val targetIds: List<String>)

/** `GET /api/encounters/suggest`: the visits a record of that day may belong to. The rule is the server's. */
@Serializable(with = VisitSuggestions.Serializer::class)
data class VisitSuggestions(
    val candidates: List<Candidate>,
    /** The one visit the server is sure enough of to choose it ahead; never one of several. */
    val preselected: String?,
) {
    @Serializable
    data class Candidate(val id: String, val occurredAt: WireDate, val kind: String? = null, val practitionerName: String? = null)

    companion object {
        val none = VisitSuggestions(candidates = emptyList(), preselected = null)
    }

    internal object Serializer : HandWrittenCodable<VisitSuggestions>("VisitSuggestions") {
        override fun init(c: KeyedDecodingContainer): VisitSuggestions = when (tryOrNull { c.decode<String>("kind") }) {
            "one" -> {
                val only = c.decode<Candidate>("encounter")
                VisitSuggestions(candidates = listOf(only), preselected = only.id)
            }
            "many" -> VisitSuggestions(candidates = c.lenientList("encounters"), preselected = null)
            else -> none
        }
    }
}

/** `GET /api/encounters/procedures`: the procedures that took place, the newest first. */
@Serializable(with = ProcedureHistory.Serializer::class)
data class ProcedureHistory(val procedures: List<Visit>) {
    internal object Serializer : HandWrittenCodable<ProcedureHistory>("ProcedureHistory") {
        override fun init(c: KeyedDecodingContainer) = ProcedureHistory(c.decodeLossyArray<Visit>("procedures"))
    }
}

/**
 * What a reader of a shared record may do with its visits and its address book:
 * both go with the profile; a new entry needs the right to write, an edit and a
 * delete the right to manage.
 */
data class VisitPermissions(
    val canAdd: Boolean,
    val canManage: Boolean,
    val canPickDocuments: Boolean,
    val canPickLabs: Boolean,
    val canPickConditions: Boolean,
    /** The links route answers only the owner of the record: a document filed from its own page, and the medications of a visit. */
    val canFileDirectly: Boolean,
) {
    companion object {
        val owner = of(active = null)

        fun of(active: AccountAccessEntry?): VisitPermissions {
            if (active == null) {
                return VisitPermissions(
                    canAdd = true, canManage = true, canPickDocuments = true, canPickLabs = true, canPickConditions = true, canFileDirectly = true,
                )
            }
            val canAdd = active.allows(section = AccountAccessSection.profile, write = true)
            return VisitPermissions(
                canAdd = canAdd,
                canManage = active.level == AccountAccessLevel.manage && canAdd,
                canPickDocuments = active.allows(section = AccountAccessSection.documents, write = false),
                canPickLabs = active.allows(section = AccountAccessSection.labs, write = false),
                canPickConditions = active.allows(section = AccountAccessSection.illness, write = false),
                canFileDirectly = false,
            )
        }
    }
}
