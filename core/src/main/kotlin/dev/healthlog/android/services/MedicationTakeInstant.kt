package dev.healthlog.android.services

import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant

/**
 * A dose is recorded with the moment it was taken. Up to 1.7.0 a late tap sent
 * the planned time, because an older server filed a late dose outside the plan;
 * the eight o'clock dose taken at half past two then read "08:00, on time" in
 * the history and in the report of the doctor. A server that knows
 * [MedicationCapability.alreadyTaken] keeps a late dose on the slot it names,
 * so there the moment of the tap goes out. "I took it back then and forgot to
 * say so" still sends the planned time, see `markIntakeRetroactively`.
 */
object MedicationTakeInstant {
    fun serverKeepsLateTakeOnSlot(defaults: UserDefaults): Boolean = MedicationCapabilities.isOpen(MedicationCapability.alreadyTaken, defaults = defaults)

    fun takenAt(slot: Instant, now: Instant, defaults: UserDefaults = UserDefaults.standard): Instant =
        if (serverKeepsLateTakeOnSlot(defaults)) now else minOf(slot, now)
}
