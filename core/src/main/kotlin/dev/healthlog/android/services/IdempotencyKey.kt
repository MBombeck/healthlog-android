package dev.healthlog.android.services

import java.util.UUID

/** Made once per operation and kept until the server answered 2xx, so a repeated write is written once. */
data class IdempotencyKey(val raw: String = UUID.randomUUID().toString()) {
    val headerValue: String
        get() = raw

    /**
     * The key of the [index]-th request of one write that goes out as several
     * to the same path. The first keeps the key itself.
     */
    fun part(index: Int): IdempotencyKey = if (index > 0 && raw.isNotEmpty()) IdempotencyKey("$raw:p$index") else this

    companion object {
        /** For routes that read no key: the header stays away. */
        val notSent = IdempotencyKey(raw = "")
    }
}
