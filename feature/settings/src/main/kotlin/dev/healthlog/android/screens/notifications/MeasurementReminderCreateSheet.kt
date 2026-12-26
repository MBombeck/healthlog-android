package dev.healthlog.android.screens.notifications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MeasurementReminderCreate
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MeasurementReminderUpdate
import dev.healthlog.android.models.ReminderCadence
import dev.healthlog.android.models.editingPatch
import dev.healthlog.android.services.RecordFiling
import dev.healthlog.android.stores.MeasurementRemindersStore
import dev.healthlog.android.stores.update
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant

/** The `@State` of the form, and what it sends. */
class MeasurementReminderCreateState(private val store: MeasurementRemindersStore, val editing: MeasurementReminderRow?) {
    var label by mutableStateOf(editing?.label.orEmpty())
    var selectedType: String? by mutableStateOf(editing?.measurementType)
    var cadenceMode by mutableStateOf(if (editing?.isRRuleScheduled == true) ReminderCadenceMode.rrule else ReminderCadenceMode.interval)
    var intervalDays by mutableIntStateOf(editing?.intervalDays ?: 30)
    var rrulePreset by mutableStateOf(editing?.rrule?.ifEmpty { null }?.let { RRulePreset.of(wire = it) } ?: RRulePreset.yearly)
    var customRrule by mutableStateOf(editing?.rrule.orEmpty().takeIf { rrulePreset == RRulePreset.custom }.orEmpty())
    var useAnchorDate by mutableStateOf(editing?.anchorDate != null)
    var anchorDate: Instant by mutableStateOf(editing?.anchorDate ?: HLClock.now())
    var notifyHour by mutableIntStateOf(editing?.notifyHour ?: 9)
    var location by mutableStateOf(editing?.location.orEmpty())
    var enabled by mutableStateOf(editing?.enabled ?: true)
    var submitError: HLError? by mutableStateOf(null)
        private set
    private var isSubmitting by mutableStateOf(false)
    private val filing = RecordFiling<MeasurementReminderCreate, MeasurementReminderRow>()

    /** Where the way back out of a rule of one's own leads. */
    private var presetBeforeCustom = RRulePreset.yearly
    private val initialSnapshot = currentSnapshot

    val isEditing: Boolean
        get() = editing != null

    val effectiveRrule: String
        get() = rrulePreset.wire ?: customRrule.trimmingWhitespacesAndNewlines()

    val rruleIsValid: Boolean
        get() = effectiveRrule.length <= 512 && effectiveRrule.contains("FREQ=", ignoreCase = true)

    val resolvedCadence: ReminderCadence
        get() = when (cadenceMode) {
            ReminderCadenceMode.interval -> ReminderCadence.Interval(intervalDays)
            ReminderCadenceMode.rrule -> ReminderCadence.Rrule(effectiveRrule)
        }

    val canSubmit: Boolean
        get() = label.isNotBlank() && !isSubmitting && (cadenceMode == ReminderCadenceMode.interval || rruleIsValid)

    val currentSnapshot: FormSnapshot
        get() = FormSnapshot(
            label = label, selectedType = selectedType, cadenceMode = cadenceMode, intervalDays = intervalDays, rrulePreset = rrulePreset, customRrule = customRrule,
            useAnchorDate = useAnchorDate, anchorDate = anchorDate.takeIf { useAnchorDate }, notifyHour = notifyHour, location = location, enabled = enabled,
        )

    val isDirty: Boolean
        get() = currentSnapshot != initialSnapshot

    fun toggleAdvanced() {
        if (rrulePreset == RRulePreset.custom) {
            rrulePreset = presetBeforeCustom
        } else {
            presetBeforeCustom = rrulePreset
            rrulePreset = RRulePreset.custom
        }
    }

