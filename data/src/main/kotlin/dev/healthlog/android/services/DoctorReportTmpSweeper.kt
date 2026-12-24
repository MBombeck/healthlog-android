package dev.healthlog.android.services

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.addingTimeInterval
import java.io.File
import java.time.Instant

/** Reports are written to a folder to be shared. Nothing of them stays there: an old one goes when the app comes back, all of them at the sign-out. */
object DoctorReportTmpSweeper {
    /** Seconds. A day is enough to show a report in a practice. */
    const val defaultTTL = 24.0 * 60 * 60

    /** Whoever writes such a file has to begin its name with one of these. */
    val ownedPrefixes: List<String> = listOf(
        "healthlog-report-",
        "healthlog-doctor-report-",
        "healthlog-fhir-",
        "healthlog-measurements-",
        "healthlog-mood-",
        "healthlog-medications-",
        "healthlog-health-record-",
    )

    /** With a [ttl] of zero every one of them goes. Returns what was removed. */
    fun sweep(directory: File, now: Instant = HLClock.now(), ttl: Double = defaultTTL): List<File> {
        val cutoff = now.addingTimeInterval(-ttl)
        return directory.listFiles().orEmpty().filter { file ->
            val written = file.lastModified()
            // Without a time it stays: better a file too many than one that is just being shared.
            val old = ttl <= 0 || (written > 0 && Instant.ofEpochMilli(written) < cutoff)
            ownedPrefixes.any { file.name.startsWith(it) } && old && file.delete()
        }
    }
}
