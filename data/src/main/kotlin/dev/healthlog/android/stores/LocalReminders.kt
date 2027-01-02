package dev.healthlog.android.stores

import android.content.Intent
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.DoseAlarmPlan
import dev.healthlog.android.models.DoseSnooze
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationReminderDeliveryPolicy
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.NamedDoses
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.NotificationsRepository
import dev.healthlog.android.repositories.OutboxHoldReason
import dev.healthlog.android.repositories.OwnDoseWrite
import dev.healthlog.android.repositories.ResolvedSlotsRoute
import dev.healthlog.android.repositories.belongs
import dev.healthlog.android.repositories.openSlotsAhead
import dev.healthlog.android.repositories.resolvedSlots
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.services.MedicationReminderCompletion
import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeContent
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgeCoordinator
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the reminders of this phone are planned from. */
data class ReminderSnapshot(
    val ownerID: String,
    val accountTimeZone: ZoneId,
    /** Empty when the area is switched off. */
    val medications: List<Medication>,
    /** Taken or skipped today. Null: nobody has said yet, and what is known stays. */
    val resolved: List<ResolvedSlot>?,
    val resolvedAt: Instant?,
    /** The same for the days around. Null until this process has asked, and what the last one knew stays. */
    val resolvedBeyondToday: List<ResolvedSlot>? = null,
    /** The doses of plans whose rule the app cannot read, as the server's window names them. */
    val named: List<NamedDoses> = emptyList(),
    /** Taken back on this phone since then: open again, whatever [resolvedBeyondToday] or the last process says. */
    val takenBack: List<ResolvedSlot> = emptyList(),
    /** "Remind me later" of today's list, also when somebody asked for it on another device. */
    val snoozes: List<DoseSnooze> = emptyList(),
    /** False: only what was entered here beside a list nobody could read. It joins what is planned and replaces nothing. */
    val isWholeList: Boolean = true,
)

/** The evening question about the mood. */
data class MoodReminder(
    /** By the clock of the phone. */
    val hour: Int,
    /** The newest entry. Whoever has said how they feel today is not asked. Null: nobody has read them yet, and what is known stays. */
    val lastEntryAt: Instant?,
)

/** What rings on this phone. `:platform` has the alarms and the notifications. */
interface LocalReminders {
    suspend fun update(snapshot: ReminderSnapshot)

    /** Null: the account wants none, and what is planned or stands in the shade goes. */
    suspend fun updateMood(ownerID: String, reminder: MoodReminder?)

    /** A dose was settled on this phone: what is planned for it goes. */
    suspend fun replan()

    /** What rang and still stands unanswered, and what is about to ring. */
    suspend fun openDoses(): List<DoseAlarm>

    /** The person chose anew what a notification may name: what stands in the shade says it that way. */
    suspend fun wordingChanged()

    /** The account leaves, and everything of it. */
    suspend fun clear()

    /** The server ended the session. From now on nothing rings, and somebody relies on it. */
    suspend fun sayThatTheSessionEnded()

    /** A dose that waited had been recorded elsewhere, so nothing was written. False when the phone shows no such notification. */
    fun sayAlreadyTaken(already: MedicationAlreadyTaken): Boolean

    /** A reading that was just recorded is out of its range. False when the phone does not show it. */
    fun sayOutOfRange(content: ThresholdNudgeContent, breachKey: String): Boolean = false

    /** Somebody opened the app. After a forced stop that is the first moment at which anything can be set again. */
    suspend fun appOpened()

    // For the pages.

    fun access(): ReminderAccess

    /** Whether the system still asks for notifications in a window of its own. */
    val asksForNotifications: Boolean

    /** The page or question of the system that settles [obstacle]. */
    fun fix(obstacle: ReminderAccess.Obstacle): Intent
    fun notificationSettings(): Intent

    /** The right to notifications or alarms may have changed: everything is set anew. */
    suspend fun accessChanged()

    /** When the phone rings next. */
    suspend fun next(): Instant?
    suspend fun logEntries(): List<ReminderLog.Entry>

    /** The log with the phone and its rights in front. No medication and no account in it. */
    suspend fun logText(): String

    /** One notification as a dose has it. */
    fun showTest()
}

/**
 * Hands the reminders what the stores know, one state after the other. Every
 * load, every mark, undo and rollback reaches it, so a dose recorded in the
 * browser or by a pill box takes its reminder along with the next answer.
 */
