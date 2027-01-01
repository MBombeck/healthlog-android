package dev.healthlog.android.services

import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.DoseReminderStore
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ReminderSnapshot
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager

/** Stands in for the application. A reminder rings without the container, so only a test of the receivers brings one. */
class ReminderTestApplication : Application(), HealthLogHost {
    var opened: AppContainer? = null
    override val container: AppContainer
        get() = opened ?: error("a reminder rings without the container")
    override val mainActivity: Class<out Activity> = Activity::class.java
}

/** The reminders with their files in a folder of the test, the clock held, and what the phone shows and has set. */
class ReminderTestWorld(private val zone: ZoneId = ZoneId.of("Europe/Berlin")) : ExternalResource() {
    val context: Context by lazy { ApplicationProvider.getApplicationContext() }
    private val folder = TemporaryFolder()
    val open: File by lazy { folder.newFolder("open") }
    val closed: File by lazy { folder.newFolder("closed") }
    val alarms: ShadowAlarmManager by lazy { shadowOf(context.getSystemService(AlarmManager::class.java)) }
    private val notifications: NotificationManager by lazy { context.getSystemService(NotificationManager::class.java) }
    val ledger: ResolvedDoseLedger by lazy { ResolvedDoseLedger(closed.resolve(ResolvedDoseLedger.filename)) }
    val log: ReminderLog by lazy { ReminderLog(open.resolve(ReminderLog.filename)) }
    var isUnlocked = true
    val refreshes = mutableListOf<Boolean>()

    @Volatile
    var sends = 0

    /** Whether the system plays the sound of an alarm, asked again and again. */
    var systemRings: () -> Boolean = { true }

    /** How often the app had to ring itself. */
    var ownRings = 0
    var whileItRings: () -> Unit = {}

    private val sound = object : AlarmSound {
        override fun isRinging() = systemRings()

        override suspend fun ring(goesOn: () -> Boolean) {
            check(goesOn())
            ownRings += 1
            whileItRings()
            stoppedByAnswer = !goesOn()
        }
    }
    var stoppedByAnswer = false

    /** A new one each time, as after the end of the process: everything it knows lies in the files. */
    fun process() = DoseReminders(
        context = context,
        store = DoseReminderStore(closed.resolve(DoseReminderStore.filename)),
        locked = LockedReminderStore(open.resolve(LockedReminderStore.filename)),
        log = log,
        ledger = ledger,
        background = object : ReminderBackground {
            override fun keepRefreshing(isNeeded: Boolean) {
                refreshes += isNeeded
            }

            override fun sendSoon() {
                sends += 1
            }
        },
        sound = sound,
        patience = 20.milliseconds,
        isUnlocked = { isUnlocked },
    )

    val files: List<File>
        get() = listOf(open, closed).flatMap { it.listFiles().orEmpty().toList() }

    override fun before() {
        folder.create()
        LocaleFormats.current = IcuFormats
        UserDefaults.standard = InMemoryUserDefaults()
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults(mapOf("hl.profile.timeZoneIdentifier" to zone.id)))
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        NotificationChannels.create(context)
        now("2026-12-23T07:00")
    }

    override fun after() {
        HLClock.release()
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults())
        folder.delete()
    }

    fun at(text: String): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()

    fun now(text: String, zone: ZoneId = this.zone) = HLClock.hold(at(text), zone)

    fun medication(id: String = "med-1", vararg times: Int = intArrayOf(8, 20), change: (Medication) -> Medication = { it }): Medication = change(
        Medication(
            id = id, name = "Secretin", dose = "10 mg", startsOn = Instant.parse("2026-01-01T00:00:00Z"),
            schedule = daily(*times.map { TimeOfDay(it, 0) }.toTypedArray()),
        ),
    )

    fun daily(vararg times: TimeOfDay) =
        MedicationSchedule(entries = listOf(ScheduleEntry(cadence = Cadence.Daily, timesOfDay = times.toList(), windowStart = times.first(), reminderGraceMinutes = 120)))

    fun load(reminders: DoseReminders, vararg medications: Medication, resolved: List<ResolvedSlot> = emptyList(), owner: String = "user-1") = runBlocking {
        reminders.update(ReminderSnapshot(owner, zone, medications.toList(), resolved, HLClock.now()))
    }

    /** What a restart does, and an update, and whoever takes the right to exact alarms away. */
    @Suppress("DEPRECATION") // The one call of the shadow that takes an alarm away without its intent.
    fun loseAlarms() {
        do {
            val next = alarms.nextScheduledAlarm
        } while (next != null)
    }

    /** As the phone does it: no alarm and no notification is left, and nobody says so. */
    fun restart() {
        loseAlarms()
        notifications.cancelAll()
        val resolver = context.contentResolver
        Settings.Global.putInt(resolver, Settings.Global.BOOT_COUNT, Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, 0) + 1)
    }

    fun updateApp() {
        loseAlarms()
        notifications.cancelAll()
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).lastUpdateTime += 1
    }

    fun swipeAway(doseKey: String) {
        val shown = notifications.activeNotifications.single { it.tag == doseKey }
        notifications.cancel(shown.tag, shown.id)
    }

    fun doseKey(at: String, id: String = "med-1") = "$id@${this.at(at).epochSecond}"

    /** The moments that stand. */
    val set: List<String>
        get() = alarms.scheduledAlarms.map { clock(Instant.ofEpochMilli(it.getTriggerAtMs())) }.sorted()

    fun clock(at: Instant): String = at.atZone(zone).toLocalDateTime().toString()

    val shown: List<Notification>
        get() = notifications.activeNotifications.map { it.notification }

    val tags: List<String>
        get() = notifications.activeNotifications.mapNotNull { it.tag }

    val titles: List<String>
        get() = shown.map { it.extras.getString(Notification.EXTRA_TITLE).orEmpty() }

    val outcomes: List<ReminderLog.Outcome>
        get() = log.read().map { it.outcome }

    /** What somebody does in the settings of the system. */
    fun muteCritical() = checkNotNull(notifications.getNotificationChannel(NotificationChannels.criticalDose.id)).setSound(null, null)

    fun switchNotifications(on: Boolean) = shadowOf(notifications).setNotificationsEnabled(on)

    /** What somebody does in the settings of the system. */
    fun switchOff(channel: NotificationChannels) {
        checkNotNull(notifications.getNotificationChannel(channel.id)).importance = NotificationManager.IMPORTANCE_NONE
        check(channel.isOff(context)) { "the channel stays on" }
    }
}
