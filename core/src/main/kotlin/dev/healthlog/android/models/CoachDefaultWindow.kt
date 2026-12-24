package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** How far back the coach reads, `defaultWindow` of its preferences. */
enum class CoachDefaultWindow(override val rawValue: String) : RawRepresentable {
    last7days("last7days"),
    last30days("last30days"),
    last90days("last90days"),
    lastYear("lastYear"),
    allTime("allTime"),
    ;

    val id: String
        get() = rawValue

    /** The key of its name in the catalogue. */
    val labelKey: String
        get() = when (this) {
            last7days -> "settings.coach.window.last7days"
            last30days -> "settings.coach.window.last30days"
            last90days -> "settings.coach.window.last90days"
            lastYear -> "settings.coach.window.lastYear"
            allTime -> "settings.coach.window.allTime"
        }

    /** The preferences with this window. Everything else in them stays as it came. */
    fun applied(to: JsonObject): JsonObject = JsonObject(to + ("defaultWindow" to JsonPrimitive(rawValue)))

    companion object {
        /** Missing or null means everything. Null for a word this app does not know. */
        fun from(raw: JsonObject): CoachDefaultWindow? = when (val value = raw["defaultWindow"]) {
            null, JsonNull -> allTime
            is JsonPrimitive -> if (value.isString) entries.fromRawValue(value.content) else null
            else -> null
        }
    }
}
