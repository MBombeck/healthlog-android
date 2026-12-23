package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Measures of the bars the system draws on iOS. */
internal object NavigationBarMetrics {
    /** Under the status bar of a page. */
    val pageHeight: Dp = 54.dp

    /** In a sheet the buttons stand 16 from its corner. */
    val sheetHeight: Dp = 70.dp
}

/** How a button in a bar is drawn. */
internal enum class BarButtonStyle {
    /** The symbol on glass: back, close, share. */
    glass,

    /** `Button(role: .confirm)`: the check on the ink of the app. */
    confirm,
}

/** A round button of a bar, 44 high. */
@Composable
internal fun BarButton(
    systemImage: String,
    label: String,
    modifier: Modifier = Modifier,
    style: BarButtonStyle = BarButtonStyle.glass,
    identifier: String? = null,
    enabled: Boolean = true,
    action: () -> Unit,
) {
    val tagged = if (identifier != null) modifier.testTag(identifier) else modifier
    Button(action, tagged.semantics { contentDescription = label }, enabled) {
        val isEnabled = LocalIsEnabled.current
        val surface = when {
            style == BarButtonStyle.glass -> Modifier.hlGlassEffect()
            isEnabled -> Modifier.background(HLText.primary, Circle)
            else -> Modifier.background(HLSurface.tertiary, Circle)
        }
        Box(surface.size(HLLayout.iconButton), contentAlignment = Alignment.Center) {
            Image(
                systemImage,
                if (isEnabled) Modifier else Modifier.alpha(0.5f),
                Font.system(17.dp, Font.Weight.semibold),
                if (style == BarButtonStyle.confirm && isEnabled) HLSurface.primary else HLText.primary,
            )
        }
    }
}

/**
 * The bar at the top of a page or a sheet: a button at the leading edge, the
 * title in the middle, actions at the trailing edge. The content scrolls under
 * it and fades into the page, the soft scroll edge.
 */
@Composable
internal fun NavigationBar(
    title: String?,
    height: Dp,
    topInset: Dp,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val page = HLSurface.primary
    Box(
        modifier
            .fillMaxWidth()
            .height(topInset + height)
            .drawBehind { drawRect(Brush.verticalGradient(0f to page, 0.6f to page.opacity(0.9), 1f to page.opacity(0.0))) }
            .padding(start = HLLayout.pageMargin, top = topInset, end = HLLayout.pageMargin),
    ) {
        if (title != null) {
            // The title keeps 17 pt at every text size and stands in the middle of the bar, clear of a button on each side.
            Text(
                title,
                Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = HLLayout.iconButton + HLSpace.sm)
                    .semantics { heading() },
                Font.system(17.dp, Font.Weight.semibold),
                HLText.primary,
                lineLimit = 1,
                multilineTextAlignment = TextAlign.Center,
            )
        }
        Row(Modifier.fillMaxWidth().align(Alignment.Center), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Box { leading?.invoke() }
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) { trailing?.invoke() }
        }
    }
}

/**
 * A page pushed onto a stack: the bar of `NavigationStack` with the back button,
 * the inline title if the page has one, and the page's actions
 * (`.hlPageActions(_:)`). [content] is an [HLPage] or a form; both leave the
 * room of the bar free above their first element.
 */
@Composable
fun HLNavigationPage(
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    title: String? = null,
    actions: HLTabHeaderActions = HLTabHeaderActions.none,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) = HLGlassScope {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val hasBar = onBack != null || title != null || actions.items.isNotEmpty() || trailing != null
    Box(modifier.fillMaxSize().hlScreenBackground()) {
        SafeArea(top = top + if (hasBar) NavigationBarMetrics.pageHeight else 0.dp, content = content)
        if (hasBar) {
            NavigationBar(
                title = title,
                height = NavigationBarMetrics.pageHeight,
                topInset = top,
                leading = if (onBack == null) null else { { BarButton("chevron.backward", localizedString("Back"), identifier = "BackButton", action = onBack) } },
                trailing = {
                    HLPageActions(actions)
                    trailing?.invoke()
                },
            )
        }
    }
}

/**
 * Hands down the room the bars take and lets a page add its own to it. The
 * keyboard is not part of that room, it makes the page itself shorter: Compose
 * scrolls the field someone types into to where the page can be seen, and
 * behind the keyboard it cannot.
 */
@Composable
internal fun SafeArea(top: Dp? = null, bottom: Dp? = null, content: @Composable () -> Unit) {
    val outer = LocalSafeAreaInsets.current
    val system = WindowInsets.navigationBars.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
    val insets = PaddingValues(
        top = top ?: outer.calculateTopPadding(),
        bottom = if (bottom == null) maxOf(system, outer.calculateBottomPadding()) else bottom + system,
    )
    CompositionLocalProvider(LocalSafeAreaInsets provides insets) {
        Box(Modifier.imePadding(), propagateMinConstraints = true) { content() }
    }
}
