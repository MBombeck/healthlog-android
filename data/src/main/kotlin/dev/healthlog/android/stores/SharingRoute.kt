package dev.healthlog.android.stores

import dev.healthlog.android.models.EncounterDTO
import dev.healthlog.android.models.ReportWindow

/** The page that puts something together for a doctor, with what the way there already knows. Without any of it: [MoreRoute.shareWithDoctor]. */
data class SharingRoute(
    val form: UnifiedSharingStore.OutputForm? = null,
    /** The days of the next visit. */
    val window: ReportWindow? = null,
    /** The visit behind the window, whose open questions go in. */
    val visit: EncounterDTO? = null,
)
