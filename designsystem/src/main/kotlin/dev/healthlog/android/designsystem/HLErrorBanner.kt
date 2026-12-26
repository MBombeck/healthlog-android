package dev.healthlog.android.designsystem

import android.content.ClipData
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.RecentFailureLog
import dev.healthlog.android.util.ServerErrorID
import kotlinx.coroutines.launch

/**
 * A failure over a page that still shows its stored content: what happened, the
 * way to try again, and the id to give to whoever runs the server. At the
 * accessibility sizes the button moves below the message.
 */
@Composable
fun ErrorBanner(error: HLError?, modifier: Modifier = Modifier, failureLog: RecentFailureLog = RecentFailureLog.shared, retry: (() -> Unit)? = null) {
    if (error == null) return
    // The server's id of the request, when it was the server that failed.
    val errorID = failureLog.displayID(error)
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    // The id last copied from this banner, so the button can say so.
    var copiedID by remember { mutableStateOf<String?>(null) }
    val copy = { id: String ->
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("HealthLog", id))) }
        copiedID = id
    }
    val stacked = LocalDynamicTypeSize.current.isAccessibilitySize
    val title = localizedString("Error")
    val tryAgain = localizedString("Try again")
    val copyID = localizedString("error.id.copy")
    val idLabel = localizedString("error.id.label")
    val spoken = if (errorID == null) error.userFacingDescription else "${error.userFacingDescription}, $idLabel ${ServerErrorID.short(errorID)}"
    val message = @Composable {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Image("exclamationmark.triangle.fill", font = Font.hlBody, foregroundStyle = Color.White)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                Text(if (retry == null) error.userFacingDescription else error.retryBannerDescription, font = Font.hlCaption, foregroundStyle = Color.White, lineLimit = if (stacked) null else 3)
                if (errorID != null) {
                    // Small and quiet: the id is for a support conversation. The whole line is the button.
                    Button({ copy(errorID) }) {
                        Row(Modifier.heightIn(min = HLHitTarget.minimum).alpha(0.9f), horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                            Text(idLabel, font = Font.hlCaption2, foregroundStyle = Color.White)
                            Text(ServerErrorID.short(errorID), font = Font.hlCaption2.monospaced(), foregroundStyle = Color.White)
                            Image(if (copiedID == errorID) "checkmark" else "doc.on.doc", font = Font.hlCaption2, foregroundStyle = Color.White)
                        }
                    }
                }
            }
        }
    }
    val surface = modifier
        .padding(start = HLSpace.lg, top = HLSpace.lg, end = HLSpace.lg)
        .fillMaxWidth()
        .clearAndSetSemantics {
            testTag = "hl.errorBanner"
            contentDescription = title
            stateDescription = spoken
            customActions = listOfNotNull(
                retry?.let { CustomAccessibilityAction(tryAgain) { it(); true } },
                errorID?.let { CustomAccessibilityAction(copyID) { copy(it); true } },
            )
        }
        .background(HLColor.statusBadFill, RoundedRectangle(HLRadius.md))
        .padding(horizontal = HLSpace.md, vertical = HLSpace.sm)
    if (stacked) {
        Column(surface, verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            message()
            if (retry != null) {
                Button(retry) {
                    // As wide as the banner and rounded, so it grows with its words.
                    Box(
                        Modifier.fillMaxWidth().background(HLColor.statusBadFillControl, RoundedRectangle(HLRadius.sm)).heightIn(min = HLHitTarget.minimum)
                            .padding(horizontal = HLSpace.sm, vertical = HLSpace.xs),
                        contentAlignment = Alignment.Center,
                    ) { Text(tryAgain, font = Font.hlCaption.weight(Font.Weight.semibold), foregroundStyle = Color.White, multilineTextAlignment = TextAlign.Center) }
                }
            }
        }
    } else {
        Row(surface, horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Box(Modifier.weight(1f)) { message() }
            if (retry != null) Button(retry) { BannerRetryLabel(tryAgain) }
        }
    }
}

/**
 * `.hlErrorBannerOverlay(error:retry:)`: a page with the banner at its top. The
 * content starts below the banner instead of under it and still scrolls; the
 * banner slides in and out.
 */
@Composable
fun HlErrorBannerOverlay(error: HLError?, modifier: Modifier = Modifier, retry: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val outer = LocalSafeAreaInsets.current.calculateTopPadding()
    var bannerHeight by remember { mutableStateOf(0.dp) }
    // What it said stays readable while it slides away.
    var last by remember { mutableStateOf(error) }
    if (error != null) last = error
    Box(modifier.fillMaxSize()) {
        SafeArea {
            val insets = LocalSafeAreaInsets.current
            CompositionLocalProvider(LocalSafeAreaInsets provides remember(insets) { RoomBelowBanner(insets) { bannerHeight } }, content = content)
        }
        AnimatedVisibility(
            visible = error != null,
            modifier = Modifier.padding(top = outer).onSizeChanged { bannerHeight = with(density) { it.height.toDp() } },
            enter = fadeIn(hlAnimation(tween(300, easing = EaseInOut))) + expandVertically(hlAnimation(tween(300, easing = EaseInOut))),
            exit = fadeOut(hlAnimation(tween(300, easing = EaseInOut))) + shrinkVertically(hlAnimation(tween(300, easing = EaseInOut))),
        ) { ErrorBanner(last, Modifier.padding(bottom = HLSpace.sm), retry = retry) }
    }
}

/**
 * [insets] and the height the [banner] has right now. Asked in the layout, so a
 * banner that slides in pushes the page down and composes nothing of it.
 */
private class RoomBelowBanner(private val insets: PaddingValues, private val banner: () -> Dp) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = insets.calculateLeftPadding(layoutDirection)
    override fun calculateTopPadding(): Dp = insets.calculateTopPadding() + banner()
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = insets.calculateRightPadding(layoutDirection)
    override fun calculateBottomPadding(): Dp = insets.calculateBottomPadding()
}

// omitted: hlReserveErrorBannerSpace: HlErrorBannerOverlay keeps the room itself, so no page has to add it
// omitted: t_reloads_the_data_from_the_server_fec9: Android reads the name of an action and has no hint beside it; the name says what it does
// omitted: hl.errorBanner.errorID: the banner is one element for a screen reader, copying the id is an action of it
