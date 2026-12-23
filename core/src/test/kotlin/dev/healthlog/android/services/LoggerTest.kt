package dev.healthlog.android.services

import org.junit.Assert.assertEquals
import org.junit.Test

class LoggerTest {
    @Test
    fun `nothing that identifies someone is written`() {
        val cases = mapOf(
            "Authorization: Bearer abc.def-ghi" to "Authorization: [redacted-bearer]",
            "GET https://health.example.org/api/medications?id=1" to "GET https://health.example.org",
            "user someone@example.org signed in" to "user [redacted-email] signed in",
            "row 123e4567-e89b-12d3-a456-426614174000" to "row [redacted-uuid]",
            "status 503" to "status 503",
        )
        cases.forEach { (raw, expected) -> assertEquals(expected, LogSanitizer.redact(raw)) }
    }
}
