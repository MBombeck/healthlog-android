package dev.healthlog.android.services

import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.recordFromReminderReturningReceipt
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.showOwnDoses
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.ExternalTakeLog
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException

/**
 * What a button in a reminder does. The dose is stored on the phone first and
 * counts as answered here, then the notification goes, then it is sent. Ended
 * anywhere in between, the dose is either still in the shade or on its way, and
 * never neither. The server may take longer than Android lets a button work, so
 * nothing this phone has to know waits for it.
 */
class DoseActions(
    private val repository: MedicationsRepository,
    private val outbox: OutboxQueue,
    private val reminders: DoseReminders,
    private val notification: DoseNotification,
    private val takes: ExternalTakeLog,
    /** What the server said it can do. */
    private val capabilities: UserDefaults,
    /** A page that is open below the shade shows the dose as answered. */
    private val showOwnDoses: () -> Unit,
) {
    constructor(container: AppContainer, reminders: DoseReminders) : this(container.medicationsRepo, container.outbox, reminders, reminders.notification, container.externalTakeLog, container.defaults, { container.showOwnDoses() })

    /** [answerID] belongs to the notification: a second tap on it is the same answer and records nothing more. */
    suspend fun perform(button: DoseNotification.Button, doseKey: String, answerID: String) {
        val alarm = reminders.rung(doseKey) ?: return tellNotSaved(button, doseKey)
        when (button) {
            DoseNotification.Button.snooze -> reminders.snooze(alarm)
            DoseNotification.Button.take -> record(alarm, IntakeStatus.taken, answerID)
            DoseNotification.Button.skip -> record(alarm, IntakeStatus.skipped, answerID)
        }
    }

    /** The buttons of a dose this phone no longer knows. Somebody pressed one and relies on it. */
    private fun tellNotSaved(button: DoseNotification.Button, doseKey: String) {
        if (button == DoseNotification.Button.snooze) return
        HLLog.notifications.error("A dose from a reminder is not known any more")
        notification.withdraw(doseKey)
        notification.showNotSaved()
    }

    private suspend fun record(alarm: DoseAlarm, status: IntakeStatus, answerID: String) {
        if (!answering.add(answerID)) return
        val booking = alarm.booking()
        val now = HLClock.now()
        val pin = booking.pin ?: if (status == IntakeStatus.taken) reminders.pinBeforeTheWindow(alarm, booking.scheduledFor, takenAt = now) else null
        // As on iOS: a server that keeps a late dose on its slot is told the moment of the tap.
        val takenAt = if (pin == null) MedicationTakeInstant.takenAt(slot = booking.scheduledFor, now = now, defaults = capabilities) else now
        /** The next time the app opens it offers to take it back. */
        fun note(binding: ExternalTakeLog.Binding?) {
            if (status != IntakeStatus.taken) return
            val source = if (alarm.isCritical) ExternalTakeLog.Source.alarm else ExternalTakeLog.Source.notification
            takes.record(alarm.medicationId, booking.scheduledFor, source, binding, takenAt)
        }
        var isStored = false
        fun stored() {
            isStored = true
            reminders.withdraw(alarm)
            note(ExternalTakeLog.Binding(rowID = null, idempotencyKey = answerID))
            reminders.rearm(ReminderLog.Cause.change)
            reminders.sendSoon()
            showOwnDoses()
        }
        try {
            // The process ended after the dose was stored and before the notification went.
            if (outbox.hasLiveOperation(idempotencyKey = answerID)) return stored()
            val receipt = repository.recordFromReminderReturningReceipt(
                medicationId = alarm.medicationId,
                scheduledFor = booking.scheduledFor,
                status = status,
                takenAt = takenAt,
                forceSlotInstant = pin,
                operationID = UUID.fromString(answerID),
                idempotencyKey = IdempotencyKey(answerID),
                onPersisted = { stored() },
            )
            note(ExternalTakeLog.Binding.forCommit(error = null, receipt, answerID))
            // Filed as an extra dose it leaves the one that rang open. Otherwise it goes, also when the phone could not store it but the server has it.
            if (receipt?.slot?.isExtraDose == true) reminders.showAgain(alarm) else reminders.withdraw(alarm)
        } catch (already: MedicationAlreadyTaken) {
            takes.forget(answerID)
            reminders.withdraw(alarm)
            notification.showAlreadyTaken(already)
        } catch (cancellation: CancellationException) {
            // Its time ran out. What is stored is on its way; anything else can be tapped again.
            if (!isStored) answering.remove(answerID)
            throw cancellation
        } catch (error: HLError) {
            // Waiting, it goes out with the next connection. Stored nowhere, the notification still stands and can be tapped again.
            if (!error.shouldPersistToOutbox) {
                answering.remove(answerID)
                takes.forget(answerID)
                HLLog.notifications.error("A dose from a reminder was refused: ${error.logLabel}")
                val reason = if (error is HLError.NotPersisted) localized("med.action_not_saved.title") else error.userFacingDescription
                // The medication is gone, and the reminder with it.
                if (!reminders.showAgain(alarm, reason)) notification.showNotSaved()
            }
        }
        reminders.rearm(ReminderLog.Cause.change)
    }

    private companion object {
        /** The answers on their way or given, as long as the process lives. A later process finds the row in the outbox or the key on the server. */
        val answering: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
