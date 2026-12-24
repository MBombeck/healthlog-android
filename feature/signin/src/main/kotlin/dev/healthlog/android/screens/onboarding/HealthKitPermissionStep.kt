package dev.healthlog.android.screens.onboarding

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HlBottomBar
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.MenuPicker
import dev.healthlog.android.designsystem.ScrollView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISpring
import dev.healthlog.android.models.HealthKitBackfillWindow
import dev.healthlog.android.repositories.CategoryAssignmentMap
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * What the app reads from Health Connect and how far back, before the system
 * asks. The two buttons stand under the scrolling part, so they are always in
 * reach. A request that did not succeed is said here, and the page stays.
 */
@Composable
internal fun HealthKitPermissionStep(container: AppContainer, permissions: OnboardingPermissions, onNext: () -> Unit, onSkip: () -> Unit) {
    val permission = remember { OnboardingPermissionRequest() }
    var backfillWindow by rememberSaveable { mutableStateOf(HealthKitBackfillWindow.default) }
    var categoryMap by remember { mutableStateOf<CategoryAssignmentMap?>(null) }
    // Null until the phone has said it: the parts come in together, so none may push the others down afterwards.
    var detours by remember { mutableStateOf<Set<OnboardingPermissions.HealthDetour>?>(null) }
    LaunchedEffect(container) { categoryMap = container.measurementCategoriesRepo.categoryMap() }
    LaunchedEffect(permissions, permission.outcome) { detours = tryOrNull { permissions.healthDetours() }.orEmpty() }
    // The page goes, so nothing that was asked from it may publish onto what replaced it.
    DisposableEffect(permission) { onDispose { permission.invalidate() } }
    fun request() {
        val token = permission.begin() ?: return
        Task {
            // Health Connect says what was allowed. The page still never says "all of it".
            val outcome = permissions.connectHealth(backfillWindow)
            if (permission.settle(outcome, token) && permission.advancesWithoutTheUser) onNext()
        }
    }
    HlBottomBar(
        bar = {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                val failed = localizedString("onboarding.permission.healthKit.failed")
                OnboardingPermissionNotice(permission.outcome, "onboarding.healthKit.denied", declined = failed, failed = failed)
                if (permission.needsAnAnswer) {
                    HLButton(
                        HLControlWord.retry.text, Modifier.testTag("onboarding.healthKit.retry"), systemImage = "arrow.clockwise",
                        size = HLButton.Size.large, isLoading = permission.isRequesting, action = ::request,
                    )
                } else {
                    HLButton(
                        localizedString("Connect to Apple Health"), Modifier.testTag("onboarding.healthKit.connect"), systemImage = "heart.fill",
                        size = HLButton.Size.large, isLoading = permission.isRequesting, action = ::request,
                    )
                }
                HLLinkButton(localizedString("Later"), Modifier.testTag("onboarding.healthKit.skip"), action = onSkip)
            }
        },
        modifier = Modifier.fillMaxSize(),
        page = HLColor.background,
    ) { barHeight ->
        val known = detours ?: return@HlBottomBar
        CompositionLocalProvider(LocalSafeAreaInsets provides PaddingValues(bottom = barHeight)) {
            ScrollView {
                Column(Modifier.fillMaxWidth().padding(top = HLSpace.lg), Arrangement.spacedBy(HLSpace.lg)) {
                    Column(Modifier.entrance(0).padding(horizontal = HLSpace.xl), Arrangement.spacedBy(HLSpace.md)) {
                        Image("heart.fill", font = Font.hlIcon(HLIconSize.display), foregroundStyle = HLText.primary)
                        Text(localizedString("Connect to Apple Health"), font = Font.hlTitle1, foregroundStyle = HLText.primary)
                        Text(
                            localizedString("HealthLog reads values from Apple Health and writes your entries back. You stay in control per data type."),
                            font = Font.hlBody, foregroundStyle = HLText.secondary,
                        )
                    }
                    // Decided once: a detour that is behind the person moves no other part in anew.
                    val first = remember { if (known.isEmpty()) 1 else 2 }
                    if (known.isNotEmpty()) Detours(known, Modifier.entrance(1).padding(horizontal = HLSpace.lg))
                    val orderedGroups = categoryMap?.let { HealthKitPermissionGroup.ordered(by = it) } ?: HealthKitPermissionGroup.onboardingDefaults
                    HLCard(modifier = Modifier.entrance(first).padding(horizontal = HLSpace.lg)) {
                        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                            for (group in orderedGroups) {
                                key(group.id) {
                                    PermissionItem(
                                        group.symbolName, group.title, group.directionLabel,
                                        // The order of the server comes after the page.
                                        Modifier.glides(hlAnimation(swiftUISpring(response = 0.3, dampingFraction = 0.85, visibilityThreshold = 0.5f))),
                                    )
                                }
                            }
                        }
                    }
                    BackfillWindowPicker(backfillWindow, { backfillWindow = it }, Modifier.entrance(first + 1).padding(horizontal = HLSpace.lg))
                }
            }
        }
    }
}

