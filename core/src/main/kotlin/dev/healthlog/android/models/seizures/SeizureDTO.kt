package dev.healthlog.android.models.seizures

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.models.lenient
import dev.healthlog.android.models.lenientList
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.util.Locale
import kotlinx.serialization.Serializable

// The diary of seizures, `GET /api/seizures`. A moment stays the text it came
// as. Every field may be missing, and a value this app does not know never
// costs the diary. The summary is the server's: the app draws it and does not
// count again.

/** From when on the timer shows the plan of the type. */
@Serializable
data class SeizureAlertThreshold(val seconds: Int, val source: Source) {
    @Serializable(with = Source.Serializer::class)
    enum class Source(override val rawValue: String) : RawRepresentable {
        /** The t1 of Trinka 2015 for the type. */
        t1("t1"),

        /** NICE NG217: the usual duration and two minutes. */
        usualPlusTwo("usualPlusTwo"),

        /** Five minutes. */
        generic("generic"),
        unrecognized("__UNRECOGNIZED__"),
        ;

        object Serializer : TolerantServerEnum<Source>(Source.entries, unknownFallback = unrecognized, wireVocabulary = "seizure alert source")
    }

    companion object {
        /** What the server takes for a type that names none. */
        val generic = SeizureAlertThreshold(seconds = 300, source = Source.generic)
    }
}

/** A type of seizure of this person. The plan and its medication are set on the web. */
@Serializable(with = SeizureTypeDTO.Serializer::class)
data class SeizureTypeDTO(
    val id: String,
    /** The name the family gave it. Null when it cannot be read. */
    val label: String?,
    val ilaeType: SeizureIlaeType,
    val usualDurationSec: Int? = null,
    val rescuePlan: String? = null,
    val rescueMedicationId: String? = null,
    val rescueMedicationName: String? = null,
    val rescueDoseAmount: Double? = null,
    val rescueDoseUnit: String? = null,
    val rescueRoute: SeizureRescueRoute? = null,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val alert: SeizureAlertThreshold = SeizureAlertThreshold.generic,
) {
    /** The family's own name, else the one of ILAE. */
    val displayName: String get() = label?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } ?: ilaeType.label

    /** The plan names a medication the timer can stamp. */
    val hasRescueMedication: Boolean get() = rescueMedicationId != null || !rescueMedicationName.isNullOrEmpty()

    /** What was agreed with the care team, null when nothing is saved. */
    val plan: String? get() = rescuePlan?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    internal object Serializer : HandWrittenCodable<SeizureTypeDTO>("SeizureTypeDTO") {
        override fun init(c: KeyedDecodingContainer) = SeizureTypeDTO(
            id = c.decode<String>("id"),
            label = c.lenient<String>("label"),
            ilaeType = c.lenient<SeizureIlaeType>("ilaeType") ?: SeizureIlaeType.unrecognized,
            usualDurationSec = c.lenient<Int>("usualDurationSec"),
            rescuePlan = c.lenient<String>("rescuePlan"),
            rescueMedicationId = c.lenient<String>("rescueMedicationId"),
            rescueMedicationName = c.lenient<String>("rescueMedicationName"),
            rescueDoseAmount = c.lenient<Double>("rescueDoseAmount"),
            rescueDoseUnit = c.lenient<String>("rescueDoseUnit"),
            rescueRoute = c.lenient<SeizureRescueRoute>("rescueRoute"),
            sortOrder = c.lenient<Int>("sortOrder") ?: 0,
            archived = c.lenient<Boolean>("archived") ?: false,
            alert = c.lenient<SeizureAlertThreshold>("alert") ?: SeizureAlertThreshold.generic,
        )
    }
}

