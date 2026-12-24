package dev.healthlog.android.models

import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.serialization.Serializable

/** The end of the Fitbit connection: when, and what comes instead. */
@Serializable(with = FitbitRetirement.Serializer::class)
data class FitbitRetirement(val endsOn: String?, val ended: Boolean, val successor: String? = null, val offered: Boolean? = null) {
    /** Noon in UTC, so no zone turns it into the day before. */
    val endDate: Instant?
        get() {
            val parts = endsOn?.split('-')?.mapNotNull { it.swiftInt() } ?: return null
            if (parts.size != 3) return null
            return tryOrNull { LocalDate.of(parts[0], parts[1], parts[2]).atTime(12, 0).toInstant(ZoneOffset.UTC) }
        }
    val notice: String
        get() {
            val day = endDate?.let { LocaleFormats.current.date(it, "dMMMMy", AppLanguage.current.formattingLocale, ZoneOffset.UTC) }
            return when {
                ended && day != null -> localized("integration.fitbit.retired.ended %@", day)
                ended -> localized("integration.fitbit.retired.endedNoDate")
                day != null -> localized("integration.fitbit.retired.ending %@", day)
                else -> localized("integration.fitbit.retired.endingNoDate")
            }
        }
    val pointsToGoogleHealth: Boolean
        get() = successor == null || successor == googleHealthSuccessor

    internal object Serializer : HandWrittenCodable<FitbitRetirement>("FitbitRetirement") {
        override fun init(c: KeyedDecodingContainer) = FitbitRetirement(
            endsOn = tryOrNull { c.decodeIfPresent<String>("endsOn") },
            ended = tryOrNull { c.decodeIfPresent<Boolean>("ended") } ?: false,
            successor = tryOrNull { c.decodeIfPresent<String>("successor") },
            offered = tryOrNull { c.decodeIfPresent<Boolean>("offered") },
        )
    }

    companion object {
        /** The server refuses the routes and says no more. */
        val retiredByRefusal = FitbitRetirement(endsOn = null, ended = true)
        const val providerRetiredCode = "provider_retired"
        const val routeRetiredCode = "route.retired"
        const val googleHealthSuccessor = "google-health"
        const val googleHealthGuideURL = "https://docs.healthlog.dev/guides/connect-google-health/"

        fun isRetiredRefusal(error: Throwable): Boolean = error is HLError.Server &&
            (error.code == providerRetiredCode || (error.status == 410 && (error.code == null || error.code == routeRetiredCode)))
    }
}

data class FitbitConsolidatedState(val listed: Boolean, val retirement: FitbitRetirement?, val removalNotice: Boolean?)

@Serializable(with = IntegrationsRetirementPayload.Serializer::class)
data class IntegrationsRetirementPayload(val integrations: List<Entry>, val fitbitRemovalNotice: Boolean?) {
    @Serializable(with = EntrySerializer::class)
    data class Entry(val integration: String?, val retirement: FitbitRetirement?)

    val fitbit: FitbitRetirement?
        get() = integrations.firstOrNull { it.integration == "fitbit" }?.retirement
    val fitbitState: FitbitConsolidatedState
        get() = FitbitConsolidatedState(listed = integrations.any { it.integration == "fitbit" }, retirement = fitbit, removalNotice = fitbitRemovalNotice)

    internal object EntrySerializer : HandWrittenCodable<Entry>("IntegrationsRetirementPayload.Entry") {
        override fun init(c: KeyedDecodingContainer) = Entry(
            tryOrNull { c.decodeIfPresent<String>("integration") }, tryOrNull { c.decodeIfPresent<FitbitRetirement>("retirement") },
        )
    }

    internal object Serializer : HandWrittenCodable<IntegrationsRetirementPayload>("IntegrationsRetirementPayload") {
        override fun init(c: KeyedDecodingContainer) = IntegrationsRetirementPayload(
            tryOrNull { c.decodeIfPresent<List<Entry>>("integrations") }.orEmpty(), tryOrNull { c.decodeIfPresent<Boolean>("fitbitRemovalNotice") },
        )
    }
}
