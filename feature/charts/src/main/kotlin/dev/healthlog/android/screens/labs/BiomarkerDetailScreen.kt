package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuEntry
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStatGrid
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlPeriodBar
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.ServerFeatureMirror
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerUnitFactor
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabReferenceUnit
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.stores.resolvedBiomarker
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import java.util.Locale

/** The `@State` of the page. It lives as long as the page is on the stack. */
internal class BiomarkerDetailState(
    private val store: LabsStore,
    private val analyte: String,
    /** The marker's newest reading, as the overview delivered it. */
    private val overviewLatest: LabResultDTO?,
) {
    /** What was chosen. Null until then: the page opens on a period that holds the values. */
    var chosenRange: HLTimeRange? by mutableStateOf(null)
    var markerSheet: BiomarkerSheet? by mutableStateOf(null)
    var showsFullscreen by mutableStateOf(false)

    /** The whole history, when the loaded page may end before it. */
    private var history: List<LabResultDTO>? by mutableStateOf(null)

    private fun pageRows(marker: BiomarkerDTO?): List<LabResultDTO> =
        marker?.let { BiomarkerSeries.linkedRows(forBiomarkerId = it.id, `in` = store.labs) }?.ifEmpty { null } ?: BiomarkerSeries.rows(forAnalyte = analyte, `in` = store.labs)

    fun rows(marker: BiomarkerDTO?): List<LabResultDTO> {
        val page = pageRows(marker)
        history?.let { if (it.size > page.size) return it }
        return page.ifEmpty { listOfNotNull(overviewLatest) }
    }

    /** A marker measured only long ago can lie beyond the page. */
    suspend fun loadHistory(marker: BiomarkerDTO?) {
        if (pageRows(marker).isEmpty() || store.labs.size >= LabsStore.historyLimit) history = store.fetchHistory(marker?.id, analyte)
    }
}

/**
 * A marker: its last reading on the reference range, the assessment, the
 * figures of the period, the course and the newest values. The verdicts are
 * the server's.
 */
@Composable
fun BiomarkerDetailScreen(store: LabsStore, analyte: String, biomarker: BiomarkerDTO?, overviewLatest: LabResultDTO?, onBack: () -> Unit, open: (Any) -> Unit) {
    val state = rememberPageStore("biomarker") { BiomarkerDetailState(store, analyte, overviewLatest) }
    // The one it was merged into, else the entry of the catalogue as it is now.
    val marker = biomarker?.let(store::resolvedBiomarker)
    val rows = state.rows(marker)
    val reference = remember(marker, rows) { LabReferenceUnit.of(marker, rows) }
    val comparable = remember(reference, rows) { reference.comparable(rows) }
    val name = BiomarkerDetailScreen.displayName(marker, analyte)
    // A unit set later relabels every reading.
    LaunchedEffect(BiomarkerDetailScreen.historyKey(marker, analyte)) { state.loadHistory(marker) }
    // The delete in the menu of the bar asks here.
    HlDeleteConfirmation {
        val delete = rememberDeleteMenuEntry(BiomarkerDetailScreen.deleteAction { if (marker != null && store.deleteBiomarker(marker.id)) onBack() })
        val fullscreen = { state.showsFullscreen = true }.takeIf { BiomarkerDetailScreen.hasCourse(comparable) }
        val actions = BiomarkerDetailScreen.markerActions(marker, analyte, open = { state.markerSheet = it }, fullscreen = fullscreen, delete = delete)
        HLNavigationPage(onBack, pushedHead = name) {
            val range = state.chosenRange ?: BiomarkerSeries.openingRange(comparable)
            // One value has no period to choose.
            HlPeriodBar(HLTimeRange.entries, range, { state.chosenRange = it }, label = localizedString("Time range"), isShown = BiomarkerDetailScreen.hasCourse(comparable)) {
                HLPage {
                    HLTabHeader(name, titleIdentifier = "insights.page.header.title.biomarker", actions = actions)
                    state.Blocks(marker, analyte, rows, reference, range, open)
                    HLSyncStatusFooter(screenLoading = store.isLoading)
                }
            }
        }
    }
    Sheet(state.markerSheet?.takeIf { marker != null }, onDismiss = { state.markerSheet = null }) { sheet ->
        val current = marker ?: return@Sheet
        when (sheet) {
            BiomarkerSheet.editor -> BiomarkerEditorSheet(store, existing = current)
            BiomarkerSheet.aliases -> BiomarkerAliasesSheet(store, current)
            BiomarkerSheet.units -> BiomarkerUnitsSheet(store, current)
            BiomarkerSheet.merge -> BiomarkerMergeSheet(store, target = current)
        }
    }
}

