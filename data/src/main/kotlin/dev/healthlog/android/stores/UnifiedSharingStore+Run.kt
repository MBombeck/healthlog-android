package dev.healthlog.android.stores

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.HealthRecordExporter
import dev.healthlog.android.services.pdf.ReportLocale
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** What the four forms need of the app. */
class OutputContext(
    val exportStore: HealthRecordExporter,
    val reportStore: DoctorReportStore,
    val linkStore: ShareLinkStore,
    /** The language of the report, as a code. */
    val locale: String,
    val isBackendReachable: Boolean,
)

/** The button of the page and the request agree: the same functions say whether there is anything to ask for. */
val UnifiedSharingStore.canProduce: Boolean
    get() = when (outputForm) {
        null -> false
        UnifiedSharingStore.OutputForm.link -> shareLinkBody() != null
        UnifiedSharingStore.OutputForm.zip -> packageRequest() != null
        // On the iPhone both work without a server. Here the page says why it did not.
        UnifiedSharingStore.OutputForm.pdf, UnifiedSharingStore.OutputForm.fhir -> true
    }

suspend fun UnifiedSharingStore.produce(context: OutputContext) {
    val form = outputForm ?: return
    clearOutcome()
    outcome = UnifiedSharingStore.Outcome.Working
    try {
        when (form) {
            UnifiedSharingStore.OutputForm.link -> produceLink(context)
            UnifiedSharingStore.OutputForm.pdf -> producePDF(context)
            UnifiedSharingStore.OutputForm.zip -> produceZIP(context)
            UnifiedSharingStore.OutputForm.fhir -> produceFHIR(context)
        }
    } catch (cancellation: CancellationException) {
        // Nobody waits any more, so nothing is being worked on either.
        clearOutcome()
        throw cancellation
    }
}

/** The secret of a new link belongs to `ShareLinkStore` and is dropped there. */
fun UnifiedSharingStore.clearOutcome() {
    outcome = UnifiedSharingStore.Outcome.Idle
    artifacts = emptyList()
    emptyBundleHasSelection = null
    didMintLink = false
}

private suspend fun UnifiedSharingStore.produceLink(context: OutputContext) {
    val body = shareLinkBody()
    if (body != null && context.linkStore.create(body)) {
        didMintLink = true
        outcome = UnifiedSharingStore.Outcome.Produced
        return
    }
    if (body != null) context.linkStore.failure?.let { dropsReportVisit(after = it) }
    val said = if (body == null) null else context.linkStore.error
    outcome = UnifiedSharingStore.Outcome.Failed(said ?: localized("sharing.unified.error.link"))
}

/** iOS draws the report itself when the server cannot. Here the person hears why there is none. */
private suspend fun UnifiedSharingStore.producePDF(context: OutputContext) {
    // A server that would refuse the language gets English.
    val arguments = pdfArguments(locale = ReportLocale.of(AppLanguage.resolve(context.locale)).exportServerCode())
    if (!context.isBackendReachable || arguments == null) {
        outcome = UnifiedSharingStore.Outcome.Failed(localized("sharing.unified.error.pdf"))
        return
    }
    context.reportStore.generate(
        days = arguments.days,
        locale = arguments.locale,
        selection = arguments.selection,
        practiceName = arguments.practiceName,
        range = if (arguments.window == null) null else exportRange,
        encounterID = arguments.encounterID,
    )
    val url = context.reportStore.pdfURL
    if (url != null && context.reportStore.error == null) {
        artifacts = listOf(url)
        outcome = UnifiedSharingStore.Outcome.Produced
        return
    }
    val failure = context.reportStore.failure
    if (failure != null && profile.handleExportFailure(failure)) {
        outcome = UnifiedSharingStore.Outcome.Idle
        return
    }
    if (failure != null) dropsReportVisit(after = failure)
    HLLog.api.info("Unified sharing: server PDF render failed")
    outcome = UnifiedSharingStore.Outcome.Failed((failure as? HLError)?.userFacingDescription ?: localized("sharing.unified.error.pdf"))
}

private suspend fun UnifiedSharingStore.produceZIP(context: OutputContext) {
    val request = packageRequest()
    if (request == null) {
        outcome = UnifiedSharingStore.Outcome.Failed(localized("sharing.unified.error.zip"))
        return
    }
    outcome = try {
        artifacts = listOf(context.exportStore.downloadHealthRecordPackage(request))
        UnifiedSharingStore.Outcome.Produced
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        val isHandled = profile.handleExportFailure(failure)
        if (!isHandled) dropsReportVisit(after = failure)
        if (isHandled) UnifiedSharingStore.Outcome.Idle
        else UnifiedSharingStore.Outcome.Failed((failure as? HLError)?.userFacingDescription ?: localized("sharing.unified.error.zip"))
    }
}

private suspend fun UnifiedSharingStore.produceFHIR(context: OutputContext) {
    prepareFHIRScope()
    val generatedAt = now()
    when (val assembled = context.exportStore.assembleFHIR(isBackendReachable = context.isBackendReachable)) {
        is HealthRecordExporter.FHIRAssemblyOutcome.Assembled -> outcome = try {
            artifacts = listOf(context.exportStore.persistFHIR(assembled.json, generatedAt = generatedAt))
            UnifiedSharingStore.Outcome.Produced
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            UnifiedSharingStore.Outcome.Failed(localized("sharing.unified.error.fhir"))
        }
        is HealthRecordExporter.FHIRAssemblyOutcome.Empty -> {
            emptyBundleHasSelection = assembled.hasSavedSelection
            outcome = UnifiedSharingStore.Outcome.Idle
        }
        HealthRecordExporter.FHIRAssemblyOutcome.Unavailable ->
            outcome = UnifiedSharingStore.Outcome.Failed(localized("sharing.unified.error.fhir"))
    }
}

// omitted: localReportStore, snapshot, produceLocalPDF: the report drawn on the phone, which the server writes here
