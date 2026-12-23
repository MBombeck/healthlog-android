package dev.healthlog.android.util

/** An enum that stands for a text on the wire or in storage. The cases keep their Swift names. */
interface RawRepresentable {
    val rawValue: String
}

/** Swift's `init?(rawValue:)`. */
fun <T : RawRepresentable> Iterable<T>.fromRawValue(raw: String?): T? = firstOrNull { it.rawValue == raw }
