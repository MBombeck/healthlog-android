package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/**
 * One figure for the whole account, weighted by the doses that were due, so the
 * app never averages the rates of the single medications. A server before 1.42
 * sends none.
 */
@Serializable(with = MedicationComplianceAggregate.Serializer::class)
data class MedicationComplianceAggregate(
    val compliance7: ComplianceWindowResult,
    val compliance30: ComplianceWindowResult,
    /** By the days of the window the request named: 60, 90, 180 or 365. */
    val extraWindows: Map<Int, ComplianceWindowResult> = emptyMap(),
    /** How many medications the figure is built from. */
    val medicationCount: Int,
) {
    /** The figure for [days]: 7, 30, or the window of a report. */
    fun window(days: Int): ComplianceWindowResult? = when (days) {
        7 -> compliance7
        30 -> compliance30
        else -> extraWindows[days]
    }

    internal object Serializer : HandWrittenCodable<MedicationComplianceAggregate>("MedicationComplianceAggregate") {
        override fun init(c: KeyedDecodingContainer) = MedicationComplianceAggregate(
            compliance7 = c.decode<ComplianceWindowResult>("compliance7"),
            compliance30 = c.decode<ComplianceWindowResult>("compliance30"),
            medicationCount = c.tryDecode<Int>("medicationCount") ?: 0,
            extraWindows = complianceExtraWindows(c),
        )
    }
}

private val reportWindows = listOf(60, 90, 180, 365)

/** The windows a request for more days adds. One that is missing, null or unreadable is simply not there. */
private fun complianceExtraWindows(c: KeyedDecodingContainer): Map<Int, ComplianceWindowResult> =
    reportWindows.mapNotNull { days -> c.tryDecode<ComplianceWindowResult>("compliance$days")?.let { days to it } }.toMap()

/** Every medication, the figure of the account, and for each one that of the window that was asked for. */
data class MedicationComplianceReport(
    val entries: List<MedicationComplianceSummaryEntry>,
    /** Null on a server before 1.42, or when no medication applies. */
    val aggregate: MedicationComplianceAggregate? = null,
    /** The window the request named, null for none. */
    val days: Int? = null,
    /** By medication, the figure for [days]. */
    val rowWindows: Map<String, ComplianceWindowResult> = emptyMap(),
) {
    companion object {
        /** What the route takes; it refuses anything else. */
        val acceptedDays: Set<Int> = setOf(30, 60, 90, 180, 365)
    }
}

/** The whole answer with its `meta`. The rows are read twice: as the rows the app knows, and for the windows a request adds. */
@Serializable(with = MedicationComplianceListWire.Serializer::class)
internal data class MedicationComplianceListWire(val report: MedicationComplianceReport) {
    @Serializable(with = MetaSerializer::class)
    private data class Meta(val aggregate: MedicationComplianceAggregate?, val days: Int?)

    private object MetaSerializer : HandWrittenCodable<Meta>("MedicationComplianceListWire.Meta") {
        override fun init(c: KeyedDecodingContainer) =
            Meta(aggregate = c.tryDecode<MedicationComplianceAggregate>("aggregate"), days = c.tryDecode<Int>("days"))
    }

    @Serializable(with = RowWindowsSerializer::class)
    private data class RowWindows(val medicationId: String, val extra: Map<Int, ComplianceWindowResult>)

    private object RowWindowsSerializer : HandWrittenCodable<RowWindows>("MedicationComplianceListWire.RowWindows") {
        override fun init(c: KeyedDecodingContainer) = RowWindows(medicationId = c.decode<String>("medicationId"), extra = complianceExtraWindows(c))
    }

    internal object Serializer : HandWrittenCodable<MedicationComplianceListWire>("MedicationComplianceListWire") {
        override fun init(c: KeyedDecodingContainer): MedicationComplianceListWire {
            val entries = c.decode<List<MedicationComplianceSummaryEntry>>("data")
            val meta = c.tryDecode<Meta>("meta")
            val days = meta?.days
            val rowWindows = when (days) {
                null -> emptyMap()
                30 -> entries.associate { it.medicationId to it.compliance30 }
                else -> tryOrNull { c.decode<List<RowWindows>>("data") }.orEmpty()
                    .mapNotNull { row -> row.extra[days]?.let { row.medicationId to it } }.toMap()
            }
            return MedicationComplianceListWire(MedicationComplianceReport(entries = entries, aggregate = meta?.aggregate, days = days, rowWindows = rowWindows))
        }
    }
}

/** `data` and `meta` of the answer as one, which the client otherwise takes apart. */
fun decodeMedicationComplianceReport(body: ByteArray): MedicationComplianceReport =
    dev.healthlog.android.util.decodeJSON<MedicationComplianceListWire>(body).report

// inlined: ComplianceExtraWindows, windows, Key: `complianceExtraWindows`
