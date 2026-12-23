package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue

/** What the form offers of the server's `deliveryForm`. [unspecified] is sent as nothing, so a route nobody set stays unset. */
enum class MedicationDeliveryFormOption(override val rawValue: String) : RawRepresentable {
    unspecified("unspecified"),
    oral("ORAL"),
    injection("INJECTION"),
    other("OTHER"),
    ;

    val id: String
        get() = rawValue

    val wireValue: String?
        get() = when (this) {
            unspecified -> null
            oral, injection, other -> rawValue
        }

    val labelKey: String
        @Composable
        get() = when (this) {
            unspecified -> "—"
            oral -> stringResource(R.string.med_schedule_deliveryform_oral)
            injection -> stringResource(R.string.med_schedule_deliveryform_injection)
            other -> stringResource(R.string.med_schedule_deliveryform_other)
        }

    companion object {
        fun from(wire: String?): MedicationDeliveryFormOption = wire?.let { entries.fromRawValue(it) } ?: unspecified
    }
}
