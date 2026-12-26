package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.entryText
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.LabsOCRCommitRequest
import dev.healthlog.android.models.labs.LabsOCRCommitResult
import dev.healthlog.android.models.labs.LabsOCRExtractResult
import dev.healthlog.android.models.labs.LabsOCRFailure
import dev.healthlog.android.models.labs.LabsOCRLimitLine
import dev.healthlog.android.models.labs.LabsRefusal
import dev.healthlog.android.repositories.LabsOCRRepository
import dev.healthlog.android.screens.labs.BiomarkerExplainer
import dev.healthlog.android.screens.labs.LabResultType
import dev.healthlog.android.screens.labs.matching
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.vision.LabSpecimen
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * One reading in the review of a scan. Every field is a text and no number: the
 * person corrects what was misread, and a half typed "7," has to survive a
 * keystroke. It is read as a number once, on saving.
 */
data class LabScanRow(
    val id: UUID = UUID.randomUUID(),
    /** On at first; the person switches off what they do not want. */
    val isIncluded: Boolean = true,
    val analyte: String,
    val resultType: LabResultType,
    val value: String = "",
    /** A result in words ("negativ"). */
    val qualitativeText: String = "",
    val unit: String = "",
    /** The person switched on "no unit". Never set by the scan: only a person says that a value has none. */
    val noUnit: Boolean = false,
    val referenceLow: String = "",
    val referenceHigh: String = "",
    /** The range as it was printed, sent back on saving, so one in words is not lost. */
    val referenceText: String? = null,
    /** The unit of the linked marker. */
    val markerUnit: String? = null,
    /** The report prints another unit than the marker's, on a row that has no other place to say so. */
    val showsPrintedUnit: Boolean = false,
    /** The further units of the marker with their factors. Null when the server sent none, see [unitReading]. */
    val markerUnits: List<BiomarkerUnitFactor>? = null,
    /** Saving through the server needs a unit on every number. */
    val requiresUnit: Boolean = false,
    /** The marker of the person it was found for. The server then knows unit and range. */
    val biomarkerId: String? = null,
    /** Read weakly: worth a second look. */
    val isLowConfidence: Boolean = false,
    /** The same value stands twice in the scan, or is there already on that day. */
    val isDuplicate: Boolean = false,
    /** The sample the paper states for this reading. Null is blood. */
    val specimen: LabSpecimen? = null,
    /** Linked to a marker of another sample, so its name must not become another spelling of that marker. */
    val joinsSamples: Boolean = false,
    /** Why the last save refused this row, as the sentence under it. */
    val refusal: String? = null,
    /** What was printed, to compare with the paper. */
    val rawLine: String = "",
) {
    val isLinked: Boolean get() = biomarkerId != null

    /** To a marker, or back to the name on the report. What was read stays; the marker brings its unit. */
    fun linked(to: BiomarkerDTO?): LabScanRow {
        val printed = unit.trimmingWhitespaces()
        return copy(
            biomarkerId = to?.id,
            markerUnit = to?.unit,
            markerUnits = if (requiresUnit) to?.units else null,
            joinsSamples = to != null && to.specimen != specimen,
            refusal = null,
            showsPrintedUnit = !requiresUnit && printed.isNotEmpty() && to != null && !LabUnit.sameSpelling(printed, to.unit),
        )
    }

    /** It has a name, or a marker, and a result of its kind. */
    val isCommittable: Boolean
        get() {
            val hasName = isLinked || analyte.trimmingWhitespaces().isNotEmpty()
            return hasName && when (resultType) {
                LabResultType.numeric -> {
                    val hasUnit = !requiresUnit || LabUnit.wire(typed = unit, noUnit = noUnit) != null || markerUnit != null
                    hasUnit && LocaleDecimalParser.parse(value) != null
                }
                LabResultType.qualitative -> qualitativeText.trimmingWhitespaces().isNotEmpty()
            }
        }

    companion object {
        /** "7,4" on a German phone and "7.4" on an English one, with every digit that was read: the field is what gets saved. */
        fun editableNumber(value: Double, locale: Locale = Locale.getDefault()): String = RecordedNumber.entryText(value, locale)
    }
}

