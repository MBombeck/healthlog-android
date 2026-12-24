package dev.healthlog.android.models.lifecircumstances

import dev.healthlog.android.models.lenient
import dev.healthlog.android.models.lenientContainer
import dev.healthlog.android.models.lenientList
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** `GET /api/anamnesis/life-circumstances` */
@Serializable(with = LifeCircumstances.Serializer::class)
data class LifeCircumstances(
    /** Those this app knows, in the server's order. */
    val sections: List<LifeSection>,
    /** Shift work has a switch of its own for the AI. */
    val shiftScheduleAIIncluded: Boolean?,
    val derived: LifeDerived,
    val auditC: LifeAuditC? = null,
) {
    fun section(key: LifeSectionKey): LifeSection? = sections.firstOrNull { it.key == key }

    internal object Serializer : HandWrittenCodable<LifeCircumstances>("LifeCircumstances") {
        override fun init(c: KeyedDecodingContainer): LifeCircumstances {
            if (!c.contains("sections") || c.decodeNil("sections")) throw SerializationException("no sections")
            return LifeCircumstances(
                sections = c.decodeLossyArray<LifeSection>("sections"),
                shiftScheduleAIIncluded = c.lenientContainer("extraAiSections")?.lenient<Boolean>("SHIFT_SCHEDULE"),
                derived = c.lenient<LifeDerived>("derived") ?: LifeDerived.none,
                auditC = c.lenient<LifeAuditC>("auditC"),
            )
        }
    }
}

@Serializable
enum class LifeSectionKey(override val rawValue: String) : RawRepresentable {
    tobacco("tobacco"),
    alcohol("alcohol"),
    activity("activity"),
    work("work"),
    habits("habits"),
    goals("goals"),
    ;

    /** What a section writes, in the order it writes it. The questionnaire about alcohol writes itself. */
    val kinds: List<LifeFactKind>
        get() = when (this) {
            tobacco -> listOf(LifeFactKind.smokingStatus, LifeFactKind.tobaccoDetail)
            alcohol -> emptyList()
            activity -> listOf(LifeFactKind.activityHabit)
            work -> listOf(LifeFactKind.shiftSchedule, LifeFactKind.workContext, LifeFactKind.freeWeekdays)
            habits -> listOf(LifeFactKind.habits)
            goals -> listOf(LifeFactKind.healthGoals)
        }
}

@Serializable(with = LifeSection.Serializer::class)
data class LifeSection(
    val key: LifeSectionKey,
    /** The name of its switch for the AI. */
    val aiSection: String,
    val aiIncluded: Boolean,
    val lastConfirmedAt: Instant?,
    /** The newest answer is a year old: ask whether it still holds. */
    val reviewDue: Boolean,
    /** The answers of the kinds this app knows. */
    val facts: List<LifeFact>,
) {
    val id: LifeSectionKey get() = key

    fun fact(kind: LifeFactKind): LifeFact? = facts.firstOrNull { it.kind == kind }

    /** Since when the readable answers hold. */
    val validSince: Instant? get() = facts.filter { it.isReadable }.maxOfOrNull { it.validFrom }

    internal object Serializer : HandWrittenCodable<LifeSection>("LifeSection") {
        override fun init(c: KeyedDecodingContainer): LifeSection {
            if (!c.contains("facts") || c.decodeNil("facts")) throw SerializationException("no facts")
            return LifeSection(
                key = c.decode<LifeSectionKey>("key"),
                aiSection = c.decode<String>("aiSection"),
                aiIncluded = c.decode<Boolean>("aiIncluded"),
                lastConfirmedAt = tryOrNull { c.decodeDateIfPresent("lastConfirmedAt") },
                reviewDue = c.lenient<Boolean>("reviewDue") ?: false,
                facts = c.decodeLossyArray<LifeFact>("facts"),
            )
        }
    }
}

/** What the server works out from the answers. A part that cannot be read is missing, and nothing more. */
@Serializable(with = LifeDerived.Serializer::class)
data class LifeDerived(
    val packYears: PackYears?,
    val activityMinutesPerWeek: ActivityMinutes?,
    val freeWeekdays: FreeWeekdays?,
    val screeningHints: List<ScreeningHint>,
) {
    @Serializable
    data class PackYears(val value: Double? = null, val status: Status) {
        @Serializable
        enum class Status {
            computed,

            @SerialName("not_applicable")
            notApplicable,

            @SerialName("missing_inputs")
            missingInputs,
        }
    }

    @Serializable(with = ActivityMinutesSerializer::class)
    data class ActivityMinutes(
        val value: Int?,
        /** The verdict of the WHO as the server gave it. Null says nothing. */
        val meetsWho150: Boolean?,
        val measuredStepsAvailable: Boolean,
    )

    @Serializable
    data class FreeWeekdays(val days: List<Int>, val source: String) {
        /** The weekend, because nobody said otherwise. */
        val isDefault: Boolean get() = source == "default_weekend"
    }

    @Serializable
    data class ScreeningHint(
        val id: HintID,
        val status: Status,
        /** The reasons by their keys. The page names the ones it has words for. */
        val reasonKeys: List<String>,
        val region: String,
        val sourceLabel: String,
        val sourceUrl: String,
    ) {
        @Serializable
        enum class HintID(override val rawValue: String) : RawRepresentable {
            @SerialName("lung_ldct")
            lungLowDoseCT("lung_ldct"),

            @SerialName("aaa_ultrasound")
            aaaUltrasound("aaa_ultrasound"),
        }

        @Serializable
        enum class Status {
            suggested,

            @SerialName("not_eligible")
            notEligible,
            unknown,
        }

        /** Nothing but `https` is opened. */
        val sourceURL: String? get() = httpsOnly(sourceUrl)
    }

    companion object {
        val none = LifeDerived(packYears = null, activityMinutesPerWeek = null, freeWeekdays = null, screeningHints = emptyList())
    }

    internal object ActivityMinutesSerializer : HandWrittenCodable<ActivityMinutes>("LifeDerived.ActivityMinutes") {
        override fun init(c: KeyedDecodingContainer) = ActivityMinutes(
            value = c.decodeIfPresent<Int>("value"),
            meetsWho150 = c.decodeIfPresent<Boolean>("meetsWho150"),
            measuredStepsAvailable = c.lenient<Boolean>("measuredStepsAvailable") ?: false,
        )
    }

    internal object Serializer : HandWrittenCodable<LifeDerived>("LifeDerived") {
        override fun init(c: KeyedDecodingContainer) = LifeDerived(
            packYears = c.lenient<PackYears>("packYears"),
            activityMinutesPerWeek = c.lenient<ActivityMinutes>("activityMinutesPerWeek"),
            freeWeekdays = c.lenient<FreeWeekdays>("freeWeekdays"),
            screeningHints = c.lenientList<ScreeningHint>("screeningHints"),
        )
    }
}
// inlined: ExtraSections: lenientContainer
