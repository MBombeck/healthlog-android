package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationListLayout
import dev.healthlog.android.models.MedicationListLayoutPatch
import dev.healthlog.android.services.APIRequest

/** The saved order. Whoever asks treats a failure as "none". */
suspend fun MedicationsRepository.listLayout(): MedicationListLayout =
    api.send(APIRequest.get<MedicationListLayout>("/api/medications/layout")).also { listLayoutToken = it.updatedAt }

/** Names the state the change was made from, so it never overwrites one of another device unseen. */
suspend fun MedicationsRepository.updateListLayout(patch: MedicationListLayoutPatch): MedicationListLayout = withOptimisticConflictRetry(
    conflictCode = OptimisticConflictCode.medicationLayout,
    token = listLayoutToken,
    write = { token ->
        api.send(APIRequest.put<MedicationListLayout, _>("/api/medications/layout", OptimisticWriteBody(patch, baseUpdatedAt = token)))
            .also { listLayoutToken = it.updatedAt }
    },
    // The change still stands against the newer state, only the token moves.
    reread = { listLayout().updatedAt },
)

// omitted: currentListLayoutToken: listLayoutToken can be read by itself
