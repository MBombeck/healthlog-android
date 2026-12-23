package dev.healthlog.android.app

import android.app.Activity
import android.os.Bundle
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.services.DoseReminders
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.stores.ReminderSnapshot
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.url
import java.time.Instant

/**
 * Gives the reminders a medication without a server and without an account, so
 * tools/emulator/reminders.sh can put the phone to sleep, restart it and turn
 * its clock. In debug builds only. An instrumented test cannot do it: Android
 * stops an app when its test ends, and with it go the alarms.
 *
 *     adb shell am start -W -n <app>/dev.healthlog.android.app.ReminderLabActivity --es times 08:00,08:03 [--ez critical true] [--es server http://10.0.2.2:8080]
 */
class ReminderLabActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as HealthLogApplication
        intent.getStringExtra("server")?.let { server ->
            app.container.keychain.setString("lab", KeychainKey.authToken)
            app.container.keychain.setString("lab-user", KeychainKey.userID)
            AppEnvironment.setCustomBaseURL(checkNotNull(url(server)), keychain = app.container.keychain)
        }
        val times = intent.getStringExtra("times").orEmpty().split(",").mapNotNull(TimeOfDay::parse)
        Task {
            if (times.isNotEmpty()) {
                val medication = Medication(
                    id = "lab-medication", name = "Secretin", dose = "10 mg", startsOn = Instant.parse("2020-01-01T00:00:00Z"),
                    criticalAlarmEnabled = intent.getBooleanExtra("critical", false),
                    schedule = MedicationSchedule(entries = listOf(ScheduleEntry(cadence = Cadence.Daily, timesOfDay = times, windowStart = times.first(), reminderGraceMinutes = 60))),
                )
                DoseReminders.of(this@ReminderLabActivity).update(
                    ReminderSnapshot("lab-user", ProfileTimeZoneBox.shared.current, listOf(medication), resolved = emptyList(), resolvedAt = HLClock.now()),
                )
            }
            finish()
        }
    }
}
