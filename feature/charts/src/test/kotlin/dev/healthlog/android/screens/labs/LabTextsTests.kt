package dev.healthlog.android.screens.labs

import dev.healthlog.android.models.InsightsLabsChangesDTO
import dev.healthlog.android.models.labs.BiomarkerMergeResult
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabsOCRExtractResult
import dev.healthlog.android.models.labs.LabsOCRFailure
import dev.healthlog.android.models.labs.LabsOCRRow
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.stores.LabScanStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.runBlocking
import okio.ByteString
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words and the small rules of the laboratory pages, with the texts of the app. */
class LabTextsTests : ScreensTest() {
    // MARK: - Names and explanations

    @Test
    fun `every marker of the catalogue has its explanation`() {
        for (slug in BiomarkerExplainer.knownSlugs) {
            val key = "biomarker.explainer.$slug"
            assertTrue(slug, localized(key).let { it.isNotEmpty() && it != key })
        }
        assertNotNull(BiomarkerExplainer.text(context = null, name = "GGT"))
        assertEquals("the person's own words come first", "My own note", BiomarkerExplainer.text(context = "My own note", name = "GGT"))
        assertNull(BiomarkerExplainer.text(context = "   ", name = "Some Custom Analyte"))
    }

    @Test
    fun `every marker and every group to choose has a name`() {
        for (seed in BiomarkerSeedCatalog.all) {
            assertNotEquals(seed.slug, seed.displayName)
            assertFalse(seed.slug, '\u00A0' in seed.markerName)
        }
        for (panel in BiomarkerSeedPanel.entries) assertEquals(panel.displayName, LabPanelName.display(panel.rawValue))
    }

    // MARK: - Limits and changes

    @Test
    fun `a small bound is neither cut nor zero`() {
        Locale.setDefault(Locale.US)
        for ((bound, text) in listOf(0.014 to "0.014", 0.005 to "0.005", 0.004 to "0.004", 0.27 to "0.27", 4.5 to "4.5", 140.0 to "140")) {
            assertTrue(text, text in LabResultDetailScreen.rangeText(low = null, high = bound, unit = "ng/mL")!!)
        }
        assertNull(LabResultDetailScreen.rangeText(null, null, "ng/mL"))
    }

    @Test
    fun `the change of a small value keeps its digits`() {
        Locale.setDefault(Locale.US)
        val change = InsightsLabsChangesDTO.Change(analyte = "TSH", unit = "mIU/L", latest = 0.009, previous = 0.004, delta = 0.009 - 0.004, direction = "up", status = "below")
        assertEquals("0.009 mIU/L", LabsChangesCard.valueLabel(change))
        val line = LabsChangesCard.deltaLine(change)
        assertTrue(line, line.startsWith("↑ +0.005, ") && line.endsWith(" 0.004"))
        assertEquals("42", LabsChangesCard.format(42.0))
    }

    @Test
    fun `the two reports are named by their days, not as they came`() {
        Locale.setDefault(Locale.US)
        val line = LabsChangesCard.sinceLine(InsightsLabsChangesDTO(present = true, latestDate = "2026-11-18", previousDate = "2026-10-28"))!!
        assertTrue(line, "Nov 18, 2026" in line && "Oct 28, 2026" in line)
        assertNull(LabsChangesCard.sinceLine(InsightsLabsChangesDTO(present = true, latestDate = "2026-11-18")))
    }

    // MARK: - Days

    @Test
    fun `noon and midnight UTC are a day without a time and stay that day everywhere`() {
        for (raw in listOf("2026-03-04T12:00:00.000Z", "2026-03-04T00:00:00Z")) {
            assertTrue(raw, LabsDateFormat.isDateOnly(raw))
            for (zone in listOf("America/Los_Angeles", "Pacific/Honolulu", "Europe/Berlin", "Pacific/Kiritimati", "UTC")) {
                val there = ZoneId.of(zone)
                assertEquals(zone, "2026-03-04", LabsDateFormat.readingDate(raw, Calendar(there))!!.atZone(there).toLocalDate().toString())
            }
        }
        for (raw in listOf("2026-03-04T12:00:00.001Z", "2026-03-04T11:59:59Z", "2026-03-04T07:30:00.000Z", "2026-03-04T12:00:00+01:00")) assertFalse(raw, LabsDateFormat.isDateOnly(raw))
    }

