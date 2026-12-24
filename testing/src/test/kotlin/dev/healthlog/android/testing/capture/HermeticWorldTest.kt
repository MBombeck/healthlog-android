package dev.healthlog.android.testing.capture

import java.io.File
import java.time.Instant
import java.util.zip.GZIPOutputStream
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HermeticWorldTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val before = System.getProperty("healthlog.hermetic")

    @After
    fun tearDown() {
        if (before != null) System.setProperty("healthlog.hermetic", before) else System.clearProperty("healthlog.hermetic")
        File("build/outputs/captures/world-test").deleteRecursively()
    }

    private fun world(answers: String): HermeticWorld {
        System.setProperty("healthlog.hermetic", folder.root.path)
        assertFalse(HermeticWorld.isThere("world-test", CaptureVariant.englishDark))
        val file = folder.root.resolve("captures/world-test/englishDark.json.gz").apply { parentFile?.mkdirs() }
        val text = """{"moment": "2026-12-24T08:41:00Z", "zone": "Europe/Berlin", "lists": ["/api/rows"], "answers": {$answers}}"""
        GZIPOutputStream(file.outputStream()).use { it.write(text.encodeToByteArray()) }
        assertTrue(HermeticWorld.isThere("world-test", CaptureVariant.englishDark))
        return HermeticWorld("world-test", CaptureVariant.englishDark)
    }

    private fun HermeticWorld.ask(question: String, body: String? = null): String {
        val request = Request.Builder().url("https://uitest.hermetic.local$question").apply { if (body != null) post(body.toRequestBody()) }.build()
        return client.newCall(request).execute().use { "${it.code} ${it.body.string()}" }
    }

    @Test
    fun theAnswersOfTheIPhone() {
        val world = world(
            """
            "/api/labs?to=2026-12-24T08%3A40%3A21Z&limit=5": {"status": 200, "body": [1]},
            "/api/me": {"status": 404, "body": {"error": "gone"}},
            "POST /api/labs": {"status": 201, "body": {"id": "new"}},
            "/api/chat": {"status": 200, "type": "text/event-stream", "body": "data: hi\n\n"}
            """,
        )
        assertEquals(Instant.parse("2026-12-24T08:41:00Z"), world.moment)
        // In another order, and asked at another second.
        assertEquals("200 [1]", world.ask("/api/labs?limit=5&to=2026-12-24T08:41:00Z"))
        assertEquals("""404 {"error":"gone"}""", world.ask("/api/me"))
        assertEquals("""201 {"id":"new"}""", world.ask("/api/labs", body = """{"value": 1}"""))
        assertEquals("200 data: hi\n\n", world.ask("/api/chat"))
        assertEquals("200 []", world.ask("/api/rows"))
        assertEquals("200 {}", world.ask("/api/labs?limit=6"))

        world.report()
        val probe = File("build/outputs/captures/world-test/probe")
        assertEquals("GET /api/labs?limit=6\n", probe.resolve("unanswered.txt").readText())
        val asked = probe.resolve("asked-englishDark.jsonl").readLines()
        assertEquals(6, asked.size)
        assertEquals("""{"method":"POST","path":"/api/labs","query":null,"request":{"value":1}}""", asked[2])
    }
}
