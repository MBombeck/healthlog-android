package dev.healthlog.android.models

/**
 * Which medications this phone reminds of.
 *
 * iOS also decides here whether it tells the server to keep quiet
 * (`clientManaged`). That switch counts for the whole account and silences the
 * iPhone of the same person. This app gets no reminder from the server anyway,
 * so it never writes it.
 */
object MedicationReminderDeliveryPolicy {
    /**
     * Active, reminders on, doses tracked, and the course not over. What the
     * server says wins: it also knows a supplement it records by itself. The
     * fields of this phone count as well, so a switch turned off here works
     * before the server has answered.
     */
    fun plansLocalReminder(`for`: Medication): Boolean = `for`.remindersActive != false && !`for`.hasEndedCourseNow &&
        `for`.active && `for`.notificationsEnabled && `for`.tracksIntake

    /** Whether there is a time to remind of at all: not as needed, and with a plan. */
    fun hasReminderTimes(medication: Medication): Boolean =
        plansLocalReminder(medication) && !medication.asNeeded && medication.schedule.entries.any { it.cadence != Cadence.AsNeeded }
}

// inlined: deliversLocally: hasReminderTimes and ReminderAccess answer its two halves
// omitted: MedicationReminderServerDelivery, isPinnedToClient, MedicationReminderDeliveryDecision, decide, MedicationReminderClaimMarker, clientManaged, deliveryDefault: this app never claims the switch of the account, it would only silence the iPhone
// omitted: isClaimed, claim, clear, defaultsKey, release, noteClaim, dropClaim, none: the same
// omitted: coversMinimum: how far iOS's limit of 64 requests reaches; every alarm here plans the next ones
