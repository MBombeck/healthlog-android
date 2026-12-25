package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.courseHasEnded
import dev.healthlog.android.models.offersCourseStart
import dev.healthlog.android.models.offersEndCourse
import dev.healthlog.android.models.serverEndsCourseNow
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.endMedication
import dev.healthlog.android.stores.pauseMedication
import dev.healthlog.android.stores.reactivateMedication
import dev.healthlog.android.stores.startCourse
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

/**
 * Pause, resume, end and start, the same way everywhere: the same rule for what
 * is offered (the server's `canEndCourse` and `canStartCourse`), the same words
 * and the same question before "End".
 */
enum class MedicationLifecycleAction(override val rawValue: String) : RawRepresentable {
    /** A pause does not count as missed. */
    pause("pause"),
    end("end"),
    start("start"),
    reactivate("reactivate"),
    ;

    val id: String get() = rawValue

    val titleKey: String
        get() = when (this) {
            pause -> "med.lifecycle.pause"
            end -> "med.lifecycle.end"
            start -> "med.lifecycle.start"
            reactivate -> "med.lifecycle.reactivate"
        }

    val title: String get() = localized(titleKey)

    val icon: String
        get() = when (this) {
            pause -> "pause.fill"
            end -> "stop.fill"
            start, reactivate -> "play.fill"
        }

    /** The others act at once; their opposite takes them back. */
    val asksFirst: Boolean get() = this == end

    suspend fun run(on: MedicationsStore, medicationID: String): MedicationsStore.WriteOutcome = when (this) {
        pause -> on.pauseMedication(medicationID)
        end -> on.endMedication(medicationID)
        start -> on.startCourse(medicationID)
        reactivate -> on.reactivateMedication(medicationID)
    }

    companion object {
        /** In the order they are shown. After an end there is nothing to pause or resume; a new course may still begin. */
        fun offered(`for`: Medication): List<MedicationLifecycleAction> {
            if (`for`.courseHasEnded) return if (`for`.offersCourseStart) listOf(start) else emptyList()
            if (!`for`.active) return listOf(reactivate)
            return buildList {
                add(pause)
                if (`for`.offersEndCourse) add(end)
                if (`for`.offersCourseStart) add(start)
            }
        }
    }
}

/** The question before a course ends, with the consequence the server applies. */
class MedicationEndQuestion(val medication: Medication) {
    val title: String get() = localized("med.lifecycle.end.confirm.title")
    val message: String
        get() = localized(if (medication.serverEndsCourseNow) "med.lifecycle.end.confirm.message.now" else "med.lifecycle.end.confirm.message")

    /** In the editor the end closes the form with it, so unsaved input is named in the same question. */
    fun message(discardingInput: Boolean): String = if (discardingInput) "$message\n\n${localized("form.discard.confirm.message")}" else message
    val confirm: String get() = localized("med.lifecycle.end.confirm.cta")
    val cancel: String get() = localized("med.lifecycle.end.confirm.cancel")
}
