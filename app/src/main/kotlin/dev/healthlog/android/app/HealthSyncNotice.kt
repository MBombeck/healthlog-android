package dev.healthlog.android.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLIconTextRow
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.onboarding.OnboardingPermissions
import dev.healthlog.android.services.HealthSync
import dev.healthlog.android.services.HealthSyncProgress
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.healthBackfillWindow
import dev.healthlog.android.util.Task

/**
 * What keeps the health data from coming, one thing at a time: first what has
 * stopped it, then what will. Nothing stands here while it comes. iOS has no
 * counterpart, there the system decides when an app may run.
 */
@Composable
fun HealthSyncNotice(container: AppContainer, permissions: OnboardingPermissions, progress: HealthSyncProgress) {
    val sync = container.healthSync ?: return
    val context = LocalContext.current
    var obstacle by remember { mutableStateOf<HealthSync.Obstacle?>(null) }
    var reads by remember { mutableIntStateOf(0) }
    // Most of the ways out lead through the settings of the system.
    LifecycleResumeEffect(sync) {
        reads += 1
        onPauseOrDispose {}
    }
    LaunchedEffect(sync, reads, progress) { obstacle = if (progress.isConnected && progress.problem == null) sync.obstacle() else null }
    val problem = progress.problem
    if (problem != null) {
        var isWorking by remember { mutableStateOf(false) }
        HealthSyncProblemCard(problem, isWorking) {
            isWorking = true
            Task {
                permissions.connectHealth(container.healthBackfillWindow)
                isWorking = false
            }
        }
        return
    }
    val shown = obstacle ?: return
    HealthSyncObstacleCard(
        shown,
        onFix = {
            // No app can ask whether it stands on such a list, so the visit counts as done.
            if (shown.canWait) Task { sync.putOff(shown) }
            context.startFirst(sync.fix(shown))
        },
        onLater = {
            obstacle = null
            Task {
                sync.putOff(shown)
                reads += 1
            }
        },
    )
}

@Composable
internal fun HealthSyncProblemCard(problem: HealthSyncProgress.Problem, isWorking: Boolean, onConnect: () -> Unit) = NoticeCard(
    "exclamationmark.triangle.fill",
    when (problem) {
        HealthSyncProgress.Problem.disconnected -> localizedString("android.health.problem.disconnected")
        HealthSyncProgress.Problem.notAllowed -> localizedString("android.health.problem.notAllowed")
        HealthSyncProgress.Problem.noBackground -> localizedString("android.health.problem.noBackground")
        HealthSyncProgress.Problem.healthConnectMissing -> localizedString("android.health.problem.healthConnect")
        HealthSyncProgress.Problem.appTooOld -> localizedString("android.health.problem.appTooOld")
    },
    "home.healthSync.problem",
) {
    if (problem != HealthSyncProgress.Problem.appTooOld) {
        HLButton(
            localizedString("Connect to Apple Health"), Modifier.testTag("home.healthSync.connect"),
            variant = HLButton.Variant.secondary, isLoading = isWorking, action = onConnect,
        )
    }
}

@Composable
internal fun HealthSyncObstacleCard(obstacle: HealthSync.Obstacle, onFix: () -> Unit, onLater: () -> Unit) = NoticeCard(
    "exclamationmark.triangle.fill",
    when (obstacle) {
        HealthSync.Obstacle.blocked -> localizedString("android.health.obstacle.blocked")
        HealthSync.Obstacle.optimised -> localizedString("android.health.obstacle.optimised")
        HealthSync.Obstacle.samsung -> localizedString("android.health.obstacle.samsung")
        HealthSync.Obstacle.autostart -> localizedString("android.health.obstacle.autostart")
        HealthSync.Obstacle.unused -> localizedString("android.health.obstacle.unused")
    },
    "home.healthSync.obstacle",
) {
    HLButton(localizedString("onboarding.permission.openSettings"), Modifier.testTag("home.healthSync.fix"), variant = HLButton.Variant.secondary, action = onFix)
    if (obstacle.canWait) HLLinkButton(localizedString("Later"), Modifier.testTag("home.healthSync.later"), action = onLater)
}

@Composable
private fun NoticeCard(symbol: String, text: String, identifier: String, answers: @Composable () -> Unit) = HLCard(modifier = Modifier.testTag(identifier)) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        HLIconTextRow(symbol, text)
        answers()
    }
}
