package dev.healthlog.android.screens.settings.sub

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.CoachReasoningLevel
import dev.healthlog.android.models.CoachReasoningState
import dev.healthlog.android.repositories.AICoachSettingsRepository
import dev.healthlog.android.screens.settings.RedLine
import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/** How long the coach thinks, and the change that is under way. */
class CoachReasoningSettingsModel(private val repo: AICoachSettingsRepository) : LogoutClearable {
    var state: CoachReasoningState? by mutableStateOf(null)
        private set
    var pending: CoachReasoningLevel? by mutableStateOf(null)
        private set
    var failed by mutableStateOf(false)
        private set

    suspend fun load() {
        state = tryOrNull { repo.fetchCoachReasoning() }
    }

    suspend fun choose(level: CoachReasoningLevel) {
        val current = state ?: return
        if (!current.canChoose(level) || current.preference == level || pending != null) return
        pending = level
        failed = false
        try {
            state = repo.setCoachReasoning(level) ?: current
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            failed = true
        } finally {
            pending = null
        }
    }

    override fun clearOnLogout() {
        state = null
        pending = null
        failed = false
    }
}

/** Behind "Advanced", because most people never need it. */
@Composable
fun CoachReasoningAdvanced(model: CoachReasoningSettingsModel) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val fade = hlAnimation(tween<Float>(250, easing = EaseInOut))
    val size = hlAnimation(tween<IntSize>(250, easing = EaseInOut))
    HLLinkButton(localizedString("Advanced"), Modifier.testTag("settings.ai.advanced"), isExpanded = expanded) { expanded = !expanded }
    val state = model.state
    AnimatedVisibility(expanded && state != null, enter = fadeIn(fade) + expandVertically(size), exit = fadeOut(fade) + shrinkVertically(size)) {
        if (state != null) CoachReasoningCard(state, model.pending, model.failed) { level -> Task { model.choose(level) } }
    }
}

@Composable
fun CoachReasoningCard(state: CoachReasoningState, pending: CoachReasoningLevel?, failed: Boolean, choose: (CoachReasoningLevel) -> Unit) = HLCard(
    localizedString("settings.ai.reasoning.title"), Modifier.testTag("settings.ai.reasoning.card"), subtitle = localizedString("settings.ai.reasoning.explainer"),
) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        for (level in CoachReasoningLevel.entries) {
            key(level) {
                val allowed = state.canChoose(level)
                HLChoiceRow(
                    CoachReasoningPresentation.label(level, offIsReal = state.offIsReal), if (!state.isLocked && !allowed) localizedString("settings.ai.usage.limited") else null,
                    Modifier.testTag("settings.ai.reasoning.option.${level.rawValue}"), isSelected = (pending ?: state.preference) == level, enabled = allowed && pending == null,
                ) { choose(level) }
            }
        }
        for (note in CoachReasoningPresentation.notes(`for` = state)) Text(note, HLTextRole.rowSubtitle)
        if (failed) RedLine(localizedString("settings.ai.reasoning.error"), Modifier.testTag("settings.ai.reasoning.error"))
    }
}

object CoachReasoningPresentation {
    /** A model that always thinks a little has no "off", its lowest step is called what it is. */
    fun label(level: CoachReasoningLevel, offIsReal: Boolean): String = when (level) {
        CoachReasoningLevel.off -> localized(if (offIsReal) "settings.ai.reasoning.level.off" else "settings.ai.reasoning.level.minimal")
        CoachReasoningLevel.low -> localized("settings.ai.reasoning.level.low")
        CoachReasoningLevel.medium -> localized("settings.ai.reasoning.level.medium")
        CoachReasoningLevel.high -> localized("settings.ai.reasoning.level.high")
    }

    fun notes(`for`: CoachReasoningState): List<String> = when {
        `for`.isLocked -> listOf(localized("settings.ai.reasoning.locked"))
        `for`.isCapped -> listOf(localized("settings.ai.usage.adminCap %@", label(`for`.level, offIsReal = `for`.offIsReal)))
        else -> emptyList()
    }
}

// inlined: optionRow: the card
// inlined: font hlCaption 0 of 1: RedLine