/** What Android needs beside the one dialog of iOS: a visit to the server's own page, and the end of the separate sync app. */
@Composable
private fun Detours(detours: Set<OnboardingPermissions.HealthDetour>, modifier: Modifier) = HLCard(modifier = modifier.testTag("onboarding.healthKit.detours")) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        if (OnboardingPermissions.HealthDetour.browser in detours) {
            OnboardingExplainRow("globe", localizedString("android.health.browser.title"), localizedString("android.health.browser.text"))
        }
        if (OnboardingPermissions.HealthDetour.syncApp in detours) {
            OnboardingExplainRow("arrow.triangle.2.circlepath", localizedString("android.health.syncApp.title"), localizedString("android.health.syncApp.text"))
        }
    }
}

/** How far back the first import reads. */
@Composable
private fun BackfillWindowPicker(selection: HealthKitBackfillWindow, onSelect: (HealthKitBackfillWindow) -> Unit, modifier: Modifier) = HLCard(modifier = modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        OnboardingExplainRow(
            "calendar.badge.clock", localizedString("How far back should we sync?"),
            localizedString("Limits the initial sync. New values are always imported live afterwards."),
        )
        MenuPicker(
            localizedString("Sync from"), HealthKitBackfillWindow.pickerOrder, selection, onSelect, { label(it) }, Modifier.testTag("backfillWindowPicker"),
        )
    }
}

@Composable
private fun label(`for`: HealthKitBackfillWindow): String = when (`for`) {
    HealthKitBackfillWindow.sevenDays -> localizedString("Last 7 days")
    HealthKitBackfillWindow.thirtyDays -> localizedString("Last 30 days")
    HealthKitBackfillWindow.ninetyDays -> localizedString("Last 90 days")
    HealthKitBackfillWindow.oneYear -> localizedString("Last year")
    HealthKitBackfillWindow.allTime -> localizedString("Everything")
}

@Composable
private fun PermissionItem(symbol: String, title: String, direction: String, modifier: Modifier) =
    HLRow(title, modifier, detail = direction, leading = { HLRowGlyph(symbol) })

/** An element that gets another place in its column moves there instead of jumping. Only the drawing moves; what a finger meets is there at once. */
@Composable
private fun Modifier.glides(animation: FiniteAnimationSpec<Float>): Modifier {
    val scope = rememberCoroutineScope()
    var place by remember { mutableFloatStateOf(Float.NaN) }
    var distance by remember { mutableFloatStateOf(0f) }
    val moving = remember { arrayOfNulls<Job>(1) }
    return onPlaced { coordinates ->
        val y = coordinates.positionInParent().y
        val before = place
        if (y == before) return@onPlaced
        place = y
        if (before.isNaN()) return@onPlaced
        // Set before anything is drawn, so the element never shows at its new place first.
        distance += before - y
        moving[0]?.cancel()
        moving[0] = scope.launch { animate(distance, 0f, animationSpec = animation) { value, _ -> distance = value } }
    }.graphicsLayer { translationY = distance }
}

// omitted: adoptFirstSheetSyncs, writer: Health Connect knows neither an ECG nor a state of mind, and what it knows goes one way through one sync
// omitted: appeared, entranceOffset, entranceAnimation: entrance in WelcomeStep.kt
// inlined: request, setHealthKitBackfillWindow, activateHealthKitBackground, markAuthorizationRequested: HealthAccessRequest
