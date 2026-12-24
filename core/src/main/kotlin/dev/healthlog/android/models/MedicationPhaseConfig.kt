package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.serialization.Serializable

// From `MedicationPhaseConfigRepository.swift`, which holds the types beside
// the requests.

/** The four moments of a dose the server reminds of, in their order. */
enum class MedicationReminderPhase(override val rawValue: String) : RawRepresentable {
    due("due"),
    stillDue("stillDue"),
    overdue("overdue"),
    missed("missed"),
    ;

    val id: String
        get() = rawValue

    /** The colour the fields of the route begin with. The app never says it. */
    val wirePrefix: String
        get() = when (this) {
            due -> "green"
            stillDue -> "yellow"
            overdue -> "orange"
            missed -> "red"
        }

    val title: String
        get() = localized(
            when (this) {
                due -> "med.phases.due"
                stillDue -> "med.phases.stillDue"
                overdue -> "med.phases.overdue"
                missed -> "med.phases.missed"
            },
        )

    val hint: String
        get() = localized(
            when (this) {
                due -> "med.phases.due.hint"
                stillDue -> "med.phases.stillDue.hint"
                overdue -> "med.phases.overdue.hint"
                missed -> "med.phases.missed.hint"
            },
        )

    companion object {
        /** The phase a refused field belongs to. */
        fun from(issuePath: String): MedicationReminderPhase? {
            val field = issuePath.split('.').lastOrNull { it.isNotEmpty() } ?: issuePath
            return entries.firstOrNull { field.startsWith(it.wirePrefix) }
        }
    }
}

/** When each phase begins: a number of minutes, or a part of the window. */
@Serializable(with = MedicationPhaseConfig.Serializer::class)
data class MedicationPhaseConfig(val due: Setting, val stillDue: Setting, val overdue: Setting, val missed: Setting) {
    enum class Mode(override val rawValue: String) : RawRepresentable {
        minutes("MINUTES"),
        percent("PERCENT"),
    }

    data class Setting(val value: Int, val mode: Mode = Mode.minutes) {
        fun minutes(windowMinutes: Int): Int = when (mode) {
            Mode.minutes -> value
            Mode.percent -> (value.toDouble() / 100 * windowMinutes.toDouble()).rounded().toInt()
        }
    }

    operator fun get(phase: MedicationReminderPhase): Setting = when (phase) {
        MedicationReminderPhase.due -> due
        MedicationReminderPhase.stillDue -> stillDue
        MedicationReminderPhase.overdue -> overdue
        MedicationReminderPhase.missed -> missed
    }

    fun setting(phase: MedicationReminderPhase, to: Setting): MedicationPhaseConfig = when (phase) {
        MedicationReminderPhase.due -> copy(due = to)
        MedicationReminderPhase.stillDue -> copy(stillDue = to)
        MedicationReminderPhase.overdue -> copy(overdue = to)
        MedicationReminderPhase.missed -> copy(missed = to)
    }

    val phasesOutOfRange: List<MedicationReminderPhase>
        get() = MedicationReminderPhase.entries.filter { this[it].value !in valueRange }

    companion object {
        /** What the server takes, in either mode. */
        val valueRange = 0..1440

        /** The moments of the server, for a field an answer leaves out. */
        val defaults = MedicationPhaseConfig(
            due = Setting(value = 60), stillDue = Setting(value = 30), overdue = Setting(value = 0), missed = Setting(value = 240),
        )
    }

    internal object Serializer : HandWrittenCodable<MedicationPhaseConfig>("MedicationPhaseConfig") {
        override fun init(c: KeyedDecodingContainer): MedicationPhaseConfig {
            fun setting(value: String, mode: String, standard: Setting) = Setting(
                value = c.tryDecode<Int>(value) ?: standard.value,
                mode = Mode.entries.fromRawValue(c.tryDecode<String>(mode)) ?: standard.mode,
            )
            return MedicationPhaseConfig(
                due = setting("greenValue", "greenMode", defaults.due),
                stillDue = setting("yellowValue", "yellowMode", defaults.stillDue),
                overdue = setting("orangeValue", "orangeMode", defaults.overdue),
                missed = setting("redValue", "redMode", defaults.missed),
            )
        }