@Composable
private fun BiomarkerDetailState.Blocks(marker: BiomarkerDTO?, analyte: String, rows: List<LabResultDTO>, reference: LabReferenceUnit, range: HLTimeRange, open: (Any) -> Unit) {
    val latest = rows.firstOrNull()
    // The list shows every reading, everything that counts or compares only those in the one unit.
    val comparable = remember(rows, reference) { reference.comparable(rows) }
    val windowed = remember(comparable, range) { BiomarkerSeries.windowed(comparable, range) }
    val unit = reference.unit
    val bounds = LabRangeScale.bounds(marker, comparable.firstOrNull())
    val name = BiomarkerDetailScreen.displayName(marker, analyte)
    if (latest != null) {
        HLSectionHeader(localizedString("biomarker.detail.lastMeasurement"), rank = HLSectionRank.area)
        BiomarkerLastMeasurementCard(latest, reference, BiomarkerDetailScreen.earlierValues(comparable), bounds)
        val share = BiomarkerSeries.inRangeShare(windowed)?.let { localizedString("biomarker.detail.inRange.count %lld %lld", it.inRange, it.judged) }
        LabAssessment(BiomarkerSeries.referenceText(bounds.low, bounds.high, unit), latest.rangeStatus, BiomarkerDetailScreen.topic(marker?.name ?: analyte), share)
    }
    BiomarkerSeries.pageStats(windowed)?.let { stats ->
        HLStatGrid(BiomarkerSeries.statCells(stats, BiomarkerSeries.median(windowed), LabUnit.suffix(unit).orEmpty(), windowed))
    }
    if (BiomarkerDetailScreen.showsCourseCard(comparable, bounds.low, bounds.high)) {
        BiomarkerChart(
            name, BiomarkerSeries.chartPoints(windowed), LabUnit.suffix(unit).orEmpty(), bounds.low, bounds.high, range, { chosenRange = it }, showsFullscreen, { showsFullscreen = it },
        )
    }
    BiomarkerLatestValuesSection(rows, remember(rows, range) { BiomarkerSeries.windowed(rows, range) }, name, reference, open)
}

/** The range the verdict is made against, how often the period stayed inside, and where the range comes from. */
@Composable
internal fun LabAssessment(range: String?, status: LabRangeStatus, topic: MedicalSourceTopic, inRange: String? = null) {
    if (range == null && status.rowStatus == null) return
    HLSectionHeader(localizedString("biomarker.detail.assessment"), rank = HLSectionRank.area)
    HLCard {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            if (range != null || inRange != null) {
                HLFactGroup {
                    if (range != null) HLFactRow(localizedString("labs.detail.reference"), range)
                    if (inRange != null) HLFactRow(localizedString("labs.range.inRange"), inRange)
                }
            }
            LabReferenceSourceLine(topic)
        }
    }
}

/** What the one sheet of the page shows. */
enum class BiomarkerSheet { editor, aliases, units, merge }

object BiomarkerDetailScreen {
    /** What the history hangs on: the marker with its unit, else the name. */
    fun historyKey(marker: BiomarkerDTO?, analyte: String): String = if (marker == null) analyte else "${marker.id}|${marker.unit}"

    /** Two numbers at least. */
    fun hasCourse(rows: List<LabResultDTO>): Boolean = BiomarkerSeries.valueBearing(rows).size >= 2

    /** Also for a single value that has no place on a range: its note says why no line is drawn. */
    fun showsCourseCard(rows: List<LabResultDTO>, low: Double?, high: Double?): Boolean =
        hasCourse(rows) || LabRangeScale.placement(rows.firstOrNull()?.value, previous = emptyList(), low = low, high = high) == null

    /** Those before the newest reading, oldest first. */
    fun earlierValues(rows: List<LabResultDTO>): List<Double> = rows.drop(1).mapNotNull { it.value }.reversed()

    fun displayName(marker: BiomarkerDTO?, analyte: String): String = marker?.name?.ifEmpty { null } ?: analyte

    /** The sources: those of the marker when its name is known, else those of the reference ranges. */
    fun topic(name: String): MedicalSourceTopic =
        BiomarkerExplainer.slug(ofMarkerNamed = name)?.let { MedicalSourceTopic.LabBiomarker(it) } ?: MedicalSourceTopic.LabReferenceRanges

