package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.displaySchedule
import dev.healthlog.android.repositories.MedicationPlanRows
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.planRows
import dev.healthlog.android.stores.replacePlan
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/**
 * The schedules of a medication with more than one rhythm: one row each with
 * its rhythm and times. A tap opens it, "Another schedule" adds one. The rows
 * are read from the server when the editor opens, because the write replaces all
 * of them; until then, and without a connection, they stand here to be read.
 *
 * A row is saved on its own page and applies at once, before the rest of the
 * form: the sheet never rebuilds these rows itself.
 */
@Composable
fun MedicationPlanRowsSection(medication: Medication, store: MedicationsStore, onChanged: () -> Unit = {}) {
    val model = remember(medication.id) { MedicationPlanRowsModel() }
    val stack = LocalHlSheetStack.current
    val addTitle = localizedString("med.plan.add")
    val editTitle = localizedString("med.plan.edit.title")
    LaunchedEffect(medication.id) { model.load(medication.id, store = store) }
    // The rows as the server has them now, else as the app knows them.
    val entries = model.plan?.rows?.map { ScheduleEntry.fromDTO(it, oneShot = false) } ?: medication.displaySchedule.entries
    Section(
        header = { HLSectionHeader(localizedString("med.schedule.cadence.section")) },
        footer = if (model.isUnavailable) ({ Text(localizedString("med.plan.offline"), HLTextRole.note) }) else null,
    ) {
        for ((index, entry) in entries.withIndex()) {
            key(index) {
                if (model.isEditable && entry.cadence != Cadence.AsNeeded) {
                    HlRowLink(
                        { stack?.push(editTitle) { MedicationPlanRowPage(MedicationPlanRowPage.Target.Row(index), model, onChanged) } },
                        Modifier.testTag("med.plan.row.$index"),
                    ) { RowLabel(index, entry) }
                } else {
                    RowLabel(index, entry)
                }
            }
        }
        if (model.isEditable) {
            HlRowLink(
                { stack?.push(addTitle) { MedicationPlanRowPage(MedicationPlanRowPage.Target.Add, model, onChanged) } },
                Modifier.testTag("med.plan.add"),
            ) { HLRowTitle(addTitle) }
        }
    }
}

@Composable
private fun RowLabel(index: Int, entry: ScheduleEntry) = HLRowLayout(
    MedicationScheduleRows.title(entry, index = index),
    Modifier.semantics(mergeDescendants = true) {},
    subtitle = MedicationScheduleRows.detail(entry),
)

/** The rows while the editor is open, and the writes on them. */
class MedicationPlanRowsModel {
    var plan: MedicationPlanRows? by mutableStateOf(null)
        private set
    var isUnavailable by mutableStateOf(false)
        private set
    var isWorking by mutableStateOf(false)
        private set

    private var store: MedicationsStore? = null
    private var medicationID: String? = null

    val isEditable: Boolean
        get() = plan?.canBeReplaced == true

    suspend fun load(medicationID: String, store: MedicationsStore) {
        this.store = store
        this.medicationID = medicationID
        try {
            plan = store.planRows(id = medicationID)
            isUnavailable = plan?.canBeReplaced != true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: HLError.Canceled) {
            return
        } catch (_: Exception) {
            isUnavailable = plan == null
        }
    }

    /** Writes one change over the rows the person saw. Null once it is stored, else the sentence for the page. */
    suspend fun write(change: MedicationPlanChange): String? {
        val store = store ?: return null
        val plan = plan ?: return null
        if (isWorking) return null
        isWorking = true
        try {
            this.plan = store.replacePlan(plan.applying(change), over = plan)
            return null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (refusal: MedicationPlanRefusal) {
            return sentence(refusal.reason)
        } catch (error: Exception) {
            // Changed elsewhere: the page shows the rows as they are now.
            val id = medicationID
            if (error is HLError.WriteConflictUnresolved && id != null) this.plan = tryOrNull { store.planRows(id = id) }
            return sentence(error)
        } finally {
            isWorking = false
        }
    }

    companion object {
        fun sentence(refusal: MedicationPlanRefusal.Reason): String = when (refusal) {
            MedicationPlanRefusal.Reason.clash -> localized("med.plan.error.clash")
            MedicationPlanRefusal.Reason.incomplete, MedicationPlanRefusal.Reason.lastRow -> HLError.NotPersisted("plan").userFacingDescription
        }

        /** A lost connection reads "not saved": nothing here is sent later. */
        fun sentence(error: Exception): String = when (error) {
            is HLError.Network, is HLError.Offline, is HLError.Canceled, is HLError.IdempotencyReplayInFlight ->
                HLError.NotPersisted("plan").userFacingDescription
            is HLError -> error.userFacingDescription
            else -> HLError.NotPersisted("plan").userFacingDescription
        }
    }
}
