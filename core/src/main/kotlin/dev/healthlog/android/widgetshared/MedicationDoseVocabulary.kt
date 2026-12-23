package dev.healthlog.android.widgetshared

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

// One vocabulary for a dose. Every surface reads its words and glyphs here.
// Clock for pending and due, alert for overdue, triangle for missed, check for
// taken, forward for skipped. Never a check on a dose that is still open.

/** What a dose is, in the server's words, with "taken late" as a phase of its own. */
enum class MedicationDosePhase(override val rawValue: String) : RawRepresentable {
    /** The server says `upcoming`. */
    pending("pending"),
    due("due"),
    overdue("overdue"),
    taken("taken"),
    takenLate("takenLate"),
    skipped("skipped"),
    missed("missed"),
    ;

    /** Can still be taken. */
    val isOpen: Boolean
        get() = when (this) {
            pending, due, overdue, missed -> true
            taken, takenLate, skipped -> false
        }

    /** What the start page counts as open. */
    val isUpcomingOrDue: Boolean
        get() = this == pending || this == due || this == overdue

    val title: String
        get() = localized(
            when (this) {
                pending -> "med.dose.state.pending"
                due -> "med.dose.state.due"
                overdue -> "med.dose.state.overdue"
                taken -> "med.dose.state.taken"
                takenLate -> "med.dose.state.taken_late"
                skipped -> "med.dose.state.skipped"
                missed -> "med.dose.state.missed"
            },
        )

    companion object {
        /** Swift: `init?(wire:takenLate:)`. Null for a word this app does not know. */
        fun of(wire: String?, takenLate: Boolean = false): MedicationDosePhase? = when (wire?.lowercase()) {
            "upcoming", "pending" -> pending
            "due" -> due
            "overdue" -> overdue
            "taken" -> if (takenLate) MedicationDosePhase.takenLate else taken
            "skipped" -> skipped
            "missed" -> missed
            else -> null
        }
    }
}

enum class MedicationDoseGlyph(override val rawValue: String) : RawRepresentable {
    clock("clock"),
    alert("alert"),
    triangle("triangle"),
    check("check"),
    skipForward("skipForward"),
    ;

    /** A name of the symbol table. */
    val systemName: String
        get() = when (this) {
            clock -> "clock"
            alert -> "exclamationmark.circle"
            triangle -> "exclamationmark.triangle"
            check -> "checkmark.circle.fill"
            skipForward -> "forward.end"
        }
}

/** How loud a dose reads. Each surface has its own colours for it. */
enum class MedicationDoseTone(override val rawValue: String) : RawRepresentable {
    quiet("quiet"),
    due("due"),
    warning("warning"),
    critical("critical"),
    success("success"),
    late("late"),
    muted("muted"),
}

data class MedicationDoseLook(val phase: MedicationDosePhase, val glyph: MedicationDoseGlyph, val tone: MedicationDoseTone) {
    val title: String
        get() = phase.title

    companion object {
        /** An overdue dose late in its window reads like a missed one. */
        operator fun invoke(phase: MedicationDosePhase, lateInWindow: Boolean = false): MedicationDoseLook = when (phase) {
            MedicationDosePhase.pending -> MedicationDoseLook(phase, MedicationDoseGlyph.clock, MedicationDoseTone.quiet)
            MedicationDosePhase.due -> MedicationDoseLook(phase, MedicationDoseGlyph.clock, MedicationDoseTone.due)
            MedicationDosePhase.overdue -> MedicationDoseLook(
                phase,
                if (lateInWindow) MedicationDoseGlyph.triangle else MedicationDoseGlyph.alert,
                if (lateInWindow) MedicationDoseTone.critical else MedicationDoseTone.warning,
            )
            MedicationDosePhase.taken -> MedicationDoseLook(phase, MedicationDoseGlyph.check, MedicationDoseTone.success)
            MedicationDosePhase.takenLate -> MedicationDoseLook(phase, MedicationDoseGlyph.check, MedicationDoseTone.late)
            MedicationDosePhase.skipped -> MedicationDoseLook(phase, MedicationDoseGlyph.skipForward, MedicationDoseTone.muted)
            MedicationDosePhase.missed -> MedicationDoseLook(phase, MedicationDoseGlyph.triangle, MedicationDoseTone.critical)
        }

        /** Swift: `init?(wire:takenLate:lateInWindow:)`. */
        fun of(wire: String?, takenLate: Boolean = false, lateInWindow: Boolean = false): MedicationDoseLook? =
            MedicationDosePhase.of(wire = wire, takenLate = takenLate)?.let { MedicationDoseLook(phase = it, lateInWindow = lateInWindow) }
    }
}

object MedicationDoseWords {
    val take: String
        get() = localized("med.dose.action.take")

    val skip: String
        get() = localized("med.dose.action.skip")

    val undo: String
        get() = localized("med.dose.action.undo")

    fun snooze(minutes: Int): String = localized("med.dose.action.snooze", minutes)

    fun snoozedUntil(time: String): String = localized("med.dose.state.snoozed_until", time)

    /** The hint under a missed dose. */
    val missedStillCounts: String
        get() = localized("med.dose.state.missed_still_counts")

    val logIntake: String
        get() = localized("med.dose.form.title")

    fun toastTaken(name: String, time: String): String = localized("med.dose.toast.taken", name, time)

    fun toastSkipped(name: String): String = localized("med.dose.toast.skipped", name)
}
