package dev.healthlog.android.stores

import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactRevision
import dev.healthlog.android.models.AnamnesisFactState
import dev.healthlog.android.models.AnamnesisFactsPayload
import dev.healthlog.android.models.lifecircumstances.AuditCResult
import dev.healthlog.android.models.lifecircumstances.LifeAuditC
import dev.healthlog.android.repositories.AnamnesisRepository
import dev.healthlog.android.repositories.AuditCSubmission
import dev.healthlog.android.repositories.removeAuditC
import dev.healthlog.android.repositories.submitAuditC
import dev.healthlog.android.util.tryOrNull

/** Null on a server that has no questionnaire. */
val LifeCircumstancesStore.auditC: LifeAuditC?
    get() = payload?.auditC

/** Sends the answers and reads the page again. A failure is the caller's to name. */
suspend fun LifeCircumstancesStore.submitAuditC(submission: AuditCSubmission): AuditCResult {
    val result = repo.submitAuditC(submission)
    load()
    return result
}

/** Removes one entry. The page is read again either way: it may be gone already. */
suspend fun LifeCircumstancesStore.removeAuditC(id: String) = try {
    repo.removeAuditC(id)
} finally {
    load()
}

/** The word about alcohol is no part of the page's own read. */
internal suspend fun LifeCircumstancesStore.loadLegacyAlcohol() {
    legacyAlcohol = if (payload?.auditC == null) null else tryOrNull { AnamnesisRepository(repo.api).facts() }?.let(::legacyAlcohol)
}

/** The current answer, if this app knows its word. */
internal fun legacyAlcohol(`in`: AnamnesisFactsPayload): AnamnesisFactRevision? =
    (`in`.state(AnamnesisFactKind.alcoholPattern) as? AnamnesisFactState.Recorded)?.takeIf { !it.value.isUnknown }?.revision

/** Removes that word. The entries of the questionnaire stay. */
suspend fun LifeCircumstancesStore.removeLegacyAlcohol() {
    val legacy = legacyAlcohol ?: return
    try {
        AnamnesisRepository(repo.api).remove(legacy.id)
    } finally {
        load()
    }
}
