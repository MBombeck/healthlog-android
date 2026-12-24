package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.LabsOCRConfidence
import dev.healthlog.android.models.labs.LabsOCRExtractResult
import dev.healthlog.android.models.labs.LabsOCRFailure
import dev.healthlog.android.models.labs.LabsOCRRow
import dev.healthlog.android.models.labs.LabsRefusal
import dev.healthlog.android.repositories.DocumentAIConsentLeaseProvider
import dev.healthlog.android.repositories.LabsOCRRepository
import dev.healthlog.android.repositories.LabsRepository
import dev.healthlog.android.screens.labs.BiomarkerExplainer
import dev.healthlog.android.screens.labs.LabPanelName
import dev.healthlog.android.screens.labs.LabPrintedUnit
import dev.healthlog.android.screens.labs.LabResultType
import dev.healthlog.android.services.vision.LabReportParser
import dev.healthlog.android.services.vision.LabSpecimen
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `LabScanMarkerChoiceTests` and `LabScanMarkerUnitsTests`, with the rows the server reads: the phone reads no report here. */
class LabScanMarkerChoiceTests : StoreTest() {
    private fun marker(name: String, unit: String = "mg/dL", panel: String? = null, aliases: List<String> = emptyList(), units: List<BiomarkerUnitFactor>? = null) = BiomarkerDTO(
        id = "bm_$name", name = name, unit = unit, lowerBound = null, upperBound = null, panel = panel,
        hasContext = false, context = null, createdAt = "", updatedAt = "", aliases = aliases, units = units,
    )

    private fun json(marker: BiomarkerDTO): String {
        val aliases = marker.aliases.joinToString(",") { "\"$it\"" }
        val panel = marker.panel?.let { "\"$it\"" } ?: "null"
        val units = marker.units?.joinToString(",", "[", "]") { """{"unit":"${it.unit}","factor":${it.factor}}""" } ?: "null"
        return """{"id":"${marker.id}","name":"${marker.name}","unit":"${marker.unit}","panel":$panel,"hasContext":false,"createdAt":"","updatedAt":"","aliases":[$aliases],"units":$units}"""
    }

    private var commit: () -> Answer = { Answer.data("""{"inserted":[],"skipped":[]}""") }

    private suspend fun scan(vararg markers: BiomarkerDTO, stored: String = ""): LabScanStore {
        server.answer = { request ->
            when (request.url.encodedPath) {
                "/api/biomarkers" -> Answer.data("""{"biomarkers":[${markers.joinToString(",", transform = ::json)}]}""")
                "/api/labs/overview" -> Answer(404, """{"data":null,"error":"x"}""")
                "/api/labs/ocr/commit" -> commit()
                else -> Answer.data("""{"results":[$stored],"meta":{"total":0,"limit":500,"offset":0}}""")
            }
        }
        val labs = LabsStore(LabsRepository(world.api, world.outbox)).apply { load() }
        return LabScanStore(labs, LabsOCRRepository(world.api, consent = DocumentAIConsentLeaseProvider.denied))
    }

    private fun LabScanStore.read(vararg rows: LabsOCRRow) = ingest(LabsOCRExtractResult(rows = rows.toList()))

    // MARK: - The sample

    @Test
    fun `a printed name states its sample, and values of the blood stay unnamed`() {
        val urine = listOf(
            "Urin-pH", "pH (Urin)", "Protein im Spontanurin", "Kreatinin i.U.", "Glucose, urine", "Harnzucker", "Harneiweiß", "Glukose (U)", "尿蛋白", "소변단백",
        )
        assertEquals(emptyList<String>(), urine.filter { LabSpecimen.stated(it) != LabSpecimen.urine })
        assertEquals(LabSpecimen.stool, LabSpecimen.stated("Calprotectin im Stuhl"))
        assertEquals(LabSpecimen.cerebrospinalFluid, LabSpecimen.stated("Eiweiß (CSF)"))
        val blood = listOf(
            "Harnstoff", "Harnsäure", "Purine", "Urinezuur", "Insulin 8 I.U./l", "Insulin 8 I.U. / l", "Taurin", "G-CSF", "GM-CSF", "尿素氮", "尿酸", "요산", "pH", "Leukozyten",
        )
        assertEquals(emptyList<String>(), blood.filter { LabSpecimen.stated(it) != null })
        assertNull("the line names blood itself", LabSpecimen.of(name = "Glukose", line = "Glukose Serum", section = "Urinstatus"))
        assertEquals(LabSpecimen.urine, LabSpecimen.of(name = "Blut (Hb)", section = "Urinstatus"))
        assertNull(LabSpecimen.ofPanel("Blut- und Urinwerte"))
    }

