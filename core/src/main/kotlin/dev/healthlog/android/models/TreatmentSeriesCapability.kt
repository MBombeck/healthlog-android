package dev.healthlog.android.models

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults

/**
 * Whether the server has series of treatments. No key says so, the list itself
 * does: 404 on a server before 1.50. The page for check-ups reads it anyway.
 * What it said is kept for the visit, where an older server refuses the key,
 * and for a notification that names a series. It holds for one version.
 */
object TreatmentSeriesCapability {
    const val defaultsKey = "hl.server.treatmentSeries"
    internal const val versionKey = "hl.server.treatmentSeries.version"

    enum class Probe {
        available,

        /** 404 */
        absent,

        /** Anything else says nothing about the route. */
        inconclusive,
        ;

        companion object {
            fun of(error: Throwable): Probe = if (error is HLError.Server && error.status == 404) absent else inconclusive
        }
    }

    /** Never asked is no. */
    fun isAvailable(defaults: UserDefaults = UserDefaults.standard): Boolean = isAvailable(`in` = defaults.string(forKey = defaultsKey))

    fun isAvailable(`in`: String?): Boolean = `in` == "1"

    fun record(probe: Probe, defaults: UserDefaults = UserDefaults.standard) = when (probe) {
        Probe.available -> defaults.set("1", forKey = defaultsKey)
        Probe.absent -> defaults.set("0", forKey = defaultsKey)
        Probe.inconclusive -> Unit
    }

    /** With every answer of `/api/version`: what another version said is forgotten. */
    fun noteServerVersion(version: String, defaults: UserDefaults = UserDefaults.standard) {
        val previous = defaults.string(forKey = versionKey)
        if (previous == version) return
        defaults.set(version, forKey = versionKey)
        if (previous != null) defaults.removeObject(forKey = defaultsKey)
    }

    /** Another server. */
    fun forget(defaults: UserDefaults = UserDefaults.standard) {
        defaults.removeObject(forKey = defaultsKey)
        defaults.removeObject(forKey = versionKey)
    }
}
