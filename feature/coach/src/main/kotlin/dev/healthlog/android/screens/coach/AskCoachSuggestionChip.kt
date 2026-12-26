package dev.healthlog.android.screens.coach

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLChip

/** A question that goes out with one tap. */
@Composable
internal fun AskCoachSuggestionChip(text: String, icon: String, action: () -> Unit) = HLChip(text, isSelected = false, systemImage = icon, action = action)

// omitted: accessibilityHint, t_insert_suggestion_into_the_input_field_833f: it is not inserted, it is sent
