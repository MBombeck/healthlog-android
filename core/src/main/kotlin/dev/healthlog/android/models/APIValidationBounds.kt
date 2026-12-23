package dev.healthlog.android.models

import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** The range a `422` names for a refused value, as a sentence in the language of the app. */
data class APIValidationBounds(val minimum: Bound?, val maximum: Bound?, val origin: Origin) {
    enum class Origin {
        number,
        string,
        array,
        ;

        companion object {
            fun of(raw: String?): Origin = when (raw) {
                "string" -> string
                "array", "set" -> array
                else -> number
            }
        }
    }

    data class Bound(val value: Double, val inclusive: Boolean)

    internal val sentence: String
        get() = localized("error.bounds.sentence %@", rangeText)

    internal val rangeText: String
        get() {
            fun unit(value: Double): String = when (origin) {
                Origin.number -> number(value)
                Origin.string -> localized("error.bounds.characters %@", number(value))
                Origin.array -> localized("error.bounds.entries %@", number(value))
            }
            return when {
                minimum != null && maximum != null && minimum.inclusive && maximum.inclusive ->
                    localized("error.bounds.between %@ %@", number(minimum.value), unit(maximum.value))
                maximum != null && maximum.inclusive -> localized("error.bounds.atMost %@", unit(maximum.value))
                maximum != null -> localized("error.bounds.below %@", unit(maximum.value))
                minimum != null && minimum.inclusive -> localized("error.bounds.atLeast %@", unit(minimum.value))
                minimum != null -> localized("error.bounds.above %@", unit(minimum.value))
                else -> ""
            }
        }

    @Serializable
    private data class Body(val details: Details? = null) {
        @Serializable
        data class Details(val issues: List<Issue>? = null)

        @Serializable(with = Issue.Serializer::class)
        data class Issue(
            val path: String?,
            val minimum: Double?,
            val maximum: Double?,
            val inclusive: Boolean?,
            val minimumInclusive: Boolean?,
            val maximumInclusive: Boolean?,
            val origin: String?,
        ) {
            object Serializer : HandWrittenCodable<Issue>("APIValidationBounds.Issue") {
                override fun init(c: KeyedDecodingContainer) = Issue(
                    path = tryOrNull { c.decodeIfPresent<String>("path") },
                    minimum = tryOrNull { c.decodeIfPresent<Double>("minimum") }?.takeIf { it.isFinite() },
                    maximum = tryOrNull { c.decodeIfPresent<Double>("maximum") }?.takeIf { it.isFinite() },
                    inclusive = tryOrNull { c.decodeIfPresent<Boolean>("inclusive") },
                    minimumInclusive = tryOrNull { c.decodeIfPresent<Boolean>("minimumInclusive") },
                    maximumInclusive = tryOrNull { c.decodeIfPresent<Boolean>("maximumInclusive") },
                    origin = tryOrNull { c.decodeIfPresent<String>("origin") },
                )
            }
        }
    }

    companion object {
        /** The bounds of the first field that has any. Null when the body names none. */
        fun from(body: ByteArray): APIValidationBounds? {
            val issues = tryOrNull { decodeJSON<Body>(body) }?.details?.issues ?: return null
            val bounded = issues.filter { (it.minimum != null || it.maximum != null) && it.origin != "date" }
            val first = bounded.firstOrNull() ?: return null
            val sameField = bounded.filter { it.path == first.path }
            return APIValidationBounds(
                minimum = sameField.firstNotNullOfOrNull { issue ->
                    issue.minimum?.let { Bound(it, issue.minimumInclusive ?: issue.inclusive ?: true) }
                },
                maximum = sameField.firstNotNullOfOrNull { issue ->
                    issue.maximum?.let { Bound(it, issue.maximumInclusive ?: issue.inclusive ?: true) }
                },
                origin = Origin.of(raw = first.origin),
            )
        }

        internal const val genericMessage = "Validation failed"

        /** Only in place of the general sentence. A specific one of the server stays. */
        fun message(status: Int, serverMessage: String?, body: ByteArray): String? {
            if (status != 422 || (serverMessage != null && serverMessage != genericMessage)) return null
            return from(body)?.sentence
        }

        private fun number(value: Double): String = HLNumberFormat.decimalMaximumFractionDigits(value, 2)
    }
}
