package dev.healthlog.android.repositories

import dev.healthlog.android.models.custommetrics.CustomMetricCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryPatch
import dev.healthlog.android.models.custommetrics.CustomMetricPatch
import kotlinx.serialization.Serializable

/** Swift nests these in `OutboxQueue.Payloads`; Kotlin cannot from another file. */
object CustomMetricOutboxPayloads {
    @Serializable
    data class CreateCustomMetric(val body: CustomMetricCreate)

    @Serializable
    data class UpdateCustomMetric(val id: String, val patch: CustomMetricPatch)

    @Serializable
    data class DeleteCustomMetric(val id: String)

    /** [metricID] may be one the app made up, when the metric waits as well. */
    @Serializable
    data class CreateCustomMetricEntry(val metricID: String, val body: CustomMetricEntryCreate)

    @Serializable
    data class UpdateCustomMetricEntry(val metricID: String, val entryID: String, val patch: CustomMetricEntryPatch)

    @Serializable
    data class DeleteCustomMetricEntry(val metricID: String, val entryID: String)
}
