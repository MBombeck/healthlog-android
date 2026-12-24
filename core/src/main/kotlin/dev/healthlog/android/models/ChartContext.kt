package dev.healthlog.android.models

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.RawRepresentable
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a chart marks around its line. A row this build cannot read drops alone. */
@Serializable(with = ChartContext.Serializer::class)
data class ChartContext(
    /** In the zone of the record. An open illness runs up to it. */
    val today: String,
    /** The oldest first. */
    val medications: List<ChartContextMedicationMark> = emptyList(),
    val illnesses: List<ChartContextIllnessSpan> = emptyList(),
    /** Observed ones only, no forecast. */
    val cyclePhases: List<ChartContextCyclePhase> = emptyList(),
    /**
     * The days the person's watch sent a hypertension notification. Not part of
     * the server's answer: the blood pressure page adds them, see [adding].
     */
    val hypertensionNotices: List<ChartContextHypertensionNotice> = emptyList(),
) {
    companion object {
        /**
         * [to] with the hypertension notifications among
         * [hypertensionNoticesFrom], each on its day in the zone of the account.
         * Without any the context stays as it is; a server without the route of
         * the context still gets the marks.
         */
        fun adding(
            hypertensionNoticesFrom: List<RhythmEventsDTO.Event>,
            to: ChartContext?,
            today: Instant = HLClock.now(),
            timeZone: ZoneId = ProfileDay.timeZone,
        ): ChartContext? {
            val notices = hypertensionNoticesFrom.filter { it.type == "HYPERTENSION_EVENT" }
                .sortedBy { it.occurredAt }
                .map { ChartContextHypertensionNotice(id = it.id, date = ProfileDay.key(it.occurredAt, timeZone)) }
            if (notices.isEmpty()) return to
            return ChartContext(
                today = to?.today ?: ProfileDay.key(today, timeZone),
                medications = to?.medications.orEmpty(),
                illnesses = to?.illnesses.orEmpty(),
                cyclePhases = to?.cyclePhases.orEmpty(),
                hypertensionNotices = notices,
            )
        }
    }

    internal object Serializer : HandWrittenCodable<ChartContext>("ChartContext") {
        override fun init(c: KeyedDecodingContainer) = ChartContext(
            today = c.decode<String>("today"),
            medications = if (c.isMissing("medications")) emptyList() else c.decodeLossyArray("medications"),
            illnesses = if (c.isMissing("illnesses")) emptyList() else c.decodeLossyArray("illnesses"),
            cyclePhases = if (c.isMissing("cyclePhases")) emptyList() else c.decodeLossyArray("cyclePhases"),
        )

        private fun KeyedDecodingContainer.isMissing(key: String): Boolean = !contains(key) || decodeNil(key)
    }
}

/** A medication change on its day. */
@Serializable
data class ChartContextMedicationMark(
    val id: String,
    val medicationId: String,
    val kind: Kind,
    /** `YYYY-MM-DD`. */
    val date: String,
    /** Nobody stated a start, so the day of the first dose stands in. */
    val estimated: Boolean,
    val name: String,
    /** The dose from this day on. */
    val dose: String? = null,
    /** The page of the record on the web. */
    val href: String,
) {
    @Serializable
    enum class Kind(override val rawValue: String) : RawRepresentable {
        @SerialName("start")
        start("start"),

        @SerialName("stop")
        stop("stop"),

        @SerialName("doseChange")
        doseChange("doseChange"),

        @SerialName("pause")
        pause("pause"),

        @SerialName("resume")
        resume("resume"),
    }
}

/** An acute illness. [end] is included, null while it is open. */
@Serializable
data class ChartContextIllnessSpan(val id: String, val start: String, val end: String? = null, val label: String, val href: String)

/** A hypertension notification of the person's watch, on its day. */
data class ChartContextHypertensionNotice(
    val id: String,
    /** `YYYY-MM-DD` in the zone of the account. */
    val date: String,
)

/** A phase of an observed cycle. [end] is included. */
@Serializable
data class ChartContextCyclePhase(val phase: Phase, val start: String, val end: String) {
    @Serializable
    enum class Phase(override val rawValue: String) : RawRepresentable {
        @SerialName("MENSTRUAL")
        menstrual("MENSTRUAL"),

        @SerialName("FOLLICULAR")
        follicular("FOLLICULAR"),

        @SerialName("OVULATORY")
        ovulatory("OVULATORY"),

        @SerialName("LUTEAL")
        luteal("LUTEAL"),
    }
}

// omitted: value: `decodeLossyArray` does it
