package dev.healthlog.android.screens.illness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HlDiscardQuestion
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.models.illness.IllnessDayLogDTO
import dev.healthlog.android.models.illness.IllnessDayLogUpsert
import dev.healthlog.android.models.illness.IllnessSymptom
import dev.healthlog.android.models.illness.IllnessSymptomCatalog
import dev.healthlog.android.models.illness.IllnessSymptomCatalogEntry
import dev.healthlog.android.models.transform
import dev.healthlog.android.models.unitLabel
import dev.healthlog.android.stores.IllnessStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant
import java.time.ZoneId

object LogDaySheet {
    /** The day has been read, and a fever that is switched on has a number. */
    fun canSave(load: DayLogPrefill.State, hasFever: Boolean, feverText: String): Boolean =
        load == DayLogPrefill.State.ready && (!hasFever || LocaleDecimalParser.parse(feverText) != null)

    /** A fever typed in the unit of the account, in °C with two decimals, which is how the server keeps it. */
    fun canonicalFeverC(typed: Double, units: UnitPreferences): Double {
        val transform = units.transform(MetricKind.bodyTemperature)
        return if (transform.rescales) (transform.canonical(fromDisplayed = typed) * 100).rounded() / 100 else typed
    }

    /** The day in the zone of the account, from which the server counts. */
    fun dayKey(`for`: Instant, timeZone: ZoneId = ProfileDay.timeZone): String = ProfileDay.key(`for`, timeZone)
}

/** The `@State` of [LogDaySheet], its rules and its save. */
class LogDaySheetState(private val store: IllnessStore, private val episodeId: String, private val units: UnitPreferences) {
    var date by mutableStateOf(HLClock.now())
        private set

    /** Null is "not said". A default would claim something about the day. */
    var functionalImpact: Int? by mutableStateOf(null)
    var hasFever by mutableStateOf(false)
    var feverText by mutableStateOf("")

    /** Symptom to grade, 1 to 3. A symptom that is not here was not there. */
    var symptomSeverity: Map<String, Int> by mutableStateOf(emptyMap())
    var note by mutableStateOf("")
    val dayLoad = DayLogPrefill()
    var saveError: String? by mutableStateOf(null)
        private set
    private var baseline: List<Any?>? by mutableStateOf(null)

    /** Another day was chosen while this one holds unsaved input. iOS 1.7 empties the form without a word. */
    var askedDate: Instant? by mutableStateOf(null)

    /** The fever as it is stored, beside the text the form opened with. */
    private var storedFever: Pair<String, Double>? = null

    private val formFingerprint: List<Any?>
        get() = listOf(functionalImpact, hasFever, feverText, symptomSeverity, note)

    val isDirty: Boolean get() = baseline?.let { it != formFingerprint } ?: false

    val canSave: Boolean get() = LogDaySheet.canSave(load = dayLoad.state, hasFever = hasFever, feverText = feverText)

    /** What is typed belongs to a day. Before the form shows another one it asks. */
    fun onDate(newValue: Instant) {
        if (isDirty && LogDaySheet.dayKey(newValue) != LogDaySheet.dayKey(date)) askedDate = newValue else show(newValue)
    }

    fun show(newDate: Instant) {
        date = newDate
        Task { prefill() }
    }

    suspend fun prefill() {
        val key = LogDaySheet.dayKey(date)
        when (val outcome = dayLoad.load(key) { store.dayLog(episodeId = episodeId, date = key) }) {
            // The form keeps what it shows.
            DayLogPrefill.Outcome.Superseded, DayLogPrefill.Outcome.Failed -> return
            // A day without a log empties the form, or the values of the last day would be written onto this one.
            DayLogPrefill.Outcome.Empty -> resetForm()
            is DayLogPrefill.Outcome.Found -> fill(outcome.row)
        }
        // Another day is another form, so the comparison begins anew.
        baseline = formFingerprint
    }

    private fun fill(log: IllnessDayLogDTO) {
        functionalImpact = log.functionalImpact
        val fever = log.feverC
        hasFever = fever != null
        feverText = fever?.let { HLValueFormat.number(units.displayValue(it, MetricKind.bodyTemperature), fractionDigits = 0..2) } ?: ""
        storedFever = fever?.let { feverText to it }
        symptomSeverity = log.symptoms.associate { it.key to (it.severity ?: 1) }
        note = log.note ?: ""
    }

    private fun resetForm() {
        functionalImpact = null
        hasFever = false
        feverText = ""
        storedFever = null
        symptomSeverity = emptyMap()
        note = ""
    }

