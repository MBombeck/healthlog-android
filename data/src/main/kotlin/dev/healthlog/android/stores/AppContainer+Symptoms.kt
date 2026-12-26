package dev.healthlog.android.stores

import dev.healthlog.android.models.canManageSymptoms

/** Whether the person may change the symptom list of the record on screen. */
val AppContainer.canManageSymptoms: Boolean
    get() = (authStore.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess?.canManageSymptoms == true
