package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardStyle
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLHeadingLine
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLOpacity
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlBottomBar
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.ScrollView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnnounces
import dev.healthlog.android.designsystem.hlScreenBackground
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.util.Task

/**
 * The medical notice, confirmed once for the account. It stands before the app
 * and leaves only by its button; an error keeps it up. [onOpenSources] pushes
 * the page of the medical sources.
 */
@Composable
fun MedicalDisclaimerAckSheet(onAcknowledge: suspend () -> Unit, isSubmitting: Boolean, errorMessage: String?, onOpenSources: () -> Unit) =
    HLNavigationPage(onBack = null, title = localizedString("disclaimer.ack.nav.title")) {
        val top = LocalSafeAreaInsets.current.calculateTopPadding()
        HlBottomBar(
            bar = {
                HLButton(
                    localizedString("disclaimer.ack.cta"), Modifier.testTag("disclaimer.ack.confirm"), systemImage = "checkmark.circle.fill",
                    size = HLButton.Size.large, isLoading = isSubmitting,
                ) { Task { onAcknowledge() } }
            },
            modifier = Modifier.fillMaxSize().hlScreenBackground(),
        ) { barHeight ->
            CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(top = top, bottom = barHeight)) {
                ScrollView {
                    // .padding() is 16 on every side.
                    Column(Modifier.fillMaxWidth().padding(HLSpace.lg), Arrangement.spacedBy(HLSpace.xl)) {
                        Intro()
                        Section(title = localizedString("appstore.disclaimer.card_title"), body = localizedString("appstore.disclaimer.not_for_diagnosis"))
                        Section(title = localizedString("disclaimer.ack.observations.title"), body = localizedString("appstore.disclaimer.methodology"))
                        Section(title = localizedString("disclaimer.ack.consult.title"), body = localizedString("appstore.disclaimer.consult_doctor"))
                        SourcesPointer(onOpenSources)
                        Text(localizedString("appstore.disclaimer.footer"), Modifier.fillMaxWidth(), Font.hlCaption, HLText.tertiary)
                        if (errorMessage != null) ErrorBanner(errorMessage)
                    }
                }
            }
        }
    }

@Composable
private fun Intro() = HLCard(style = HLCardStyle.ghost) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Image("heart.text.square.fill", Modifier.clearAndSetSemantics {}, Font.hlTitle2.weight(Font.Weight.semibold), HLText.primary)
            Text(localizedString("disclaimer.ack.intro.title"), font = Font.hlHeadline, foregroundStyle = HLText.primary)
        }
        Text(localizedString("disclaimer.ack.intro.body"), font = Font.hlBody, foregroundStyle = HLText.secondary)
    }
}

@Composable
private fun SourcesPointer(onOpenSources: () -> Unit) = HLCard(localizedString("disclaimer.ack.sources.title"), style = HLCardStyle.ghost) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Text(localizedString("disclaimer.ack.sources.body"), font = Font.hlSubhead, foregroundStyle = HLText.secondary)
        HlRowLink(onOpenSources, Modifier.testTag("disclaimer.ack.sourcesLink")) {
            HLRow(localizedString("disclaimer.ack.sources.cta"), accessory = HLRowAccessory.Chevron) { HLRowGlyph("text.book.closed") }
        }
    }
}

@Composable
private fun Section(title: String, body: String) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
    val size = LocalDynamicTypeSize.current
    Text(title, Modifier.semantics { heading() }, Font.hlHeadline, HLText.primary, HLHeadingLine.lineLimit(size), HLHeadingLine.scale(at = size))
    Text(body, font = Font.hlBody, foregroundStyle = HLText.secondary)
}

@Composable
private fun ErrorBanner(message: String) = Row(
    Modifier
        .fillMaxWidth()
        .background(HLColor.statusBad.opacity(HLOpacity.surfaceTintWeak), RoundedRectangle(HLRadius.button))
        .padding(HLSpace.md)
        .hlAnnounces(localizedString("Error: %@", message), urgent = true),
    Arrangement.spacedBy(HLSpace.sm),
    Alignment.Top,
) {
    Image("exclamationmark.triangle.fill", foregroundStyle = HLColor.statusBad)
    Text(message, Modifier.clearAndSetSemantics {}, Font.hlSubhead, HLColor.statusBad)
}
// inlined: MedicalSourcesScreen: the gate around the notice pushes it, onOpenSources
// inlined: hlHeadingLine: lineLimit and scale of HLHeadingLine in Section
