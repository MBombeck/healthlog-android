package dev.healthlog.android.screens.coach

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.localizedString

/** Stands on the pages of the coach's memory and conversations while the server has the coach switched off. */
@Composable
fun CoachUnavailableCard(modifier: Modifier = Modifier) =
    HLEmptyState("cloud", localizedString("coach.unavailable.title"), modifier, localizedString("coach.unavailable.subtitle"))
