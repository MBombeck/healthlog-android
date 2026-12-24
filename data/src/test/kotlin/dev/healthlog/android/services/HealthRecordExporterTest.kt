package dev.healthlog.android.services

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.HealthRecordExportRequest
import dev.healthlog.android.models.ReportFormat
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The package and the FHIR file for a doctor. How the bundle comes together says `ServerFHIREverythingServiceTests`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HealthRecordExporterTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val exporter by lazy { HealthRecordExporter(World(server).api, directory = folder.root) }
    private val request = HealthRecordExportRequest(format = ReportFormat.`package`, selection = ReportSelection(leaves = listOf("WEIGHT")))

    @Before
    fun holdTheClock() = HLClock.hold(Instant.parse("2026-12-24T22:30:05Z"), ZoneId.of("Europe/Berlin"))

    @After
    fun releaseTheClock() = HLClock.release()

    private fun bundle(entry: String = "") = Answer(200, """{"resourceType":"Bundle","type":"searchset"$entry}""")

    @Test
    fun `an empty bundle is no file, and says whether a choice was saved`() = runBlocking {
        for ((answer, saved) in listOf(
            Answer.data("""{"profile":null}""") to false,
            Answer.data("""{"profile":{"v":1,"leaves":["WEIGHT"],"format":"pdf","rangeDays":90,"includeCharts":true}}""") to true,
            Answer(500) to true,
        )) {
            server.answer = { if (it.url.encodedPath.startsWith("/api/fhir")) bundle() else answer }
            assertEquals(HealthRecordExporter.FHIRAssemblyOutcome.Empty(hasSavedSelection = saved), exporter.assembleFHIR(isBackendReachable = true))
        }
    }

    @Test
    fun `without the server there is none, with it there is one`() = runBlocking {
        assertEquals(HealthRecordExporter.FHIRAssemblyOutcome.Unavailable, exporter.assembleFHIR(isBackendReachable = false))
        assertEquals(emptyList<String>(), server.asked)
        server.answer = { Answer(429, """{"resourceType":"OperationOutcome"}""") }
        assertEquals(HealthRecordExporter.FHIRAssemblyOutcome.Unavailable, exporter.assembleFHIR(isBackendReachable = true))
        server.answer = { bundle(""","entry":[{"resource":{"resourceType":"Patient"}}]""") }
        val assembled = exporter.assembleFHIR(isBackendReachable = true) as HealthRecordExporter.FHIRAssemblyOutcome.Assembled
        assertTrue(assembled.json.decodeToString().contains("Patient"))
    }

    @Test
    fun `the FHIR file is named by the clock of the account`() = runBlocking {
        val file = exporter.persistFHIR("{}".encodeToByteArray(), generatedAt = HLClock.now())
        assertEquals("healthlog-fhir-20261224-233005.fhir.json", file.name)
        assertEquals("{}", file.readText())
        assertEquals("nothing half written stays", listOf(file.name), folder.root.list().orEmpty().toList())
    }

    @Test
    fun `the package gets the name of the server`() = runBlocking {
        server.answer = {
            Answer(200, "PK", mapOf("Content-Type" to "application/zip", "Content-Disposition" to "attachment; filename=\"record.zip\""))
        }
        val file = exporter.downloadHealthRecordPackage(request)
        assertEquals(File(folder.root, "record.zip"), file)
        assertEquals("PK", file.readText())
        server.answer = { Answer(200, "PK", mapOf("Content-Type" to "application/zip")) }
        assertEquals("healthlog-health-record-2026-12-24.zip", exporter.downloadHealthRecordPackage(request).name)
    }

    @Test
    fun `a page of a proxy is no package`() {
        server.answer = { Answer(200, "<html>", mapOf("Content-Type" to "text/html")) }
        assertThrows(HLError.Server::class.java) { runBlocking { exporter.downloadHealthRecordPackage(request) } }
        assertEquals(emptyList<String>(), folder.root.list().orEmpty().toList())
    }

    @Test
    fun `a name cannot leave its folder`() {
        for ((header, name) in listOf(
            "attachment; filename=\"a.zip\"" to "a.zip",
            "attachment; filename=\"a.zip\"; filename*=UTF-8''%C3%A4%20b.zip" to "\u00e4 b.zip",
            "attachment; filename=\"../../databases/x\"" to "x",
            "attachment; filename*=UTF-8''..%2F..%2Fy.zip" to "y.zip",
            "attachment; filename=\"..\"" to null,
            "attachment" to null,
        )) {
            assertEquals(header, name, HealthRecordExporter.parseContentDispositionFilename(header))
        }
    }
}
