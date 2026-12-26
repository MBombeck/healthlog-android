package dev.healthlog.android.stores

import dev.healthlog.android.models.CreateShareLinkBody
import dev.healthlog.android.models.HealthRecordExportRequest
import dev.healthlog.android.models.ReportFormat
import dev.healthlog.android.models.ShareLinkSelectionPolicy
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.text.BreakIterator

// What the four forms are asked for with. Null means "do not ask": the scope is
// not known yet, or the server would refuse it. The page rests its button then.

fun UnifiedSharingStore.pdfArguments(locale: String): UnifiedSharingStore.PDFArguments? {
    val selection = resolvedSelection
    if (outputForm != UnifiedSharingStore.OutputForm.pdf || selection == null) return null
    return UnifiedSharingStore.PDFArguments(
        days = periodDays,
        locale = locale,
        selection = selection,
        practiceName = practiceName.trimmingWhitespacesAndNewlines().ifEmpty { null },
        window = window,
        encounterID = visitQuestionsEncounterID,
    )
}

/** The route refuses an empty choice. */
fun UnifiedSharingStore.packageRequest(): HealthRecordExportRequest? {
    val selection = resolvedSelection
    if (outputForm != UnifiedSharingStore.OutputForm.zip || selection == null || selection.leaves.isEmpty()) return null
    return HealthRecordExportRequest(
        format = ReportFormat.`package`,
        selection = selection,
        range = exportRange,
        includeCharts = includeCharts,
        encounterId = visitQuestionsEncounterID,
    )
}

/** The period becomes the first day, and the last one stays open: such a window goes along with today. */
fun UnifiedSharingStore.shareLinkBody(): CreateShareLinkBody? {
    val selection = resolvedSelection
    val expiresAt = expiresAt
    if (outputForm != UnifiedSharingStore.OutputForm.link || selection == null || selection.leaves.isEmpty() || expiresAt == null) return null
    val trimmed = linkLabel.trimmingWhitespacesAndNewlines()
    val refused = letters(trimmed) !in UnifiedSharingStore.linkLabelLength || validateExpiry().isNotEmpty() ||
        ShareLinkSelectionPolicy.forbiddenLeaves(`in` = selection).isNotEmpty()
    if (refused) return null
    return CreateShareLinkBody(
        label = trimmed,
        rangeStart = iso8601(windowInterval?.start ?: calendar.dateByAddingDays(-periodDays, to = now())),
        rangeEnd = null,
        expiresAt = iso8601(expiresAt),
        selection = selection,
        encounterId = visitQuestionsEncounterID,
    )
}

private fun letters(text: String): Int {
    val boundary = BreakIterator.getCharacterInstance().apply { setText(text) }
    return generateSequence { boundary.next().takeIf { it != BreakIterator.DONE } }.count()
}

/** The FHIR route takes no choice, the server cuts the bundle to the saved profile. So what the person sees is saved first. */
suspend fun UnifiedSharingStore.prepareFHIRScope(): Boolean {
    if (outputForm != UnifiedSharingStore.OutputForm.fhir || !isReady) return false
    save()
    return profile.saveError == null
}
