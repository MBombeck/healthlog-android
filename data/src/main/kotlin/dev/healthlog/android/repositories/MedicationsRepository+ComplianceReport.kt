package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationCompliancePayload
import dev.healthlog.android.models.MedicationComplianceSummaryEntry
import dev.healthlog.android.services.APIRequest

/** How regularly one medication was taken, over 7 and 30 days. */
suspend fun MedicationsRepository.compliance(medicationID: String): MedicationCompliancePayload =
    api.send(APIRequest.get<MedicationCompliancePayload>("/api/medications/$medicationID/compliance"))

/** The same for every medication with a plan, in one request. */
suspend fun MedicationsRepository.complianceSummary(): List<MedicationComplianceSummaryEntry> =
    api.send(APIRequest.get<List<MedicationComplianceSummaryEntry>>("/api/medications/compliance"))

// omitted: MedicationComplianceAggregateMirror, shared, record, aggregate, clear: a copy of the figure for the widget, with the widget
// inlined: complianceReport: complianceSummary above, without that copy