    @Test
    fun `an automatic match never joins two samples`() {
        val blood = marker("Glukose")
        assertEquals("bm_Glukose", LabScanStore.match("Glukose", listOf(blood)).biomarkerId)
        val urine = LabScanStore.match("Glukose Urin", listOf(blood))
        assertNull(urine.biomarkerId)
        assertNull("the name of the catalogue is a value of the blood", urine.canonicalName)
        assertNull(LabScanStore.match("Glukose", listOf(marker("Glucose", panel = "Urinstatus"))).biomarkerId)
        assertEquals("another spelling the person gave counts", "bm_RDW-CV", LabScanStore.match("Red cell distribution width (RDW)", listOf(marker("RDW-CV", aliases = listOf("Red cell distribution width (RDW)")))).biomarkerId)
        assertEquals("LDL-Cholesterin", LabScanStore.match("LDL", emptyList()).canonicalName)
    }

    @Test
    fun `the server's match gives way when it joins two samples`() = onMain {
        val blood = marker("Glukose")
        val scan = scan(blood)
        scan.read(LabsOCRRow(analyte = "Glukose im Urin", value = 15.0, unit = "mg/dl", biomarkerId = blood.id, markerUnit = "mg/dL"))
        val row = scan.rows.single()
        assertFalse(row.isLinked)
        val sent = LabScanStore.commitRow(row, takenAt = "2026-12-23", landing = scan.landing(of = row))
        assertNull(sent.biomarkerId)
        assertEquals(LabSpecimen.urine, LabSpecimen.stated(sent.analyte))
        scan.edit(row.id) { it.linked(to = blood) }
        assertEquals("the marker does not learn the name", false, LabScanStore.commitRow(scan.rows.single(), takenAt = "2026-12-23").rememberAlias)
        scan.read(LabsOCRRow(analyte = "Glukose", value = 95.0, unit = "mg/dl", biomarkerId = blood.id, markerUnit = "mg/dL"))
        assertNull(LabScanStore.commitRow(scan.rows.single(), takenAt = "2026-12-23").rememberAlias)
    }

    @Test
    fun `no marker by hand still says where the value goes by its name`() = onMain {
        val scan = scan(marker("Glukose"))
        scan.read(LabsOCRRow(analyte = "Glukose", value = 95.0, unit = "mg/dl"))
        assertNull("a linked row shows its marker", scan.landing(of = scan.rows.single()))
        scan.edit(scan.rows.single().id) { it.linked(to = null) }
        assertEquals("Glukose", scan.landing(of = scan.rows.single())?.name)
        scan.edit(scan.rows.single().id) { it.copy(analyte = "Glukose Praxis") }
        assertNull(scan.landing(of = scan.rows.single()))
    }

    @Test
    fun `only the marker names a sample, so the row asks for a look`() = onMain {
        val scan = scan(marker("pH", unit = "", panel = "Urinstatus"))
        scan.read(LabsOCRRow(analyte = "pH", value = 7.4, unit = "mmHg"))
        assertTrue(scan.rows.single().isLowConfidence)
        assertEquals("bm_pH", scan.rows.single().biomarkerId)
    }

    // MARK: - Units

