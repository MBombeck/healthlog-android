package dev.healthlog.android.screens.settings.sub

import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.util.RecentFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SupportInfoReportTests {
    private val now = Instant.ofEpochSecond(1_792_141_923)
    private val requestID = "3f9a2c1b-7d4e-4f10-9a2b-c3d4e5f60718"

    private fun input(
        server: ServerVersionInfo? = ServerVersionInfo("1.43.0", buildSha = "d06ce36"), lastKnown: String? = "1.42.4", failures: List<RecentFailure> = emptyList(),
    ) = SupportInfoReport.Input(
        generatedAt = now, marketingVersion = "1.3.0", build = "300", osVersion = "16", deviceClass = "Pixel-10", appLanguage = "de",
        server = server, lastKnownServerVersion = lastKnown, failures = failures,
    )

    @Test
    fun fullText() {
        val failure = RecentFailure(now, "GET", "/api/medications/:id", 500, "internal_error", requestID, RecentFailure.Kind.status)
        assertEquals(
            """
            HealthLog support info
            generated: 2026-10-16T09:12:03Z
            app: 1.3.0 (300)
            os: Android 16
            device: Pixel-10
            language: de
            server version: 1.43.0 (build d06ce36)
            time zone: unknown
            modules: not loaded
            ai: not reported
            recent errors:
              2026-10-16T09:12:03Z GET /api/medications/:id 500 internal_error id 3f9a2c1b-7d4e-4f10-9a2b-c3d4e5f60718

            """.trimIndent(),
            SupportInfoReport(input(failures = listOf(failure))).text,
        )
    }

    @Test
    fun serverFallbacks() {
        assertTrue("server version: 1.42.4 (last known, not reachable now)\n" in SupportInfoReport(input(server = null)).text)
        assertTrue("server version: not reachable\n" in SupportInfoReport(input(server = null, lastKnown = null)).text)
        assertTrue("server version: 1.43.0\n" in SupportInfoReport(input(server = ServerVersionInfo("1.43.0"))).text)
        assertTrue("recent errors: none\n" in SupportInfoReport(input()).text)
    }

    @Test
    fun redaction() {
        val text = SupportInfoReport(input(server = ServerVersionInfo("1.43.0", buildSha = "zara.quillfeather@example.org")).copy(timeZone = "Zara's zone")).text
        for (leak in listOf("zara", "Zara", "@", "example.org")) assertFalse("leaked $leak", leak in text)
        assertTrue("server version: 1.43.0\n" in text)
        assertTrue("time zone: unknown\n" in text)
    }

    @Test
    fun modulesAndZone() {
        val text = SupportInfoReport(input().copy(timeZone = "Europe/Berlin", modules = mapOf("mood" to true, "labs" to false, "bad key" to true))).text
        assertTrue(text, "time zone: Europe/Berlin\nmodules on: mood\n" in text)
    }

    @Test
    fun tokens() {
        assertEquals("1.43.0-rc.1", SupportInfoReport.token("1.43.0-rc.1"))
        assertEquals("de", SupportInfoReport.token("de"))
        for (refused in listOf("1.43 beta", "", "a".repeat(41), "Zaras iPhone")) assertNull(refused, SupportInfoReport.token(refused))
    }
}