    @Test
    fun `a day shows no time, a moment does, and what cannot be read stays as it came`() {
        val day = "2026-03-04T12:00:00.000Z"
        assertEquals(LabsDateFormat.labDate(day), LabsDateFormat.labDateTime(day))
        val moment = "2026-03-04T07:31:00.000Z"
        assertNotEquals(LabsDateFormat.labDate(moment), LabsDateFormat.labDateTime(moment))
        assertEquals("not a date", LabsDateFormat.labDateTime("not a date"))
        assertNull(LabsDateFormat.readingDate("not a date"))
    }

    // MARK: - Forms

    @Test
    fun `the next value of a report keeps its time and its kind and nothing else`() {
        val taken = Instant.parse("2026-02-02T02:40:00Z")
        val filled = LabEntryDraft(
            takenAt = taken, resultType = LabResultType.qualitative, selectedBiomarkerID = "bm", analyte = "LDL", unit = "mg/dL", noUnit = true, printedUnit = "g/l", valueText = "116",
            qualitativeText = "negativ", referenceLowText = "0", referenceHighText = "116", panel = "Lipide", note = "nüchtern",
        )
        assertEquals(LabEntryDraft(takenAt = taken, resultType = LabResultType.qualitative), filled.resetForNextValue())
    }

    @Test
    fun `a note typed while the stored one could not be read is sent, an empty field is not`() {
        assertEquals(RecordPatchField.Set("fasting"), EditLabResultSheet.noteToSend(" fasting ", isRead = false))
        assertEquals(RecordPatchField.Unchanged, EditLabResultSheet.noteToSend("", isRead = false))
        assertEquals(RecordPatchField.Set("fasting"), EditLabResultSheet.noteToSend("fasting", isRead = true))
        assertEquals(RecordPatchField.Clear, EditLabResultSheet.noteToSend("", isRead = true))
    }

    @Test
    fun `an untouched value is not sent, a changed one as typed`() {
        assertNull(EditLabResultSheet.valueToSend("5,17", "5,17", Locale.GERMANY))
        assertEquals(5.2, EditLabResultSheet.valueToSend("5,2", "5,17", Locale.GERMANY)!!, 0.0)
        assertNull(EditLabResultSheet.valueToSend("abc", "5,17", Locale.GERMANY))
    }

    @Test
    fun `the groups narrow while typing, those that begin with it first`() {
        val panels = listOf("Sportmedizin", "Meine Praxis", "Schilddrüse", "Praxis Sport")
        assertEquals(panels, LabPanelSuggestions.matches("", panels))
        assertEquals(listOf("Sportmedizin", "Praxis Sport"), LabPanelSuggestions.matches("sport", panels))
        assertTrue(LabPanelSuggestions.matches("xyz", panels).isEmpty())
        assertEquals(listOf("A", "B"), LabPanelSuggestions.matches("", listOf("A", "a", "B")))
        assertEquals(LabPanelSuggestions.limit, LabPanelSuggestions.matches("", (1..20).map { "P$it" }).size)
        assertTrue(LabPanelSuggestions.same(" meine praxis", "Meine Praxis"))
    }

    // MARK: - Merge and info

    private fun merged(json: String): BiomarkerMergeResult = hlJson.decodeFromString("""{"sources":[],"movedReadings":3,"convertedReadings":0,$json}""")