class LocalReminderFeed internal constructor(private val container: AppContainer, val reminders: LocalReminders) {
    private val offered = MutableStateFlow<ReminderSnapshot?>(null)
    private val applied = MutableStateFlow<ReminderSnapshot?>(null)

    private val offeredMood = MutableStateFlow<Pair<String, MoodReminder?>?>(null)

    /** Between an update and the end of the account: an update that comes late must not bring the account back. */
    private val order = Mutex()

    /** A list that changes asks for the window, and so does who waits for the reminders: the second takes the answer of the first. */
    private val reading = Mutex()

    /** Slots of other days that are settled, by the server's own window. */
    private var beyondToday: List<ResolvedSlot>? = null

    /** Also with no dose in it: then the server was asked about this plan. */
    private var named = emptyList<NamedDoses>()

    @Volatile
    private var beyondTodayReadAt: Instant? = null

    /** Doses taken back that the server's window may still call settled. */
    private var takenBack: List<ResolvedSlot> = emptyList()

    /** Doses recorded or taken back here. An answer about other days that was asked for before the last one is out of date. */
    private var ownChanges = 0

    internal fun start() {
        val store = container.medicationsStore
        store.onMedicationsDidChange = {
            offer()
            Task { refreshBeyondToday() }
        }
        store.onIntakesDidChange = ::offer
        store.onDoseTakenBack = ::takeBack
        // An area that is switched off reminds of nothing.
        container.moduleGate.observeModules { _, _ ->
            offer()
            offerMood()
        }
        container.moodStore.onEntriesDidChange = ::offerMood
        OwnDoseWrite.onRecorded = { dose ->
            withContext(Dispatchers.Main) {
                ownChanges += 1
                takenBack = takenBack.filterNot { back -> dose.slots.any { back.isSlot(ResolvedSlot(dose.medicationId, it)) } }
                store.showHeldTake(dose)
            }
            order.withLock { reminders.replan() }
            // The dose may count for another day, so the window is read anew with the next answer.
            beyondTodayReadAt = null
        }
        OwnDoseWrite.onGivenUp = { dose, replacedTake ->
            withContext(Dispatchers.Main) { store.reopenGivenUp(dose, replacedTake) }
            order.withLock { reminders.replan() }
        }
        OwnDoseWrite.onEdited = { eventId, updated, slotBefore ->
            withContext(Dispatchers.Main) { store.settleReplayedEdit(eventId, updated, slotBefore) }
        }
        val zoneChanged = container.settingsStore.onProfileTimeZoneChange
        container.settingsStore.onProfileTimeZoneChange = {
            zoneChanged?.invoke(it)
            offer()
            // Comes with every change of the profile, and the switch stands in it.
            offerMood()
        }
        container.background.launch {
            offeredMood.filterNotNull().collect {
                order.withLock {
                    val (owner, reminder) = offeredMood.value ?: return@withLock
                    reminders.updateMood(owner, reminder)
                }
            }
        }
        container.background.launch {
            offered.filterNotNull().collect {
                order.withLock {
                    val newest = offered.value ?: return@withLock
                    // One state may come twice in a row, and a StateFlow keeps the first of two that are equal.
                    applied.value = null
                    reminders.update(newest)
                    applied.value = newest
                }
            }
        }
    }

    /** On the main thread, where the stores live. */
    private fun offer() {
        val store = container.medicationsStore
        // A store that was just emptied says nothing about the reminders; `clear` does.
        val owner = container.ownerIDProvider()
        if (owner.isNullOrEmpty()) return
        val isSwitchedOff = !container.moduleGate.isEnabled(ModuleKey.medications)
        // Only the server can say that there is nothing to remind of any more. Without a list of its own what is planned stays.
        val hasList = store.hasLoadedMedications && !(store.isEmptyUnconfirmed && store.medications.isEmpty())
        if (!hasList && !isSwitchedOff) return
        val knowsToday = store.lastFreshTodayIntakesAt != null || store.todayIntakes.isNotEmpty()
        offered.value = ReminderSnapshot(
            ownerID = owner,
            accountTimeZone = container.profileTimeZoneBox.account,
            medications = if (isSwitchedOff) emptyList() else store.medications,
            resolved = if (knowsToday) MedicationReminderCompletion.resolvedSlots(store.todayIntakes) else null,
            resolvedAt = store.doseConfirmation.asOf,
            resolvedBeyondToday = beyondToday,
            named = named,
            takenBack = takenBack,
            snoozes = snoozes(store.todayIntakes),
            isWholeList = isSwitchedOff || !store.isEmptyUnconfirmed,
        )
    }

