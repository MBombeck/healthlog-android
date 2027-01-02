package dev.healthlog.android.screens.dashboard

import androidx.compose.runtime.Composable
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.screens.insights.InsightsScoreCardDetail

/**
 * The ways from the start page to pages of other modules, filled in by the
 * shell. iOS reaches all of them from the environment.
 */
class DashboardDoors(
    /** The page of a score. */
    val openScore: (InsightsScoreCardDetail) -> Unit = {},
    val openCycle: () -> Unit = {},
    /** The preventive care, with one visit in focus where the server names it. */
    val openCheckups: (visitId: String?) -> Unit = {},
    val openMentalWellbeingCheckIn: () -> Unit = {},
    /** The rhythm events of the watch. */
    val openRhythmEvents: () -> Unit = {},
    /** A page of the server, by its path or its whole address. */
    val openWeb: (href: String) -> Unit = {},
    val openAccount: () -> Unit = {},
    /** The page of the health data of the phone. */
    val openHealthSync: () -> Unit = {},
    /** The page of the server, with the entries that are not on it. */
    val openServerSync: () -> Unit = {},
    val openCustomization: () -> Unit = {},
    /** The form of a new entry. */
    val openCapture: () -> Unit = {},
    /** Asks for the injection site of a dose. Null takes the dose without one. */
    val siteCapture: (@Composable (medication: Medication, onConfirm: (InjectionSite?) -> Unit) -> Unit)? = null,
    /** The form for a dose that is hours ahead. */
    val intakeForm: @Composable (dose: MedicationIntake) -> Unit = {},
)
