package dev.healthlog.android

import dev.healthlog.android.util.resultOf

/** `#expect(throws:)`: what [body] throws, null when it runs to its end. */
suspend fun thrownBy(body: suspend () -> Unit): Throwable? = resultOf { body() }.exceptionOrNull()