    /** On the main thread. Not knowing the profile is not "off": then nothing is said and what is planned stays. */
    fun offerMood() {
        val owner = container.ownerIDProvider()?.ifEmpty { null } ?: return
        val isOn = container.settingsStore.profile?.moodReminderEnabled ?: return
        val store = container.moodStore
        val reminder = MoodReminder(
            hour = MoodReminderPrefStore.hour(container.defaults),
            lastEntryAt = store.entries.maxOfOrNull { it.recordedAt } ?: Instant.EPOCH.takeIf { store.didLoad },
        )
        offeredMood.value = owner to reminder.takeIf { isOn && container.moduleGate.isEnabled(ModuleKey.mood) }
    }

    /** The hour may have been changed in the browser. Without an answer the last one stays. */
    suspend fun refreshMoodReminderHour() {
        if (container.settingsStore.profile?.moodReminderEnabled != true) return
        val lease = container.settingsStore.captureAuthenticatedSessionLease() ?: return
        val hour = tryOrNull { NotificationsRepository(container.api).authNotificationPrefs() }?.moodReminderHour ?: return
        if (!lease.isCurrent()) return
        MoodReminderPrefStore.setHour(hour, container.defaults)
        offerMood()
    }

    /** A dose without a planned time has nothing to ring for. */
    private fun snoozes(rows: List<MedicationIntake>, now: Instant = HLClock.now()): List<DoseSnooze> = rows.mapNotNull { row ->
        val until = row.snoozedUntil?.takeIf { row.status == IntakeStatus.snoozed && it > now } ?: return@mapNotNull null
        val closes = maxOf(row.doseState?.missedAfter ?: until, until)
        DoseSnooze(DoseAlarm(medicationId = row.medicationId, occurrence = row.slot, ringsAt = row.slot, closesAt = closes, slot = row.slot), until)
    }

    /** The change of the list that follows hands it on. */
    private fun takeBack(slot: ResolvedSlot) {
        ownChanges += 1
        takenBack = takenBack + slot
        beyondToday = beyondToday?.filterNot { it.isSlot(slot) }
        beyondTodayReadAt = null
    }

    /**
     * A weekly dose taken on Saturday that the server counts for Sunday stands
     * in no list of today. Its reminder would ring for a dose already taken.
     * Nor does a dose of last night once midnight has passed, whatever its plan:
     * today's list begins with the day, and its reminder would stand on.
     * The same window names the doses of a plan the app cannot read.
     */
    internal suspend fun refreshBeyondToday(now: Instant = HLClock.now()): Unit = reading.withLock { readBeyondToday(now) }

    private suspend fun readBeyondToday(now: Instant) {
        val store = container.medicationsStore
        val readAt = beyondTodayReadAt
        val unread = store.medications.filter { medication -> MedicationReminderDeliveryPolicy.plansLocalReminder(medication) && medication.schedule.entries.any { DoseAlarmPlan.isTheServers(it, medication.schedule) } }
        val isNewPlan = unread.any { medication -> named.none { it.medicationId == medication.id && it.schedule == medication.schedule } }
        if (readAt != null && now.timeIntervalSince(readAt) < windowThrottle && !isNewPlan) return
        val zone = container.profileTimeZoneBox.account
        val today = Calendar(zone).startOfDay(now)
        val earlier = reminders.openDoses().map { it.medicationId to it.booking(accountTimeZone = zone).scheduledFor }.filter { (_, slot) -> slot < today }
        val due = store.medications.filter { medication -> needsResolvedWindow(medication) || earlier.any { (id, _) -> id == medication.id } }
        if (due.isEmpty() || !ResolvedSlotsRoute.isOpen(container.defaults)) return
        val lease = store.captureAuthenticatedSessionLease() ?: return
        // The server looks two days back by itself, and ten days in all.
        val from = earlier.minOfOrNull { (_, slot) -> slot }?.takeIf { it < now.addingTimeInterval(-windowBack) }?.let { maxOf(it, now.addingTimeInterval(-windowSpan)) }
        val before = ownChanges
        // While the deletion waits, the server still counts the dose.
        val deletionWaits = takenBack.isNotEmpty() && container.somethingWaitsToBeSent()
        val window = tryOrNull { container.medicationsRepo.resolvedSlots(from) } ?: return
        // The window leaves out the open dose of a plan counted from the last one. Null where it could not be read.
        val planned = unread.filter { medication -> medication.schedule.entries.any { it.unreadRule == null && DoseAlarmPlan.isTheServers(it, medication.schedule) } }
            .associate { it.id to tryOrNull { container.medicationsRepo.openSlotsAhead(it.id, now) } }
        if (!lease.isCurrent() || ownChanges != before) return
        beyondTodayReadAt = now
        if (!deletionWaits) takenBack = emptyList()
        val slots = due.flatMap { medication -> window.resolvedSlots(of = medication.id).map { ResolvedSlot(medication.id, it) } }
            .filterNot { slot -> takenBack.any { it.isSlot(slot) } }
        val doses = unread.map { medication ->
            val settled = window.medications.filter { it.medicationId == medication.id }.flatMap { it.slots }.map { it.slotInstant }
            // Without a dose, what was named before stays.
            NamedDoses(medication.id, medication.schedule, if (medication.id in planned) planned[medication.id]?.let { settled + it }.orEmpty() else settled)
        }
        if (slots == beyondToday && doses == named) return
        beyondToday = slots
        named = doses
        offer()
    }

