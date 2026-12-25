package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics

/** `.accessibilityHint(_:)` of a button: what TalkBack says a tap does. The button keeps its own action. */
internal fun Modifier.tapHint(hint: String?): Modifier =
    if (hint.isNullOrEmpty()) this else semantics { onClick(label = hint, action = null) }
