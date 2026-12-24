package dev.healthlog.android.services.ai

import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.util.UUID

/** What stands in the field of the coach. A page that opens it may put a question there, once for each opening and never over what the person typed. */
data class CoachComposer(val text: String = "", private val offered: String = "", private val launch: UUID? = null) {
    /** The field with [seed] in it, or this one when the person wrote something or the same opening asked before. */
    fun offer(seed: String?, launch: UUID): CoachComposer {
        if (launch == this.launch) return this
        if (text.isNotEmpty() && text != offered) return copy(launch = launch)
        val question = seed?.trimmingWhitespacesAndNewlines().orEmpty()
        return CoachComposer(text = question, offered = question, launch = launch)
    }

    fun typing(text: String): CoachComposer = copy(text = text)
}

// inlined: clear: a new CoachComposer
