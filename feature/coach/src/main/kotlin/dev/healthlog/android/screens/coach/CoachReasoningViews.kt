package dev.healthlog.android.screens.coach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardStyle
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDisclosureChevron
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.services.ai.CoachConversationStore
import dev.healthlog.android.services.ai.CoachLiveTrail
import dev.healthlog.android.services.ai.CoachServerService
import dev.healthlog.android.services.ai.answerProposal
import dev.healthlog.android.services.ai.loadTrail
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.util.UUID

/** One quiet line while an answer is on its way: what the coach is looking at. */
@Composable
internal fun CoachLiveStatusLine(text: String) =
    Text(text, Modifier.fillMaxWidth().padding(horizontal = HLSpace.md).testTag("coach.live.status").readAloudWhenItAppears(), Font.hlCaption, HLText.secondary, lineLimit = 2)

/** What the coach would like to remember or to agree on, below its answer. */
@Composable
internal fun CoachAnswerExtras(store: CoachConversationStore, entry: UUID) {
    val proposal = store.live.proposals[entry] ?: return
    CoachProposalView(proposal, isBusy = store.isResponding) { accept -> Task { store.answerProposal(`for` = entry, accept = accept) } }
}

@Composable
internal fun CoachProposalView(proposal: CoachLiveTrail.Proposal, isBusy: Boolean, answer: (accept: Boolean) -> Unit) {
    when (val state = proposal.state) {
        CoachLiveTrail.Proposal.State.Saved ->
            (proposal.kind as? CoachLiveTrail.Proposal.Kind.Memory)?.let { QuietNote(localizedString("coach.proposal.memory.saved %@", it.note.fact), "checkmark.circle") }
        is CoachLiveTrail.Proposal.State.Answered, CoachLiveTrail.Proposal.State.Lapsed -> Unit
        CoachLiveTrail.Proposal.State.Open, is CoachLiveTrail.Proposal.State.Sending ->
            ProposalCard(proposal.kind, isEnabled = !isBusy && state == CoachLiveTrail.Proposal.State.Open, isSending = state is CoachLiveTrail.Proposal.State.Sending, answer)
    }
}

@Composable
private fun ProposalCard(kind: CoachLiveTrail.Proposal.Kind, isEnabled: Boolean, isSending: Boolean, answer: (Boolean) -> Unit) =
    HLCard(modifier = Modifier.testTag("coach.proposal"), style = HLCardStyle.outline) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            Text(CoachProposalCopy.heading(kind), font = Font.hlCaption, foregroundStyle = HLText.secondary)
            for (line in CoachProposalCopy.lines(kind)) Text(line, HLTextRole.fieldText)
            HLButtonPair(
                primary = {
                    HLButton(localizedString("coach.proposal.accept"), Modifier.testTag("coach.proposal.accept"), isLoading = isSending, enabled = isEnabled) { answer(true) }
                },
                secondary = {
                    HLButton(
                        localizedString("coach.proposal.dismiss"), Modifier.testTag("coach.proposal.dismiss"), variant = HLButton.Variant.secondary, enabled = isEnabled,
                    ) { answer(false) }
                },
            )
        }
    }

internal object CoachProposalCopy {
    fun heading(kind: CoachLiveTrail.Proposal.Kind): String = when (kind) {
        is CoachLiveTrail.Proposal.Kind.Memory -> localized("coach.proposal.memory.title")
        is CoachLiveTrail.Proposal.Kind.Plan -> localized("coach.proposal.plan.title")
    }

    fun lines(kind: CoachLiveTrail.Proposal.Kind): List<String> = when (kind) {
        is CoachLiveTrail.Proposal.Kind.Memory -> listOf(kind.note.fact)
        is CoachLiveTrail.Proposal.Kind.Plan -> listOfNotNull(
            localized("coach.proposal.plan.ifThen %@ %@", kind.plan.ifCue, kind.plan.thenAction),
            kind.plan.target?.let { localized("coach.proposal.plan.target %@", it) },
            localized("coach.proposal.plan.review %lld", kind.plan.reviewInDays),
        )
    }
}

/** Opens what an answer drew on and how it came about. */
@Composable
internal fun CoachAnswerDisclosureToggle(expanded: Boolean, onToggle: () -> Unit) {
    val state = localizedString(if (expanded) "Expanded" else "Collapsed")
    Button(onToggle, Modifier.testTag("coach.trail.link").semantics { stateDescription = state }, style = HLPressableButtonStyle.hlRow) {
        Row(Modifier.heightIn(min = HLHitTarget.minimum), Arrangement.spacedBy(HLSpace.xxs), Alignment.CenterVertically) {
            Text(localizedString("coach.trail.link"), Modifier.weight(1f, fill = false), Font.hlCaption, HLText.secondary)
            HLDisclosureChevron(expanded = expanded, tint = HLText.secondary)
        }
    }
}

@Composable
internal fun CoachAnswerDetails(store: CoachConversationStore, entry: UUID, provenance: CoachServerService.CoachProvenance?, showsTrail: Boolean) =
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        if (provenance != null) CoachProvenanceBody(provenance)
        if (showsTrail) CoachTrailSteps(store.live.trails[entry]) { Task { store.loadTrail(`for` = entry) } }
    }

/** The steps to an answer, as the server kept them. */
@Composable
internal fun CoachTrailSteps(state: CoachLiveTrail.TrailState?, onRetry: () -> Unit) {
    when (state) {
        null, CoachLiveTrail.TrailState.Loading -> {
            val loading = localizedString("coach.trail.loading")
            Box(Modifier.fillMaxWidth(), Alignment.Center) { ProgressView(Modifier.semantics { contentDescription = loading }) }
        }
        CoachLiveTrail.TrailState.Empty -> Text(localizedString("coach.trail.empty"), font = Font.hlCaption, foregroundStyle = HLText.secondary)
        CoachLiveTrail.TrailState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            Text(localizedString("coach.trail.failed"), font = Font.hlCaption, foregroundStyle = HLText.secondary)
            HLButton(HLControlWord.retry.text, Modifier.testTag("coach.trail.retry"), variant = HLButton.Variant.secondary, action = onRetry)
        }
        is CoachLiveTrail.TrailState.Loaded -> Column(Modifier.testTag("coach.trail.list"), Arrangement.spacedBy(HLSpace.sm)) {
            for (row in state.rows) {
                key(row.id) {
                    Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xxs)) {
                        Text(row.label, font = Font.hlFootnote, foregroundStyle = HLText.primary)
                        row.detail?.let { Text(it, HLTextRole.rowSubtitle) }
                    }
                }
            }
        }
    }
}

// inlined: card, cardContent, isSending: ProposalCard
// inlined: entityID, onExpand: the parameters entry and onToggle
// inlined: easeInOut 0.2, easeInOut 0.25, hlAnimation, HLSpace.md 1 of 2, font hlCaption 5 of 6: the transcript moves what opens; QuietNote is drawn with the transcript
