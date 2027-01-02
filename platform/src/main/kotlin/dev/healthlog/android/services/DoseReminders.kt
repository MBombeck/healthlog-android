package dev.healthlog.android.services

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.UserManager
import dev.healthlog.android.cache.DoseReminderStore
import dev.healthlog.android.cache.DoseReminderStore.Armed
import dev.healthlog.android.cache.DoseReminderStore.Mood
import dev.healthlog.android.cache.DoseReminderStore.Rung
import dev.healthlog.android.cache.DoseReminderStore.State
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.models.DeviceZoneHistory
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.DoseAlarmPlan
import dev.healthlog.android.models.DoseSnooze
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationNextDose
import dev.healthlog.android.models.MedicationReminderDeliveryPolicy
import dev.healthlog.android.models.NamedDoses
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.models.windowOpens
import dev.healthlog.android.repositories.DoseTakeRule
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationSnooze
import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeContent
import dev.healthlog.android.stores.LocalReminders
import dev.healthlog.android.stores.MoodReminder
import dev.healthlog.android.stores.ReminderSnapshot
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.SensitiveDataBackupExclusion
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.MedicationReminderClock
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
    /** After every change of what is planned or answered. */
    private val changed: () -> Unit = {},
    private val sound: AlarmSound = PhoneAlarmSound(context),
    /** How long the phone gets to start its own sound. */
    private val patience: Duration = 2.seconds,
    private val isUnlocked: () -> Boolean = { context.getSystemService(UserManager::class.java).isUserUnlocked },
) : LocalReminders {
    // MARK: - The one function

    fun rearm(cause: ReminderLog.Cause) {
        synchronized(lock) { arm(cause) }
        changed()
    }

    private fun arm(cause: ReminderLog.Cause) {
        if (!isUnlocked()) return rearmLocked(cause)
        val now = HLClock.now()
        val before = store.readOrNull() ?: return rearmUnread(cause)
        notification.withdrawUnreadable()
        val known = Known(before)
        val ringing = before.armed.filter { it.alarm.ringsAt <= now.plusSeconds(1) }
        val rang = ringing.mapNotNull { ring(it, known, cause, now) }
        val past = ringLate(before.rung, known, cause, now)
        val shade = notification.shadeID
        val shown = notification.shown()
        // A restart and an update empty the shade without a word. What somebody wiped away stays away.
        val wasEmptied = before.shade != null && before.shade != shade
        fun stood(rung: Rung) = rung.alarm.doseKey in shown || rung in rang && rung.stands || wasEmptied && rung.stands
        val (remembered, gone) = (past + rang).partition {
            // What rang far ahead of now did so on a clock that was wrong. The dose is still to come.
            it.at <= now.addingTimeInterval(sameDoseWithin) && (it.at > now.addingTimeInterval(-rungKeptFor) || stood(it))
        }
        // The buttons of a notification this phone no longer knows would do nothing.
        gone.filter { past -> remembered.none { it.alarm.doseKey == past.alarm.doseKey } }.forEach { notification.withdraw(it.alarm) }
        // Answered or wiped away once, it is never rung for again, also when the answer is refused and it comes back.
        var rung = remembered.map { past -> (known.isOpen(past.alarm) && stood(past)).let { past.copy(stands = it, unheardSince = past.unheardSince.takeIf { _ -> it }) } }
        for ((doseKey, last) in rung.associateBy { it.alarm.doseKey }) {
            val medication = known.medication(last.alarm)
            when {
                // Answered elsewhere, or there is nothing to remind of any more.
                medication == null || known.isSettled(last.alarm) -> notification.withdraw(last.alarm)
                // A critical dose goes on ringing while it is due. Everything else made its noise before.
                wasEmptied && last.stands && doseKey !in shown && rang.none { it.alarm.doseKey == doseKey } ->
                    if (notification.show(last.alarm, medication, quietly = !last.alarm.isCritical || now >= last.alarm.closesAt)) {
                        rung = rung.map { if (it == last) it.copy(unheardSince = now) else it }
                    }
            }
        }
        notification.withdrawLocked()

        // Kept although the dose is settled: an undo opens it again, and it still rings when the person asked for it.
        val snoozes = before.snoozes.filter { it.until > now }
        val alreadyRang = rung.mapTo(mutableSetOf()) { it.alarm.key }
        // A clock that was set back a little must not ring for the same dose a second time.
        val zones = DeviceZoneHistory.travels(to = HLClock.deviceZone(), now = now, known = before.deviceZone)
        val alarms = DoseAlarmPlan.plan(known.medications, now, HLClock.deviceZone(), known.accountTimeZone, zones.travels, known.resolved, snoozes, before.named).filter { it.key !in alreadyRang }
        // Two doses at the same time are one alarm: a sleeping phone lets an app ring once in nine minutes only.
        val ids = before.armed.associate { it.alarm.ringsAt to it.id }
        val moments = alarms.groupBy { it.ringsAt }.map { (at, doses) -> Moment(at, ids[at] ?: UUID.randomUUID().toString(), doses) }
        val kept = moments.mapTo(mutableSetOf()) { it.id }
        // Written before anything is set: an alarm the file does not know would ring for nothing.
        val armed = moments.flatMap { moment -> moment.doses.map { Armed(it, moment.id, ReminderLog.Way.inexact) } }
        val mood = before.mood?.let { MoodReminderAlert.reconcile(it, now, HLClock.deviceZone(), notification) }
        val after = before.copy(armed = armed, rung = rung, snoozes = snoozes, shade = shade, deviceZone = zones, mood = mood)
        store.write(after)
        // The file may be the one before the last. What was set since lies here.
        val standing = locked.read().map { it.id }
        locked.write(moments.map { LockedReminder(it.at, it.id) })
        (before.armed.map { it.id } + standing).distinct().filter { it !in kept }.forEach(scheduler::cancel)
        val ways = moments.associate { it.id to scheduler.set(it.id, it.at, isCritical = it.doses.any(DoseAlarm::isCritical)) }
        store.write(after.copy(armed = armed.map { it.copy(way = ways.getValue(it.id)) }))
        // Set before anybody listens: whatever becomes of this process, the phone tries again.
        nextTry(rung, now)?.let { scheduler.set(unheardID, it, isCritical = true) } ?: scheduler.cancel(unheardID)
        val asksAt = mood?.armedAt ?: return
        // A dose of the same minute rings for both: an older phone that sleeps would hold the second alarm back for nine minutes, and that could be the dose.
        if (moments.any { it.at == asksAt }) scheduler.cancel(MoodReminderAlert.id) else scheduler.set(MoodReminderAlert.id, asksAt, isCritical = false)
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
            !notification.isAllowed(alarm) -> ReminderLog.Outcome.blocked
            else -> ReminderLog.Outcome.shown
        }
        // The neutral one has been noted already, and it made the noise.
        if (!rangLocked) note(alarm.ringsAt, now, armed.way, cause, outcome, alarm)
        if (medication == null || outcome == ReminderLog.Outcome.settled) return null
        val rings = outcome == ReminderLog.Outcome.shown && notification.show(alarm, medication, quietly = rangLocked)
        return Rung(alarm, now, stands = outcome == ReminderLog.Outcome.shown, missed = outcome == ReminderLog.Outcome.missed, unheardSince = now.takeIf { rings })
    }

    // MARK: - Whether it is heard

    private fun isUnheard(rung: Rung, now: Instant) = rung.stands && rung.unheardSince?.let { now < it.addingTimeInterval(triesToBeHeard.last() + 60) } == true

    /** When the phone tries again, later each time. Null after the last try. */
    private fun nextTry(rung: List<Rung>, now: Instant): Instant? =
        rung.filter { isUnheard(it, now) }.mapNotNull { one -> triesToBeHeard.map(checkNotNull(one.unheardSince)::addingTimeInterval).firstOrNull { it > now } }.minOrNull()

    /**
     * The system plays the sound of a critical dose and does not say when it could not. So the phone listens, and the app
     * rings itself when there is nothing to hear and nobody wanted it that way. [rearm] has set the next try already.
     * [asked]: returns once the server was asked, so a dose recorded elsewhere does not ring.
     */
    suspend fun makeHeard(asked: suspend () -> Unit = {}) {
        fun unheard() = synchronized(lock) { store.read().rung.filter { isUnheard(it, HLClock.now()) } }
        if (!isUnlocked() || unheard().isEmpty()) return
        if (sound.wantedSilence() != null || isHeard()) return heard()
        withTimeoutOrNull(patience) { asked() }
        sound.ring(goesOn = { sound.wantedSilence() == null && notification.shown().let { shown -> unheard().any { it.alarm.doseKey in shown } } })
    }

    private suspend fun isHeard(): Boolean = withTimeoutOrNull(patience) {
        while (!sound.isRinging()) delay(100)
        true
    } ?: false

    /** Nothing more has to ring, or not for [doseKey]. */
    private fun heard(doseKey: String? = null) = synchronized(lock) {
        val state = store.readOrNull() ?: return@synchronized
        val rung = state.rung.map { if (doseKey == null || it.alarm.doseKey == doseKey) it.copy(unheardSince = null) else it }
        if (rung != state.rung) store.write(state.copy(rung = rung))
        if (rung.none { it.unheardSince != null }) scheduler.cancel(unheardID)
    }

    /**
     * A dose the phone was off for rings once more, when the server was heard since and still names it. One for each
     * medication, however many were missed. Without an answer nothing rings: it may have been taken elsewhere.
     */
    private fun ringLate(rung: List<Rung>, known: Known, cause: ReminderLog.Cause, now: Instant): List<Rung> {
        val late = rung.filter { it.missed && known.isNamedSince(it.at, it.alarm) && notification.isAllowed(it.alarm) }.distinctBy { it.alarm.medicationId }
        for (dose in late) {
            note(dose.alarm.ringsAt, now, null, cause, ReminderLog.Outcome.shown, dose.alarm)
            notification.show(dose.alarm, checkNotNull(known.medication(dose.alarm)))
        }
        return rung.map { past ->
            if (late.none { it.alarm.medicationId == past.alarm.medicationId }) past else past.copy(missed = false, stands = past.stands || past in late, at = if (past in late) now else past.at, unheardSince = if (past in late && past.alarm.isCritical) now else past.unheardSince)
        }
    }

    /**
     * The file and the one before it are broken. What is set stays and rings without a name, by the moments that lie in
     * a file of their own. The next list of the app plans anew, so the person is asked to open it.
     */
    private fun rearmUnread(cause: ReminderLog.Cause) {
        rearmLocked(cause)
        if (cause != ReminderLog.Cause.launch) notification.showUnreadable()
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
                !notification.isAllowed(NotificationChannels.dose) -> ReminderLog.Outcome.blocked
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
        val accountTimeZone: ZoneId = state.accountTimeZone?.let { tryOrNull { ZoneId.of(it) } } ?: HLClock.deviceZone()
        private val heardAt: Instant? = state.resolvedAt
        private val rung = state.rung
        private val own = ledger.entries(recordedAfter = state.resolvedAt)
        private val reopened = ledger.reopenings().filter { it.speaks(after = state.resolvedAt) }
        val medications: List<Medication> =
            DoseAlarmPlan.applyingOwnTakes(state.medications, own + ledger.extraTakes(recordedAfter = state.resolvedAt), accountTimeZone, HLClock.now())

        /** The doses a plan counted from the last one has moved on from. */
        private val passed = state.medications.zip(medications) { old, new -> old.nextDueAt?.takeIf { it != new.nextDueAt }?.let { ResolvedSlot(old.id, it) } }.filterNotNull()
        val resolved: List<ResolvedSlot> =
            (state.resolved + state.resolvedBeyondToday).filter { slot -> reopened.none { it.isSameSlot(slot.medicationId, slot.scheduledAt) } } + own.map { ResolvedSlot(it.medicationId, it.slotAt) } + passed

        /** Null: the medication is gone, or reminds of nothing any more. */
        fun medication(alarm: DoseAlarm): Medication? =
            medications.firstOrNull { it.id == alarm.medicationId && MedicationReminderDeliveryPolicy.plansLocalReminder(it) }

        fun isSettled(alarm: DoseAlarm): Boolean = DoseAlarmPlan.isResolved(alarm, resolved, HLClock.deviceZone(), accountTimeZone) || isLeftBehind(alarm)

        /** Answered elsewhere on another row, which names no slot. */
        private fun isLeftBehind(alarm: DoseAlarm): Boolean {
            val slot = alarm.slot ?: alarm.occurrence
            return reopened.none { it.isSameSlot(alarm.medicationId, slot) } &&
                medications.any { it.id == alarm.medicationId && MedicationNextDose.isLeftBehind(slot, it) }
        }

        /** The server was read after [at] and names this dose as the one that is open. */
        fun isNamedSince(at: Instant, alarm: DoseAlarm): Boolean {
            val due = medication(alarm)?.nextDueAt ?: return false
            return heardAt != null && heardAt >= at && due.epochSecond / 60 == (alarm.slot ?: alarm.occurrence).epochSecond / 60 && !isSettled(alarm)
        }

        /** Somebody still has to answer it. */
        fun isOpen(alarm: DoseAlarm): Boolean = !isSettled(alarm) && medication(alarm) != null

        /** The server names a later dose of this medication: its card no longer offers this one. */
        fun isPassedOver(alarm: DoseAlarm): Boolean {
            val slot = alarm.slot ?: alarm.occurrence
            val next = medication(alarm)?.nextDueAt ?: return false
            return slot < next.addingTimeInterval(-60.0) && reopened.none { it.isSameSlot(alarm.medicationId, slot) }
        }

        /** What the server called open after its time, as the card shows it. The phone may never have rung for it. */
        fun overdue(): List<DoseAlarm> = medications.mapNotNull { medication ->
            val slot = medication.nextDueAt ?: return@mapNotNull null
            val at = MedicationReminderClock(account = accountTimeZone, device = HLClock.deviceZone()).rings(slot)
            DoseAlarm(medication.id, occurrence = at, ringsAt = at, closesAt = at, slot = slot)
                .takeIf { heardAt != null && isNamedSince(slot, it) && !hasRungSince(medication.id, heardAt) }
        }

        /** Without the server the phone rings on by the plan, and what was open then may be missed by now. */
        private fun hasRungSince(medicationId: String, at: Instant) = rung.any { it.alarm.medicationId == medicationId && it.alarm.occurrence > at }

        /** When the server was last heard, once that is longer ago than the hourly reading explains. */
        val oldSince: Instant? = heardAt?.takeIf { it < HLClock.now().addingTimeInterval(-oldAfter) }
    }

    // MARK: - From the app

    override suspend fun update(snapshot: ReminderSnapshot) = withContext(Dispatchers.Default) {
        synchronized(lock) {
            val stored = store.readOrNull()
            // What was entered beside a list nobody could read joins what is planned. Without that it would pass for all there is.
            if (stored == null && !snapshot.isWholeList) return@synchronized rearm(ReminderLog.Cause.change)
            // Nobody knows which dose an alarm that stands was for. All are set anew below.
            if (stored == null) locked.read().forEach { scheduler.cancel(it.id) }
            val before = (stored ?: State(ownerID = snapshot.ownerID)).takeIf { it.ownerID == snapshot.ownerID } ?: State().also { forget() }
            val told = snapshot.medications.filter(MedicationReminderDeliveryPolicy::plansLocalReminder).map { MedicationNextDose.keepingTheNamedDay(needed(it), before.medications) }
            val others = if (snapshot.isWholeList) emptyList() else before.medications.filter { old -> snapshot.medications.none { it.id == old.id } }
            // "Later" on a page is the same as in a notification. The last word counts, wherever it was said.
            val later = snapshot.snoozes.filter { asked -> before.snoozes.none { it.alarm.doseKey == asked.alarm.doseKey && it.until >= asked.until } }
            later.forEach { notification.withdraw(it.alarm) }
            store.write(
                before.copy(
                    armed = if (stored == null) rangWithoutAName(told, snapshot) else before.armed,
                    ownerID = snapshot.ownerID,
                    accountTimeZone = snapshot.accountTimeZone.id,
                    medications = others + told,
                    resolved = snapshot.resolved ?: before.resolved,
                    resolvedAt = if (snapshot.resolved != null) snapshot.resolvedAt ?: HLClock.now() else before.resolvedAt,
                    resolvedBeyondToday = (snapshot.resolvedBeyondToday ?: before.resolvedBeyondToday)
                        .filterNot { slot -> snapshot.takenBack.any { it.isSlot(slot) } },
                    named = NamedDoses.merged(before.named, snapshot.named).filter { named -> (others + told).any { it.id == named.medicationId } },
                    snoozes = before.snoozes.filter { kept -> later.none { it.alarm.doseKey == kept.alarm.doseKey } } + later,
                    lowSupply = if (snapshot.isWholeList) LowSupplyAlert.reconcile(snapshot.medications, before.lowSupply, notification) else before.lowSupply,
                ),
            )
            remindsCritically = null
            rearm(ReminderLog.Cause.change)
        }
        keepRefreshing()
    }

    override suspend fun updateMood(ownerID: String, reminder: MoodReminder?) = withContext(Dispatchers.Default) {
        synchronized(lock) {
            val before = store.read().takeIf { it.ownerID == ownerID } ?: State(ownerID = ownerID).also { forget() }
            if (reminder == null) forgetMood()
            val mood = reminder?.let { (before.mood ?: Mood(it.hour)).copy(hour = it.hour, lastEntryAt = it.lastEntryAt ?: before.mood?.lastEntryAt) }
            store.write(before.copy(mood = mood))
            rearm(ReminderLog.Cause.change)
        }
        keepRefreshing()
    }

    private fun keepRefreshing() = background.keepRefreshing(store.readOrNull()?.let { it.medications.isNotEmpty() || it.mood != null } ?: true)

    private fun forgetMood() {
        scheduler.cancel(MoodReminderAlert.id)
        notification.withdrawMood()
    }

    /** The doses that rang while nothing could be read. They get their names, as after the first unlock, or their notification would go with nobody having answered. */
    private fun rangWithoutAName(medications: List<Medication>, snapshot: ReminderSnapshot): List<Armed> {
        val now = HLClock.now()
        val rang = log.read().filter { it.outcome == ReminderLog.Outcome.shownLocked && it.planned > now.addingTimeInterval(-rungKeptFor) }.mapTo(mutableSetOf()) { it.planned }
        val first = rang.minOrNull() ?: return emptyList()
        return DoseAlarmPlan.plan(
            medications, first.minusSeconds(1), HLClock.deviceZone(), snapshot.accountTimeZone,
            resolved = snapshot.resolved.orEmpty(), named = snapshot.named,
        ).filter { it.ringsAt in rang }.map { Armed(it, UUID.randomUUID().toString(), ReminderLog.Way.inexact) }
    }

    /** No more than a ring needs lies in the file. */
    private fun needed(medication: Medication): Medication = medication.copy(note = null, related = null, ingredients = null)

    override suspend fun replan() = withContext(Dispatchers.Default) { rearm(ReminderLog.Cause.change) }

    override suspend fun openDoses(): List<DoseAlarm> = withContext(Dispatchers.Default) {
        synchronized(lock) {
            val state = store.read()
            (state.rung.filter { it.stands }.map { it.alarm } + state.armed.map { it.alarm }).filter(Known(state)::isOpen)
        }
    }

    /** What the widget shows: the dose that waits for an answer, or else the next one to come. Only of medications this phone reminds of. */
    fun nextDose(): NextDose? = synchronized(lock) {
        if (!isUnlocked()) return null
        val state = store.readOrNull() ?: return null
        val known = Known(state)
        // Wiped from the shade it is as open as before.
        val rang = state.rung.filter { it.stands || HLClock.now() < it.alarm.closesAt }.map { it.alarm }.filter(known::isOpen).filterNot(known::isPassedOver)
        val due = rang + known.overdue()
        val ahead = state.armed.map { it.alarm }.filter(known::isOpen).filterNot(known::isPassedOver)
        val alarm = (due + ahead).minByOrNull { it.occurrence } ?: return null
        NextDose(alarm, notification.words(alarm, known.medication(alarm) ?: return null), isDue = due.any { it.doseKey == alarm.doseKey }, known.oldSince, notification)
    }

    override suspend fun wordingChanged() = withContext(Dispatchers.Default) {
        changed()
        synchronized(lock) {
            val state = store.read()
            val known = Known(state)
            val shown = notification.shown()
            if (notification.showsMood()) notification.showMood(isSnoozed = false, quietly = true)
            for ((doseKey, last) in state.rung.associateBy { it.alarm.doseKey }) {
                val medication = known.medication(last.alarm)
                if (doseKey in shown && medication != null && !known.isSettled(last.alarm)) notification.show(last.alarm, medication, quietly = true)
            }
        }
    }

    override suspend fun appOpened() = withContext(Dispatchers.Default) { rearm(ReminderLog.Cause.launch) }

    override suspend fun clear() = withContext(Dispatchers.Default) {
        synchronized(lock) { forget() }
        changed()
        background.keepRefreshing(false)
    }

    override suspend fun sayThatTheSessionEnded() = notification.showSessionEnded()

    override fun sayAlreadyTaken(already: MedicationAlreadyTaken): Boolean =
        notification.isAllowed(NotificationChannels.notices).also { if (it) notification.showAlreadyTaken(already) }

    /** The reading is stored already: a notification the system refuses must not look like a failed save. */
    override fun sayOutOfRange(content: ThresholdNudgeContent, breachKey: String): Boolean = tryOrNull {
        notification.isAllowed(NotificationChannels.outOfRange).also { if (it) notification.showThresholdNudge(content, breachKey) }
    } ?: false

    /** Nothing of the account stays: no alarm, no notification, no file. */
    private fun forget() {
        (store.read().armed.map { it.id } + locked.read().map { it.id }).distinct().forEach(scheduler::cancel)
        scheduler.cancel(MoodReminderAlert.id)
        scheduler.cancel(unheardID)
        notification.withdrawAll()
        store.clearOnLogout()
        locked.clearOnLogout()
        log.clear()
        remindsCritically = null
    }

    // MARK: - From a button

    /** The dose of a notification or of the widget, or null when the account has changed since. */
    fun rung(doseKey: String): DoseAlarm? = synchronized(lock) {
        val state = store.read()
        state.rung.lastOrNull { it.alarm.doseKey == doseKey }?.alarm ?: Known(state).overdue().firstOrNull { it.doseKey == doseKey }
    }

    /** The pin of a dose taken before its own window opens, by the plan this phone reminds of. */
    fun pinBeforeTheWindow(alarm: DoseAlarm, slot: Instant, takenAt: Instant): Instant? = synchronized(lock) {
        val known = Known(store.read())
        DoseTakeRule.pinBeforeTheWindow(slot, takenAt, opens = known.medication(alarm)?.windowOpens(slot, known.accountTimeZone))
    }

    fun withdraw(alarm: DoseAlarm) {
        notification.withdraw(alarm)
        if (alarm.isCritical) heard(alarm.doseKey)
    }

    /** The answer lies in the outbox. Whatever becomes of this process, a job sends it. */
    fun sendSoon() = background.sendSoon()

    /** The dose was refused and is as open as before. False when nothing reminds of it any more. */
    fun showAgain(alarm: DoseAlarm, reason: String? = null): Boolean {
        val medication = synchronized(lock) { Known(store.read()).medication(alarm) } ?: return false
        notification.show(alarm, medication, quietly = true, reason)
        return true
    }

    /** Later, by the span the account has set. A second tap on another ring of the same dose replaces the first. */
    fun snooze(alarm: DoseAlarm, now: Instant = HLClock.now()) = synchronized(lock) {
        val until = now.addingTimeInterval(MedicationSnooze.interval).truncatedTo(ChronoUnit.SECONDS)
        val state = store.readOrNull() ?: return@synchronized rearm(ReminderLog.Cause.change)
        store.write(state.copy(snoozes = state.snoozes.filter { it.alarm.doseKey != alarm.doseKey } + DoseSnooze(alarm, until)))
        notification.withdraw(alarm)
        rearm(ReminderLog.Cause.change)
    }

    /** Asks again in an hour. */
    fun snoozeMood(now: Instant = HLClock.now()) = synchronized(lock) {
        notification.withdrawMood()
        val state = store.read()
        val mood = state.mood ?: return@synchronized
        store.write(state.copy(mood = mood.copy(snoozedUntil = now.plusSeconds(MoodReminderAlert.snoozeInterval).truncatedTo(ChronoUnit.SECONDS))))
        rearm(ReminderLog.Cause.change)
    }

    /** Not today, or somebody is about to say it: the question goes from the shade. */
    fun withdrawMood() = notification.withdrawMood()

    // MARK: - For the pages

    private val reader = ReminderAccessReader(context)

    /** Asked by a page on the main thread, so the file is read once. Null: it may have changed. */
    @Volatile
    private var remindsCritically: Boolean? = null

    override fun access(): ReminderAccess =
        reader.read(remindsCritically ?: store.read().medications.any { it.criticalAlarmEnabled == true }.also { remindsCritically = it })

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

        /** Seconds after a silent critical dose at which the phone tries again. */
        internal val triesToBeHeard = listOf(1.0, 3.0, 7.0, 15.0).map { it * 60 }

        /** The one alarm that stands for no dose. */
        internal const val unheardID = "unheard"

        /** Seconds after which the widget says how old the word of the server is. It is asked every hour. */
        internal const val oldAfter = 3.0 * 60 * 60

        /** Seconds a clock may go back over a dose that rang and still mean the same dose. */
        internal const val sameDoseWithin = 2.0 * 60 * 60

        /** Seconds a dose that rang is remembered after its notification is gone, so it does not ring again. While one stands it is never forgotten. */
        internal const val rungKeptFor = 48.0 * 60 * 60

        /** An alarm, a button and the app may come at the same time, and they share the files. */
        private val lock = Any()

        @SuppressLint("StaticFieldLeak") // Holds the application, which lives as long as the process.
        @Volatile
        internal var shared: DoseReminders? = null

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
            changed = { (context as? HealthLogHost)?.dosesChanged() },
        )

        private fun directory(context: Context) = SensitiveDataBackupExclusion.prepareDirectory(context)
    }
}
