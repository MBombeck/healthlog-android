package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.AIUsageLevel
import dev.healthlog.android.models.AIUsageOption
import dev.healthlog.android.models.AIUsageSource
import dev.healthlog.android.models.AIUsageState
import dev.healthlog.android.screens.settings.RedLine
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException

/** How much the AI may use, with what each level costs a day as far as the server can tell. */
@Composable
fun AIUsageCard(usage: AIUsageState, choose: suspend (AIUsageLevel) -> Unit) {
    var pending by remember { mutableStateOf<AIUsageLevel?>(null) }
    var failed by remember { mutableStateOf(false) }

    suspend fun select(level: AIUsageLevel) {
        if (!usage.canChoose(level) || (usage.level == level && usage.preference == level)) return
        pending = level
        failed = false
        try {
            choose(level)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            failed = true
        } finally {
            pending = null
        }
    }

    HLCard(localizedString("settings.ai.usage.title"), Modifier.testTag("settings.ai.usage.card"), subtitle = localizedString("settings.ai.usage.explainer")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            for (option in usage.options) {
                key(option.level) {
                    HLChoiceRow(
                        AIUsagePresentation.label(option.level), AIUsagePresentation.detail(`for` = option), Modifier.testTag("settings.ai.usage.option.${option.level.rawValue}"),
                        isSelected = (pending ?: usage.level) == option.level, enabled = option.allowed && pending == null,
                    ) { Task { select(option.level) } }
                }
            }
            for (note in AIUsagePresentation.notes(`for` = usage)) Text(note, HLTextRole.rowSubtitle)
            if (failed) RedLine(localizedString("settings.ai.usage.error"), Modifier.testTag("settings.ai.usage.error"))
        }
    }
}

object AIUsagePresentation {
    fun label(level: AIUsageLevel): String = when (level) {
        AIUsageLevel.frugal -> localized("settings.ai.usage.level.frugal")
        AIUsageLevel.standard -> localized("settings.ai.usage.level.standard")
        AIUsageLevel.full -> localized("settings.ai.usage.level.full")
    }

    fun detail(`for`: AIUsageOption): String? {
        if (!`for`.allowed) return localized("settings.ai.usage.limited")
        return `for`.estimatedTokensPerDay?.let { localized("settings.ai.usage.estimate %@", formatted(it)) }
    }

    fun notes(`for`: AIUsageState): List<String> = listOfNotNull(
        if (`for`.source == AIUsageSource.adminCap) localized("settings.ai.usage.adminCap %@", label(`for`.level)) else null,
        `for`.measuredTokensPerDay?.takeIf { _ -> `for`.measuredDays > 0 }?.let { localized("settings.ai.usage.measured %@ %lld", formatted(it), `for`.measuredDays) },
    )

    private fun formatted(value: Int): String = HLNumberFormat.decimal(value.toDouble(), fractionDigits = 0)
}

// inlined: optionRow: the card
// inlined: setAIUsage, applyUsage, settingsRepo, aiCapabilityGate, moduleGate, load: AppContainer.chooseAIUsage
// inlined: font hlCaption 0 of 1: RedLine
