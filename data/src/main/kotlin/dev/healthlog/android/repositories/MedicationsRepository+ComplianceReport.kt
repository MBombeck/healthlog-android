package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationComplianceAggregate
import dev.healthlog.android.models.MedicationCompliancePayload
import dev.healthlog.android.models.MedicationComplianceReport
import dev.healthlog.android.models.MedicationComplianceSummaryEntry
import dev.healthlog.android.models.decodeMedicationComplianceReport
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.LogSanitizer
import dev.healthlog.android.util.HLError

/** How regularly one medication was taken, over 7 and 30 days. */
suspend fun MedicationsRepository.compliance(medicationID: String): MedicationCompliancePayload =
    api.send(APIRequest.get<MedicationCompliancePayload>("/api/medications/$medicationID/compliance"))

/** The same for every medication with a plan, in one request. */
suspend fun MedicationsRepository.complianceSummary(): List<MedicationComplianceSummaryEntry> = complianceReport().entries

/** With the figure of the account and, for the window of a report, that of each medication. */
suspend fun MedicationsRepository.complianceReport(days: Int? = null): MedicationComplianceReport {
    val query = listOfNotNull(days?.takeIf { it in MedicationComplianceReport.acceptedDays }?.let { "days" to it.toString() })
    val (data, _) = api.download(APIRequest.get<ByteArray>("/api/medications/compliance", query = query))
    val report = try {
        decodeMedicationComplianceReport(data)
    } catch (error: IllegalArgumentException) {
        throw HLError.Decoding("medications/compliance: ${LogSanitizer.redact(error.toString())}")
    }
    MedicationComplianceAggregateMirror.shared.record(report)
    return report
}

/** The last figure of the account, for the ring of the start page: it reads the rows from the store and only this from here. */
class MedicationComplianceAggregateMirror {
    private var aggregate: MedicationComplianceAggregate? = null
    private var coveredApplicableIDs: Set<String> = emptySet()

    @Synchronized
    fun record(report: MedicationComplianceReport) {
        aggregate = report.aggregate
        coveredApplicableIDs = report.entries.filter { it.isApplicable }.map { it.medicationId }.toSet()
    }

    /** Null when it was formed from other medications than those on the page. */
    @Synchronized
    fun aggregate(matching: Set<String>): MedicationComplianceAggregate? = aggregate?.takeIf { matching.isNotEmpty() && matching == coveredApplicableIDs }

    @Synchronized
    fun clear() {
        aggregate = null
        coveredApplicableIDs = emptySet()
    }

    companion object {
        val shared = MedicationComplianceAggregateMirror()
    }
}
