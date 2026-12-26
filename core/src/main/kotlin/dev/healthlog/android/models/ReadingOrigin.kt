package dev.healthlog.android.models

import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How a reading came about, when its writer said so. From `HealthKitSampleDetails.swift`. */
@Serializable
enum class HealthKitRecordingMethod(override val rawValue: String) : RawRepresentable {
    @SerialName("ACTIVE")
    active("ACTIVE"),

    @SerialName("AUTOMATIC")
    automatic("AUTOMATIC"),

    @SerialName("MANUAL")
    manual("MANUAL"),
}

/**
 * Where a relayed reading came from, beyond its source. Apple Health and Health
 * Connect are relays: some device took the reading, some app wrote it. The rules
 * are the server's, with two differences: an app without a known name is left
 * out instead of being shown by its package, and a name the source or the device
 * says already is not said twice.
 */
@Serializable
data class ReadingOrigin(
    /** The app that wrote the reading ("Samsung Health"). */
    val app: String? = null,
    /** The device that took it ("Apple Watch"). */
    val device: String? = null,
    val method: HealthKitRecordingMethod? = null,
) {
    /** App and device as one text to search in. */
    val searchText: String
        get() = listOfNotNull(app, device).joinToString(" ")

    companion object {
        /** Null when the row says nothing beyond its source. */
        fun of(source: MeasurementSource, sourceVersion: String?, recordingMethod: String?): ReadingOrigin? {
            val (app, device) = parts(source, stored = sourceVersion)
            // "Manual, entered by hand" says one thing twice.
            val method = HealthKitRecordingMethod.entries.fromRawValue(recordingMethod)
                .takeUnless { source == MeasurementSource.manual && it == HealthKitRecordingMethod.manual }
            return if (app == null && device == null && method == null) null else ReadingOrigin(app, device, method)
        }

        /**
         * Two shapes are stored: `<package>|<device>`, which Health Connect
         * writes, and the bare product type of Apple Health (`Watch7,1`). The
         * shape decides and not the source.
         */
        private fun parts(source: MeasurementSource, stored: String?): Pair<String?, String?> {
            if (source != MeasurementSource.appleHealth && source != MeasurementSource.healthConnect) return null to null
            val text = stored?.trim().orEmpty()
            if (text.isEmpty()) return null to null
            if ('|' !in text) return null to if (source == MeasurementSource.appleHealth) appleDevice(productType = text) else null
            val device = deviceName(text.substringAfter('|').trim())
            val app = appNames[text.substringBefore('|').trim().lowercase(Locale.ROOT)]
            return app.takeUnless { it != null && device?.startsWith(it, ignoreCase = true) == true } to device
        }

        /** `Watch7,1` as the device family; a version number ("17.4") is no device. */
        private fun appleDevice(productType: String): String? = appleFamilies.firstOrNull { (prefix, _) ->
            productType.startsWith(prefix) && productType.getOrNull(prefix.length)?.isDigit() == true
        }?.second

        /** Apple's own maker name is a legal form nobody reads on a device ("Apple Inc. Watch"). */
        private fun deviceName(stored: String): String? {
            if (!stored.startsWith(appleMaker)) return stored.ifEmpty { null }
            val model = stored.removePrefix(appleMaker)
            return if (model == "Watch") "Apple Watch" else model
        }

        private const val appleMaker = "Apple Inc. "
        private val appleFamilies = listOf("Watch" to "Apple Watch", "iPhone" to "iPhone", "iPad" to "iPad")

        /** Apps by the name people know them by, keyed by package or bundle id in lower case. The first block is the server's table. */
        private val appNames = mapOf(
            "com.sec.android.app.shealth" to "Samsung Health",
            "com.samsung.android.wear.shealth" to "Samsung Health",
            "com.google.android.apps.fitness" to "Google Fit",
            "com.fitbit.fitbitmobile" to "Fitbit",
            "com.withings.wiscale2" to "Withings",
            "com.garmin.android.apps.connectmobile" to "Garmin Connect",
            "com.strava" to "Strava",
            "com.xiaomi.wearable" to "Mi Fitness",
            "com.huami.watch.hmwatchmanager" to "Zepp",
            "com.huawei.health" to "Huawei Health",
            "com.ouraring.oura" to "Oura",
            "com.polar.polarflow" to "Polar Flow",
            "com.whoop.android" to "WHOOP",
            "com.myfitnesspal.android" to "MyFitnessPal",
            "com.cronometer.android" to "Cronometer",
            "com.urbandroid.sleep" to "Sleep as Android",
            "com.omronhealthcare.omronconnect" to "OMRON connect",
            "nl.appyhapps.healthsync" to "Health Sync",
            "com.runtastic.android" to "adidas Running",
            "com.nike.plusgps" to "Nike Run Club",
            "com.wahoofitness.fitness" to "Wahoo",
            // The iPhone apps whose id differs from the Android package.
            "com.withings.wiscaleng" to "Withings",
            "com.garmin.connect.mobile" to "Garmin Connect",
            "com.strava.stravaride" to "Strava",
            "com.myfitnesspal.mfp" to "MyFitnessPal",
            "com.nike.nikeplus-gps" to "Nike Run Club",
        )
    }
}

/** The origin of a row. A key that is missing, null or of another type reads as "not said" and never costs the row. */
internal fun decodeOrigin(from: KeyedDecodingContainer, source: ServerMeasurementSource?): ReadingOrigin? {
    if (source == null) return null
    return ReadingOrigin.of(
        source = source.toDomain(),
        sourceVersion = tryOrNull { from.decodeIfPresent<String>("externalSourceVersion") },
        recordingMethod = tryOrNull { from.decodeIfPresent<String>("recordingMethod") },
    )
}

/** The two rows of one blood pressure as one reading: the systolic row leads, the diastolic one fills in what the first does not say. */
fun MeasurementWireDTO.Companion.pairedBloodPressure(systolic: MeasurementWireDTO, diastolic: MeasurementWireDTO): Measurement = Measurement(
    id = systolic.id,
    kind = MetricKind.bloodPressure,
    recordedAt = systolic.measuredAt,
    value = MeasurementValue.BloodPressure(systolic = systolic.value, diastolic = diastolic.value),
    note = systolic.notes ?: diastolic.notes,
    source = systolic.source?.toDomain() ?: MeasurementSource.manual,
    externalUUID = systolic.externalId,
    // Both ids, so that an edit writes both rows.
    bloodPressureDiastolicId = diastolic.id,
    appleHealthMirror = pairedAppleHealthMirror(systolic, diastolic),
    timeZone = systolic.timeZone ?: diastolic.timeZone,
    origin = systolic.origin ?: diastolic.origin,
)

// inlined: OriginKey, separator: in the functions that read them
