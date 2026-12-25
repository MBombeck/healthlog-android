package dev.healthlog.android.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLPageColumnSide.trailing
import dev.healthlog.android.models.avatarInitials
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.screens.dashboard.DashboardParallaxMath
import dev.healthlog.android.screens.dashboard.DashboardSyncAvatar
import dev.healthlog.android.screens.dashboard.DashboardSyncStatusPanel
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized

/** The greeting with the date, the avatar beside it, and under both the state of the sync once somebody asked for it. */
@Composable
fun DashboardHeader(
    container: AppContainer,
    onShowProfile: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    /** How far the page is scrolled, in pixels. Read while drawing, so a frame of scrolling composes nothing. */
    scrollOffset: () -> Int = { 0 },
) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val summary = container.overview.dashboardStore.summary
    val profile = container.settingsStore.profile
    val user = (container.authStore.phase as? AuthStore.Phase.Authenticated)?.user
    val avatars = container.avatarStore
    var showsSyncStatus by remember { mutableStateOf(false) }
    val toggleStatus = { showsSyncStatus = !showsSyncStatus }
    LaunchedEffect(user?.id, profile?.avatarUrl) { avatars.load(avatarURLPath = profile?.avatarUrl) }
    // The server's greeting follows the time of day.
    val salutation = summary?.greeting?.salutation?.takeIf { it.isNotEmpty() } ?: localizedString("Hi")
    Column(modifier) {
        DashboardHeaderLine(
            greeting = { place ->
                ContextMenu({ Button(localized("sync.activity.showStatus"), systemImage = "arrow.triangle.2.circlepath", action = toggleStatus) }, place) {
                    DashboardGreeting(
                        salutation, HLDateFormat.weekdayDayMonth(summary?.greeting?.date ?: HLClock.now()),
                        Modifier.graphicsLayer { alpha = DashboardParallaxMath.greetingOpacity(scrollOffset().toDp().value, reduceMotion) },
                    )
                }
            },
            trailing = {
                DashboardSyncAvatar(container.syncStateStore, onShowProfile, toggleStatus) {
                    HLProfileAvatar(
                        scaledMetric(HLLayout.iconButton, relativeTo = Font.TextStyle.title3).coerceAtMost(HLHitTarget.minimum * 1.5f),
                        initials = profile?.avatarInitials ?: "?",
                        image = remember(avatars.image) { avatars.image?.asImageBitmap() },
                    )
                }
            },
        )
        AnimatedVisibility(
            showsSyncStatus,
            enter = if (reduceMotion) fadeIn(snap()) else expandVertically(HLMotion.spring()) + fadeIn(HLMotion.spring()),
            exit = if (reduceMotion) fadeOut(snap()) else shrinkVertically(HLMotion.spring()) + fadeOut(HLMotion.spring()),
        ) {
            Box(Modifier.padding(top = HLSpace.md)) { DashboardSyncStatusPanel(container.syncStateStore, onOpenDiagnostics) { showsSyncStatus = false } }
        }
    }
}

@Composable
fun DashboardGreeting(salutation: String, date: String, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(HLTabHeaderMetrics.subtitleGap)) {
    Text(salutation, Modifier.semantics { heading() }.testTag("dashboard.greeting"), font = Font.hlLargeTitle, foregroundStyle = HLText.primary)
    Text(date, HLTextRole.pageSubtitle)
}

/** The greeting in the measures of [HLTabHeader], the avatar beside it, at the accessibility sizes under it. */
@Composable
fun DashboardHeaderLine(greeting: @Composable (Modifier) -> Unit, trailing: @Composable () -> Unit) {
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLTabHeaderMetrics.stackedGap)) {
            greeting(Modifier.fillMaxWidth())
            Box(Modifier.align(Alignment.End)) { trailing() }
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HLTabHeaderMetrics.titleActionGap), verticalAlignment = Alignment.Top) {
            greeting(Modifier.weight(1f).heightIn(min = HLTabHeaderMetrics.titleLineHeight))
            trailing()
        }
    }
}
// inlined: greetingRow, greeting, syncAvatar, avatarReloadToken, salutation, formattedDate, avatarInitials: inside DashboardHeader
// omitted: avatarPlacement, barAvatarSide, barAvatarBase: the avatar in the bar belongs to the wide window of the iPad
// omitted: avatarEmail: the avatar here is a picture or initials
// omitted: parallax: the page draws the shift itself, see DashboardParallax
// inlined: showProfile: openAccount of the doors
// inlined: title: localizedString in the row