    @Test
    fun `a bound in another unit takes its unit along, a word does not`() {
        fun bound(text: String, unit: String) = LabScanRow(analyte = "Glukose", resultType = LabResultType.qualitative, qualitativeText = text, unit = unit)
        val glucose = marker("Glukose")
        val row = bound("< 0,5", "mmol/l").linked(to = glucose)
        assertTrue(row.showsPrintedUnit && row.takesUnit)
        assertEquals("< 0,5 mmol/l", LabScanStore.commitRow(row, takenAt = "2026-12-23").valueText)
        assertEquals("the marker's own unit", "< 0,5", bound("< 0,5", "mg/dl").linked(to = glucose).sentText())
        val word = bound("negativ", "mmol/l").linked(to = glucose)
        assertFalse(word.takesUnit)
        assertEquals("negativ", word.sentText())
        val free = LabScanStore.commitRow(bound("< 0,5", "mmol/l"), takenAt = "2026-12-23")
        assertEquals("< 0,5" to "mmol/l", free.valueText to free.unit)
        assertEquals("< 0,5 mmol/l", LabScanStore.commitRow(bound("< 0,5", "mmol/l"), takenAt = "2026-12-23", landing = glucose).valueText)
    }

    @Test
    fun `the case of a unit counts, except that of the litre`() {
        for ((one, other) in listOf("mg/dl" to "mg/dL", "μg/l" to "µg/L", "mmol / l" to "mmol/L")) assertTrue(one, LabUnit.sameSpelling(one, other))
        for ((one, other) in listOf("MIU/L" to "mIU/L", "G/L" to "g/L")) assertFalse(one, LabUnit.sameSpelling(one, other))
        assertNull(LabPrintedUnit.sent(" mg/dL ", markerUnit = "mg/dL"))
        assertEquals("mg/dl", LabPrintedUnit.sent("mg/dl", markerUnit = "mg/dL"))
    }

    @Test
    fun `a unit the marker takes says what will be stored, another one offers to add it`() {
        val milli = BiomarkerUnitFactor(unit = "mil/mm3", factor = 1000.0)
        fun reading(unit: String? = "mil/mm3", value: Double? = 5.0, text: String? = null, units: List<BiomarkerUnitFactor>? = listOf(milli), id: String? = "bm_rbc") = LabScanRow.server(
            LabsOCRRow(analyte = "Erythrozyten", value = value, valueText = text, unit = unit, biomarkerId = "bm_rbc", markerUnit = "10^3/µL", markerUnits = units), biomarkerId = id,
        ).unitReading
        assertEquals(LabScanUnitReading.Converts(milli, stored = 5000.0), reading())
        assertEquals(LabScanUnitReading.Converts(milli, stored = 5000.0), reading(unit = "MIL/mm3"))
        assertEquals("the stored value waits for a number", LabScanUnitReading.Converts(milli, stored = null), reading(value = null))
        assertEquals(LabScanUnitReading.NotTaken("G/L"), reading(unit = "G/L"))
        assertEquals(LabScanUnitReading.NotTaken("G/L"), reading(unit = "G/L", units = emptyList()))
        for (silent in listOf(reading(unit = "10^3/µL"), reading(unit = null), reading(value = null, text = "positiv"), reading(id = null), reading(units = null))) assertNull(silent)
        assertEquals("5.000 10³/µL", LabScanRow.storedText(5000.0, unit = "10^3/µL", locale = Locale.GERMANY))
    }

    // MARK: - The review

    @Test
    fun `weak, repeated and stored readings are flagged and never dropped`() = onMain {
        val scan = scan(
            marker("Glukose"),
            stored = """{"id":"l1","analyte":"Ferritin","value":42,"unit":"ng/ml","takenAt":"2026-12-20T12:00:00.000Z","createdAt":"","updatedAt":""}""",
        )
        val weak = LabsOCRConfidence(analyte = 1.0, value = 0.4, unit = 1.0, range = 1.0)
        scan.ingest(
            LabsOCRExtractResult(
                reportDate = "2026-12-20",
                rows = listOf(
                    LabsOCRRow(analyte = "Ferritin", value = 42.0, unit = "ng/ml"),
                    LabsOCRRow(analyte = "TSH", value = 1.2, unit = "mU/l", confidence = weak),
                    LabsOCRRow(analyte = "TSH", value = 1.2, unit = "mU/l"),
                    LabsOCRRow(analyte = "INR", value = 1.0, unit = "1"),
                ),
                truncatedPages = listOf(2),
            ),
        )
        assertEquals(LabScanStore.Step.review, scan.step)
        assertEquals(listOf(true, false, true, false), scan.rows.map { it.isDuplicate })
        assertEquals(listOf(false, true, false, true), scan.rows.map { it.isLowConfidence })
        assertEquals("a bare 1 is no person saying no unit", "", scan.rows.last().unit)
        assertFalse(scan.rows.last().isCommittable)
        assertEquals(1, scan.readLimits.size)
        assertEquals(3, scan.includedCount)
    }

