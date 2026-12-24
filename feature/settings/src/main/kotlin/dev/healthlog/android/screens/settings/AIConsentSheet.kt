package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLIconTextRow
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlBottomBar
import dev.healthlog.android.designsystem.InteractiveDismissDisabled
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.LocaleFormats

/**
 * Asks before health data goes to an AI: what is sent, who gets it, and that
 * it can be taken back. The person answers with one of the two buttons; a
 * swipe is no answer.
 *
 * @param recipients the names the server gives, empty when it gives none
 */
@Composable
fun AIConsentSheet(recipients: List<String>, onAccept: () -> Unit, onDecline: () -> Unit) {
    val names = recipients.filter { it.isNotEmpty() }.ifEmpty { null }?.let { LocaleFormats.current.list(it, AppLanguage.current.formattingLocale) }
    InteractiveDismissDisabled()
    HLSheetScaffold(localizedString("Enable assistant insights"), onClose = onDecline) {
        val top = LocalSafeAreaInsets.current.calculateTopPadding()
        HlBottomBar(
            bar = {
                HLButtonPair(
                    primary = { HLButton(localizedString("Accept"), action = onAccept) },
                    secondary = { HLButton(localizedString("Decline"), variant = HLButton.Variant.secondary, action = onDecline) },
                )
            },
        ) { barHeight ->
            CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(top = top, bottom = barHeight)) {
                Page(names)
            }
        }
    }
}

@Composable
private fun Page(names: String?) = HLPage {
    Text(consentCopy(names), font = Font.hlBody, foregroundStyle = HLText.secondary)
    HLCard {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            HLIconTextRow("lock.shield", localizedString("Your name, email, and device ID are never sent."))
            HLIconTextRow("doc.viewfinder", localizedString("consent.documentProcessing.server"))
            HLIconTextRow(
                "building.2",
                if (names != null) {
                    localizedString("consent.recipients.bullet", names)
                } else {
                    localizedString("Your server receives this data and forwards it to its AI provider under that provider's privacy policy.")
                },
            )
            HLIconTextRow("arrow.uturn.backward", localizedString("You can disable transmission at any time in Settings → Assistant."))
        }
    }
    LegalDisclosure(names)
}

@Composable
private fun consentCopy(names: String?): String {
    val sent = localizedString("HealthLog sends excerpts of your health data — recent measurements, medications, sleep, and mood — to your server.")
    val forwarded = if (names != null) {
        localizedString("consent.recipients.forwarded", names)
    } else {
        localizedString("Your server forwards them to its configured AI provider to generate personal insights.")
    }
    return "$sent $forwarded"
}

@Composable
private fun LegalDisclosure(names: String?) = HLCard(modifier = Modifier.semantics(mergeDescendants = true) {}) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Label(
            localizedString("consent.legal.leavesDevice"), "iphone.and.arrow.forward", font = Font.hlFootnote.weight(Font.Weight.semibold), foregroundStyle = HLText.primary,
        )
        Text(
            if (names != null) localizedString("consent.legal.subProcessor.userChosen", names) else localizedString("consent.legal.subProcessor.server"),
            HLTextRole.rowSubtitle,
        )
        Text(localizedString("consent.legal.transferRetention"), HLTextRole.rowSubtitle)
        Text(localizedString("consent.legal.article9"), HLTextRole.footnote)
    }
}

// inlined: serverConsentCopy, recipientList, recipientBulletText, subProcessorDisclosure, documentProcessingDisclosure: the parts above
// inlined: legalDisclosure: LegalDisclosure
// omitted: Context, context, serverMediated, userChosen, showsExternalProcessingDisclosure, t_your_local_llm_b29f, t_your_assistant_provider_d7b0, t_healthlog_sends_excerpts_of_your_health_098f, consent_documentprocessing_userchosen, t_your_provider_receives_this_data_and_han_1fb9: every request goes through the person's server here; the other form belongs to a key of one's own
// omitted: DemoMode, demo_consent_note, aiConsent.demoNote: the public demo has no assistant to agree to; its mode comes with the demo
// omitted: role note 0 of 1: the words of the demo
