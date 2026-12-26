package dev.healthlog.android.util

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **No page reads a status by itself.** A proxy answers 403 and 404 too, and a page that asked for the number alone took
 * an area for switched off, a record for deleted or a dose for refused. `HLError.Server.refuses` asks who said it.
 */
class RefusalGuardTests {
    /** They get the raw answer: the client, which decides on the form, what it calls after that, and two probes for an address. */
    private val readTheRawAnswer = setOf(
        "HLError.kt", "APIClient.kt", "APIClient+Streaming.kt", "APIClient+MfaEnrollmentHold.kt", "AIRefusal.kt", "APIValidationBounds.kt",
        "MedicationPhaseConfig.kt", "ProfilePatchResult.kt", "ServerReachabilityProbe.kt", "WebLoginRouteProbe.kt",
    )

    private val asksForTheNumber =
        Regex("""\bstatus(?:Code)?\)?\s*(?:==|!=|in|!in)\s*(?:setOf\(|listOf\()?\s*(?:400|401|403|404|410|413|422)\b""")

    /** A code of HealthLog's own, or the form, on the same line. "No code" and "not this code" name nothing. */
    private val namesWhoSaidIt = listOf(
        Regex("""fromElsewhere"""), Regex("""\bcode == (?!null)"""), Regex("""code\?\.startsWith\([^)]*\) == true"""), Regex("""\bcode != (?!null)\w+\) return"""),
        Regex("""in error\.message"""),
    )

    private val lines: List<Pair<String, String>> by lazy {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { it.resolve("settings.gradle.kts").exists() }
        // The sync core has a client and a rule of its own.
        root.walkTopDown().onEnter { it.name != "build" && it.name != "core-sync" && !it.name.startsWith(".") }
            .filter { it.extension == "kt" && "/src/main/kotlin/dev/healthlog/android/" in it.path }
            .flatMap { file -> file.readLines().map { file.name to it.trim() } }
            .filterNot { (_, line) -> line.startsWith("//") || line.startsWith("*") || line.startsWith("/*") }
            .toList()
    }

    private fun isBare(line: String): Boolean =
        asksForTheNumber.containsMatchIn(line) && ("code == null" in line || namesWhoSaidIt.none { it.containsMatchIn(line) })

    @Test
    fun `whoever reads a status asks who said it`() {
        assertTrue("the scan reads the sources", lines.size > 50_000)
        assertTrue("and finds what it looks for", lines.count { (name, line) -> name in readTheRawAnswer && isBare(line) } >= 5)
        assertEquals(emptyList<Pair<String, String>>(), lines.filter { (name, line) -> name !in readTheRawAnswer && isBare(line) })
    }

    @Test
    fun `the guard knows the ways it was written before`() {
        for (line in listOf(
            "error is HLError.Server && error.status == 404", "is HLError.Server -> error.status == 403 && (error.code == null || error.code == \"x\")",
            "(error as? HLError.Server)?.status == 403 -> Phase.off", "error.status in setOf(400, 404, 405)", "error.status in 400..499",
            "error.status == 404 && error.code?.startsWith(\"encounter.\") != true",
        )) assertTrue(line, isBare(line))
        for (line in listOf("error.refuses(404)", "error.status == 409", "error.status == 403 && error.code == demoErrorCode", "row.status == taken")) assertTrue(line, !isBare(line))
    }

    @Test
    fun `an answer that is not in the form refuses nothing`() {
        for (status in listOf(400, 401, 403, 404, 410, 413, 422)) {
            assertTrue("$status", HLError.isFromElsewhere(status, "<html>no</html>".encodeToByteArray()))
            assertTrue("$status", !HLError.isFromElsewhere(status, """{"data":null,"error":"no"}""".encodeToByteArray()))
            assertTrue("$status", !HLError.Server(status, null, "HTTP $status", fromElsewhere = true).refuses(status))
            assertTrue("$status", HLError.Server(status, null, "no").refuses(status))
        }
    }
}
