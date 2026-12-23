package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationListLayout
import dev.healthlog.android.services.APIRequest

/** The saved order. Whoever asks treats a failure as "none". */
suspend fun MedicationsRepository.listLayout(): MedicationListLayout =
    api.send(APIRequest.get<MedicationListLayout>("/api/medications/layout"))

// omitted: updateListLayout, currentListLayoutToken: changing the order comes with the page that does