/** A dose of the rescue medication. */
@Serializable(with = SeizureRescueDoseDTO.Serializer::class)
data class SeizureRescueDoseDTO(
    val id: String,
    val eventId: String,
    val medicationId: String? = null,
    val medicationName: String,
    val doseAmount: Double? = null,
    val doseUnit: String? = null,
    val route: SeizureRescueRoute? = null,
    val givenAt: String,
    val givenBy: SeizureObserverRole? = null,
    val effect: SeizureRescueEffect = SeizureRescueEffect.unknown,
    val seizureEndedAt: String? = null,
    /** The intake it wrote on the medication, while there is one. */
    val intakeEventId: String? = null,
) {
    internal object Serializer : HandWrittenCodable<SeizureRescueDoseDTO>("SeizureRescueDoseDTO") {
        override fun init(c: KeyedDecodingContainer) = SeizureRescueDoseDTO(
            id = c.decode<String>("id"),
            eventId = c.lenient<String>("eventId") ?: "",
            medicationId = c.lenient<String>("medicationId"),
            medicationName = c.lenient<String>("medicationName") ?: "",
            doseAmount = c.lenient<Double>("doseAmount"),
            doseUnit = c.lenient<String>("doseUnit"),
            route = c.lenient<SeizureRescueRoute>("route"),
            givenAt = c.lenient<String>("givenAt") ?: "",
            givenBy = c.lenient<SeizureObserverRole>("givenBy"),
            effect = c.lenient<SeizureRescueEffect>("effect") ?: SeizureRescueEffect.unknown,
            seizureEndedAt = c.lenient<String>("seizureEndedAt"),
            intakeEventId = c.lenient<String>("intakeEventId"),
        )
    }
}

