package dev.healthlog.android.stores

import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.LabsOCRCommitRequest
import dev.healthlog.android.models.labs.LabsOCRRow
import dev.healthlog.android.screens.labs.BiomarkerExplainer
import dev.healthlog.android.screens.labs.LabResultType
import dev.healthlog.android.services.vision.LabReportParser
import dev.healthlog.android.services.vision.LabSpecimen
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.DateOnlyInput
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant
import java.util.Locale
import java.util.UUID

/** What a printed name belongs to: a marker of the person, or the name of the catalogue it is another spelling of. */
data class LabScanMatch(val biomarkerId: String?, val canonicalName: String?)

/**
 * A printed name against the markers of the person. First one of that name or
 * spelling, then the one of the same value of the catalogue; without a marker the
 * name of the catalogue, so that repeated scans meet under one name. Neither
 * joins two samples ([mixesSpecimens]): markers of the same sample come first, and
 * only then the one of the printed name whose panel says another, which the
 * review flags.
 */
internal fun LabScanStore.Companion.match(analyte: String, `in`: List<BiomarkerDTO>): LabScanMatch {
    val printed = PrintedAnalyte(analyte)
    if (normalize(analyte).isEmpty()) return LabScanMatch(null, null)
    val sameSample = `in`.filter { it.specimen == printed.specimen }
    sameSample.firstOrNull(printed::isName)?.let { return LabScanMatch(it.id, null) }
    val slug = BiomarkerExplainer.slug(forName = analyte)
    if (slug != null) sameSample.firstOrNull { BiomarkerExplainer.slug(forName = it.name) == slug }?.let { return LabScanMatch(it.id, null) }
    `in`.firstOrNull { printed.isName(it) && !mixesSpecimens(printed, it) }?.let { return LabScanMatch(it.id, null) }
    // The names of the catalogue are values of the blood.
    return LabScanMatch(null, if (printed.specimen == null && slug != null) BiomarkerExplainer.canonicalDisplayName(forSlug = slug) else null)
}

/** The marker the server files a row without a link under, by its name alone. Null where it makes a new one. */
internal fun LabScanStore.Companion.landing(ofName: String, `in`: List<BiomarkerDTO>): BiomarkerDTO? {
    val printed = PrintedAnalyte(ofName)
    if (normalize(ofName).isEmpty()) return null
    `in`.firstOrNull(printed::isName)?.let { return it }
    val slug = BiomarkerExplainer.slug(forName = ofName)
    if (printed.specimen != null || slug == null) return null
    return `in`.firstOrNull { BiomarkerExplainer.slug(forName = it.name) == slug }
}

internal fun LabScanStore.landing(of: LabScanRow): BiomarkerDTO? = if (of.isLinked) null else LabScanStore.landing(ofName = of.analyte, `in` = labs.biomarkers)

/** Flags a row whose sample needs a look: saving would put it under a marker of another sample. */
internal fun LabScanStore.flaggedAcrossSamples(row: LabScanRow, printed: PrintedAnalyte): LabScanRow {
    val target = row.biomarkerId?.let(::marker) ?: landing(of = row)
    return if (target != null && target.specimen != row.specimen) row.copy(isLowConfidence = true) else row
}

/** A name as it was printed, with the sample it states. */
internal class PrintedAnalyte(val name: String) {
    val specimen: LabSpecimen? = LabSpecimen.of(name = name)

    /** The name of the marker or one of its other spellings, as printed or with the sample behind it ("Glukose (Urin)"). */
    fun isName(of: BiomarkerDTO): Boolean {
        val needles = listOfNotNull(name, specimen?.naming(name)).map(LabScanStore::normalize).toSet()
        return (listOf(of.name) + of.aliases).any { LabScanStore.normalize(it) in needles }
    }
}

/**
 * Whether linking would put a value of one sample under a marker of another. A
 * marker whose sample only its panel names ("pH" under "Urinstatus") still takes a
 * line printed exactly like it, flagged for a look: the server would file it there
 * by its name anyway.
 */
internal fun mixesSpecimens(printed: PrintedAnalyte, marker: BiomarkerDTO): Boolean =
    printed.specimen != marker.specimen && (printed.specimen != null || !printed.isName(marker))

/**
 * The day the server found on the report, when it is a real one that does not lie
 * ahead. A stated day becomes the noon of that day here, so the choice of the day
 * shows it and sends it as the report names it in every zone.
 */
internal fun LabScanStore.Companion.reportDate(raw: String?, notAfter: Instant, calendar: Calendar = Calendar.current): Instant? {
    if (raw.isNullOrEmpty()) return null
    val instant = iso8601WithFractional(raw)
    val date = when {
        instant != null -> if (CalendarDate.isAnchor(instant)) CalendarDate.localDay(ofStored = instant, calendar = calendar) else instant
        else -> CalendarDate.localDay(raw.take(10), calendar = calendar) ?: return null
    }
    return if (calendar.startOfDay(date) <= notAfter) minOf(date, notAfter) else null
}

/** The day as it goes out: the day alone where the server takes that, else the moment. */
internal fun LabScanStore.Companion.takenAtWire(takenAt: Instant, dateOnly: Boolean = DateOnlyInput.isOpen(), calendar: Calendar = Calendar.current): String =
    if (dateOnly) CalendarDate.key(forPicked = takenAt, calendar = calendar) else iso8601(takenAt)

/** One request of a save. */
internal class LabScanChunk(val ids: List<UUID>, val body: LabsOCRCommitRequest)

