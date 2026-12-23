package dev.healthlog.android.stores

import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.HLError

/** A missed dose is the server's to say. Nothing is sent and nothing waits. */
internal fun MedicationsStore.rejectReadOnlyIntakeMutation(): WriteOutcome {
    val err = HLError.Server(422, "medications.intake.status_read_only", "A missed intake is read-only.")
    error = err
    return WriteOutcome.Failed(err)
}