    @Test
    fun `the day of the report is noon of that day here, and never ahead`() {
        val berlin = Calendar(ZoneId.of("Europe/Berlin"))
        val now = Instant.parse("2026-12-24T06:00:00Z")
        assertEquals(Instant.parse("2026-12-20T11:00:00Z"), LabScanStore.reportDate("2026-12-20", notAfter = now, calendar = berlin))
        assertEquals(Instant.parse("2026-12-20T11:00:00Z"), LabScanStore.reportDate("2026-12-20T00:00:00Z", notAfter = now, calendar = berlin))
        assertEquals("today's report is not refused for its noon", now, LabScanStore.reportDate("2026-12-24", notAfter = now, calendar = berlin))
        for (none in listOf("2026-12-26", "2026-02-30", "yesterday", "", null)) assertNull("$none", LabScanStore.reportDate(none, notAfter = now, calendar = berlin))
        assertEquals("2026-12-20", LabScanStore.takenAtWire(Instant.parse("2026-12-20T11:00:00Z"), dateOnly = true, calendar = berlin))
    }

    @Test
    fun `what was written leaves the list, what the server left out stays with its reason`() = onMain {
        val scan = scan(marker("Glukose"))
        scan.read(LabsOCRRow(analyte = "Glukose", value = 5.5, unit = "mmol/x"), LabsOCRRow(analyte = "Ferritin", value = 42.0, unit = "ng/ml"), LabsOCRRow(analyte = "TSH", value = 1.0, unit = "mU/l"))
        scan.edit(scan.rows.last().id) { it.copy(isIncluded = false) }
        commit = { Answer.data("""{"inserted":[{}],"skipped":[{"analyte":"Glukose","reason":"unit_mismatch"}]}""") }
        assertFalse(scan.commit())
        assertEquals(listOf("Glukose", "TSH"), scan.rows.map { it.analyte })
        val refused = scan.rows.first()
        assertFalse("saving again does not repeat it", refused.isIncluded)
        assertEquals(LabsRefusal.skippedSentence(reason = "unit_mismatch"), refused.refusal)
        assertNotNull(refused.refusal)
        assertEquals(localized("labs.ocr.savedSkipped.%lld.%lld", 1, 1), scan.saveSummary)
        assertNull("a new marker is a new try", refused.linked(to = null).refusal)
        val sent = Json.parseToJsonElement(server.requests.single { it.url.encodedPath == "/api/labs/ocr/commit" }.body?.utf8().orEmpty()).jsonObject["rows"]!!.jsonArray
        assertEquals(listOf("Glukose", "Ferritin"), sent.map { it.jsonObject["analyte"]!!.jsonPrimitive.content })
    }

    @Test
    fun `saving again after a lost answer uses the same key, another body a new one`() = onMain {
        val scan = scan()
        scan.read(LabsOCRRow(analyte = "Ferritin", value = 42.0, unit = "ng/ml"))
        commit = { Answer(503) }
        assertFalse(scan.commit())
        assertEquals("nothing is lost", 1, scan.rows.size)
        assertEquals(localized("labs.ocr.saveFailed"), scan.saveSummary)
        assertFalse(scan.commit())
        scan.edit(scan.rows.single().id) { it.copy(value = "43") }
        commit = { Answer.data("""{"inserted":[{}],"skipped":[]}""") }
        assertTrue(scan.commit())
        val keys = server.requests.filter { it.url.encodedPath == "/api/labs/ocr/commit" }.map { it.headers["Idempotency-Key"] }.distinct()
        assertEquals(2, keys.size)
        assertEquals(emptyList<LabScanRow>(), scan.rows)
    }

