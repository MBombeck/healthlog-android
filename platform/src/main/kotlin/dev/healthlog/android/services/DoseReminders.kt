package dev.healthlog.android.services

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.UserManager
import dev.healthlog.android.cache.DoseReminderStore
import dev.healthlog.android.cache.DoseReminderStore.Armed
import dev.healthlog.android.cache.DoseReminderStore.Rung
import dev.healthlog.android.cache.DoseReminderStore.State
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.DoseAlarmPlan
import dev.healthlog.android.models.DoseSnooze
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationReminderDeliveryPolicy
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.repositories.MedicationSnooze
import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import dev.healthlog.android.stores.LocalReminders
import dev.healthlog.android.stores.ReminderSnapshot
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.SensitiveDataBackupExclusion
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The reminders of this phone. One function, [rearm], does everything: it
 * rings what is due, takes back what is settled and sets every alarm anew. A
 * ring, a restart, an update, another clock, another zone, a right that was
 * given, a sync and a change in the app all call it and nothing else.
 *
 * So a lost alarm heals with the next call, and it does not matter which of
 * two events came first.
 */
class DoseReminders(
    private val context: Context,
    private val store: DoseReminderStore,
    private val locked: LockedReminderStore,
    private val log: ReminderLog,
    private val ledger: ResolvedDoseLedger,
    private val scheduler: DoseAlarmScheduler = DoseAlarmScheduler(context),
    internal val notification: DoseNotification = DoseNotification(context),
    private val background: ReminderBackground = ReminderBackground.none,
    private val isUnlocked: () -> Boolean = { context.getSystemService(UserManager::class.java).isUserUnlocked },
) : LocalReminders {
    // MARK: - The one function

    fun rearm(cause: ReminderLog.Cause): Unit = synchronized(lock) {
        if (!isUnlocked()) return rearmLocked(cause)
        val now = HLClock.now()
        val before = store.read()
        val known = Known(before)
        val ringing = before.armed.filter { it.alarm.ringsAt <= now.plusSeconds(1) }
        val rang = ringing.mapNotNull { ring(it, known, cause, now) }
        // What stands in the shade and was answered elsewhere goes.
        // What rang far ahead of now did so on a clock that was wrong. The dose is still to come.
        val rung = (before.rung + rang).filter { it.at > now.addingTimeInterval(-rungKeptFor) && it.at <= now.addingTimeInterval(sameDoseWithin) }
        rung.filter { known.isSettled(it.alarm) || known.medication(it.alarm) == null }.forEach { notification.withdraw(it.alarm) }
        notification.withdrawLocked()

        val snoozes = before.snoozes.filter { it.until > now && !known.isSettled(it.alarm) }
        val alreadyRang = rung.mapTo(mutableSetOf()) { it.alarm.key }
        // A clock that was set back a little must not ring for the same dose a second time.
        val alarms = DoseAlarmPlan.plan(known.medications, now, HLClock.zone(), known.accountTimeZone, known.resolved, snoozes).filter { it.key !in alreadyRang }
        // Two doses at the same time are one alarm: a sleeping phone lets an app ring once in nine minutes only.
        val ids = before.armed.associate { it.alarm.ringsAt to it.id }
        val moments = alarms.groupBy { it.ringsAt }.map { (at, doses) -> Moment(at, ids[at] ?: UUID.randomUUID().toString(), doses) }
        val kept = moments.mapTo(mutableSetOf()) { it.id }
        // Written before anything is set: an alarm the file does not know would ring for nothing.
        val armed = moments.flatMap { moment -> moment.doses.map { Armed(it, moment.id, ReminderLog.Way.inexact) } }
        store.write(before.copy(armed = armed, rung = rung, snoozes = snoozes))
        locked.write(moments.map { LockedReminder(it.at, it.id) })
        before.armed.map { it.id }.distinct().filter { it !in kept }.forEach(scheduler::cancel)
        val ways = moments.associate { it.id to scheduler.set(it.id, it.at, isCritical = it.doses.any(DoseAlarm::isCritical)) }
        store.write(before.copy(armed = armed.map { it.copy(way = ways.getValue(it.id)) }, rung = rung, snoozes = snoozes))
    }

    private data class Moment(val at: Instant, val id: String, val doses: List<DoseAlarm>)

    /** Null when nothing appeared. */
    private fun ring(armed: Armed, known: Known, cause: ReminderLog.Cause, now: Instant): Rung? {
        val alarm = armed.alarm
        val medication = known.medication(alarm)
        val rangLocked = log.read().any { it.planned == alarm.ringsAt && it.outcome == ReminderLog.Outcome.shownLocked }
        val outcome = when {
            medication == null || known.isSettled(alarm) -> ReminderLog.Outcome.settled
            now > maxOf(alarm.closesAt, alarm.ringsAt.addingTimeInterval(lateRing)) -> ReminderLog.Outcome.missed
            !notification.isAllowed -> ReminderLog.Outcome.blocked
            else -> ReminderLog.Outcome.shown
        }
        // The neutral one has been noted already, and it made the noise.
        if (!rangLocked) note(alarm.ringsAt, now, armed.way, cause, outcome, alarm)
        if (medication == null || outcome == ReminderLog.Outcome.settled) return null
        if (outcome == ReminderLog.Outcome.shown) notification.show(alarm, medication, quietly = rangLocked)
        return Rung(alarm, now)
    }

    /** Nobody has unlocked the phone since it started. Only the moments are known. */
    private fun rearmLocked(cause: ReminderLog.Cause) {
        val now = HLClock.now()
        val reminders = locked.read()
        val (due, ahead) = reminders.partition { it.at <= now.plusSeconds(1) }
        for (reminder in due) {
            val isLate = now > reminder.at.addingTimeInterval(lateRing)
            val outcome = when {
                isLate -> ReminderLog.Outcome.missed
                !notification.isAllowed -> ReminderLog.Outcome.blocked
                else -> ReminderLog.Outcome.shownLocked
            }
            // One that came too late is left to the first unlock, which knows how long the dose stays open.
            if (isLate) continue
            note(reminder.at, now, null, cause, outcome)
            // In any case: so early the phone may not know yet what it allows, and it drops what it does not.
            notification.showLocked()
        }
        locked.write(ahead)
        ahead.forEach { scheduler.set(it.id, it.at, isCritical = false) }
    }

    private fun note(planned: Instant, now: Instant, way: ReminderLog.Way?, cause: ReminderLog.Cause, outcome: ReminderLog.Outcome, alarm: DoseAlarm? = null) =
        log.note(ReminderLog.Entry(planned, now, way, cause, outcome, isCritical = alarm?.isCritical == true, isSnoozed = alarm?.isSnoozed == true))

    /** What is known when the network says nothing: the last list, and what this phone recorded since. */
    private inner class Known(state: State) {
        val accountTimeZone: ZoneId = state.accountTimeZone?.let { tryOrNull { ZoneId.of(it) } } ?: HLClock.zone()
        private val own = ledger.entries(recordedAfter = state.resolvedAt)
        private val reopened = ledger.reopenings().filter { it.speaks(after = state.resolvedAt) }
        val medications: List<Medication> = DoseAlarmPlan.applyingOwnTakes(state.medications, own)
        val resolved: List<ResolvedSlot> =
            (state.resolved + state.resolvedBeyondToday).filter { slot -> reopened.none { it.isSameSlot(slot.medicationId, slot.scheduledAt) } } + own.map { ResolvedSlot(it.medicationId, it.slotAt) }

        /** Null: the medication is gone, or reminds of nothing any more. */
        fun medication(alarm: DoseAlarm): Medication? =
            medications.firstOrNull { it.id == alarm.medicationId && MedicationReminderDeliveryPolicy.plansLocalReminder(it) }

        fun isSettled(alarm: DoseAlarm): Boolean = DoseAlarmPlan.isResolved(alarm, resolved, HLClock.zone(), accountTimeZone)
    }

    // MARK: - From the app

    override suspend fun update(snapshot: ReminderSnapshot) = withContext(Dispatchers.Default) {
        synchronized(lock) {
            val before = store.read().takeIf { it.ownerID == snapshot.ownerID } ?: State().also { forget() }
            store.write(
                before.copy(
                    ownerID = snapshot.ownerID,
                    accountTimeZone = snapshot.accountTimeZone.id,
                    medications = snapshot.medications.filter(MedicationReminderDeliveryPolicy::plansLocalReminder).map(::needed),
                    resolved = snapshot.resolved ?: before.resolved,
                    resolvedAt = if (snapshot.resolved != null) snapshot.resolvedAt ?: HLClock.now() else before.resolvedAt,
                    resolvedBeyondToday = snapshot.resolvedBeyondToday ?: before.resolvedBeyondToday,
                    lowSupply = LowSupplyAlert.reconcile(snapshot.medications, before.lowSupply, notification),
                ),
            )
            rearm(ReminderLog.Cause.change)
        }
        background.keepRefreshing(snapshot.medications.isNotEmpty())
    }

    /** No more than a ring needs lies in the file. */
    private fun needed(medication: Medication): Medication = medication.copy(note = null, related = null, ingredients = null)

    override suspend fun replan() = withContext(Dispatchers.Default) { rearm(ReminderLog.Cause.change) }

    override suspend fun appOpened() = withContext(Dispatchers.Default) { rearm(ReminderLog.Cause.launch) }

    override suspend fun clear() = withContext(Dispatchers.Default) {
        synchronized(lock) { forget() }
        background.keepRefreshing(false)
    }

    override suspend fun sayThatTheSessionEnded() = notification.showSessionEnded()

    /** Nothing of the account stays: no alarm, no notification, no file. */
    private fun forget() {
        (store.read().armed.map { it.id } + locked.read().map { it.id }).distinct().forEach(scheduler::cancel)
        notification.withdrawAll()
        store.clearOnLogout()
        locked.clearOnLogout()
        log.clear()
    }

    // MARK: - From a button

    /** The dose of a notification, or null when the account has changed since. */
    fun rung(doseKey: String): DoseAlarm? = synchronized(lock) { store.read().rung.lastOrNull { it.alarm.doseKey == doseKey }?.alarm }

    fun withdraw(alarm: DoseAlarm) = notification.withdraw(alarm)

    /** The dose was refused and is as open as before. */
    fun showAgain(alarm: DoseAlarm) {
        val medication = synchronized(lock) { Known(store.read()).medication(alarm) } ?: return
        notification.show(alarm, medication, quietly = true)
    }

    /** Later, by the span the account has set. A second tap on another ring of the same dose replaces the first. */
    fun snooze(alarm: DoseAlarm, now: Instant = HLClock.now()) = synchronized(lock) {
        val until = now.addingTimeInterval(MedicationSnooze.interval).truncatedTo(ChronoUnit.SECONDS)
        val state = store.read()
        store.write(state.copy(snoozes = state.snoozes.filter { it.alarm.doseKey != alarm.doseKey } + DoseSnooze(alarm, until)))
        notification.withdraw(alarm)
        rearm(ReminderLog.Cause.change)
    }

    // MARK: - For the pages

    private val reader = ReminderAccessReader(context)

    override fun access(): ReminderAccess = reader.read()

    override val asksForNotifications: Boolean
        get() = reader.asksForNotifications

    override fun fix(obstacle: ReminderAccess.Obstacle): Intent = reader.fix(obstacle)

    override fun notificationSettings(): Intent = reader.notificationSettings()

    override suspend fun accessChanged() = withContext(Dispatchers.Default) { rearm(ReminderLog.Cause.access) }

    override suspend fun next(): Instant? = withContext(Dispatchers.Default) {
        synchronized(lock) { store.read().armed.minOfOrNull { it.alarm.ringsAt } }
    }

    override suspend fun logEntries(): List<ReminderLog.Entry> = withContext(Dispatchers.Default) { log.read() }

    override suspend fun logText(): String = withContext(Dispatchers.Default) { log.text(reader.about()) }

    override fun showTest() = notification.showTest()

    companion object {
        /** Seconds a dose may ring late when its own window is shorter: the phone was off, or its clock was wrong. */
        internal const val lateRing = 60.0 * 60

        /** Seconds a clock may go back over a dose that rang and still mean the same dose. */
        internal const val sameDoseWithin = 2.0 * 60 * 60

        /** Seconds. As long as a notification may stand and still be taken back. */
        internal const val rungKeptFor = 48.0 * 60 * 60

        /** An alarm, a button and the app may come at the same time, and they share the files. */
        private val lock = Any()

        @SuppressLint("StaticFieldLeak") // Holds the application, which lives as long as the process.
        @Volatile
        private var shared: DoseReminders? = null

        /** Needs no container, and so no key and no database: an alarm rings with what lies in the files. */
        fun of(context: Context): DoseReminders = shared ?: synchronized(lock) {
            shared ?: open(context.applicationContext).also { shared = it }
        }

        private fun open(context: Context) = DoseReminders(
            context = context,
            store = DoseReminderStore(directory(context).resolve(DoseReminderStore.filename)),
            locked = LockedReminderStore.open(context),
            log = LockedReminderStore.log(context),
            ledger = ResolvedDoseLedger(directory(context).resolve(ResolvedDoseLedger.filename)),
            background = WorkManagerReminders(context),
        )

        private fun directory(context: Context) = SensitiveDataBackupExclusion.prepareDirectory(context)
    }
}