/** One seizure, or a count of brief ones. */
@Serializable(with = SeizureEventDTO.Serializer::class)
data class SeizureEventDTO(
    val id: String,
    val typeProfileId: String? = null,
    val ilaeType: SeizureIlaeType? = null,
    val effectiveIlaeType: SeizureIlaeType? = null,
    val onsetAt: String,
    val onsetPrecision: SeizureOnsetPrecision = SeizureOnsetPrecision.exact,
    val durationSec: Int? = null,
    val durationSource: SeizureDurationSource = SeizureDurationSource.unknown,
    val count: Int = 1,
    val certainty: SeizureCertainty = SeizureCertainty.confirmed,
    val sleepState: SeizureSleepState = SeizureSleepState.unknown,
    val semiology: List<SeizureSemiology> = emptyList(),
    val semiologyNote: String? = null,
    val aura: String? = null,
    val triggers: List<SeizureTrigger> = emptyList(),
    val postictalMinutes: Int? = null,
    val postictal: List<SeizurePostictal> = emptyList(),
    val injuries: List<SeizureInjury> = emptyList(),
    val incontinence: Boolean? = null,
    val emergency: SeizureEmergency = SeizureEmergency.noneNoted,
    val witnessed: Boolean? = null,
    val witnessRole: SeizureObserverRole? = null,
    val witnessNote: String? = null,
    val loggedBy: LoggedBy = LoggedBy.owner,
    val loggedByViewer: Boolean = true,
    val loggedByName: String? = null,
    val note: String? = null,
    val rescueDoses: List<SeizureRescueDoseDTO> = emptyList(),
    val flags: Flags = Flags(),
    val createdAt: String = "",
    val updatedAt: String = "",
) {
    @Serializable
    data class Flags(
        /** It lasted as long as t1 of its type. Null where something for the answer is missing. */
        val overT1: Boolean? = null,
        /** Two minutes longer than the type usually lasts. */
        val prolonged: Boolean? = null,
    )

    @Serializable(with = LoggedBy.Serializer::class)
    enum class LoggedBy(override val rawValue: String) : RawRepresentable {
        owner("owner"),
        delegate("delegate"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<LoggedBy>(LoggedBy.entries, unknownFallback = unknown, wireVocabulary = "seizure loggedBy")
    }

    /** Null when it cannot be read. */
    val onsetDate: Instant? get() = SeizureDateFormat.parse(onsetAt)

    internal object Serializer : HandWrittenCodable<SeizureEventDTO>("SeizureEventDTO") {
        /** The words this app knows. The others are left out. */
        private inline fun <reified Value : SeizureWord> KeyedDecodingContainer.words(name: String, unrecognized: Value): List<Value> =
            lenient<List<Value>>(name).orEmpty().filter { it != unrecognized }

        override fun init(c: KeyedDecodingContainer) = SeizureEventDTO(
            id = c.decode<String>("id"),
            typeProfileId = c.lenient<String>("typeProfileId"),
            ilaeType = c.lenient<SeizureIlaeType>("ilaeType"),
            effectiveIlaeType = c.lenient<SeizureIlaeType>("effectiveIlaeType"),
            onsetAt = c.decode<String>("onsetAt"),
            onsetPrecision = c.lenient<SeizureOnsetPrecision>("onsetPrecision") ?: SeizureOnsetPrecision.exact,
            durationSec = c.lenient<Int>("durationSec"),
            durationSource = c.lenient<SeizureDurationSource>("durationSource") ?: SeizureDurationSource.unknown,
            count = maxOf(1, c.lenient<Int>("count") ?: 1),
            certainty = c.lenient<SeizureCertainty>("certainty") ?: SeizureCertainty.confirmed,
            sleepState = c.lenient<SeizureSleepState>("sleepState") ?: SeizureSleepState.unknown,
            semiology = c.words("semiology", SeizureSemiology.unrecognized),
            semiologyNote = c.lenient<String>("semiologyNote"),
            aura = c.lenient<String>("aura"),
            triggers = c.words("triggers", SeizureTrigger.unrecognized),
            postictalMinutes = c.lenient<Int>("postictalMinutes"),
            postictal = c.words("postictal", SeizurePostictal.unrecognized),
            injuries = c.words("injuries", SeizureInjury.unrecognized),
            incontinence = c.lenient<Boolean>("incontinence"),
            emergency = c.lenient<SeizureEmergency>("emergency") ?: SeizureEmergency.noneNoted,
            witnessed = c.lenient<Boolean>("witnessed"),
            witnessRole = c.lenient<SeizureObserverRole>("witnessRole"),
            witnessNote = c.lenient<String>("witnessNote"),
            loggedBy = c.lenient<LoggedBy>("loggedBy") ?: LoggedBy.unknown,
            loggedByViewer = c.lenient<Boolean>("loggedByViewer") ?: false,
            loggedByName = c.lenient<String>("loggedByName"),
            note = c.lenient<String>("note"),
            rescueDoses = c.lenientList<SeizureRescueDoseDTO>("rescueDoses"),
            flags = c.lenient<Flags>("flags") ?: Flags(),
            createdAt = c.lenient<String>("createdAt") ?: "",
            updatedAt = c.lenient<String>("updatedAt") ?: "",
        )
    }
}

/** From how many seizures within how many hours on it is a cluster. */
@Serializable
data class SeizureClusterRule(val count: Int, val windowHours: Int) {
    companion object {
        /** Until the record has a rule of its own. */
        val standard = SeizureClusterRule(count = 2, windowHours = 24)

        /** NICE NG217, shown beside the record's own. */
        val nice = SeizureClusterRule(count = 3, windowHours = 24)

        /** What the server takes. */
        val countRange = 2..20
        val windowRange = 1..168
    }
}

/** Also the answer of a change. */
@Serializable(with = SeizureSettingsDTO.Serializer::class)
data class SeizureSettingsDTO(val rule: SeizureClusterRule = SeizureClusterRule.standard, val niceRule: SeizureClusterRule = SeizureClusterRule.nice) {
    internal object Serializer : HandWrittenCodable<SeizureSettingsDTO>("SeizureSettingsDTO") {
        override fun init(c: KeyedDecodingContainer) = SeizureSettingsDTO(
            rule = c.lenient<SeizureClusterRule>("rule") ?: SeizureClusterRule.standard,
            niceRule = c.lenient<SeizureClusterRule>("niceRule") ?: SeizureClusterRule.nice,
        )
    }
}

/** What the server says about the period. Only confirmed seizures count there. */
@Serializable(with = SeizureDiarySummaryDTO.Serializer::class)
data class SeizureDiarySummaryDTO(
    val from: String = "",
    val days: Int = 90,
    val seizures: Int = 0,
    val suspected: Int = 0,
    val seizureDays: Int = 0,
    val streak: Streak = Streak(),
    val clusters: List<Cluster> = emptyList(),
    val niceClusterCount: Int = 0,
) {
    @Serializable(with = StreakSerializer::class)
    data class Streak(val daysSinceLast: Int? = null, val lastAt: String? = null, val longestFreeDays: Int = 0)

    @Serializable
    data class Cluster(val startAt: String, val endAt: String, val seizureCount: Int, val eventIds: List<String>)

    /** The seizures that belong to a cluster by the record's rule. */
    val clusteredEventIDs: Set<String> get() = clusters.flatMapTo(mutableSetOf()) { it.eventIds }

    internal object StreakSerializer : HandWrittenCodable<Streak>("SeizureDiarySummaryDTO.Streak") {
        override fun init(c: KeyedDecodingContainer) = Streak(
            daysSinceLast = c.lenient<Int>("daysSinceLast"),
            lastAt = c.lenient<String>("lastAt"),
            longestFreeDays = c.lenient<Int>("longestFreeDays") ?: 0,
        )
    }

    internal object Serializer : HandWrittenCodable<SeizureDiarySummaryDTO>("SeizureDiarySummaryDTO") {
        override fun init(c: KeyedDecodingContainer) = SeizureDiarySummaryDTO(
            from = c.lenient<String>("from") ?: "",
            days = c.lenient<Int>("days") ?: 0,
            seizures = c.lenient<Int>("seizures") ?: 0,
            suspected = c.lenient<Int>("suspected") ?: 0,
            seizureDays = c.lenient<Int>("seizureDays") ?: 0,
            streak = c.lenient<Streak>("streak") ?: Streak(),
            clusters = c.lenientList<Cluster>("clusters"),
            niceClusterCount = c.lenient<Int>("niceClusterCount") ?: 0,
        )
    }
}

/** The whole diary in one read. */
@Serializable(with = SeizureDiaryDTO.Serializer::class)
data class SeizureDiaryDTO(
    val types: List<SeizureTypeDTO> = emptyList(),
    val settings: SeizureSettingsDTO = SeizureSettingsDTO(),
    /** The newest first. */
    val events: List<SeizureEventDTO> = emptyList(),
    val summary: SeizureDiarySummaryDTO? = null,
    /** The period holds more seizures than one read returns. */
    val truncated: Boolean = false,
) {
    /** The types a new seizure can have, in the person's order. */
    val activeTypes: List<SeizureTypeDTO> get() = types.filter { !it.archived }.sortedWith(compareBy({ it.sortOrder }, { it.displayName }))

    fun type(id: String?): SeizureTypeDTO? = if (id == null) null else types.firstOrNull { it.id == id }

    internal object Serializer : HandWrittenCodable<SeizureDiaryDTO>("SeizureDiaryDTO") {
        override fun init(c: KeyedDecodingContainer) = SeizureDiaryDTO(
            types = c.lenientList<SeizureTypeDTO>("types"),
            settings = c.lenient<SeizureSettingsDTO>("settings") ?: SeizureSettingsDTO(),
            events = c.lenientList<SeizureEventDTO>("events").sortedByDescending { it.onsetAt },
            summary = c.lenient<SeizureDiarySummaryDTO>("summary"),
            truncated = c.lenient<Boolean>("truncated") ?: false,
        )
    }
}

/** Reads and writes the moments of the diary, and the clock of a duration. */
object SeizureDateFormat {
    fun parse(raw: String): Instant? = iso8601WithFractional(raw)

    /** Always with milliseconds, in UTC. */
    fun wire(date: Instant): String = iso8601(date).removeSuffix("Z") + ".%03dZ".format(Locale.ROOT, date.nano / 1_000_000)

    /** "4:07", and "1:04:07" from an hour on. */
    fun clock(seconds: Int): String {
        val total = maxOf(0, seconds)
        val hours = total / 3600
        val minutes = total % 3600 / 60
        val rest = "%02d".format(Locale.ROOT, total % 60)
        return if (hours > 0) "$hours:${"%02d".format(Locale.ROOT, minutes)}:$rest" else "$minutes:$rest"
    }
}
// inlined: SeizureLossy: lenientList