    @Test
    fun `a read without rows says so, and the scan can begin anew`() = onMain {
        val scan = scan()
        scan.beginServerRead()
        assertEquals(LabScanStore.Step.processing, scan.step)
        scan.read()
        assertEquals(LabScanStore.Failure.NoRows, scan.failure)
        assertEquals(LabScanStore.Step.chooser, scan.step)
        scan.report(LabScanStore.Failure.Server(LabsOCRFailure.tooLarge))
        assertEquals(localized("labs.ocr.error.tooLarge"), scan.failure?.message)
        scan.retake()
        assertNull(scan.failure)
    }

    @Test
    fun `a marker is found by name, other spelling and panel, and new units reach the rows`() = onMain {
        val milli = BiomarkerUnitFactor(unit = "mil/mm3", factor = 1000.0)
        val scan = scan(marker("Leukozyten", unit = "10^3/µL", panel = "bloodCount", aliases = listOf("WBC"), units = listOf(milli)), marker("Hämoglobin"))
        assertEquals(listOf("Leukozyten"), scan.markers(matching = "wbc").map { it.name })
        assertEquals("without accents", listOf("Hämoglobin"), scan.markers(matching = "hamo").map { it.name })
        assertEquals(listOf("Leukozyten"), scan.markers(matching = checkNotNull(LabPanelName.display("bloodCount"))).map { it.name })
        assertEquals(2, scan.markers(matching = " ").size)
        scan.read(LabsOCRRow(analyte = "Leukozyten", value = 5.0, unit = "mil/mm3", biomarkerId = "bm_Leukozyten", markerUnit = "10^3/µL", markerUnits = emptyList()))
        assertEquals(LabScanUnitReading.NotTaken("mil/mm3"), scan.rows.single().unitReading)
        scan.refreshMarkerUnits()
        assertEquals(LabScanUnitReading.Converts(milli, stored = 5000.0), scan.rows.single().unitReading)
    }

    @Test
    fun `the catalogue knows a value by any of its spellings`() {
        assertEquals(31, BiomarkerExplainer.knownSlugs.size)
        for ((name, slug) in listOf("GGT" to "ggt", "gamma-gt" to "ggt", "Vitamin D" to "vitamin-d", "Lp(a)" to "lp-a")) assertEquals(slug, BiomarkerExplainer.slug(forName = name))
        assertNull(BiomarkerExplainer.slug(forName = "Ceruloplasmin"))
        assertEquals("the person's own note goes first", "mine", BiomarkerExplainer.text(context = "mine", name = "GGT"))
        assertNotEquals("biomarker.explainer.ggt", BiomarkerExplainer.text(context = " ", name = "GGT"))
        assertEquals("a stored panel is not rewritten by opening the form", "coagulation", LabPanelName.toSave(typed = checkNotNull(LabPanelName.display("coagulation")), stored = "coagulation"))
    }

    @Test
    fun `a bound is a bound in either spelling`() {
        assertEquals(1, LabReportParser.comparatorResult(listOf("<0,5"), at = 0)?.nextIndex)
        assertEquals(2, LabReportParser.comparatorResult(listOf("≥", "1.000,5"), at = 0)?.nextIndex)
        assertNull(LabReportParser.comparatorResult(listOf("<"), at = 0))
        assertNull(LabReportParser.comparatorResult(listOf("0,5"), at = 0))
        assertEquals(1000.5, LabReportParser.number("1.000,5")!!, 0.0)
        assertEquals(1234567.0, LabReportParser.number("1.234.567")!!, 0.0)
        assertEquals(-0.5, LabReportParser.number("(-0.5)")!!, 0.0)
        assertNull(LabReportParser.number("1..2"))
    }
}
