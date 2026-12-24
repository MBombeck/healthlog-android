package dev.healthlog.android.services

import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.ReminderIntakeReceipt
import dev.healthlog.android.repositories.recordFromReminderReturningReceipt
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.widgetshared.ExternalTakeLog
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * What a button in a reminder does. The dose is stored on the phone first,
 * then the notification goes, then it is sent. Ended anywhere in between, the
 * dose is either still in the shade or on its way, and never neither.
 */
class DoseActions(
    private val repository: MedicationsRepository,
    private val outbox: OutboxQueue,
    private val reminders: DoseReminders,
    private val notification: DoseNotification,
    private val takes: ExternalTakeLog,
) {
    constructor(container: AppContainer, reminders: DoseReminders) : this(container.medicationsRepo, container.outbox, reminders, reminders.notification, container.externalTakeLog)

    /** [answerID] belongs to the notification: a second tap on it is the same answer and records nothing more. */
    suspend fun perform(button: DoseNotification.Button, doseKey: String, answerID: String) {
        val alarm = reminders.rung(doseKey) ?: return
        when (button) {
            DoseNotification.Button.snooze -> reminders.snooze(alarm)
            DoseNotification.Button.take -> record(alarm, IntakeStatus.taken, answerID)
            DoseNotification.Button.skip -> record(alarm, IntakeStatus.skipped, answerID)
        }
    }

    private suspend fun record(alarm: DoseAlarm, status: IntakeStatus, answerID: String) {
        if (!answering.add(answerID)) return
        // The process ended after the dose was stored and before the notification went.
        if (outbox.hasLiveOperation(idempotencyKey = answerID)) return reminders.withdraw(alarm)
        val booking = alarm.booking()
        /** The next time the app opens it offers to take it back. */
        fun note(error: HLError?, receipt: ReminderIntakeReceipt?) {
            if (status != IntakeStatus.taken) return
            val source = if (alarm.isCritical) ExternalTakeLog.Source.alarm else ExternalTakeLog.Source.notification
            takes.record(alarm.medicationId, booking.scheduledFor, source, ExternalTakeLog.Binding.forCommit(error, receipt, answerID))
        }
        try {
            val receipt = repository.recordFromReminderReturningReceipt(
                medicationId = alarm.medicationId,
                scheduledFor = booking.scheduledFor,
                status = status,
                takenAt = booking.takenAt(now = HLClock.now()),
                forceSlotInstant = booking.pin,
                operationID = UUID.fromString(answerID),
                idempotencyKey = IdempotencyKey(answerID),
                onPersisted = { reminders.withdraw(alarm) },
            )
            note(error = null, receipt = receipt)
            // The phone could not store it, but the server has it.
            reminders.withdraw(alarm)
        } catch (already: MedicationAlreadyTaken) {
            reminders.withdraw(alarm)
            notification.showAlreadyTaken(already)
        } catch (error: HLError) {
            note(error, receipt = null)
            // Waiting, it goes out with the next connection. Stored nowhere, the notification still stands and can be tapped again.
            if (!error.shouldPersistToOutbox) {
                answering.remove(answerID)
                if (error !is HLError.NotPersisted) {
                    HLLog.notifications.error("A dose from a reminder was refused: ${error.logLabel}")
                    reminders.showAgain(alarm)
                }
            }
        }
        reminders.rearm(ReminderLog.Cause.change)
    }

    private companion object {
        /** The answers on their way or given, as long as the process lives. A later process finds the row in the outbox or the key on the server. */
        val answering: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