internal fun LabScanStore.Companion.commitChunks(
    batch: List<LabScanRow>,
    takenAt: String,
    landing: (LabScanRow) -> BiomarkerDTO? = { null },
): List<LabScanChunk> = batch.chunked(LabsOCRCommitRequest.maxRows).map { slice ->
    LabScanChunk(slice.map { it.id }, LabsOCRCommitRequest(slice.map { commitRow(`for` = it, takenAt = takenAt, landing = landing(it)) }))
}

/**
 * One confirmed row. A number carries its unit: the one typed, the unity only when
 * the person switched "no unit" on, else that of the marker. A linked row names
 * its marker and carries the range of the report: the server keeps it on the
 * reading and grades by it first.
 */
internal fun LabScanStore.Companion.commitRow(`for`: LabScanRow, takenAt: String, landing: BiomarkerDTO? = null): LabsOCRCommitRequest.Row {
    val row = `for`
    val typedUnit = LabUnit.wire(typed = row.unit, noUnit = row.noUnit)
    val isNumber = row.resultType == LabResultType.numeric
    return LabsOCRCommitRequest.Row(
        analyte = row.analyte.trimmingWhitespaces(),
        value = if (isNumber) LocaleDecimalParser.parse(row.value) else null,
        valueText = if (isNumber) null else row.sentText(landing = landing),
        unit = when {
            isNumber -> typedUnit ?: row.markerUnit.takeIf { row.isLinked }
            // The unit a new marker starts with.
            row.isBound && !row.isLinked && landing == null -> typedUnit
            else -> null
        },
        referenceLow = if (isNumber) LocaleDecimalParser.parse(row.referenceLow) else null,
        referenceHigh = if (isNumber) LocaleDecimalParser.parse(row.referenceHigh) else null,
        referenceText = row.referenceText,
        takenAt = takenAt,
        biomarkerId = row.biomarkerId,
        rememberAlias = if (row.isLinked && row.joinsSamples) false else null,
    )
}

/** What became of a save, as a line. */
internal fun LabScanStore.Companion.serverCommitSummary(written: Int, skipped: Int, allSent: Boolean, batchCount: Int): String = when {
    !allSent && written == 0 && skipped == 0 -> localized("labs.ocr.saveFailed")
    !allSent -> localized("labs.scan.savedPartial.%lld.%lld", written, batchCount)
    skipped > 0 -> localized("labs.ocr.savedSkipped.%lld.%lld", written, skipped)
    else -> localized("labs.scan.saved.%lld", written)
}

/** One row the server proposed. A bare "1" is no person saying "no unit": the field stays empty and the row is flagged. Weak parts and repeats are flagged, never dropped. */
internal fun LabScanRow.Companion.server(proposed: LabsOCRRow, biomarkerId: String?, specimen: LabSpecimen? = null): LabScanRow {
    val sample = specimen ?: LabSpecimen.stated(proposed.analyte)
    val readUnity = LabUnit.isUnity(proposed.unit)
    val unitDiffers = biomarkerId != null && proposed.markerUnit != null && proposed.unit != null && !proposed.unit.equals(proposed.markerUnit, ignoreCase = true)
    return LabScanRow(
        analyte = sample?.naming(proposed.analyte) ?: proposed.analyte,
        resultType = if (proposed.value == null && proposed.valueText != null) LabResultType.qualitative else LabResultType.numeric,
        value = proposed.value?.let { editableNumber(it) }.orEmpty(),
        qualitativeText = proposed.valueText.orEmpty(),
        unit = if (readUnity) "" else proposed.unit.orEmpty(),
        referenceLow = proposed.referenceLow?.let { editableNumber(it) }.orEmpty(),
        referenceHigh = proposed.referenceHigh?.let { editableNumber(it) }.orEmpty(),
        referenceText = proposed.referenceText,
        markerUnit = proposed.markerUnit,
        markerUnits = proposed.markerUnits,
        requiresUnit = true,
        biomarkerId = biomarkerId,
        isLowConfidence = readUnity || unitDiffers || proposed.confidence?.isWeak == true,
        isDuplicate = proposed.duplicateOf != null,
        specimen = sample,
        rawLine = proposed.referenceText?.let { localized("labs.ocr.review.printedRange.%@", it) }.orEmpty(),
    )
}

/** The result is a bound ("< 0,5"): a number in all but its shape. */
val LabScanRow.isBound: Boolean
    get() {
        if (resultType != LabResultType.qualitative) return false
        val tokens = qualitativeText.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return tokens.isNotEmpty() && LabReportParser.comparatorResult(tokens, at = 0)?.nextIndex == tokens.size
    }

/** A number and a bound have a unit, a word ("negativ") has none. */
val LabScanRow.takesUnit: Boolean get() = resultType == LabResultType.numeric || isBound

/**
 * A result in words as it is saved. The server keeps no unit beside a text, so a
 * bound printed in another unit than that of its marker carries it along:
 * "< 0,5 mmol/l", never a bare "< 0,5" under a marker in mg/dL.
 */
fun LabScanRow.sentText(landing: BiomarkerDTO? = null): String {
    val text = qualitativeText.trimmingWhitespaces()
    if (!isBound || (!isLinked && landing == null) || noUnit) return text
    val printed = unit.trimmingWhitespaces()
    val markerUnit = if (isLinked) markerUnit else landing?.unit
    return if (printed.isEmpty() || LabUnit.sameSpelling(printed, markerUnit.orEmpty())) text else "$text $printed"
}

/** The sample a marker is kept for: what its name states, else its panel ("Urinstatus"). Null is blood. */
val BiomarkerDTO.specimen: LabSpecimen? get() = LabSpecimen.stated(name) ?: LabSpecimen.ofPanel(panel.orEmpty())

// omitted: body, linkedUnit: saving a report the phone read, row by row
// omitted: isFromHeading, section, line: the headings of a report the phone read
