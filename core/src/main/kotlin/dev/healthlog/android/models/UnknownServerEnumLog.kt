package dev.healthlog.android.models

import dev.healthlog.android.services.HLLog
import java.util.concurrent.ConcurrentHashMap

/**
 * Logs each server value this app does not know once per process. The value is
 * the name of an enum case, never a reading or a note.
 */
internal object UnknownServerEnumLog {
    private val seen = ConcurrentHashMap.newKeySet<String>()

    fun noteFirstSighting(of: String, vocabulary: String, consequence: String) {
        if (!seen.add("$vocabulary:$of")) return
        HLLog.api.warning("Unknown $vocabulary value $of: $consequence")
    }
}
