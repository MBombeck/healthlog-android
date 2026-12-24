package dev.healthlog.android.repositories

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationTakenVia
import java.time.Instant

/**
 * The slot was taken before. Nothing was written and nothing is queued; the
 * answer carries the first dose. From `MedicationsRepository+ReminderIntake`,
 * whose other parts stand in `:data`.
 */
data class MedicationAlreadyTaken(
    val takenAt: Instant?,
    val source: String?,
    /** The slot that dose is on. The server may have looked at another one than the write named, see `refuseStraySkip`. */
    val slot: IntakeAnsweredSlot = IntakeAnsweredSlot.Unstated,
) : Exception() {
    /** As the pages show it: a 409 under [errorCode]. */
    val notice: HLError
        get() = HLError.Server(status = 409, code = errorCode, message = message)

    /** "Already taken at 07:12 (Telegram)". Without the source when nobody knows it. */
    override val message: String
        get() {
            if (takenAt == null) return localized("med.already_taken")
            val label = sourceLabel(source) ?: return localized("med.already_taken.time", time(takenAt))
            return localized("med.already_taken.time_source", time(takenAt), label)
        }

    companion object {
        val markers: Set<String> = setOf("alreadytaken", "already_taken", "already-taken")

        /** Another dose holds the pinned slot. */
        const val pinOccupiedReason = "force_slot_occupied"
        const val errorCode = "medications.intake.alreadyTaken"

        /**
         * An API token can be anything, a pill box or a script, so that source
         * stays unnamed. An app does too: the server writes the same word for
         * this phone, another one with Android and an iPhone. iOS says "iPhone".
         */
        fun sourceLabel(raw: String?): String? = when (MedicationTakenVia.of(wire = raw)) {
            MedicationTakenVia.web -> localized("med.already_taken.source.web")
            MedicationTakenVia.app -> null
            MedicationTakenVia.integration -> null
            MedicationTakenVia.telegram -> localized("med.already_taken.source.telegram")
            MedicationTakenVia.appleHealth -> localized("med.already_taken.source.apple_health")
            MedicationTakenVia.importer -> localized("med.already_taken.source.import")
            MedicationTakenVia.auto -> localized("med.already_taken.source.auto")
            MedicationTakenVia.other -> localized("med.already_taken.source.other")
            null -> null
        }

        internal fun time(date: Instant): String =
            LocaleFormats.current.date(date, "jm", AppLanguage.current.formattingLocale, HLClock.zone())
    }
}

// omitted: med_already_taken_source_iphone: the server does not tell an iPhone from an Android phone, see sourceLabel

/** "taken at 07:12 (pill box)" on a row of today, when another device recorded it. */
object MedicationTakenNote {
    fun text(`for`: MedicationIntake): String? {
        val takenAt = `for`.takenAt?.takeIf { `for`.status == IntakeStatus.taken } ?: return null
        val via = MedicationTakenVia.of(wire = `for`.takenVia) ?: return null
        if (via == MedicationTakenVia.app) return null
        val label = MedicationAlreadyTaken.sourceLabel(`for`.takenVia) ?: return null
        return localized("med.today.taken_via", MedicationAlreadyTaken.time(takenAt), label)
    }
}
