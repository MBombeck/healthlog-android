package dev.healthlog.android.util

import java.security.MessageDigest

/** SHA-256 as lower case hexadecimal digits. */
fun sha256Hex(text: String): String = sha256(text.encodeToByteArray()).joinToString("") { "%02x".format(it) }

fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)
