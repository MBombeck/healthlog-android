package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
data class ComplianceDay(val date: WireDate, val scheduled: Int, val taken: Int) {
    val id: Instant
        get() = date

    /** 0 to 1. A day without a dose is 0: it must not look like a full one. */
    val rate: Double
        get() = if (scheduled == 0) 0.0 else taken.toDouble() / scheduled

    /** The same, but null for a day without a dose. A mean reads this one. */
    val scheduledRate: Double?
        get() = if (scheduled == 0) null else taken.toDouble() / scheduled
}

/** The answer of `GET /api/medications/{id}/compliance`. */
@Serializable
data class MedicationCompliancePayload(
    val compliance7: ComplianceWindowResult,
    val compliance30: ComplianceWindowResult,
    /** By `YYYY-MM-DD`. */
    val dailyCompliance: Map<String, DailyComplianceBucket>,
    /** The two rows of the card. Their windows grow with the plan, so the days are the server's. */
    val complianceDisplay: ComplianceDisplay? = null,
    /** False: there is nothing to count and the zeros are placeholders, never a percentage. */
    val applicable: Boolean? = null,
    val notApplicableReason: ComplianceNotApplicableReason? = null,
) {
    val isApplicable: Boolean
        get() = applicable != false

    /** Whether the server counts by the plan itself; then its numbers are taken as they are. */
    val isV170Capable: Boolean
        get() = dailyCompliance.values.any { it.due != null || it.expectedCount != null }
}

/** One row of `GET /api/medications/compliance`, which answers for all cards at once. */
@Serializable
data class MedicationComplianceSummaryEntry(
    val medicationId: String,
    val compliance7: ComplianceWindowResult,
    val compliance30: ComplianceWindowResult,
    val complianceDisplay: ComplianceDisplay? = null,
    val applicable: Boolean? = null,
    val notApplicableReason: ComplianceNotApplicableReason? = null,
) {
    val id: String
        get() = medicationId

    val isApplicable: Boolean
        get() = applicable != false
}

@Serializable(with = ComplianceNotApplicableReason.Serializer::class)
enum class ComplianceNotApplicableReason(override val rawValue: String) : RawRepresentable {
    noLocalSchedule("NO_LOCAL_SCHEDULE"),
    intakeNotTracked("INTAKE_NOT_TRACKED"),
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<ComplianceNotApplicableReason>(
        entries, unknownFallback = unknown, wireVocabulary = "compliance.notApplicableReason",
    )
}

@Serializable(with = ComplianceDisplay.Serializer::class)
data class ComplianceDisplay(
    val shortDays: Int,
    val longDays: Int,
    val short: ComplianceDisplayWindow,
    val long: ComplianceDisplayWindow,
    /** The earliest dose still open, else the next one. Never computed here. */
    val currentDose: ComplianceCurrentDose? = null,
) {
    internal object Serializer : HandWrittenCodable<ComplianceDisplay>("ComplianceDisplay") {
        override fun init(c: KeyedDecodingContainer) = ComplianceDisplay(
            shortDays = c.decode<Int>("shortDays"),
            longDays = c.decode<Int>("longDays"),
            short = c.decode<ComplianceDisplayWindow>("short"),
            long = c.decode<ComplianceDisplayWindow>("long"),
            currentDose = tryOrNull { c.decodeIfPresent<ComplianceCurrentDose>("currentDose") },
        )

        override fun encode(value: ComplianceDisplay, c: KeyedEncodingContainer) {
            c.encode(value.shortDays, "shortDays")
            c.encode(value.longDays, "longDays")
            c.encode(value.short, "short")
            c.encode(value.long, "long")
            c.encodeIfPresent(value.currentDose, "currentDose")
        }
    }
}

/** Tolerant field by field. Without [targetAt] there is no current dose. */
@Serializable(with = ComplianceCurrentDose.Serializer::class)
data class ComplianceCurrentDose(
    val status: String? = null,
    val targetAt: Instant?,
    val state: String? = null,
    val takenLate: Boolean = false,
    val dueAt: Instant? = null,
    val overdueSince: Instant? = null,
    val missedAfter: Instant? = null,
    val lateTakeCounts: Boolean = false,
    val slotDose: SlotDoseAnswer = SlotDoseAnswer.unsaid,
) {
    internal object Serializer : HandWrittenCodable<ComplianceCurrentDose>("ComplianceCurrentDose") {
        override fun init(c: KeyedDecodingContainer) = ComplianceCurrentDose(
            status = tryOrNull { c.decodeIfPresent<String>("status") },
            targetAt = tryOrNull { c.decodeDateIfPresent("targetAt") },
            state = tryOrNull { c.decodeIfPresent<String>("state") },
            takenLate = tryOrNull { c.decodeIfPresent<Boolean>("takenLate") } == true,
            dueAt = tryOrNull { c.decodeDateIfPresent("dueAt") },
            overdueSince = tryOrNull { c.decodeDateIfPresent("overdueSince") },
            missedAfter = tryOrNull { c.decodeDateIfPresent("missedAfter") },
            lateTakeCounts = tryOrNull { c.decodeIfPresent<Boolean>("lateTakeCounts") } == true,
            slotDose = SlotDoseAnswer.read(c, "slotDose"),
        )

        override fun encode(value: ComplianceCurrentDose, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.status, "status")
            value.targetAt?.let { c.encodeDate(it, "targetAt") }
            c.encodeIfPresent(value.state, "state")
            c.encode(value.takenLate, "takenLate")
            value.dueAt?.let { c.encodeDate(it, "dueAt") }
            value.overdueSince?.let { c.encodeDate(it, "overdueSince") }
            value.missedAfter?.let { c.encodeDate(it, "missedAfter") }
            c.encode(value.lateTakeCounts, "lateTakeCounts")
            value.slotDose.write(c, "slotDose")
        }
    }
}

@Serializable
data class ComplianceDisplayWindow(
    /** 0 to 100. */
    val rate: Int,
    val taken: Int? = null,
    /** Not always whole: a weekly plan expects 4.3 doses in 30 days. */
    val expected: Double? = null,
    /** On the short window only. */
    val streak: Int? = null,
    val missed: Int? = null,
)

@Serializable
data class ComplianceWindowResult(
    val totalExpected: Int,
    val taken: Int,
    val skipped: Int,
    val missed: Int,
    /** 0 to 100. */
    val rate: Int,
    val streak: Int,
)

@Serializable
data class DailyComplianceBucket(
    val expected: Int,
    val taken: Int,
    val skipped: Int,
    val onTime: Int,
    val late: Int,
    val veryLate: Int,
    val early: Int? = null,
    /** Whether a dose was due that day, by the server's own engine. */
    val due: Boolean? = null,
    val expectedCount: Int? = null,
) {
    val wasDue: Boolean
        get() = due ?: expectedCount?.let { it > 0 } ?: (expected > 0)
}
