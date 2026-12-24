package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** One question at the top of the start page. Which there are, in what order and how long a "later" holds is decided on the server. */
@Serializable(with = DailyAsk.Serializer::class)
data class DailyAsk(
    val kind: String,
    /** `safety`, `decision` or `due`. */
    val tier: String,
    val itemKey: String,
    val title: String,
    val body: String?,
    /** What is asked about, for a dose the medication. */
    val subject: String? = null,
    /** Two by contract, the first is the primary one. */
    val actions: List<DailyPriorityItem.Action>,
    val learnMore: LearnMore? = null,
) {
    val id: String
        get() = itemKey

    @Serializable
    data class LearnMore(val labelKey: String, val href: String)

    enum class Kind(override val rawValue: String) : RawRepresentable {
        doseWindow("dose_window"),
        coachCheckin("coach_checkin"),
        preventiveCare("preventive_care"),
        upcomingVisit("upcoming_visit"),
        syncIssue("sync_issue"),
        pushRelay("push_relay"),
        serverSetup("server_setup"),
        emergencyWallet("emergency_wallet"),
        sleepRating("sleep_rating"),

        /**
         * The week of blood pressure, offered once after a hypertension notice of
         * the watch. A consent: "Yes" opens the sheet that starts it, "No" is the
         * server's to keep.
         */
        bloodPressureWeekOffer("bp_week_offer"),
    }

    val kindToken: Kind?
        get() = Kind.entries.fromRawValue(kind)

    val primaryAction: DailyPriorityItem.Action?
        get() = actions.firstOrNull()

    val secondaryAction: DailyPriorityItem.Action?
        get() = actions.getOrNull(1)

    internal object Serializer : HandWrittenCodable<DailyAsk>("DailyAsk") {
        override fun init(c: KeyedDecodingContainer): DailyAsk {
            val itemKey = c.decode<String>("itemKey")
            val title = c.decode<String>("title")
            if (itemKey.isEmpty() || title.isEmpty()) throw SerializationException("An ask needs a key and a title")
            return DailyAsk(
                kind = c.decodeIfPresent<String>("kind") ?: "",
                tier = c.decodeIfPresent<String>("tier") ?: "",
                itemKey = itemKey,
                title = title,
                body = c.tryDecode<String>("body")?.ifEmpty { null },
                subject = c.tryDecode<String>("subject")?.ifEmpty { null },
                actions = tryOrNull { c.decodeLossyArray<DailyPriorityItem.Action>("actions") }.orEmpty(),
                learnMore = c.tryDecode<LearnMore>("learnMore"),
            )
        }
    }
}

// inlined: Scores, Score, sleep, readiness, recovery, medications, cycle, ring, line, shortLabel: inside DailyMorning, where the types belong
