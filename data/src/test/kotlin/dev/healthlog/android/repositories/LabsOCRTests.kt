package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.documents.DocumentAIConsentError
import dev.healthlog.android.models.labs.LabUploadInterrupted
import dev.healthlog.android.models.labs.LabsOCRCommitRequest
import dev.healthlog.android.models.labs.LabsOCRExtractResult
import dev.healthlog.android.models.labs.LabsOCRFailure
import dev.healthlog.android.models.labs.LabsOCRLimitLine
import dev.healthlog.android.models.labs.LabsOCRStop
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.thrownBy
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.decodeJSON
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A lab report read by the server: whether it can, the run and its end, every limit and every refusal, and the consent before anything leaves. */
class LabsOCRTests : StoreTest() {
    private val lease = DocumentAIConsentLease(ownerUserID = "user-A", bearerToken = "lease", scope = DocumentAIConsentLease.Scope.ServerManaged)

    private fun repo(
        api: APIClientProtocol = world.api,
        grace: LabUploadGraceProviding = NoLabUploadGrace,
        consent: suspend () -> DocumentAIConsentLease? = { lease },
    ) = LabsOCRRepository(api, consent = DocumentAIConsentLeaseProvider(consent), runs = AIRunsRepository(api, sleep = { }), uploadGrace = grace)

    private val jpeg = LabsOCRRepository.Upload.Jpeg("FFD8FFE00102".decode())
    private val text = LabsOCRRepository.Upload.Text("Ferritin 42 ng/ml")

    private fun String.decode(): ByteString = chunked(2).map { it.toInt(16).toByte() }.toByteArray().toByteString()

    private val accepted = Answer(202, """{"data":{"runId":"run-1","status":"QUEUED","pollAfterMs":0},"error":null}""")

    private fun run(status: String, result: String = "null", error: String = "null") = Answer.data(
        """{"id":"run-1","kind":"LABS_OCR_EXTRACT","documentId":null,"status":"$status","result":$result,"error":$error,
         "createdAt":"2026-11-05T09:00:00.000Z","startedAt":null,"finishedAt":null,"queuedForMs":null,"retryAfterMs":0}""",
    )

    private val row = """{"analyte":"Ferritin","value":42,"valueText":null,"unit":"ng/ml","referenceLow":30,"referenceHigh":400,
         "referenceText":"30 - 400","takenAt":null,"confidence":{"analyte":0.9,"value":0.9,"unit":0.9,"range":0.9},"biomarkerMatch":"new",
         "markerUnit":null,"markerAnalyteKey":null,"duplicateOf":null}"""

    private fun result(extra: String = "") = """{"reportDate":"2026-10-30","providerType":"anthropic","rows":[$row]$extra}"""

    /** The upload is taken as a run, then one answer after the other. The last one stands. */
    private fun serveRun(vararg polls: Answer) {
        val next = AtomicInteger()
        server.answer = { if (it.url.encodedPath == "/api/labs/ocr/extract") accepted else polls[minOf(next.getAndIncrement(), polls.lastIndex)] }
    }

    // MARK: - Whether it can

    @Test
    fun `a server that reads pictures and PDFs, one that reads text, and one that cannot`() = onMain {
        server.answer = { Answer.data("""{"available":true,"mode":"vision","reason":null,"pdfSupported":true,"ai":{"available":true}}""") }
        val vision = checkNotNull(repo().capability())
        assertEquals("GET /api/labs/ocr/capability", server.asked.single())
        assertTrue(vision.offersServerRead && vision.pdfSupported)
        server.answer = { Answer.data("""{"available":true,"mode":"text","reason":null,"pdfSupported":false}""") }
        assertTrue(repo().capability()?.offersServerRead == true)
        for (body in listOf(
            """{"available":false,"mode":null,"reason":"no-provider","pdfSupported":false}""",
            """{"available":true,"mode":"hologram","reason":null,"pdfSupported":true}""",
        )) {
            server.answer = { Answer.data(body) }
            assertEquals(body, false, repo().capability()?.offersServerRead)
        }
        for (status in listOf(404, 500)) {
            server.answer = { Answer(status, """{"data":null,"error":"no"}""") }
            assertNull("$status", repo().capability())
        }
    }

