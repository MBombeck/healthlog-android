package dev.healthlog.android.screens.visits

import androidx.compose.foundation.layout.size
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitCreate
import dev.healthlog.android.models.VisitLimit
import dev.healthlog.android.models.VisitPatch
import dev.healthlog.android.models.VisitPermissions
import dev.healthlog.android.models.VisitSide
import dev.healthlog.android.models.filed
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.time.temporal.ChronoUnit

/** What the form of a visit edits, for a new one and for an edit. Only the time is required. */
data class VisitDraft(
    val occurredAt: Instant,
    /** Asked on an edit only. */
    val status: String = "DONE",
    val kind: String = "OTHER",
    val practitionerId: String? = null,
    val seriesId: String? = null,
    val reason: String = "",
    val outcome: String = "",
    val bodySite: String = "",
    val laterality: VisitSide? = null,
    // What is filed against the visit. Records a grant withholds stay in the
    // lists, so an edit never takes off what it cannot show.
    val documentIds: List<String> = emptyList(),
    val labResultIds: List<String> = emptyList(),
    val episodeIds: List<String> = emptyList(),
    val medicationIds: List<String> = emptyList(),
) {
    /** Still ahead: then there is no outcome to write. A booked visit stays `PLANNED` after its time has come, so the status alone does not say it. */
    fun isPlanned(isEditing: Boolean, now: Instant = HLClock.now()): Boolean = occurredAt > now && (!isEditing || status == "PLANNED")

    /** The site belongs to a procedure; what a visit names already stays in view. */
    val showsBodySite: Boolean get() = kind == "PROCEDURE" || cleaned(bodySite) != null || laterality != null

    fun createBody(now: Instant = HLClock.now()): VisitCreate = VisitCreate(
        occurredAt = occurredAt, status = derivedStatus(occurredAt, now), kind = kind, practitionerId = practitionerId, reason = cleaned(reason), outcome = cleaned(outcome),
        bodySite = cleaned(bodySite), laterality = laterality, seriesId = seriesId,
        documentIds = documentIds.ifEmpty { null }, labResultIds = labResultIds.ifEmpty { null }, episodeIds = episodeIds.ifEmpty { null },
    )

    /** What changed against [visit]. The medications have a route of their own. */
    fun patch(visit: Visit): VisitPatch {
        val original = of(visit)
        return VisitPatch(
            occurredAt = VisitPatch.field(occurredAt, original.occurredAt),
            status = VisitPatch.field(status, original.status),
            kind = VisitPatch.field(kind, original.kind),
            practitionerId = VisitPatch.field(practitionerId, original.practitionerId),
            reason = VisitPatch.field(cleaned(reason), cleaned(original.reason)),
            outcome = VisitPatch.field(cleaned(outcome), cleaned(original.outcome)),
            bodySite = VisitPatch.field(cleaned(bodySite), cleaned(original.bodySite)),
            laterality = VisitPatch.field(laterality, original.laterality),
            seriesId = VisitPatch.field(seriesId, original.seriesId),
            documentIds = documentIds.takeIf { it != original.documentIds },
            labResultIds = labResultIds.takeIf { it != original.labResultIds },
            episodeIds = episodeIds.takeIf { it != original.episodeIds },
        )
    }

    data class MedicationChange(val added: List<String>, val removed: List<String>)

    fun medicationChange(filed: List<String>): MedicationChange = MedicationChange(medicationIds - filed.toSet(), filed - medicationIds.toSet())

    companion object {
        /** A new visit, in a series when it is added from one. The seconds of "now" mean nothing. */
        fun new(seriesId: String? = null, kind: String? = null, at: Instant = HLClock.now()): VisitDraft =
            VisitDraft(at.truncatedTo(ChronoUnit.MINUTES), kind = kind ?: "OTHER", seriesId = seriesId)

        fun of(visit: Visit): VisitDraft = VisitDraft(
            visit.occurredAt, visit.status ?: "DONE", visit.kind ?: "OTHER", visit.practitioner?.id, visit.series?.id, visit.reason.orEmpty(), visit.outcome.orEmpty(), visit.bodySite.orEmpty(),
            visit.laterality, visit.links?.documents.orEmpty().map { it.id }, visit.links?.labResults.orEmpty().map { it.id }, visit.links?.conditions.orEmpty().map { it.id },
            visit.relatedIDs(RelatedLink.Kind.medication),
        )

        /** Booked when it lies ahead, done otherwise. */
        fun derivedStatus(at: Instant, now: Instant = HLClock.now()): String = if (at > now) "PLANNED" else "DONE"

        fun cleaned(text: String): String? = text.trimmingWhitespacesAndNewlines().ifEmpty { null }

        /** Cuts at what the server takes, while it is typed. */
        fun capped(text: String, at: Int): String = if (text.characterCount > at) text.prefixCharacters(at) else text
    }
}

/** The kinds of records a visit takes, one row each. */
enum class VisitLinkFamily(val module: ModuleKey, val titleKey: String, val record: RelatedLink.Kind) {
    documents(ModuleKey.inboundDocuments, "documents.list.title", RelatedLink.Kind.document),
    labResults(ModuleKey.labs, "labs.list.title", RelatedLink.Kind.labResult),
    medications(ModuleKey.medications, "Medications", RelatedLink.Kind.medication),
    conditions(ModuleKey.illness, "Conditions", RelatedLink.Kind.conditionEpisode),
    ;

    fun ids(draft: VisitDraft): List<String> = when (this) {
        documents -> draft.documentIds
        labResults -> draft.labResultIds
        medications -> draft.medicationIds
        conditions -> draft.episodeIds
    }

    fun setting(ids: List<String>, draft: VisitDraft): VisitDraft = when (this) {
        documents -> draft.copy(documentIds = ids)
        labResults -> draft.copy(labResultIds = ids)
        medications -> draft.copy(medicationIds = ids)
        conditions -> draft.copy(episodeIds = ids)
    }

    /** [related]: the server names every related record, medications among them. */
    fun isAllowed(by: VisitPermissions, related: Boolean): Boolean = when (this) {
        documents -> by.canPickDocuments
        labResults -> by.canPickLabs
        medications -> by.canFileDirectly && related
        conditions -> by.canPickConditions
    }

    companion object {
        /** [id] at the end or taken out. A full list takes no more. */
        fun toggling(id: String, isOn: Boolean, ids: List<String>): List<String> = when {
            !isOn -> ids - id
            id in ids || ids.size >= VisitLimit.links -> ids
            else -> ids + id
        }
    }
}

// inlined: path: ids and setting
