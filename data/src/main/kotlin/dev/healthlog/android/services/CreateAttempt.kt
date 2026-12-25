package dev.healthlog.android.services

import dev.healthlog.android.util.HLError

/**
 * One new record on its way to the server, over every try a form makes.
 *
 * An idempotency key covers one body: the server repeats its answer only for
 * the same key with the same body and runs a changed one as a new request. So a
 * form that keeps its key but sends what was typed meanwhile files the record
 * twice when only the first answer was lost. A body nobody knows the fate of
 * goes out again unchanged first; [filed] then names what the server has, and
 * the form sends the rest as a change. A refused body was not filed: the next
 * one starts under a key of its own.
 */
class CreateAttempt<Body : Any> {
    var key = IdempotencyKey()
        private set

    /** Sent, and no answer said whether it was filed. */
    var unanswered: Body? = null
        private set

    /** What the server filed. */
    var filed: Body? = null
        private set

    /** Files [wanted], or the earlier body should that one have landed. */
    suspend fun <Record> send(wanted: Body, post: suspend (Body, IdempotencyKey) -> Record): Record {
        val earlier = unanswered
        if (earlier != null && earlier != wanted) {
            try {
                return deliver(earlier, post)
            } catch (error: HLError) {
                // It was never filed; what is wanted now goes out by itself.
                if (!isRefusal(error)) throw error
            }
        }
        return deliver(wanted, post)
    }

    private suspend fun <Record> deliver(body: Body, post: suspend (Body, IdempotencyKey) -> Record): Record {
        unanswered = body
        try {
            val record = post(body, key)
            unanswered = null
            filed = body
            return record
        } catch (error: HLError) {
            if (isRefusal(error)) {
                unanswered = null
                key = IdempotencyKey()
            }
            throw error
        }
    }

    companion object {
        /**
         * The server looked at this very body and did not take it. A sign-in, a
         * rate limit, a fault of the server or a request still in flight says
         * nothing about an earlier try of it.
         */
        fun isRefusal(error: HLError): Boolean = when (error) {
            is HLError.Server -> error.status in setOf(400, 404, 413, 422)
            is HLError.RefusedWithReason -> true
            else -> false
        }
    }
}

/**
 * The new record of one form. Once it is filed, saving again changes it
 * instead of filing a second one; and when only an earlier body landed, what
 * was typed since goes after it as a change.
 */
class RecordFiling<Body : Any, Record : Any> {
    private val attempt = CreateAttempt<Body>()

    /** Filed, and not yet as the form has it. */
    var landed: Record? = null
        private set

    /** Null when it did not go through. The two closures say why themselves. */
    suspend fun save(wanted: Body, create: suspend (Body, CreateAttempt<Body>) -> Record?, amend: suspend (Record) -> Record?): Record? {
        landed?.let { return amend(it) }
        val created = create(wanted, attempt) ?: return null
        if (attempt.filed == wanted) return created
        landed = created
        return amend(created)
    }
}