    /** The server deletes the marker with every reading under it. */
    fun deleteAction(delete: suspend () -> Unit): HLDeleteAction =
        HLDeleteAction.confirmed(localized("biomarker.delete.confirm.title"), localized("biomarker.delete.removesReadings")) { delete() }

    /** (i), the course on the whole screen, and the edits in one menu; the range alone is the pencil. */
    fun markerActions(
        marker: BiomarkerDTO?, analyte: String, open: (BiomarkerSheet) -> Unit, fullscreen: (() -> Unit)?, delete: HLDeleteMenuEntry?,
    ): HLTabHeaderActions {
        val items = mutableListOf(HLTabHeaderAction.info(info(marker, analyte), "biomarker.detail.info"))
        if (fullscreen != null) items += HLTabHeaderAction.fullScreen(localized("timeline.fullChart.open"), "biomarker.detail.fullscreen", fullscreen)
        if (marker == null) return HLTabHeaderActions(items)
        val merges = ServerFeatureMirror.shared.current?.biomarkerMerge == true
        val editsUnits = BiomarkerUnitFactor.editable(on = marker)
        items += if (merges || editsUnits || delete != null) {
            HLTabHeaderAction.more(identifier = "biomarker.detail.gear") {
                Button(localized("biomarker.detail.editRange")) { open(BiomarkerSheet.editor) }
                if (merges) Button(localized("labs.aliases.edit")) { open(BiomarkerSheet.aliases) }
                if (editsUnits) Button(localized("labs.units.edit"), identifier = "labs.units.edit") { open(BiomarkerSheet.units) }
                if (merges) Button(localized("labs.merge.open")) { open(BiomarkerSheet.merge) }
                if (delete != null) {
                    Divider()
                    HLDeleteMenuItem(delete, "biomarker.detail.delete")
                }
            }
        } else {
            HLTabHeaderAction.edit("biomarker.detail.gear") { open(BiomarkerSheet.editor) }
        }
        return HLTabHeaderActions(items)
    }

    fun info(marker: BiomarkerDTO?, analyte: String): HLInfoContent {
        val name = marker?.name ?: analyte
        val aliases = marker?.aliases.orEmpty()
        val units = marker?.let { BiomarkerUnitFactor.offered(`for` = it) }.orEmpty()
        return HLInfoContent(
            title = displayName(marker, analyte), identifier = "biomarker.detail.info.sheet", about = BiomarkerExplainer.text(marker?.context, name), topic = topic(name),
            sections = listOfNotNull(
                if (aliases.isEmpty()) null else {
                    val list = LocaleFormats.current.list(aliases, Locale.getDefault())
                    HLInfoContent.Section(localized("biomarker.detail.info.aliases"), listOf(localized("labs.biomarker.aliases %@", list)))
                },
                if (units.isEmpty()) null else HLInfoContent.Section(localized("labs.units.title"), units.map { it.line(markerUnit = marker?.unit.orEmpty()) }),
            ),
            learnMoreConcept = "LAB_BIOMARKER",
        )
    }
}

/** The readings of the period, read live: a correction shows at once. */
@Composable
fun BiomarkerHistoryScreen(title: String, store: LabsStore, reference: LabReferenceUnit, rows: () -> List<LabResultDTO>, onBack: () -> Unit) {
    var editingResult: LabResultDTO? by remember { mutableStateOf(null) }
    HLNavigationPage(onBack, title = title) {
        HLLazyPage {
            hlSection(rows(), key = { it.id }) { row -> LabHistoryRow(row, reference) { editingResult = row } }
        }
    }
    Sheet(editingResult, onDismiss = { editingResult = null }) { EditLabResultSheet(store, it) }
}

@Composable
fun LabHistoryRow(row: LabResultDTO, reference: LabReferenceUnit, onTap: () -> Unit) = HLRowButton(onTap) { LabHistoryLine(row, reference) }

// omitted: BiomarkerPageChrome, columnSubtitle, overviewCount, isEmbedded, leadsWithCourse, externalSheet, externalFullscreen, listMenu: the page beside the table of a wide window
// inlined: lastMeasurementSection, assessmentSection, statsSection, chartSection: Blocks and LabAssessment
// omitted: HLColumnHeader: the page beside the table of a wide window
// inlined: HLHistoryRow: LabHistoryLine, which the newest values show too