    // MARK: - The read

    @Test
    fun `text goes as JSON and a PDF unchanged`() {
        val asText = LabsOCRRepository.extractRequest(`for` = text)
        val json = Json.parseToJsonElement(checkNotNull(asText.body).decodeToString()).jsonObject
        assertEquals(mapOf("mode" to "text", "text" to "Ferritin 42 ng/ml"), json.mapValues { it.value.jsonPrimitive.content })
        assertNull(asText.extraHeaders["Content-Type"])
        assertEquals("respond-async", asText.extraHeaders["Prefer"])
        val asPDF = checkNotNull(LabsOCRRepository.extractRequest(`for` = LabsOCRRepository.Upload.Pdf("%PDF-1.7 report".encodeUtf8())).body).decodeToString()
        assertTrue(asPDF, "%PDF-1.7 report" in asPDF && "Content-Type: application/pdf" in asPDF)
    }

    @Test
    fun `a photo goes under the consent and its run is asked for until it ends`() = onMain {
        serveRun(run("QUEUED"), run("RUNNING"), run("SUCCEEDED", result = result()))
        val read = repo().extract(jpeg)
        assertEquals(listOf("Ferritin"), read.rows.map { it.analyte })
        assertEquals("2026-10-30", read.reportDate)
        assertEquals(emptyList<LabsOCRLimitLine>(), LabsOCRLimitLine.lines(`for` = read))
        assertEquals(listOf("POST /api/labs/ocr/extract") + List(3) { "GET /api/ai-runs/run-1" }, server.asked)
        val sent = server.requests.first()
        assertEquals("respond-async", sent.headers["Prefer"])
        assertEquals("Bearer lease", sent.headers["Authorization"])
        assertTrue(sent.headers["Content-Type"].orEmpty().startsWith("multipart/form-data; boundary="))
        val body = checkNotNull(sent.body).string(Charsets.ISO_8859_1)
        assertTrue(body, """name="file"; filename="report.jpg"""" in body && "Content-Type: image/jpeg" in body)
    }

    @Test
    fun `an older server hands the rows back at once`() = onMain {
        server.answer = { Answer.data(result()) }
        assertEquals(1, repo().extract(text).rows.size)
    }

    @Test
    fun `nothing leaves the device without a consent, or when the file is too large`() = onMain {
        val refused = checkNotNull(thrownBy { repo(consent = { null }).extract(jpeg) })
        assertEquals(DocumentAIConsentError.ConsentRequired, refused)
        assertEquals(LabsOCRFailure.consentRequired, LabsOCRFailure.of(refused))
        val large = LabsOCRRepository.Upload.Pdf(ByteArray(LabsOCRRepository.maxUploadBytes + 1).toByteString())
        assertEquals(LabsOCRFailure.tooLarge, LabsOCRFailure.of(checkNotNull(thrownBy { repo().extract(large) })))
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun `a consent taken back during the run ends the wait`() = onMain {
        serveRun(run("RUNNING"))
        var calls = 0
        // Twice before the upload and once after it.
        val refused = thrownBy { repo(consent = { lease.takeIf { ++calls <= 3 } }).extract(text) }
        assertEquals(DocumentAIConsentError.ConsentRequired, refused)
        assertEquals(1, server.asked.count { "ai-runs" in it })
    }

    @Test
    fun `a question that was cut off is asked again`() = onMain {
        serveRun(run("SUCCEEDED", result = result()))
        val cut = AtomicInteger()
        val api = object : APIClientProtocol by world.api {
            override suspend fun <T : Any> send(request: APIRequest<T>): T {
                if ("ai-runs" in request.path && cut.incrementAndGet() <= 5) throw HLError.Network(HLError.Underlying.ConnectionLost)
                return world.api.send(request)
            }
        }
        assertEquals(1, repo(api = api).extract(text).rows.size)
        assertEquals(6, cut.get())
    }

    @Test
    fun `a run that does not end is given up, and a cancellation ends the wait at once`() = onMain {
        serveRun(run("RUNNING"))
        val runs = AIRunsRepository(world.api, sleep = { delay(20) })
        val late = thrownBy { runs.wait("run-1", firstDelay = Duration.ZERO, result = LabsOCRExtractResult.serializer(), limit = 100.milliseconds) }
        assertEquals(LabsOCRFailure.timedOut, LabsOCRFailure.of(checkNotNull(late)))

        val waiting = launch { runs.wait("run-1", firstDelay = Duration.ZERO, result = LabsOCRExtractResult.serializer()) }
        delay(100)
        assertTrue(waiting.isActive)
        withTimeout(5.seconds) { waiting.cancelAndJoin() }
        assertTrue(waiting.isCancelled)
    }

    // MARK: - Limits

    @Test
    fun `every limit has its line, in the order of reading`() {
        val all = ""","pageCoverage":{"read":20,"total":31},"truncated":{"pages":[2,3]},"unreadPages":[4],"stoppedBy":"budget","rowsCapped":{"kept":400,"found":512}"""
        assertEquals(
            listOf(
                LabsOCRLimitLine.PageCoverage(read = 20, total = 31), LabsOCRLimitLine.Truncated(listOf(2, 3)), LabsOCRLimitLine.UnreadPages(listOf(4)),
                LabsOCRLimitLine.Stopped(LabsOCRStop.budget), LabsOCRLimitLine.RowsCapped(kept = 400, found = 512),
            ),
            lines(all),
        )
        assertEquals("a server without them read everything", emptyList<LabsOCRLimitLine>(), lines(""))
        assertEquals(
            "a photo has no pages, and what cannot be read costs only itself", listOf(LabsOCRLimitLine.Truncated(emptyList())),
            lines(""","truncated":{"pages":[]},"stoppedBy":"meteor","unreadPages":"x""""),
        )
    }

    private fun lines(extra: String): List<LabsOCRLimitLine> {
        val read = decodeJSON<LabsOCRExtractResult>(result(extra).encodeToByteArray())
        assertEquals(1, read.rows.size)
        return LabsOCRLimitLine.lines(`for` = read)
    }

    // MARK: - Refusals

    @Test
    fun `each refusal is known for what it is`() = onMain {
        for ((status, code, expected) in listOf(
            Triple(413, "labs.ocr.fileTooLarge", LabsOCRFailure.tooLarge),
            Triple(422, "labs.ocr.tooLarge", LabsOCRFailure.tooLarge),
            Triple(422, "labs.ocr.outputLimit", LabsOCRFailure.outputLimit),
            Triple(503, "aiRuns.readerBusy", LabsOCRFailure.readerBusy),
            Triple(415, "labs.ocr.fileType", LabsOCRFailure.fileType),
            Triple(403, "consent.ai.required", LabsOCRFailure.consentRequired),
            Triple(422, "labs.ocr.extractFailed", LabsOCRFailure.failed),
            Triple(429, "labs.ocr.rateLimited", LabsOCRFailure.rateLimited),
        )) {
            server.answer = { Answer.refusal(status, code) }
            server.requests.clear()
            assertEquals(code, expected, LabsOCRFailure.of(checkNotNull(thrownBy { repo().extract(text) })))
            assertEquals("a report is never sent twice by itself", 1, server.asked.size)
        }
    }

    @Test
    fun `a run that fails says the same, and the budget of the day is no rate limit`() = onMain {
        for ((status, code, expected) in listOf(
            Triple(429, "labs.ocr.budgetExceeded", LabsOCRFailure.budgetExceeded),
            Triple(429, "rateLimit.exceeded", LabsOCRFailure.rateLimited),
            Triple(422, "labs.ocr.outputLimit", LabsOCRFailure.outputLimit),
            Triple(503, "aiRuns.readerBusy", LabsOCRFailure.readerBusy),
            Triple(504, "aiRuns.workerUnavailable", LabsOCRFailure.timedOut),
            Triple(500, "aiRuns.failed", LabsOCRFailure.failed),
        )) {
            serveRun(run("FAILED", error = """{"code":"$code","message":"no","status":$status}"""))
            assertEquals(code, expected, LabsOCRFailure.of(checkNotNull(thrownBy { repo().extract(text) })))
        }
    }

    // MARK: - Time in the background

    private class RecordingGrace(private val scope: CoroutineScope, private val expireAfter: Duration? = null) : LabUploadGraceProviding {
        var begun = 0
        var ended = 0

        override suspend fun begin(name: String, onExpiry: () -> Unit): suspend () -> Unit {
            begun += 1
            expireAfter?.let { scope.launch(Dispatchers.Default) { delay(it); onExpiry() } }
            return { ended += 1 }
        }
    }

    @Test
    fun `the upload has its time in the background, which ends once`() = onMain {
        serveRun(run("SUCCEEDED", result = result()))
        val grace = RecordingGrace(this)
        assertEquals(listOf("Ferritin"), repo(grace = grace).extract(jpeg).rows.map { it.analyte })
        assertEquals(1 to 1, grace.begun to grace.ended)
    }

    @Test
    fun `when that time is over the read ends with its own sentence and not with the one of a lost connection`() = onMain {
        server.answer = { Thread.sleep(1500); accepted }
        val grace = RecordingGrace(this, expireAfter = 150.milliseconds)
        val ended = checkNotNull(thrownBy { repo(grace = grace).extract(jpeg) })
        assertEquals(LabUploadInterrupted.BackgroundTimeEnded, ended)
        assertEquals(LabsOCRFailure.backgroundEnded, LabsOCRFailure.of(ended))
        assertEquals("labs.ocr.error.backgroundEnded", LabsOCRFailure.of(ended).messageKey)
        assertEquals(1, grace.ended)
    }

    @Test
    fun `who leaves the page takes the upload along and hears nothing of the background`() = onMain {
        server.answer = { Thread.sleep(1500); accepted }
        val grace = RecordingGrace(this)
        val reading = async { repo(grace = grace).extract(jpeg) }
        withTimeout(10.seconds) { while (server.asked.isEmpty()) delay(5) }
        withTimeout(1.seconds) { reading.cancelAndJoin() }
        assertTrue(reading.isCancelled)
        assertEquals(1, grace.ended)
        assertFalse("ai-runs" in server.asked.joinToString())
    }

    @Test
    fun `what was confirmed is sent under one key`() = onMain {
        server.answer = { Answer.data("""{"inserted":[{}],"skipped":[{"analyte":"M0","reason":"duplicate"}],"outcome":"partial"}""") }
        val body = LabsOCRCommitRequest(
            listOf(LabsOCRCommitRequest.Row("Ferritin", 42.0, null, "ng/ml", null, null, "30 - 400", "2026-11-05T08:00:00Z", "bm_fe")),
        )
        val done = repo().commit(body, IdempotencyKey("key-1"))
        assertEquals(1, done.insertedCount)
        assertEquals(listOf("duplicate"), done.skipped.map { it.reason })
        assertEquals("POST /api/labs/ocr/commit", server.asked.single())
        assertEquals("key-1", server.requests.single().headers["Idempotency-Key"])
        assertNotNull(server.requests.single().body)
    }
}

// Left out: the cases about LabServerScanFlow, LabScanStore and LabScanRow (reading page by page, the rows of the
// review, the chunks of a commit). Those stores wait for the next iOS version. That each sentence exists in every
// language is what the guards of the texts check.
