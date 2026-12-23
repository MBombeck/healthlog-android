package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.text.BreakIterator
import java.util.Locale

/** The rules of the medication form that need no page. From `AddMedicationSheet.swift`. */
object MedicationFormLogic {
    /** The server's limits: 1 to 100 characters for the name, 1 to 50 for the dose. */
    fun isValidCore(name: String, dose: String): Boolean {
        val trimmedName = name.trimmingWhitespacesAndNewlines()
        val trimmedDose = dose.trimmingWhitespacesAndNewlines()
        return trimmedName.isNotEmpty() && characters(trimmedName) <= 100 && trimmedDose.isNotEmpty() && characters(trimmedDose) <= 50
    }

    val dosesPerUnitRange = 1..1000

    fun parseDosesPerUnit(raw: String): Int? = raw.trimmingWhitespacesAndNewlines().swiftInt()?.takeIf { it in dosesPerUnitRange }

    /** Empty, or a number the server takes. Anything else keeps Save closed. */
    fun isDosesPerUnitTextValid(raw: String): Boolean =
        raw.trimmingWhitespacesAndNewlines().isEmpty() || parseDosesPerUnit(raw) != null

    /** The person emptied a pack size that was there: send null. */
    fun isDosesPerUnitCleared(raw: String, baseline: String): Boolean =
        raw.trimmingWhitespacesAndNewlines().isEmpty() && parseDosesPerUnit(baseline) != null

    /** The server's `HH:mm`, never shown. */
    fun formatTime(time: TimeOfDay): String = String.format(Locale.ROOT, "%02d:%02d", time.hour, time.minute)

    /** What a reader counts as one, an emoji included. */
    private fun characters(text: String): Int {
        val boundary = BreakIterator.getCharacterInstance().apply { setText(text) }
        return generateSequence { boundary.next().takeIf { it != BreakIterator.DONE } }.count()
    }
}
// omitted: applyPhotoOfMedPrefill: the scan of a package is not part of the first version
