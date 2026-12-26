package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HlConfirmDestructive
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlFocusOnSettle
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.ThresholdMetric
import dev.healthlog.android.models.ThresholdRange
import dev.healthlog.android.models.ThresholdUnitAdapter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.entryValue
import dev.healthlog.android.models.unitAdapter
import dev.healthlog.android.screens.measure.save
import dev.healthlog.android.stores.UserThresholdsStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.Task

/** What the sheet of a target range holds while it is open. */
class InsightsTargetBandEditorState(private val store: UserThresholdsStore, val metrics: List<ThresholdMetric>, private val units: UnitPreferences) {
    data class Draft(val min: String, val max: String)

    var drafts: Map<ThresholdMetric, Draft> by mutableStateOf(emptyMap())
        private set
    private var seeded: Map<ThresholdMetric, Draft> by mutableStateOf(emptyMap())
    var savingMetric: ThresholdMetric? by mutableStateOf(null)
        private set

    val isDirty: Boolean get() = drafts != seeded
    val hasOverride: Boolean get() = metrics.any { store.overrides[it.rawValue] != null }

    suspend fun open() {
        if (store.lastLoadedAt == null) store.load()
        seed()
    }

    suspend fun reload() {
        store.refresh()
        seed()
    }

    fun edit(metric: ThresholdMetric, change: (Draft) -> Draft) {
        drafts = drafts + (metric to change(draft(metric)))
    }

    fun draft(metric: ThresholdMetric): Draft = drafts[metric] ?: Draft("", "")

    private fun parsed(metric: ThresholdMetric): ThresholdRange? =
        InsightsTargetBandEditorSheet.canonicalBand(draft(metric), seeded[metric], store.band(metric), metric.unitAdapter(units))

    fun canSave(metric: ThresholdMetric): Boolean =
        !store.isSaving && draft(metric) != seeded[metric] && parsed(metric)?.let { UserThresholdsStore.validate(it, metric) } != null

    fun isOutOfBounds(metric: ThresholdMetric): Boolean =
        draft(metric).let { it.min.isNotEmpty() && it.max.isNotEmpty() } && parsed(metric)?.let { UserThresholdsStore.validate(it, metric) } == null

    suspend fun save(metric: ThresholdMetric): Boolean {
        val draft = draft(metric)
        val band = parsed(metric) ?: return false
        savingMetric = metric
        try {
            val saved = store.updateThreshold(metric, to = band)
            if (saved) seeded = seeded + (metric to draft)
            return saved
        } finally {
            savingMetric = null
        }
    }

    suspend fun reset(): Boolean {
        var ok = true
        for (metric in metrics) if (store.overrides[metric.rawValue] != null) ok = store.resetThreshold(metric) && ok
        seed()
        return ok
    }

    private fun seed() {
        val texts = metrics.mapNotNull { metric ->
            val band = store.band(metric) ?: return@mapNotNull null
            val adapter = metric.unitAdapter(units)
            metric to Draft(InsightsTargetBandEditorSheet.format(adapter.toDisplay(band.min)), InsightsTargetBandEditorSheet.format(adapter.toDisplay(band.max)))
        }.toMap()
        drafts = texts
        seeded = texts
    }
}

