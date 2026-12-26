package dev.healthlog.android.screens.coach

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLChip

/** A question that goes out with one tap. */
@Composable
internal fun AskCoachSuggestionChip(text: String, icon: String, action: () -> Unit) = HLChip(text, isSelected = false, systemImage = icon, action = action)

// omitted: accessibilityHint, Insert suggestion into the input field: it is not inserted, it is sent
