package dev.healthlog.android.repositories

import dev.healthlog.android.widgetshared.MedicationTakenVia
import java.time.Instant

// **A skip never takes a take back.**
//
// A skip can reach the server long after it was tapped: from the outbox, from a
// reminder that stood on the lock screen for hours. The dose may have been taken
// meanwhile, here or on the web. Since 1.49.0 the routes that name the slot
// refuse it themselves; before an older server is written to the app looks
// first, see `lookBeforeWriting`. By the id of a row a skip clears the take
// whatever is there, so here that is sent at once or not at all, see
// `MedicationsRepository.updateIntake`: it never waits and needs no note of
// iOS's that says it was meant.

/** Refuses a skip of a slot this device knows a take on, whoever noted it. Without a connection nobody else would say so. */
internal fun MedicationsRepository.requireNoKnownTake(medicationId: String, slotAt: Instant) {
    val take = ownDoseLedger.read().lastOrNull {
        it.wasTaken && it.isSameSlot(medicationId = medicationId, slotAt = slotAt) &&
            // The server's own record gives way to a skip, and it decides.
            !(serverKeepsTakesOverSkips && MedicationTakenVia.of(wire = it.source) == MedicationTakenVia.auto)
    } ?: return
    throw MedicationAlreadyTaken(takenAt = take.takenAt, source = take.source)
}

// omitted: requireNoTake, refuse, readTodayIntakes, history, day: `lookBeforeWriting` reads the history and refuses, for the routes by the slot; `stillNeeds` does for a row
// omitted: noteTakeHeld: `noteTakenElsewhere` notes it