    @Test
    fun `a merge names the group it took over, before and after in its own words`() {
        assertEquals(2, BiomarkerMergeCopy.summaryLines(merged(""""dryRun":true,"adoptedPanel":"Meine Praxis"""")).size)
        assertEquals(1, BiomarkerMergeCopy.doneLines(merged(""""dryRun":false,"adoptedPanel":" """")).size)
        assertNull(BiomarkerMergeCopy.adoptedPanelLine(merged(""""dryRun":false""")))
        val before = merged(""""dryRun":true,"adoptedPanel":"coagulation"""")
        val after = merged(""""dryRun":false,"adoptedPanel":"coagulation","mergeId":"m1"""")
        assertEquals(2, BiomarkerMergeCopy.doneLines(after).size)
        assertNotEquals(BiomarkerMergeCopy.adoptedPanelLine(before), BiomarkerMergeCopy.adoptedPanelLine(after))
    }

    @Test
    fun `the info names further units only where the server has some`() {
        val marker = labMarker("bm", "Leukocytes", "10^3/µL")
        fun titles(units: List<BiomarkerUnitFactor>?) = BiomarkerDetailScreen.info(marker.copy(units = units), "Leukocytes").sections.map { it.title }
        assertFalse(localized("labs.units.title") in titles(null))
        assertFalse(localized("labs.units.title") in titles(emptyList()))
        assertTrue(localized("labs.units.title") in titles(listOf(BiomarkerUnitFactor(unit = "/nL", factor = 1.0))))
    }

    // MARK: - Scan

    private val ok = LabsOCRExtractResult(rows = listOf(LabsOCRRow(analyte = "A", value = 1.0, unit = "g/l")))

    @Test
    fun `pages read one by one keep their numbers, and one that was not read is named`() = runBlocking<Unit> {
        val cut = LabsOCRExtractResult(rows = listOf(LabsOCRRow(analyte = "B", value = 2.0, unit = "g/l")), truncatedPages = emptyList())
        val merged = LabServerScanFlow.readOneByOne(listOf(1, 2, 3)) {
            when (it) {
                1 -> ok
                2 -> cut
                else -> throw HLError.Server(status = 503, code = "aiRuns.readerBusy", message = "busy")
            }
        }
        assertEquals(listOf("A", "B"), merged.rows.map { it.analyte })
        assertEquals(listOf(2), merged.truncatedPages)
        assertEquals(listOf(3), merged.unreadPages)
    }

    @Test
    fun `a spent budget ends the read, and a first refusal without any row is the answer`() = runBlocking<Unit> {
        val merged = LabServerScanFlow.readOneByOne(listOf(1, 2, 3)) { if (it == 1) ok else throw HLError.Server(status = 429, code = "labs.ocr.budgetExceeded", message = "budget") }
        assertEquals(listOf(2, 3), merged.unreadPages)
        val refused = runCatching { LabServerScanFlow.readOneByOne(listOf(1, 2)) { throw HLError.Server(status = 422, code = "labs.ocr.tooLarge", message = "big") } }
        assertEquals(LabsOCRFailure.tooLarge, LabsOCRFailure.of(refused.exceptionOrNull() as Exception))
    }

    @Test
    fun `pages together keep four hundred rows and say how many there were`() {
        val part = LabsOCRExtractResult(rows = List(250) { LabsOCRRow(analyte = "M$it", value = 1.0, unit = "g/l") })
        val merged = LabServerScanFlow.merge(listOf(1 to part, 2 to part), unread = emptyList())
        assertEquals(400, merged.rows.size)
        assertEquals(LabsOCRExtractResult.RowsCapped(kept = 400, found = 500), merged.rowsCapped)
    }

    @Test
    fun `every refusal has a sentence, and none speaks of another phone`() {
        for (language in listOf("de", "en", "es", "ko", "nl", "ru")) {
            Locale.setDefault(Locale.forLanguageTag(language))
            for (failure in LabsOCRFailure.entries) {
                val message = LabScanStore.Failure.Server(failure).message
                assertTrue(message, message.isNotEmpty() && message != failure.messageKey && "iPhone" !in message)
            }
        }
    }

    /** A reader finds every object where the table says it is. */
    @Test
    fun `the report goes out as one PDF whose table is right`() {
        val pages = listOf(LabScanPage(ByteString.of(1, 2, 3), 600, 800), LabScanPage(ByteString.of(4, 5), 800, 600))
        val pdf = LabScanPDF.of(pages).toByteArray()
        val text = String(pdf, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1."))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        assertTrue("/Count 2" in text && "/MediaBox [0 0 600 800]" in text && "/MediaBox [0 0 800 600]" in text)
        val table = text.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(text.startsWith("xref\n", table))
        val rows = text.substring(table).lines().drop(3).takeWhile { it.trimEnd().endsWith(" n") }
        assertEquals(2 + 3 * pages.size, rows.size)
        rows.forEachIndexed { index, row -> assertTrue(row, text.startsWith("${index + 1} 0 obj", row.take(10).toInt())) }
        val picture = text.indexOf("stream\n", text.indexOf("/DCTDecode")) + "stream\n".length
        assertArrayEquals(byteArrayOf(1, 2, 3), pdf.copyOfRange(picture, picture + 3))
    }
}
