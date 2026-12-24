package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.CyclePhasePalette
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.feature.wellbeing.R
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.util.localized

internal object CyclePhaseExplainer {
    /** "Day 12, follicular phase" */
    fun badgeText(phase: CyclePhasePalette.Phase, dayOfCycle: Int?): String {
        val name = localized(nameKey(phase))
        return if (dayOfCycle == null) name else localized("cycle.explain.chip.dayPhase", dayOfCycle, name)
    }

    fun nameKey(`for`: CyclePhasePalette.Phase): String = when (`for`) {
        CyclePhasePalette.Phase.menstrual -> "cycle.phase.menstrual.name"
        CyclePhasePalette.Phase.follicular -> "cycle.phase.follicular.name"
        CyclePhasePalette.Phase.ovulatory -> "cycle.phase.ovulatory.name"
        CyclePhasePalette.Phase.luteal -> "cycle.phase.luteal.name"
    }

    fun headlineKey(`for`: CyclePhasePalette.Phase): String = when (`for`) {
        CyclePhasePalette.Phase.menstrual -> "cycle.explain.menstrual.headline"
        CyclePhasePalette.Phase.follicular -> "cycle.explain.follicular.headline"
        CyclePhasePalette.Phase.ovulatory -> "cycle.explain.ovulatory.headline"
        CyclePhasePalette.Phase.luteal -> "cycle.explain.luteal.headline"
    }

    fun bodyKey(`for`: CyclePhasePalette.Phase): String = when (`for`) {
        CyclePhasePalette.Phase.menstrual -> "cycle.explain.menstrual.body"
        CyclePhasePalette.Phase.follicular -> "cycle.explain.follicular.body"
        CyclePhasePalette.Phase.ovulatory -> "cycle.explain.ovulatory.body"
        CyclePhasePalette.Phase.luteal -> "cycle.explain.luteal.body"
    }

    fun highlight(`for`: CyclePhasePalette.Phase): Int = when (`for`) {
        CyclePhasePalette.Phase.menstrual -> R.drawable.cycle_phase_menstrual_highlight
        CyclePhasePalette.Phase.follicular -> R.drawable.cycle_phase_follicular_highlight
        CyclePhasePalette.Phase.ovulatory -> R.drawable.cycle_phase_ovulatory_highlight
        CyclePhasePalette.Phase.luteal -> R.drawable.cycle_phase_luteal_highlight
    }

    /** What stays in sight where the picture is higher than its place. */
    fun contentAlignment(`for`: CyclePhasePalette.Phase): Alignment = if (`for` == CyclePhasePalette.Phase.menstrual) Alignment.BottomCenter else Alignment.Center
}

/** What happens in the body right now, in a picture and a sentence. More of it is behind the (i). */
@Composable
internal fun CyclePhaseExplainer(phase: CyclePhasePalette.Phase, dayOfCycle: Int?) {
    HLSectionHeader(localizedString("cycle.explain.title"), rank = HLSectionRank.area)
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.rowSpacing)) {
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLLayout.rowSpacing)) {
                androidx.compose.foundation.Image(
                    painterResource(CyclePhaseExplainer.highlight(phase)), contentDescription = null,
                    Modifier.fillMaxWidth().height(120.dp).clip(RoundedRectangle(HLRadius.md)),
                    CyclePhaseExplainer.contentAlignment(phase), ContentScale.Crop,
                )
                HLBadge(CyclePhaseExplainer.badgeText(phase, dayOfCycle), icon = "circle.fill", tone = HLBadge.Tone.neutral)
                Text(localizedString(CyclePhaseExplainer.headlineKey(phase)), HLTextRole.objectName)
            }
            HLSourcesLink(MedicalSourceTopic.Cycle)
        }
    }
}

// inlined: PhaseHighlightSlot, highlightAssetName: the pictures are resources
// omitted: nativeFallback, assetName: every phase has its picture