    suspend fun submit(): Boolean {
        if (isSubmitting) return false
        isSubmitting = true
        submitError = null
        try {
            if (editing != null) return amend(editing) != null
            val body = MeasurementReminderCreate(
                label = label.trimmingWhitespacesAndNewlines(), measurementType = selectedType, cadence = resolvedCadence, anchorDate = anchorDate.takeIf { useAnchorDate },
                notifyHour = notifyHour, location = location, enabled = enabled,
            )
            return filing.save(body, create = { sent, attempt -> store.create(sent, attempt) ?: refused() }, amend = ::amend) != null
        } finally {
            isSubmitting = false
        }
    }

    private suspend fun amend(row: MeasurementReminderRow): MeasurementReminderRow? = if (store.update(row.id, patch(row))) row else refused()

    /** Said in the form, and not a second time over the page. */
    private fun refused(): MeasurementReminderRow? {
        submitError = store.error ?: HLError.Unknown("")
        store.error = null
        return null
    }

    private fun patch(`for`: MeasurementReminderRow): MeasurementReminderUpdate = MeasurementReminderRow.editingPatch(
        `for` = `for`, label = label.trimmingWhitespacesAndNewlines(), measurementType = selectedType, cadence = resolvedCadence,
        anchorDate = anchorDate.takeIf { useAnchorDate }, notifyHour = notifyHour, location = location, enabled = enabled,
    )
}

/** A new check-up, or an old one to correct. */
@Composable
fun MeasurementReminderCreateSheet(store: MeasurementRemindersStore, editing: MeasurementReminderRow? = null) {
    val state = remember { MeasurementReminderCreateState(store, editing) }
    HLSheetScaffold(
        localizedString(if (state.isEditing) "reminders.edit.title" else "reminders.create.title"),
        action = if (state.isEditing) HLSheetAction.save(isEnabled = state.canSubmit) { state.submit() } else HLSheetAction.add(isEnabled = state.canSubmit) { state.submit() },
        isDirty = state.isDirty,
    ) {
        HLForm {
            state.LabelSection()
            state.TypeSection()
            state.CadenceSection()
            state.AnchorSection()
            state.NotifyHourSection()
            state.LocationSection()
            if (state.isEditing) state.EnabledSection()
            state.submitError?.let { Section { HLFormErrorText(it.userFacingDescription) } }
        }
    }
}

enum class ReminderCadenceMode { interval, rrule }

/** The rules a person picks by name. */
enum class RRulePreset(val wire: String?) {
    weekly("FREQ=WEEKLY"),
    biweekly("FREQ=WEEKLY;INTERVAL=2"),
    monthly("FREQ=MONTHLY"),
    quarterly("FREQ=MONTHLY;INTERVAL=3"),
    semiannual("FREQ=MONTHLY;INTERVAL=6"),
    yearly("FREQ=YEARLY"),
    custom(null),
    ;

    val labelKey: String
        get() = "reminders.create.rrule.$name"

    companion object {
        val standardCases: List<RRulePreset> = entries - custom

        /** A rule nobody has a name for is one's own. */
        fun of(wire: String): RRulePreset {
            val normalised = wire.uppercase().replace(" ", "")
            return standardCases.firstOrNull { it.wire == normalised } ?: custom
        }
    }
}

data class FormSnapshot(
    val label: String,
    val selectedType: String?,
    val cadenceMode: ReminderCadenceMode,
    val intervalDays: Int,
    val rrulePreset: RRulePreset,
    val customRrule: String,
    val useAnchorDate: Boolean,
    val anchorDate: Instant?,
    val notifyHour: Int,
    val location: String,
    val enabled: Boolean,
)

// inlined: onCreate, onUpdate, filed, outcome: the form asks the store itself, `refused`
// inlined: prefillIfNeeded, prefilled: the state begins with the row
// omitted: labelFocused, focusDelay: a field that takes the keyboard by itself covers half the form on Android
// inlined: dynamicTypeSize, reduceMotion: the rows of the form wrap and move by themselves