    /** Left as it was, it is the stored value and not the rounded one of the field. */
    private fun feverC(): Double? =
        storedFever?.takeIf { it.first == feverText }?.second ?: LocaleDecimalParser.parse(feverText)?.let { LogDaySheet.canonicalFeverC(it, units) }

    /** True when the sheet may close. */
    suspend fun save(onSaved: (() -> Unit)?): Boolean {
        saveError = null
        val body = IllnessDayLogUpsert(
            date = LogDaySheet.dayKey(date),
            functionalImpact = functionalImpact,
            feverC = if (hasFever) feverC() else null,
            symptoms = symptomSeverity.entries.sortedBy { it.key }.map { IllnessSymptom(it.key, it.value) },
            note = note.trimmingWhitespaces().ifEmpty { null },
            loggedAt = iso8601(HLClock.now()),
        )
        if (store.upsertDayLog(episodeId = episodeId, body)) {
            onSaved?.invoke()
            return true
        }
        saveError = store.lastError ?: localized("illness.save.failed")
        return false
    }
}

/** One day of an episode: how much it held the person back, fever, symptoms, a note. */
@Composable
fun LogDaySheet(
    store: IllnessStore,
    episodeId: String,
    units: UnitPreferences,
    onSaved: (() -> Unit)? = null,
    state: LogDaySheetState = remember { LogDaySheetState(store, episodeId, units) },
) = with(state) {
    HLSheetScaffold(localizedString("illness.daylog.title"), action = HLSheetAction.save(isEnabled = canSave) { save(onSaved) }, isDirty = isDirty) {
        LaunchedEffect(Unit) { prefill() }
        HLForm {
            Section {
                // The days of the picker are those of the account, as the key of the day is.
                DatePicker(date, { onDate(it) }, displayedComponents = setOf(DatePickerComponent.date), zone = ProfileDay.timeZone) {
                    HLRowTitle(localizedString("illness.daylog.date"))
                }
            }
            // Until the day is read there is nothing to change: the answer would write over it.
            Disabled(dayLoad.state == DayLogPrefill.State.loading) {
                Section {
                    HLFormPicker(localizedString("illness.daylog.impact"), functionalImpact, { functionalImpact = it }, listOf<Int?>(null) + (0..3)) { level ->
                        level?.let { IllnessPresentation.impactLabel(it) ?: "$it" } ?: localizedString("illness.daylog.impact.none")
                    }
                }
                feverSection(units)
                Section(header = { HLSectionHeader(localizedString("illness.daylog.section.symptoms")) }) {
                    for (entry in IllnessSymptomCatalog.all) key(entry.key) { symptomRow(entry) }
                }
                Section(header = { HLSectionHeader(localizedString("illness.daylog.section.note")) }) {
                    TextField(localizedString("illness.daylog.note"), note, { note = it }, growsVertically = true, minLines = 2, maxLines = 5)
                }
            }
            if (dayLoad.state == DayLogPrefill.State.failed) DayLogLoadFailedSection { Task { prefill() } }
            saveError?.let { Section { HLFormErrorText(it) } }
        }
        HlDiscardQuestion(askedDate, onDismiss = { askedDate = null }, onDiscard = { show(it) })
    }
}

@Composable
private fun LogDaySheetState.feverSection(units: UnitPreferences) = Section(header = { HLSectionHeader(localizedString("illness.daylog.section.fever")) }) {
    Toggle(hasFever, { hasFever = it }) { HLRowTitle(localizedString("illness.daylog.hasFever")) }
    if (hasFever) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                localizedString("illness.daylog.feverC"), feverText, { feverText = it }, Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Text(units.unitLabel(MetricKind.bodyTemperature), foregroundStyle = HLText.secondary)
        }
    }
}

@Composable
private fun LogDaySheetState.symptomRow(entry: IllnessSymptomCatalogEntry) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    val severity = symptomSeverity[entry.key]
    Toggle(severity != null, { on -> symptomSeverity = if (on) symptomSeverity + (entry.key to (severity ?: 1)) else symptomSeverity - entry.key }) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) { Image(entry.icon, font = Font.hlBody, foregroundStyle = HLAccent.userBrandTint) }
            HLRowTitle(localizedString(entry.labelKey))
        }
    }
    if (severity != null) {
        HLAdaptiveSegmentedPicker(
            localizedString("illness.daylog.severity"), (1..3).toList(), severity, { symptomSeverity = symptomSeverity + (entry.key to it) },
            { localizedString("illness.daylog.severity.option", it) }, wraps = true,
        )
    }
}