        override fun encode(value: MedicationPhaseConfig, c: KeyedEncodingContainer) {
            c.encode(value.due.value, "greenValue")
            c.encode(value.due.mode.rawValue, "greenMode")
            c.encode(value.stillDue.value, "yellowValue")
            c.encode(value.stillDue.mode.rawValue, "yellowMode")
            c.encode(value.overdue.value, "orangeValue")
            c.encode(value.overdue.mode.rawValue, "orangeMode")
            c.encode(value.missed.value, "redValue")
            c.encode(value.missed.mode.rawValue, "redMode")
        }
    }
}

/** The server refused the moments and says which of them, and between what they have to lie. */
data class MedicationPhaseConfigRefusal(val issues: List<Issue>) : Exception() {
    data class Issue(val path: String?, val minimum: Double? = null, val maximum: Double? = null)

    fun allowedRange(`for`: MedicationReminderPhase): IntRange {
        val issue = issues.firstOrNull { issue -> issue.path?.let { MedicationReminderPhase.from(issuePath = it) } == `for` }
        return range(minimum = issue?.minimum, maximum = issue?.maximum)
    }

    /** The phases it names, in their order. */
    val phases: List<MedicationReminderPhase>
        get() {
            val named = issues.mapNotNull { issue -> issue.path?.let { MedicationReminderPhase.from(issuePath = it) } }.toSet()
            return MedicationReminderPhase.entries.filter { it in named }
        }

    /** The sentence under the form. */
    val sentence: String
        get() {
            val named = phases
            if (named.isEmpty()) {
                val range = range(minimum = issues.mapNotNull { it.minimum }.maxOrNull(), maximum = issues.mapNotNull { it.maximum }.minOrNull())
                return localized("med.phases.error.rangeAll", range.first, range.last)
            }
            return named.joinToString(" ") { phase ->
                val range = allowedRange(`for` = phase)
                localized("med.phases.error.range", phase.title, range.first, range.last)
            }
        }

    @Serializable(with = WireIssueSerializer::class)
    private data class WireIssue(val path: String?, val minimum: Double?, val maximum: Double?)

    private object WireIssueSerializer : HandWrittenCodable<WireIssue>("MedicationPhaseConfigRefusal.WireIssue") {
        override fun init(c: KeyedDecodingContainer) = WireIssue(
            path = c.tryDecode<String>("path") ?: c.tryDecode<List<String>>("path")?.joinToString("."),
            minimum = c.tryDecode<Double>("minimum"),
            maximum = c.tryDecode<Double>("maximum"),
        )
    }

    @Serializable
    private data class Details(val issues: List<WireIssue>? = null)

    @Serializable
    private data class Body(val details: Details? = null)

    companion object {
        const val routeSuffix = "/phase-config"

        /** Null for another route or another answer. */
        fun from(path: String, status: Int, body: ByteArray): MedicationPhaseConfigRefusal? {
            if (status != 422 || !path.endsWith(routeSuffix)) return null
            return MedicationPhaseConfigRefusal(issues = parseIssues(body))
        }

        fun parseIssues(body: ByteArray): List<Issue> =
            tryOrNull { decodeJSON<Body>(body) }?.details?.issues.orEmpty().map { Issue(path = it.path, minimum = it.minimum, maximum = it.maximum) }

        private fun range(minimum: Double?, maximum: Double?): IntRange {
            val lower = minimum?.let { ceil(it).toInt() } ?: MedicationPhaseConfig.valueRange.first
            val upper = maximum?.let { floor(it).toInt() } ?: MedicationPhaseConfig.valueRange.last
            return if (lower <= upper) lower..upper else MedicationPhaseConfig.valueRange
        }
    }
}

// inlined: message: `sentence`, every exception has a message of its own
