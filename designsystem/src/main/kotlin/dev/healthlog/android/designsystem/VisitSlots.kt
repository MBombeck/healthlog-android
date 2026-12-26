package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.healthlog.android.models.SeriesPractitioner

// Android only: the visits and the address book stand in another module than
// the forms and pages that lead to them. The app puts both in here.

class VisitSlots(
    /** `PractitionerPickerRow`. [selected] is read where it is shown, so a choice on the page behind the row is seen at once. [onDeleted] hears of an entry somebody deleted there, for a form that names two people. */
    val practitionerRow: @Composable (title: String, selected: () -> String?, current: SeriesPractitioner?, onDeleted: (String) -> Unit, choose: (String?) -> Unit) -> Unit,
    /** `VisitSheet` on a visit that is there, or on a new one of a treatment series. */
    val visitSheet: @Composable (target: Target) -> Unit,
) {
    sealed interface Target {
        data class New(val seriesId: String?, val kind: String?) : Target
        data class Edit(val id: String) : Target
    }
}

/** Null where a page stands alone. */
val LocalVisitSlots = staticCompositionLocalOf<VisitSlots?> { null }
