package dev.healthlog.android.models

import dev.healthlog.android.util.AchievementPoints
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.decodeRawIfPresent
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.value
import java.time.Instant
import kotlinx.serialization.Serializable

/** One badge of `GET /api/gamification/achievements`. Only the id has to be there; a badge without it is none. */
@Serializable(with = Achievement.Serializer::class)
data class Achievement(
    val id: String,
    val key: String,
    val title: String,
    val description: String,
    val iconName: String? = null,
    val unlocked: Boolean,
    val unlockedAt: Instant? = null,
    /** 0 to 1. */
    val progress: Double = 0.0,
    val points: Int? = null,
    val category: String? = null,
    /** The way so far, [current] of [target]. */
    val current: Double? = null,
    val target: Double? = null,
    val format: AchievementFormat? = null,
    /** The card that says no more than that there is one. */
    val isHidden: Boolean = false,
) {
    /** The server leaves the points out, the table of the app fills them in. */
    fun resolvingPoints(): Achievement = if (points != null) this else copy(points = AchievementPoints.value(`for` = id))

    /** An older server says it by the symbol alone. */
    val isHiddenPlaceholder: Boolean
        get() = isHidden || iconName?.lowercase() == "helpcircle"

    internal object Serializer : HandWrittenCodable<Achievement>("Achievement") {
        override fun init(c: KeyedDecodingContainer): Achievement {
            val id = c.decode<String>("id")
            return Achievement(
                id = id,
                key = c.tryDecode<String>("key") ?: id,
                title = c.tryDecode<String>("title") ?: "",
                description = c.tryDecode<String>("description") ?: "",
                iconName = c.tryDecode<String>("iconName"),
                unlocked = c.tryDecode<Boolean>("unlocked") ?: false,
                unlockedAt = tryOrNull { c.decodeDateIfPresent("unlockedAt") },
                progress = (c.tryDecode<Double>("progress") ?: 0.0).coerceIn(0.0, 1.0),
                points = c.tryDecode<Int>("points"),
                category = c.tryDecode<String>("category"),
                current = c.tryDecode<Double>("current"),
                target = c.tryDecode<Double>("target"),
                format = tryOrNull { c.decodeRawIfPresent<AchievementFormat>("format") },
                isHidden = c.tryDecode<Boolean>("isHidden") ?: false,
            )
        }
    }
}

/** How the way so far is written. */
enum class AchievementFormat(override val rawValue: String) : RawRepresentable { count("count"), days("days"), percent("percent") }
