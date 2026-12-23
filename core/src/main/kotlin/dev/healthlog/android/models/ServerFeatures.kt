package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/**
 * `features` of `GET /api/auth/me`: what the server understands, for writes
 * that an older one would refuse. Anything missing or unreadable is "no".
 */
@Serializable(with = ServerFeatures.Serializer::class)
data class ServerFeatures(
    /** A medication can be kept as a record only. */
    val trackIntake: Boolean = false,
    val biomarkerMerge: Boolean = false,
    val cumulativeHourBuckets: Boolean = false,
    val syncTriggerBackfill: Boolean = false,
    val lifeCircumstances: Boolean = false,
    val appleHealthSymptoms: Boolean = false,
    val appleHealthDeletes: Boolean = false,
    val nutrientMacros: Boolean = false,
) {
    internal object Serializer : HandWrittenCodable<ServerFeatures>("ServerFeatures") {
        override fun init(c: KeyedDecodingContainer): ServerFeatures {
            fun flag(key: String): Boolean = tryOrNull { c.decodeIfPresent<Boolean>(key) } == true
            return ServerFeatures(
                trackIntake = flag("trackIntake"),
                biomarkerMerge = flag("biomarkerMerge"),
                cumulativeHourBuckets = flag("cumulativeHourBuckets"),
                syncTriggerBackfill = flag("syncTriggerBackfill"),
                lifeCircumstances = flag("lifeCircumstances"),
                appleHealthSymptoms = flag("appleHealthSymptoms"),
                appleHealthDeletes = flag("appleHealthDeletes"),
                nutrientMacros = flag("nutrientMacros"),
            )
        }
    }
}

/** The last answer, for models that have no store at hand. Null before the first one and after a sign-out. */
class ServerFeatureMirror {
    @Volatile
    var current: ServerFeatures? = null
        private set

    fun store(features: ServerFeatures?) {
        current = features
    }

    companion object {
        val shared = ServerFeatureMirror()
    }
}