/** The own target range of a metric. Each range is saved by itself, the pressure has two. */
@Composable
fun InsightsTargetBandEditorSheet(
    metrics: List<ThresholdMetric>,
    titleText: String,
    store: UserThresholdsStore,
    units: UnitPreferences,
    /** The mean of 30 days, in the unit of the server. */
    currentValues: Map<ThresholdMetric, Double> = emptyMap(),
) {
    val state = remember(metrics) { InsightsTargetBandEditorState(store, metrics, units) }
    val haptics = LocalHapticFeedback.current
    var confirmReset by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(state) { state.open() }
    HLSheetScaffold(titleText, isDirty = state.isDirty || store.isSaving) {
        HlErrorBannerOverlay(store.error, retry = { Task { state.reload() } }) {
            HLForm {
                metrics.forEachIndexed { index, metric ->
                    metricSection(state, metric, units, currentValues[metric], if (index == 0) Modifier.focusRequester(focus) else Modifier) {
                        Task { if (state.save(metric)) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
                    }
                }
                if (state.hasOverride) {
                    Section {
                        Button({ confirmReset = true }, Modifier.fillMaxWidth().testTag("target-editor.reset"), enabled = !store.isSaving) {
                            CentredLabel { Text(localizedString("targets.edit.resetToDefault")) }
                        }
                    }
                }
            }
        }
    }
    HlFocusOnSettle(focus)
    HlConfirmDestructive(
        localizedString("targets.edit.resetTitle"),
        isPresented = confirmReset,
        onDismiss = { confirmReset = false },
        confirm = localizedString("targets.edit.resetConfirm"),
        message = localizedString(if (metrics.size > 1) "targets.edit.resetBodyBp" else "targets.edit.resetBody"),
    ) { Task { if (state.reset()) haptics.performHapticFeedback(HapticFeedbackType.Confirm) } }
}

@Composable
private fun metricSection(state: InsightsTargetBandEditorState, metric: ThresholdMetric, units: UnitPreferences, current: Double?, first: Modifier, save: () -> Unit) {
    val adapter = metric.unitAdapter(units)
    val draft = state.draft(metric)
    val id = "target-editor.${metric.rawValue}"
    Section(
        header = {
            HLSectionHeader(localizedString(InsightsTargetBandEditorSheet.displayNameKey(metric))) {
                if (current != null) Text(localizedString("Currently: %@ %@", InsightsTargetBandEditorSheet.format(adapter.toDisplay(current)), adapter.unit), HLTextRole.footnote)
            }
        },
        footer = {
            if (state.isOutOfBounds(metric)) {
                val window = adapter.bounds(metric.bounds)
                Text(
                    localizedString(
                        "Allowed range: %@ – %@ %@", InsightsTargetBandEditorSheet.format(window.start), InsightsTargetBandEditorSheet.format(window.endInclusive), adapter.unit,
                    ),
                    Modifier.testTag("$id.bounds"), font = Font.hlCaption, foregroundStyle = HLColor.statusBad,
                )
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            fieldColumn(localizedString("Min"), draft.min, "$id.min", first, Modifier.weight(1f)) { text -> state.edit(metric) { it.copy(min = text) } }
            Text(localizedString("range.separator.to"), Modifier.clearAndSetSemantics {}, foregroundStyle = HLText.tertiary)
            fieldColumn(localizedString("Max"), draft.max, "$id.max", Modifier, Modifier.weight(1f)) { text -> state.edit(metric) { it.copy(max = text) } }
            Text(adapter.unit, HLTextRole.rowSubtitle, Modifier.widthIn(min = HLHitTarget.minimum))
        }
        val saving = localizedString("Saving")
        Button(save, Modifier.fillMaxWidth().testTag("$id.save"), enabled = state.canSave(metric)) {
            CentredLabel { if (state.savingMetric == metric) ProgressView(Modifier.semantics { contentDescription = saving }) else Text(localizedString("Save")) }
        }
    }
}

/** `.frame(maxWidth: .infinity, alignment: .center)` of a button in a form. */
@Composable
private fun CentredLabel(content: @Composable () -> Unit) = Box(Modifier.fillMaxWidth(), Alignment.Center) { content() }

@Composable
private fun fieldColumn(title: String, text: String, identifier: String, field: Modifier, modifier: Modifier, onChange: (String) -> Unit) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
        Text(title, HLTextRole.footnote, Modifier.clearAndSetSemantics {})
        TextField(title, text, onChange, field.testTag(identifier), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
    }

object InsightsTargetBandEditorSheet {
    /** A bound nobody touched stays the stored number to its last digit, also behind a rounded text in another unit. */
    fun canonicalBand(draft: InsightsTargetBandEditorState.Draft, seeded: InsightsTargetBandEditorState.Draft?, stored: ThresholdRange?, adapter: ThresholdUnitAdapter): ThresholdRange? {
        fun bound(typed: String, prefilled: String?, kept: Double?): Double? =
            RecordedNumber.entryValue(typed = typed, prefilled = prefilled.orEmpty(), stored = kept, parsed = LocaleDecimalParser.parse(typed)?.let(adapter::toCanonical))
        return ThresholdRange(
            min = bound(draft.min, seeded?.min, stored?.min) ?: return null,
            max = bound(draft.max, seeded?.max, stored?.max) ?: return null,
        )
    }

    /** The ranges behind a target of the server. None is a target nobody edits. */
    fun editableMetrics(forTargetType: String): List<ThresholdMetric> = when (forTargetType) {
        "WEIGHT" -> listOf(ThresholdMetric.weight)
        "PULSE", "RESTING_HR" -> listOf(ThresholdMetric.pulse)
        "BODY_FAT" -> listOf(ThresholdMetric.bodyFat)
        "SLEEP_DURATION" -> listOf(ThresholdMetric.sleepDuration)
        "ACTIVITY_STEPS" -> listOf(ThresholdMetric.activitySteps)
        "BLOOD_PRESSURE" -> listOf(ThresholdMetric.bloodPressureSys, ThresholdMetric.bloodPressureDia)
        else -> emptyList()
    }

    internal fun format(value: Double): String = HLValueFormat.number(value, fractionDigits = 0..2)

    internal fun displayNameKey(metric: ThresholdMetric): String = when (metric) {
        ThresholdMetric.weight -> "Weight"
        ThresholdMetric.bloodPressureSys -> "Blood pressure (systolic)"
        ThresholdMetric.bloodPressureDia -> "Blood pressure (diastolic)"
        ThresholdMetric.pulse -> "Pulse"
        ThresholdMetric.bodyFat -> "Body fat"
        ThresholdMetric.sleepDuration -> "Sleep duration"
        ThresholdMetric.activitySteps -> "Steps"
        ThresholdMetric.bloodGlucoseFasting -> "Blood glucose (fasting)"
        ThresholdMetric.bloodGlucosePostprandial -> "Blood glucose (postprandial)"
        ThresholdMetric.bloodGlucoseRandom -> "Blood glucose (random)"
        ThresholdMetric.bloodGlucoseBedtime -> "Blood glucose (bedtime)"
        ThresholdMetric.totalBodyWater -> "Body water"
        ThresholdMetric.boneMass -> "Bone mass"
        ThresholdMetric.oxygenSaturation -> "Oxygen saturation"
    }
}
// inlined: closeAsksFirst, form, saveRow, rowIsDirty, saveTick, focusedField, bindingFor, parsedBand, boundsHint, currentValueHint, seededDrafts: InsightsTargetBandEditorState and the composables above
// inlined: ErrorBanner: the failure line of the sheet
