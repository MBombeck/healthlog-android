package dev.healthlog.android.models

import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.URLRequest
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.Locale

/**
 * The newer names this build can show, told to the server in one place.
 *
 * Server 1.51 holds back the parts of the readiness and the nutrients that no
 * older app has a word for, until a read names their key in
 * `X-HealthLog-Hero-Item-Kinds`. The client puts the line on every read; an
 * entry a route does not know is ignored there.
 *
 * `health-connect.screen-time` is missing on purpose: without a page for these
 * types naming the key would fill the list of readings with rows without a name.
 */
object DeclaredNewNames {
    /** The keys whose names this build shows. */
    val readable: List<ServerFeatureKey> = listOf(ServerFeatureKey.readinessNightParts, ServerFeatureKey.nutrientMealCodes, ServerFeatureKey.topical)

    /** The line a read carries, null while the server lists no key that reads it. */
    fun readValue(featureKeys: String?): String? {
        val names = readable.filter { ServerFeatureKeys.isOpen(it, stored = featureKeys) }.map { it.rawValue }
        val offersWeek = ServerFeatureKeys.isOpen(ServerFeatureKey.bloodPressureWeek, stored = featureKeys)
        if (names.isEmpty() && !offersWeek && !ServerFeatureKeys.isOpen(ServerFeatureKey.sleepNightRating, stored = featureKeys)) return null
        val offer = if (offersWeek) listOf(DailyAsk.Kind.bloodPressureWeekOffer.rawValue) else emptyList()
        return (listOf(HeroItemKind.declaredHeaderValue(featureKeys)) + offer + names).joinToString(",")
    }

    /** Puts the line on a read. A write keeps what its repository set: the save of the layout names the switches it carries, and nothing else reads it. */
    fun declare(on: URLRequest, method: HTTPMethod, featureKeys: String? = ServerFeatureKeys.storedValue()) {
        if (method != HTTPMethod.get) return
        readValue(featureKeys)?.let { on.setValue(it, forHTTPHeaderField = HeroItemKind.declaredHeader) }
    }

    /** What a stored answer was asked with, for the key of its cache row: once a name is declared the same route answers differently. */
    fun cacheMark(key: ServerFeatureKey, featureKeys: String? = ServerFeatureKeys.storedValue()): String =
        if (key in readable && ServerFeatureKeys.isOpen(key, stored = featureKeys)) "+${key.rawValue}" else ""
}

/**
 * What stands for a name the server sent: the app's own word where it has one,
 * else the server's label, else nothing, and the row is left out. The raw word is
 * never shown. What the person entered or picked always stays on screen: without
 * a name it reads as [readable].
 */
object ServerName {
    fun shown(own: String?, label: String?): String? = own?.ifEmpty { null } ?: label?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }

    /** The key itself as words ("mood.tag.night_shift", "Night shift"). */
    fun readable(key: String): String {
        val words = (key.split('.').lastOrNull { it.isNotEmpty() } ?: key).replace('_', ' ').trim()
        if (words.isEmpty()) return localized("Unknown")
        val calm = if (words == words.uppercase(Locale.ROOT)) words.lowercase(Locale.ROOT) else words
        return calm.take(1).uppercase(Locale.ROOT) + calm.drop(1)
    }

    /** The text of the catalogue behind a key put together from a word of the server, null where there is none. */
    fun catalog(key: String): String? = localized(key).takeIf { it != key && it.isNotEmpty() }

    /** The kind of a measurement type of the server, null for one without a name here. */
    fun kind(type: String): MetricKind? =
        ServerMeasurementType.entries.fromRawValue(type.uppercase(Locale.ROOT))?.metricKind?.takeIf { it != MetricKind.unknown }
}
// inlined: measurement: `ServerName.kind(type)?.displayName`, the names of the metrics are in :designsystem
