package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.encodeRawIfPresent
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** The recovery as its page reads it. `RecoveryInsightsRepository` builds it from the summaries of all types. */
@Serializable(with = RecoveryInsightsDTO.Serializer::class)
data class RecoveryInsightsDTO(
    /** What has a reading in the last 30 days, in the order of the page. */
    val items: List<Item> = emptyList(),
    /** `general`, `oura_permission` or `oura_no_resilience`. Null: there is something to draw. */
    val emptyReason: String? = null,
    /** The measures of the heart rate variability with any reading at all. */
    val hrvMeasuresWithReadings: List<MetricKind> = emptyList(),
    val serverHRVMeasure: MetricKind? = null,
    val serverReportsHRVMeasure: Boolean = false,
) {
    @Serializable
    data class Item(val id: String, val latest: Double, val average30: Double)

    /** What the server decided, else [HRVMeasureRule]. */
    fun hrvMeasure(blocked: Set<MetricKind> = emptySet()): MetricKind? =
        if (serverReportsHRVMeasure) serverHRVMeasure
        else HRVMeasureRule.primary(hasReadings = { it in hrvMeasuresWithReadings }, blocked = blocked)

    val hasContent: Boolean
        get() = items.isNotEmpty()

    fun item(`for`: String): Item? = items.firstOrNull { it.id == `for` }

    internal object Serializer : HandWrittenCodable<RecoveryInsightsDTO>("RecoveryInsightsDTO") {
        override fun init(c: KeyedDecodingContainer) = RecoveryInsightsDTO(
            items = c.decodeIfPresent<List<Item>>("items").orEmpty(),
            emptyReason = c.decodeIfPresent<String>("emptyReason"),
            hrvMeasuresWithReadings = c.tryDecode<List<String>>("hrvMeasuresWithReadings")?.mapNotNull { MetricKind.entries.fromRawValue(it) }
                // The field before it only knew that the newer measure had readings.
                ?: if (c.tryDecode<Boolean>("hrvShowsRMSSD") == true) listOf(MetricKind.hrvRMSSD) else emptyList(),
            serverHRVMeasure = MetricKind.entries.fromRawValue(c.tryDecode<String>("serverHRVMeasure")),
            serverReportsHRVMeasure = c.tryDecode<Boolean>("serverReportsHRVMeasure") == true,
        )

        override fun encode(value: RecoveryInsightsDTO, c: KeyedEncodingContainer) {
            c.encode(value.items, "items")
            c.encodeIfPresent(value.emptyReason, "emptyReason")
            c.encode(value.hrvMeasuresWithReadings.map { it.rawValue }, "hrvMeasuresWithReadings")
            c.encodeRawIfPresent(value.serverHRVMeasure, "serverHRVMeasure")
            c.encode(value.serverReportsHRVMeasure, "serverReportsHRVMeasure")
        }
    }

    companion object {
        /** From `RecoveryInsightsRepository.swift`: the recovery first, then what devices report of rest and of strain. */
        val familyOrder: List<MetricKind> = listOf(
            MetricKind.recoveryScore,
            MetricKind.ansCharge, MetricKind.bodyBattery, MetricKind.trainingReadiness, MetricKind.stressLevel,
            MetricKind.dayStrain, MetricKind.workoutStrain, MetricKind.cardioLoad, MetricKind.acuteTrainingLoad,
            MetricKind.averageHeartRate, MetricKind.maxHeartRate, MetricKind.energyExpenditureKJ,
        )
    }
}
