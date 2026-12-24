package dev.healthlog.android.screens.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlBottomBar
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.ScrollView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISpring

/** What the app is, on one screen. The button stands under the scrolling part, so it is always in reach. */
@Composable
fun WelcomeStep(onNext: () -> Unit) = HlBottomBar(
    bar = {
        HLButton(
            localizedString("Get started"), Modifier.testTag("onboarding.welcome.cta"), systemImage = "arrow.right",
            size = HLButton.Size.large, action = onNext,
        )
    },
    modifier = Modifier.fillMaxSize(),
    page = HLColor.background,
) { barHeight ->
    CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(bottom = barHeight)) {
        ScrollView {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.lg), Alignment.CenterHorizontally) {
                Spacer(Modifier.height(HLSpace.lg))
                Image(
                    painterResource(R.drawable.brand_mark), contentDescription = null,
                    // The rounded mask of the app icon.
                    Modifier.entrance(0).size(96.dp).clip(RoundedRectangle(HLRadius.lg)),
                )
                Column(
                    Modifier.entrance(1).padding(horizontal = HLSpace.xl),
                    Arrangement.spacedBy(HLSpace.md),
                    Alignment.CenterHorizontally,
                ) {
                    Text(localizedString("onboarding.welcome.headline"), font = Font.hlLargeTitle, foregroundStyle = HLText.primary, multilineTextAlignment = TextAlign.Center)
                    Text(
                        localizedString("Values, medications, mood — in one place, at your pace."),
                        font = Font.hlBody, foregroundStyle = HLText.secondary, multilineTextAlignment = TextAlign.Center,
                    )
                    Text(
                        localizedString("onboarding.welcome.serverRequired"),
                        Modifier.padding(top = HLSpace.xs).testTag("onboarding.welcome.serverRequired"),
                        Font.hlSubhead, HLText.secondary, multilineTextAlignment = TextAlign.Center,
                    )
                }
                Column(Modifier.entrance(2).padding(horizontal = HLSpace.xl), Arrangement.spacedBy(HLSpace.md)) {
                    OnboardingExplainRow(
                        "waveform.path.ecg", localizedString("onboarding.welcome.feature.vitals.title"), localizedString("onboarding.welcome.feature.vitals.subtitle"),
                    )
                    OnboardingExplainRow(
                        "pills.fill", localizedString("onboarding.welcome.feature.meds.title"), localizedString("onboarding.welcome.feature.meds.subtitle"),
                    )
                    OnboardingExplainRow(
                        "lock.shield.fill",
                        localizedString("onboarding.welcome.feature.selfhosted.title"),
                        localizedString("onboarding.welcome.feature.selfhosted.subtitle"),
                    )
                }
                Spacer(Modifier.height(HLSpace.md))
            }
        }
    }
}

// omitted: showsLeftoverDataNotice, onboarding_welcome_leftoverstandalonedata, onboarding.welcome.leftoverStandaloneData: records of the retired offline mode of iOS, which this app never had

/** `entranceAnimation(index:)`: fades in and rises 14, each part 50 ms after the one before. */
@Composable
internal fun Modifier.entrance(index: Int): Modifier = entranceAfter(milliseconds = 50 * (index + 1))

/** The same on a page whose first part does not wait. */
@Composable
internal fun Modifier.entranceAfter(milliseconds: Int): Modifier {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val shown = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (shown.value == 1f) return@LaunchedEffect
        // A wait as part of the motion: a spring has no delay of its own.
        if (milliseconds > 0) shown.animateTo(0f, tween(milliseconds))
        shown.animateTo(1f, swiftUISpring(response = 0.3, dampingFraction = 0.85, visibilityThreshold = 0.005f))
    }
    return graphicsLayer {
        alpha = shown.value.coerceIn(0f, 1f)
        translationY = entranceOffset.toPx() * (1 - shown.value)
    }
}

private val entranceOffset = 14.dp

/** A feature or a permission in the setup: the symbol in the column of the rows, the name, and under it a sentence that wraps. */
@Composable
fun OnboardingExplainRow(symbol: String, title: String, subtitle: String, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
    Arrangement.spacedBy(HLRowMetrics.gap),
    Alignment.Top,
) {
    HLRowGlyph(symbol)
    Column(verticalArrangement = Arrangement.spacedBy(HLRowMetrics.labelSpacing)) {
        HLRowTitle(title)
        Text(subtitle, font = Font.hlCaption, foregroundStyle = HLText.secondary)
    }
}

// omitted: HLSpace.xl 2 of 3, font hlFootnote 0 of 1: of the leftover records, see above
