package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

object HLStatusPill {
    sealed interface State {
        val label: String

        data class Connected(override val label: String) : State
        data class Error(override val label: String) : State
        data class Disconnected(override val label: String) : State
        data class Unknown(override val label: String) : State

        /** Works, but limited or delayed. */
        data class Warning(override val label: String) : State

        val symbol: String
            get() = when (this) {
                is Connected -> "checkmark.circle.fill"
                is Error -> "exclamationmark.triangle.fill"
                is Disconnected -> "circle.slash"
                is Unknown -> "questionmark.circle"
                is Warning -> "clock.badge.exclamationmark"
            }

        val tone: HLBadge.Tone
            get() = when (this) {
                is Connected -> HLBadge.Tone.success
                is Error -> HLBadge.Tone.critical
                is Disconnected, is Unknown -> HLBadge.Tone.neutral
                is Warning -> HLBadge.Tone.warning
            }

        companion object {
            /** The states with their default words. */
            val connected: State @Composable get() = Connected(localizedString("Connected"))
            val error: State @Composable get() = Error(localizedString("Error"))
            val disconnected: State @Composable get() = Disconnected(localizedString("Not connected"))
        }
    }
}

/** The connection state of an integration at a glance: an [HLBadge] whose symbol and tone the state picks. */
@Composable
fun HLStatusPill(state: HLStatusPill.State, modifier: Modifier = Modifier, form: HLBadge.Form = HLBadge.Form.capsule) =
    HLBadge(state.label, modifier, icon = state.symbol, tone = state.tone, form = form)