/**
 * The way of a lab report: chosen, read by the server, reviewed, saved. The
 * review is the point of it. A read confuses decimal marks and units, and without
 * a look wrong numbers would go into a health record. So every row can be changed
 * and left out, and nothing is saved that the person did not leave switched on.
 *
 * It goes with the sheet of the scan.
 */
class LabScanStore(
    /** The store the sheet of the units saves through. */
    val labs: LabsStore,
    private val repository: LabsOCRRepository,
) {
    enum class Step {
        /** Where the report comes from. */
        chooser,
        processing,
        review,
        saving,
    }

    /** What went wrong, each with its own sentence. */
    sealed interface Failure {
        data object Camera : Failure
        data object Load : Failure
        data object NoRows : Failure
        data object Generic : Failure

        /** The server read it and ended without rows. */
        data class Server(val failure: LabsOCRFailure) : Failure

        val messageKey: String
            get() = when (this) {
                Camera -> "labs.scan.error.camera"
                Load -> "labs.scan.error.load"
                NoRows -> "labs.scan.error.noRows"
                Generic -> "labs.scan.error.generic"
                is Server -> failure.messageKey
            }
        val message: String get() = localized(messageKey)
    }

    var step: Step by mutableStateOf(Step.chooser)
        private set
    var failure: Failure? by mutableStateOf(null)
        private set

    /** The review changes them in place. */
    var rows: List<LabScanRow> by mutableStateOf(emptyList())

    /** One day for the whole report: a panel is one blood draw. */
    var takenAt: Instant by mutableStateOf(HLClock.now())

    /** A blood draw does not lie ahead. */
    val takenAtBound: Instant = HLClock.now()

    /** What became of the last save. */
    var saveSummary: String? by mutableStateOf(null)
        private set

    /** The limits the read ran into, a calm line for each. */
    var readLimits: List<LabsOCRLimitLine> by mutableStateOf(emptyList())
        private set

    /** One key for each body, so saving the same rows again uses it again. */
    private val commitKeys = mutableMapOf<LabsOCRCommitRequest, IdempotencyKey>()

    val includedCount: Int get() = rows.count { it.isIncluded && it.isCommittable }
    val canCommit: Boolean get() = step == Step.review && includedCount > 0

    /** Changes one row of the review. */
    fun edit(id: UUID, change: (LabScanRow) -> LabScanRow) {
        rows = rows.map { if (it.id == id) change(it) else it }
    }

    // MARK: - Reading

    /** The server is reading. */
    fun beginServerRead() {
        failure = null
        saveSummary = null
        step = Step.processing
    }

    /** The rows the server proposes. Its own match with a marker goes first; the one found here fills the gap. */
    fun ingest(server: LabsOCRExtractResult) {
        if (server.rows.isEmpty()) return report(Failure.NoRows)
        reportDate(server.reportDate, notAfter = takenAtBound)?.let { takenAt = it }
        rows = flaggingDuplicates(server.rows.map { proposed ->
            val local = match(analyte = proposed.analyte, `in` = labs.biomarkers)
            val printed = PrintedAnalyte(proposed.analyte)
            val proposedMarker = proposed.biomarkerId?.let(::marker)
            if (proposedMarker != null && mixesSpecimens(printed, proposedMarker)) {
                // The server put one sample under the marker of another.
                val row = LabScanRow.server(proposed, biomarkerId = null, specimen = printed.specimen).linked(local.biomarkerId?.let(::marker))
                return@map flaggedAcrossSamples(row, printed)
            }
            var row = LabScanRow.server(proposed, biomarkerId = proposed.biomarkerId ?: local.biomarkerId, specimen = printed.specimen)
            if (row.biomarkerId == null && local.canonicalName != null) row = row.copy(analyte = local.canonicalName)
            val marker = row.biomarkerId?.let(::marker)
            if (row.markerUnits == null && proposed.markerUnit != null && marker != null) row = row.copy(markerUnits = marker.units)
            flaggedAcrossSamples(row.copy(joinsSamples = marker != null && marker.specimen != row.specimen), printed)
        })
        readLimits = LabsOCRLimitLine.lines(server)
        failure = null
        step = Step.review
    }

    // MARK: - Markers

    fun marker(id: String): BiomarkerDTO? = labs.biomarkers.firstOrNull { it.id == id }

    /** The markers a row can be linked to by hand: all the person keeps, by name, other spelling or panel. */
    fun markers(matching: String): List<BiomarkerDTO> = labs.biomarkers.matching(matching)

    /** After the sheet of the units saved: every row of a marker takes its units as they are now, so one just added converts. */
    fun refreshMarkerUnits() {
        rows = rows.map { row ->
            val units = row.biomarkerId?.let(::marker)?.units
            if (row.markerUnits == null || units == null) row else row.copy(markerUnits = units)
        }
    }

    /** Leaves the scan and goes back to the choice. */
    fun retake() {
        rows = emptyList()
        failure = null
        saveSummary = null
        readLimits = emptyList()
        step = Step.chooser
    }

    fun report(failure: Failure) {
        this.failure = failure
        step = Step.chooser
    }

    // MARK: - Saving

    /**
     * Saves what is switched on, at most 400 rows in a request. Written rows leave
     * the list. One the server left out (it is there already, or its marker does
     * not take the unit) stays, switched off and with the reason, so saving again
     * does not repeat it. True when everything landed.
     */
    suspend fun commit(): Boolean {
        val batch = rows.filter { it.isIncluded && it.isCommittable }
        if (step != Step.review || batch.isEmpty()) return false
        step = Step.saving
        saveSummary = null
        var written = 0
        val skipped = mutableListOf<LabsOCRCommitResult.Skipped>()
        val sentIDs = mutableSetOf<UUID>()
        try {
            for (chunk in commitChunks(batch, takenAt = takenAtWire(takenAt), landing = ::landing)) {
                val key = commitKeys.getOrPut(chunk.body) { IdempotencyKey() }
                val result = try {
                    repository.commit(chunk.body, idempotencyKey = key)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    break
                }
                written += result.insertedCount
                skipped += result.skipped
                sentIDs += chunk.ids
            }
            if (written > 0) labs.load()
        } finally {
            step = Step.review
            val reasons = skipped.reversed().associate { normalize(it.analyte) to it.reason }
            rows = rows.filterNot { it.id in sentIDs && normalize(it.analyte) !in reasons }.map { row ->
                if (row.id !in sentIDs) return@map row
                row.copy(
                    isIncluded = false,
                    isLowConfidence = true,
                    refusal = reasons[normalize(row.analyte)]?.let { LabsRefusal.skippedSentence(reason = it) },
                )
            }
        }
        val allSent = sentIDs.size == batch.size
        saveSummary = serverCommitSummary(written = written, skipped = skipped.size, allSent = allSent, batchCount = batch.size)
        return allSent && skipped.isEmpty()
    }

    /** Only a flag, the person decides: a value may well stand twice on a report. */
    private fun flaggingDuplicates(rows: List<LabScanRow>): List<LabScanRow> {
        val day = CalendarDate.key(forPicked = takenAt)
        val known = labs.labs.mapNotNull { LabReadingKey.of(it) }.filter { it.day == day }.toMutableList()
        return rows.map { row ->
            val key = LabReadingKey(markerId = row.biomarkerId, name = row.analyte, day = day)
            val repeats = known.any { key.isSameReading(`as` = it) }
            known += key
            row.copy(isDuplicate = row.isDuplicate || repeats)
        }
    }

    companion object {
        fun normalize(raw: String): String = BiomarkerExplainer.normalize(raw)

        /** The name as it was read, where neither the name shown nor the words quoted from the paper say it: "CRP hs" filed under "CRP". */
        fun printedName(printed: String, shown: String, quote: String): String? =
            printed.takeIf { it.isNotEmpty() && it != shown && it !in quote }
    }
}

// inlined: ocrRepository, labsStore: the two of the constructor
// inlined: link: linked
// inlined: labs_scan_saved, t_labs_scan_saved_613a, t_labs_scan_savedpartial_53bf: serverCommitSummary
// inlined: Origin, origin, commitThroughServer: every report here is read and saved through the server
// omitted: noText, platform, labs_scan_error_notext, labs_scan_error_platform, recognisedLines, tables, tableReader, ocr, lines, device, idempotencyKey: reading a report on the phone and saving it row by row; Android lets the server read it
