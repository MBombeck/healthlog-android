package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/**
 * The feature key of the resolved setup state (server 1.50.0). With the key the
 * server says where a person's setup stands and which rows the "Finish setting
 * up" card lists. Without it nothing here is asked.
 */
object SetupFeature {
    const val key = "setup.resolved-state"

    /** Whether the last `/api/version` answer listed the key. */
    fun isOpen(defaults: UserDefaults = UserDefaults.standard): Boolean = KnownServerVersion.hasCapability(key, defaults)

    /** Whether one version answer lists the key. */
    fun isOpen(features: List<String>): Boolean = key in features
}

/**
 * `GET /api/setup` and the answer of `PATCH /api/setup`. Every id is kept as the
 * server spelled it: one this build does not know is skipped where it is read.
 */
@Serializable(with = SetupState.Serializer::class)
data class SetupState(
    val person: Person,
    val offers: Offers = Offers(relay = RelayOffer.unknown, ai = false),
    /** `firstRunOwed` where the server sends it beside `person`. */
    private val topLevelFirstRunOwed: Boolean? = null,
) {
    /** Whether the first run is owed, wherever the server put the field. Null when it sends none. */
    val firstRunOwed: Boolean?
        get() = person.firstRunOwed ?: topLevelFirstRunOwed

    internal object Serializer : HandWrittenCodable<SetupState>("SetupState") {
        // `instance` is null on a Bearer token and is not read.
        override fun init(c: KeyedDecodingContainer) = SetupState(
            person = c.decode<Person>("person"),
            offers = tryOrNull { c.decodeIfPresent<Offers>("offers") } ?: Offers(relay = RelayOffer.unknown, ai = false),
            topLevelFirstRunOwed = tryOrNull { c.decodeIfPresent<Boolean>("firstRunOwed") },
        )
    }

    @Serializable(with = FlowStatus.Serializer::class)
    enum class FlowStatus(override val rawValue: String) : RawRepresentable {
        pending("pending"),
        done("done"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<FlowStatus>(FlowStatus.entries, unknownFallback = unknown, wireVocabulary = "setup status")
    }

    @Serializable(with = ScreenStatus.Serializer::class)
    enum class ScreenStatus(override val rawValue: String) : RawRepresentable {
        pending("pending"),
        done("done"),
        skipped("skipped"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<ScreenStatus>(ScreenStatus.entries, unknownFallback = unknown, wireVocabulary = "setup screen status")
    }

    @Serializable(with = TaskStatus.Serializer::class)
    enum class TaskStatus(override val rawValue: String) : RawRepresentable {
        todo("todo"),
        done("done"),
        declined("declined"),
        warning("warning"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<TaskStatus>(TaskStatus.entries, unknownFallback = unknown, wireVocabulary = "setup task status")
    }

    @Serializable(with = RelayOffer.Serializer::class)
    enum class RelayOffer(override val rawValue: String) : RawRepresentable {
        on("on"),
        off("off"),
        undecided("undecided"),
        unknown("unknown"),
        ;

        object Serializer : TolerantServerEnum<RelayOffer>(RelayOffer.entries, unknownFallback = unknown, wireVocabulary = "setup relay offer")
    }

    @Serializable(with = Person.Serializer::class)
    data class Person(
        val status: FlowStatus,
        /** The screen the flow resumes on. Null when nothing is owed. */
        val currentStep: String?,
        val segments: List<Segment> = emptyList(),
        /** The flow started on 1.50, so its segments are pinned. */
        val planned: Boolean = false,
        val cardShown: Boolean = false,
        val cardDismissed: Boolean = false,
        val tasks: List<TaskRow> = emptyList(),
        /** Whether the first run is owed after the sign-in. Null: the server does not say, and the app asks its own completion read. */
        val firstRunOwed: Boolean? = null,
    ) {
        /** Every screen of the flow in the server's order. */
        val screens: List<Screen>
            get() = segments.flatMap { it.screens }

        internal object Serializer : HandWrittenCodable<Person>("SetupState.Person") {
            override fun init(c: KeyedDecodingContainer) = Person(
                status = c.decode<FlowStatus>("status"),
                currentStep = c.decodeIfPresent<String>("currentStep"),
                segments = c.decodeLossyArray<Segment>("segments"),
                planned = c.decodeIfPresent<Boolean>("planned") ?: false,
                cardShown = c.decodeIfPresent<Boolean>("cardShown") ?: false,
                cardDismissed = c.decodeIfPresent<Boolean>("cardDismissed") ?: false,
                tasks = c.decodeLossyArray<TaskRow>("tasks"),
                firstRunOwed = tryOrNull { c.decodeIfPresent<Boolean>("firstRunOwed") },
            )
        }
    }

    @Serializable(with = Segment.Serializer::class)
    data class Segment(val id: String, val screens: List<Screen>) {
        internal object Serializer : HandWrittenCodable<Segment>("SetupState.Segment") {
            override fun init(c: KeyedDecodingContainer) = Segment(id = c.decode<String>("id"), screens = c.decodeLossyArray<Screen>("screens"))
        }
    }

    @Serializable
    data class Screen(val id: String, val status: ScreenStatus)

    /** One row of the setup card. */
    @Serializable(with = TaskRow.Serializer::class)
    data class TaskRow(
        val id: String,
        val status: TaskStatus,
        /** What a settled row shows, from the server's closed vocabulary. */
        val value: String? = null,
        /** The date of the second-factor policy, while it applies. */
        val deadline: Instant? = null,
        /** The deadline as the calendar day (`YYYY-MM-DD`) the server resolved in [deadlineTimeZone]. Shown as it is. */
        val deadlineDate: String? = null,
        val deadlineTimeZone: String? = null,
        val count: Count? = null,
    ) {
        @Serializable
        data class Count(val done: Int, val total: Int)

        /** Whether the row carries a deadline in either form. */
        val hasDeadline: Boolean
            get() = deadline != null || deadlineDate != null

        /** A "no" counts as settled. */
        val isSettled: Boolean
            get() = status == TaskStatus.done || status == TaskStatus.declined

        internal object Serializer : HandWrittenCodable<TaskRow>("SetupState.TaskRow") {
            override fun init(c: KeyedDecodingContainer) = TaskRow(
                id = c.decode<String>("id"),
                status = c.decode<TaskStatus>("status"),
                value = tryOrNull { c.decodeIfPresent<String>("value") },
                deadline = tryOrNull { c.decodeDateIfPresent("deadline") },
                deadlineDate = tryOrNull { c.decodeIfPresent<String>("deadlineDate") },
                deadlineTimeZone = tryOrNull { c.decodeIfPresent<String>("deadlineTimeZone") },
                count = tryOrNull { c.decodeIfPresent<Count>("count") },
            )
        }
    }

    @Serializable
    data class Offers(
        val relay: RelayOffer,
        /** A provider can serve the Coach for this record now. */
        val ai: Boolean,
    )
}

/** The body of `PATCH /api/setup`. */
@Serializable
data class SetupPatchRequest(val cardDismissed: Boolean)

// omitted: unknownFallback, wireVocabulary: stand in the serializer of each enum
