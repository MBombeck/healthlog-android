package dev.healthlog.android.screens.seizures

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.entryText
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureEventDTO
import dev.healthlog.android.models.seizures.SeizureRescueDoseCreate
import dev.healthlog.android.models.seizures.SeizureRescueDoseDTO
import dev.healthlog.android.models.seizures.SeizureRescueEffect
import dev.healthlog.android.models.seizures.SeizureRescueRoute
import dev.healthlog.android.models.seizures.SeizureTypeDTO
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.services.RecordFiling
import dev.healthlog.android.stores.SeizuresStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant

/** What the form of a rescue dose edits. */
data class SeizureRescueDoseDraft(
    val planMedicationId: String?,
    val planMedicationName: String,
    val medicationName: String,
    val amount: String,
    val unit: String,
    val route: SeizureRescueRoute?,
    val givenAt: Instant,
    val effect: SeizureRescueEffect,
) {
    /** Still the medication of the plan: the dose goes to that one. */
    val usesPlan: Boolean get() = planMedicationId != null && medicationName.trimmingWhitespaces() == planMedicationName

    val parsedAmount: Double? get() = LocaleDecimalParser.parse(amount)

    val isValid: Boolean
        get() = (medicationName.trimmingWhitespaces().isNotEmpty() || usesPlan) && (amount.trimmingWhitespaces().isEmpty() || (parsedAmount ?: 0.0) > 0)

    val body: SeizureRescueDoseCreate
        get() = SeizureRescueDoseCreate(
            medicationId = planMedicationId.takeIf { usesPlan },
            medicationName = if (usesPlan) null else medicationName.trimmingWhitespaces(),
            doseAmount = parsedAmount,
            doseUnit = unit.trimmingWhitespaces().ifEmpty { null },
            route = route,
            givenAt = SeizureDateFormat.wire(givenAt),
            effect = effect,
        )

    companion object {
        fun of(plan: SeizureTypeDTO?, givenAt: Instant) = SeizureRescueDoseDraft(
            planMedicationId = plan?.rescueMedicationId,
            planMedicationName = plan?.rescueMedicationName ?: "",
            medicationName = plan?.rescueMedicationName ?: "",
            amount = RecordedNumber.entryText(plan?.rescueDoseAmount),
            unit = plan?.rescueDoseUnit ?: "",
            route = plan?.rescueRoute,
            givenAt = givenAt,
            effect = SeizureRescueEffect.unknown,
        )
    }
}

/**
 * The save of a rescue dose. A dose given takes no new drug, amount or time, so
 * one an earlier try had filed with other text is replaced: the dose the form
 * shows is recorded first and only then the outdated one goes. The other way
 * round, a connection lost in between left no dose at all.
 */
class RescueDoseFiling {
    private var filing = RecordFiling<SeizureRescueDoseCreate, SeizureRescueDoseDTO>()
    private var current: SeizureRescueDoseDTO? = null
    private val outdated = mutableListOf<SeizureRescueDoseDTO>()

    /** True once the server has the dose of [body] and no older try of it. */
    suspend fun save(
        body: SeizureRescueDoseCreate,
        add: suspend (SeizureRescueDoseCreate, CreateAttempt<SeizureRescueDoseCreate>) -> SeizureRescueDoseDTO?,
        remove: suspend (SeizureRescueDoseDTO) -> Boolean,
    ): Boolean {
        val saved = filing.save(body, create = add, amend = { landed ->
            outdated += landed
            filing = RecordFiling()
            filing.save(body, create = add, amend = { it })
        }) ?: return false
        current?.let { if (it.id != saved.id) outdated += it }
        current = saved
        while (outdated.isNotEmpty()) {
            if (!remove(outdated.last())) return false
            outdated.removeAt(outdated.lastIndex)
        }
        return true
    }
}

/** The `@State` of [SeizureRescueDoseSheet] and its save. */
class SeizureRescueDoseSheetState(private val store: SeizuresStore, private val event: SeizureEventDTO) {
    var draft by mutableStateOf(SeizureRescueDoseDraft.of(plan = store.diary?.type(id = event.typeProfileId), givenAt = event.onsetDate ?: HLClock.now()))
    private val filing = RescueDoseFiling()
    var saveError: String? by mutableStateOf(null)
        private set

    suspend fun save(): Boolean {
        saveError = null
        if (filing.save(draft.body, add = { body, attempt -> store.addRescueDose(event.id, body, attempt) }, remove = store::deleteRescueDose)) return true
        saveError = store.lastError ?: localized("seizures.saveError")
        return false
    }
}

/** Adds a rescue dose to a seizure that is noted. It opens with what the plan of the type says. */
@Composable
fun SeizureRescueDoseSheet(
    store: SeizuresStore,
    event: SeizureEventDTO,
    state: SeizureRescueDoseSheetState = remember { SeizureRescueDoseSheetState(store, event) },
) = with(state) {
    HLSheetScaffold(localizedString("seizures.rescue.add"), action = HLSheetAction.add(isEnabled = draft.isValid) { save() }, isDirty = true) {
        HLForm {
            Section(
                header = { HLSectionHeader(localizedString("seizures.rescue.medication")) },
                footer = if (draft.usesPlan) { { Text(localizedString("seizures.rescue.fromPlan")) } } else null,
            ) {
                TextField(
                    localizedString("seizures.rescue.medicationPlaceholder"), draft.medicationName, { draft = draft.copy(medicationName = it) },
                    Modifier.testTag("seizures.rescue.medicationName"),
                )
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
                    TextField(
                        localizedString("seizures.rescue.dose"), draft.amount, { draft = draft.copy(amount = it) }, Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    TextField(localizedString("seizures.rescue.unit"), draft.unit, { draft = draft.copy(unit = it) }, Modifier.weight(1f))
                }
                WordOrNonePicker(localizedString("seizures.rescue.route"), draft.route, { draft = draft.copy(route = it) }, SeizureRescueRoute.choices)
            }
            Section(footer = { Text(localizedString("seizures.rescue.intakeHint")) }) {
                DatePicker(draft.givenAt, { draft = draft.copy(givenAt = it) }, latest = HLClock.now().addingTimeInterval(300.0)) {
                    HLRowTitle(localizedString("seizures.rescue.givenAt"))
                }
                WordPicker(localizedString("seizures.rescue.effect"), draft.effect, { draft = draft.copy(effect = it) }, SeizureRescueEffect.choices)
            }
            saveError?.let { Section { HLFormErrorText(it) } }
        }
    }
}
