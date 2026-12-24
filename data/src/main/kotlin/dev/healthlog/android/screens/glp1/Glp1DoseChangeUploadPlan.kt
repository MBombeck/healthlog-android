package dev.healthlog.android.screens.glp1

import dev.healthlog.android.models.Glp1DoseChangeDTO
import dev.healthlog.android.repositories.Glp1DoseChangeCreate
import dev.healthlog.android.repositories.isGlp1DoseChangeDeleted
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.prefixCharacters
import java.time.Instant

/** Which steps of the phone are sent, with what, and what an answer means for the copy here. */
object Glp1DoseChangeUploadPlan {
    sealed interface Resolution {
        /** The server has it under this id. */
        data class MarkUploaded(val serverID: String) : Resolution

        /** It was removed there. The copy goes. */
        data object DropLocal : Resolution

        /** Nothing is settled. The next load tries again. */
        data object KeepPending : Resolution
    }

    /** The limits of the server. */
    val earliestEffectiveFrom: Instant = Instant.ofEpochSecond(1_577_836_800)

    /** Seconds. */
    const val latestAhead = 5.0 * 365 * 24 * 60 * 60
    const val maxDose = 100.0
    const val maxNoteLength = 500
    private val clientId = Regex("[A-Za-z0-9._:-]{1,128}")

    /** The oldest first. One the server would refuse stays here instead of failing with every load. */
    fun pending(steps: List<TitrationStepEntrySnapshot>, now: Instant = HLClock.now()): List<TitrationStepEntrySnapshot> =
        steps.filter { it.serverID == null && isUploadable(it, now = now) }.sortedBy { it.effectiveFrom }

    fun isUploadable(step: TitrationStepEntrySnapshot, now: Instant = HLClock.now()): Boolean =
        isValidClientId(step.id) && step.effectiveFrom >= earliestEffectiveFrom && step.effectiveFrom <= now.addingTimeInterval(latestAhead) &&
            step.doseMg.isFinite() && step.doseMg in 0.0..maxDose

    fun isValidClientId(id: String): Boolean = clientId.matches(id)

    fun body(`for`: TitrationStepEntrySnapshot): Glp1DoseChangeCreate = Glp1DoseChangeCreate(
        effectiveFrom = `for`.effectiveFrom,
        doseValue = `for`.doseMg,
        note = `for`.note?.prefixCharacters(maxNoteLength),
        clientId = `for`.id,
    )

    /** The server has this one already, and the answer got lost. */
    fun serverStep(holding: TitrationStepEntrySnapshot, `in`: List<Glp1DoseChangeDTO>): String? = `in`.firstOrNull { it.clientId == holding.id }?.id

    fun resolve(result: Result<Glp1DoseChangeDTO>): Resolution = result.fold(
        onSuccess = { Resolution.MarkUploaded(serverID = it.id) },
        onFailure = { if (it is HLError && it.isGlp1DoseChangeDeleted) Resolution.DropLocal else Resolution.KeepPending },
    )
}

// omitted: clientIdCharacters: a regular expression
