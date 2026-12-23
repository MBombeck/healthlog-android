package dev.healthlog.android.models

import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull

/** The zone of the row, null for the account's, for an older server and for anything unreadable. */
internal fun decodeReadingZone(from: KeyedDecodingContainer): String? =
    tryOrNull { from.decodeIfPresent<String>("timeZone") }?.ifEmpty { null }
