package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.localizedString

/** Why a card has no buttons: its doses come from the health data of an iPhone. */
@Composable
fun AppleHealthProvenanceBadge() = HLBadge(localizedString("medications.appleHealth.provenance"), icon = "heart.text.square.fill")
