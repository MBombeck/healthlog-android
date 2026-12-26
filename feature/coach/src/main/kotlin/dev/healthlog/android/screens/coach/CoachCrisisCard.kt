package dev.healthlog.android.screens.coach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLCardStyle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextLink
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.mentalhealth.CrisisResource
import dev.healthlog.android.screens.mentalhealth.MentalHealthCrisisCard
import dev.healthlog.android.services.ai.CrisisGateNotice

/** Stands in the place of an answer when the question sounds like an emergency: whom to call, and nothing of an AI. */
@Composable
internal fun CoachCrisisCard(notice: CrisisGateNotice) = HLCard(notice.title, Modifier.testTag("coach.crisis.card").readAloudWhenItAppears(), style = HLCardStyle.outline) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        Text(notice.body, HLTextRole.prose)
        CallButton(notice.emergencyNumber, HLButton.Variant.primary, Modifier.testTag("coach.crisis.callEmergency"))
        if (notice.crisisResources.isNotEmpty()) {
            Divider()
            HLCardLabel(localizedString("mentalHealth.crisis.resourcesTitle"))
            for (resource in notice.crisisResources) key(resource.id) { ResourceRow(resource) }
        }
    }
}

@Composable
private fun CallButton(number: String, variant: HLButton.Variant, modifier: Modifier = Modifier) {
    val browser = LocalUriHandler.current
    val link = CrisisGateNotice.telURL(number) ?: return
    // A tablet without a phone has nothing for `tel:`.
    HLButton(localizedString("coach.crisis.call", number), modifier, systemImage = "phone.fill", variant = variant) { runCatching { browser.openUri(link) } }
}

@Composable
private fun ResourceRow(resource: CrisisResource) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
    MentalHealthCrisisCard.name(resource.id)?.let { Text(it, HLTextRole.rowTitle) }
    for (contact in resource.contacts) {
        val link = MentalHealthCrisisCard.link(contact)
        when {
            link == null -> Text(contact, HLTextRole.note)
            link.startsWith("tel:") -> CallButton(contact, HLButton.Variant.secondary)
            else -> HLTextLink(contact, destination = link)
        }
    }
}

// inlined: titleKey, callButton, resourceRow, contactView: CrisisGateNotice.title and the parts above
// omitted: ReviewPromptCoordinator, noteHardMoment: Android does not ask for a review yet
// omitted: CoachGuardrailNotice, coach.guardrail.askExternal, coach.guardrail.notice, coach.crisis.guardrail.body: the refusal of a model on the phone
// omitted: canAskExternal, onAskExternal: with CoachGuardrailNotice
// inlined: coach_crisis_emergency_title, coach_crisis_suicidality_title: CrisisGateNotice.title