    /** Until the reminders have what the stores know now. */
    suspend fun settle() {
        combine(offered, applied) { newest, done -> newest == null || newest == done }.first { it }
    }

    internal suspend fun clear() {
        offered.value = null
        offeredMood.value = null
        beyondToday = null
        named = emptyList()
        beyondTodayReadAt = null
        takenBack = emptyList()
        order.withLock { reminders.clear() }
    }

    internal fun sayAlreadyTaken(already: MedicationAlreadyTaken): Boolean = reminders.sayAlreadyTaken(already)

    internal suspend fun sayThatTheSessionEnded() = reminders.sayThatTheSessionEnded()

    internal companion object {
        /** Seconds. Loads within it use the last reading. */
        const val windowThrottle = 5.0 * 60

        /** Seconds. A little less than the two days of the server, whose clock may differ. */
        private const val windowBack = 47.0 * 60 * 60

        /** Seconds, nine days: what lies ahead of now has to fit in as well. */
        private const val windowSpan = 9.0 * 24 * 60 * 60

        /**
         * A daily dose lands in today's list, every other one may count for another day. So does a daily one of the
         * early morning: it can be taken the evening before, and today's list never names it. Of a rule the app cannot read
         * the cadence says nothing.
         */
        fun needsResolvedWindow(medication: Medication): Boolean =
            MedicationReminderDeliveryPolicy.plansLocalReminder(medication) && medication.schedule.entries.any { entry ->
                entry.unreadRule != null || when (val cadence = entry.cadence) {
                    is Cadence.AsNeeded -> false
                    is Cadence.Daily -> canBeTakenTheEveningBefore(entry)
                    is Cadence.Legacy -> cadence.intervalWeeks > 1 || !cadence.days.isNullOrEmpty() || canBeTakenTheEveningBefore(entry)
                    else -> true
                }
            }

        private fun canBeTakenTheEveningBefore(entry: ScheduleEntry): Boolean =
            entry.effectiveTimes.any { it.hour * 60 + it.minute < IntakeSlotAttribution.nearSlotCeilingMinutes }
    }
}

/** `:platform` hands in the reminders before anything is loaded. */
fun AppContainer.connectLocalReminders(reminders: LocalReminders) {
    localReminders = LocalReminderFeed(this, reminders).also { it.start() }
    labsStore.thresholdNudge = ThresholdNudgeCoordinator.live(reminders, overview.healthScoreStore)
}

/** A dose was answered in a notification. The app may be open below it, and nothing else tells its page before the next load. */
fun AppContainer.showOwnDoses(): Job = Task { medicationsStore.foldResolvedDoseLedger() }

/**
 * What a wake in the background does for the reminders: send what waits, read
 * the plan and today's doses, plan again. Without a session or a connection
 * the plan still stands on what is known. True when nothing waits any more.
 */
suspend fun AppContainer.refreshForReminders(): Boolean = withContext(Dispatchers.Main) {
    if (authStore.phase !is AuthStore.Phase.Authenticated) return@withContext true
    if (reachability.confirmedReachable()) {
        outboxReplay.runOnce()
        medicationsStore.load(force = true)
        localReminders?.refreshBeyondToday()
        localReminders?.settle()
    }
    !somethingWaitsToBeSent()
}

/** Not the rows of another account, and none that is held back: nobody here can send them. One under way still waits. */
private suspend fun AppContainer.somethingWaitsToBeSent(): Boolean {
    val account = ownerIDProvider()
    return outbox.snapshot().any { it.belongs(to = account) && OutboxHoldReason.of(parkedMarker = it.lastError) == null }
}
