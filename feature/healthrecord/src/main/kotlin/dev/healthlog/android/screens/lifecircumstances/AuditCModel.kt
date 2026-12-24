package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.lifecircumstances.AuditCInstrument
import dev.healthlog.android.repositories.AuditCSubmission
import dev.healthlog.android.stores.LifeCircumstancesStore
import dev.healthlog.android.stores.auditC
import dev.healthlog.android.stores.removeAuditC
import dev.healthlog.android.stores.removeLegacyAlcohol
import dev.healthlog.android.stores.submitAuditC
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException

/** The questionnaire while it is filled in, and the removals of earlier entries. */
class AuditCModel {
    /** Says a sentence through the screen reader. The page sets it while it is there, the model outlives it. */
    var announce: (String) -> Unit = {}

    var isFormOpen by mutableStateOf(false)

    /** The points of each question, null while it is open. */
    var answers: List<Int?> by mutableStateOf(emptyList())
        private set
    var isSubmitting by mutableStateOf(false)
        private set
    var submitError: String? by mutableStateOf(null)
        private set

    /** The entry whose removal was asked for. */
    var confirmingRemovalID: String? by mutableStateOf(null)
    var removingID: String? by mutableStateOf(null)
        private set
    var removeError: String? by mutableStateOf(null)
        private set

    /** The try that failed. A second one sends the same entry. */
    var pending: AuditCSubmission? by mutableStateOf(null)
        private set

    /** The wording the answers were given to. */
    private var answeredLocale: String? = null

    fun open(instrument: AuditCInstrument) {
        if (answeredLocale != instrument.locale || answers.size != instrument.items.size) startOver(instrument)
        submitError = null
        isFormOpen = true
    }

    fun cancel() {
        isFormOpen = false
        submitError = null
        answers = answers.map { null }
        pending = null
    }

    fun select(value: Int, item: Int) {
        if (item !in answers.indices || isSubmitting) return
        answers = answers.mapIndexed { index, old -> if (index == item) value else old }
    }

    fun answer(index: Int): Int? = answers.getOrNull(index)

    val isComplete: Boolean get() = answers.isNotEmpty() && answers.all { it != null }

    /** True when the entry is stored. */
    suspend fun submit(instrument: AuditCInstrument, store: LifeCircumstancesStore, now: Instant = HLClock.now(), timeZone: ZoneId = HLClock.zone()): Boolean {
        if (isSubmitting || !isComplete || answers.size != instrument.items.size || answeredLocale != instrument.locale) return false
        val items = answers.filterNotNull()
        val submission = pending?.takeIf { it.items == items && it.locale == instrument.locale } ?: AuditCSubmission(
            items = items,
            takenAt = now,
            timeZone = timeZone.id,
            locale = instrument.locale,
            externalId = UUID.randomUUID().toString(),
        )
        pending = submission
        isSubmitting = true
        submitError = null
        try {
            store.submitAuditC(submission)
            pending = null
            isFormOpen = false
            answers = answers.map { null }
            announce(localized("life.auditC.saved"))
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            submitError = submitMessage(error)
            if (error is HLError.Server && error.status == 422) {
                // Not stored, so the next try is a new entry. When the page now offers another wording, the answers were given to one that is gone.
                pending = null
                store.load()
                store.auditC?.instrument?.takeIf { it.locale != submission.locale }?.let(::startOver)
            }
            return false
        } finally {
            isSubmitting = false
        }
    }

    private fun startOver(instrument: AuditCInstrument) {
        answers = List(instrument.items.size) { null }
        answeredLocale = instrument.locale
        pending = null
    }

    fun askRemoval(id: String) {
        removeError = null
        confirmingRemovalID = id
    }

    suspend fun remove(id: String, store: LifeCircumstancesStore) {
        if (removingID != null) return
        removingID = id
        removeError = null
        try {
            store.removeAuditC(id)
            confirmingRemovalID = null
            announce(localized("life.auditC.removed"))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // Gone already, by another device. The page was read again and shows it.
            if (error is HLError.Server && error.status == 404) confirmingRemovalID = null else removeError = localized("life.auditC.removeError")
        } finally {
            removingID = null
        }
    }

    /** The removal of the earlier word was asked for. */
    var isConfirmingLegacyRemoval by mutableStateOf(false)
    var isRemovingLegacy by mutableStateOf(false)
        private set
    var legacyRemoveError: String? by mutableStateOf(null)
        private set

    fun askLegacyRemoval() {
        legacyRemoveError = null
        isConfirmingLegacyRemoval = true
    }

    suspend fun removeLegacy(store: LifeCircumstancesStore) {
        if (isRemovingLegacy) return
        isRemovingLegacy = true
        legacyRemoveError = null
        try {
            store.removeLegacyAlcohol()
            isConfirmingLegacyRemoval = false
            announce(localized("life.auditC.legacy.removed"))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            if (store.legacyAlcohol == null) isConfirmingLegacyRemoval = false else legacyRemoveError = localized("life.auditC.legacy.removeError")
        } finally {
            isRemovingLegacy = false
        }
    }

    companion object {
        fun submitMessage(`for`: Exception): String = when {
            `for` is HLError.Server && `for`.status == 422 -> localized("life.auditC.error.invalid")
            `for` is HLError.RateLimited || `for` is HLError.Server && `for`.status == 429 -> localized("life.auditC.error.rateLimited")
            `for` is HLError && (`for` is HLError.Network || `for` is HLError.Offline) -> `for`.userFacingDescription
            else -> localized("life.auditC.saveError")
        }
    }
}
// inlined: isConnectivity: submitMessage
