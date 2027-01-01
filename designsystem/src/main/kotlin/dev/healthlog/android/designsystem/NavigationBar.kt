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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/** Measures of the bars the system draws on iOS. */
internal object NavigationBarMetrics {
    /** The row of the buttons and the title. */
    val row: Dp = HLLayout.iconButton

    /** What stays free under the row. */
    val below: Dp = 10.dp

    /** On a page the row begins right under the status bar. */
    val pageTop: Dp = 0.dp
    val pageHeight: Dp = pageTop + row + below

    /** The status bar of an iPhone leaves air under its signs, a low one of Android does not. */
    fun air(under: Dp): Dp = if (under > 0.dp && under < 44.dp) 6.dp else 0.dp

    /** In a sheet the buttons stand as far from its upper edge as from its side. */
    val sheetTop: Dp = HLLayout.pageMargin
    val sheetHeight: Dp = sheetTop + row + below

    /** The symbols of the bar, measured on the arrow (11 x 18.9) and the cross (16.8 x 16.8) in the pictures of the iPhone. */
    val symbol: Font = Font.system(21.5.dp, Font.Weight.medium)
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
    /** The system draws its back arrow in its own label colour, the app its buttons in the colour of its texts. */
    ink: Color = HLText.primary,
    action: () -> Unit,
) {
    val tagged = if (identifier != null) modifier.testTag(identifier) else modifier
    Button(action, tagged.semantics { contentDescription = label }, enabled, SystemButtonStyle) {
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
                NavigationBarMetrics.symbol,
                if (style == BarButtonStyle.confirm && isEnabled) HLSurface.primary else ink,
            )
        }
    }
}

/** The back button of the system, the same on a page and inside a sheet. */
@Composable
internal fun BackButton(action: () -> Unit) =
    BarButton("chevron.backward", localizedString("Back"), identifier = "BackButton", ink = SystemColor.label, action = action)

/**
 * The bar at the top of a page or a sheet: a button at the leading edge, the
 * title in the middle, actions at the trailing edge. The row stands [rowTop]
 * below [topInset]. The content scrolls under the bar and loses its outline
 * there, the soft scroll edge.
 */
@Composable
internal fun NavigationBar(
    title: String?,
    rowTop: Dp,
    topInset: Dp,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    /** The face of a title the page sets itself, `ToolbarItem(placement: .principal)`. The system's own grows only as far as the bar has room. */
    titleRole: HLTextRole? = null,
) {
    val top = topInset + rowTop
    val height = top + NavigationBarMetrics.row + NavigationBarMetrics.below
    BarRow(
        modifier
            .fillMaxWidth()
            .height(height)
            // Without a blur the page's colour stands down to the lower edge of the title.
            .hlScrollEdge(HLScrollEdge.top, solid = (top + NavigationBarMetrics.row * 0.75f) / height)
            .padding(start = HLLayout.pageMargin, top = top, end = HLLayout.pageMargin, bottom = NavigationBarMetrics.below),
        title = {
            if (title != null && titleRole != null) {
                Text(title, titleRole, Modifier.semantics { heading() }, lineLimit = 2, minimumScaleFactor = 0.8f, multilineTextAlignment = TextAlign.Center)
            } else if (title != null) {
                Text(
                    title,
                    Modifier.semantics { heading() },
                    Font.system(LocalDynamicTypeSize.current.inBar(17.dp), Font.Weight.semibold),
                    SystemColor.label,
                    lineLimit = 2,
                    minimumScaleFactor = 0.8f * LocalDynamicTypeSize.current.minimumScaleInBar,
                    multilineTextAlignment = TextAlign.Center,
                )
            }
        },
        leading = { leading?.invoke() },
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) { trailing?.invoke() }
        },
    )
}

/**
 * The title stands in the middle of the bar, clear of a button on each side.
 * Where the buttons take more than that, it moves aside, then it takes a second
 * line and smaller letters, and only then it loses its end.
 */
@Composable
private fun BarRow(modifier: Modifier, title: @Composable () -> Unit, leading: @Composable () -> Unit, trailing: @Composable () -> Unit) = Layout(
    {
        Box { title() }
        Box { leading() }
        Box { trailing() }
    },
    modifier,
) { (text, start, end), constraints ->
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val first = start.measure(loose)
    val last = end.measure(loose)
    val button = HLLayout.iconButton.roundToPx()
    val gap = HLSpace.sm.roundToPx()
    val from = max(first.width, button) + gap
    val to = constraints.maxWidth - max(last.width, button) - gap
    val middle = text.measure(loose.copy(maxWidth = max(0, to - from)))
    layout(constraints.maxWidth, constraints.maxHeight) {
        fun centred(height: Int) = (constraints.maxHeight - height) / 2
        middle.placeRelative(((constraints.maxWidth - middle.width) / 2).coerceIn(from, max(from, to - middle.width)), centred(middle.height))
        first.placeRelative(0, centred(first.height))
        last.placeRelative(constraints.maxWidth - last.width, centred(last.height))
    }
}

/** How much of the top of every page a strip over the pages takes, below the status bar. */
val LocalTopNotice = compositionLocalOf { 0.dp }

/** The cross at the leading edge of a page, see `close` of [HLNavigationPage]. */
class HLPageClose(val label: String, val identifier: String, val isEnabled: Boolean = true, val action: () -> Unit)

/** Where the bar of an [HLNavigationPage] stands inside a sheet: in the row of the sheet's own bar. Null on a page of the app. */
internal class HLSheetBarPlace(val topInset: Dp, val rowTop: Dp, val height: Dp)

internal val LocalHLSheetBarPlace = compositionLocalOf<HLSheetBarPlace?> { null }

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
    /** `.hlPushedPageHead(_:)`: the name of a page that heads itself with an [HLTabHeader]. The bar takes it over once that has scrolled away. */
    pushedHead: String? = null,
    /** `.navigationBarBackButtonHidden(true)` with a cross in its place: a step inside the page is left, not the page. */
    close: HLPageClose? = null,
    content: @Composable () -> Unit,
) = HLGlassScope {
    val place = LocalHLSheetBarPlace.current
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val top = place?.topInset ?: (statusBar + NavigationBarMetrics.air(under = statusBar) + LocalTopNotice.current)
    val isTopPage = LocalIsTopPage.current
    val head = remember(pushedHead != null) { if (pushedHead != null) HLPushedPageHead() else null }
    val hasBar = onBack != null || close != null || title != null || actions.items.isNotEmpty() || trailing != null
    Box(modifier.fillMaxSize().hlScreenBackground()) {
        HLGlassContent {
            CompositionLocalProvider(LocalHLPushedPageHead provides head) {
                SafeArea(top = top + if (hasBar) place?.height ?: NavigationBarMetrics.pageHeight else 0.dp, content = content)
            }
        }
        if (hasBar) {
            NavigationBar(
                title = title ?: pushedHead.takeIf { head?.namesPage() == true },
                titleRole = if (title == null) HLTextRole.areaHeader else null,
                rowTop = place?.rowTop ?: NavigationBarMetrics.pageTop,
                topInset = top,
                leading = when {
                    close != null -> {
                        { BarButton("xmark", close.label, identifier = close.identifier, enabled = close.isEnabled, action = close.action) }
                    }
                    onBack != null -> {
                        { BackButton { if (isTopPage()) onBack() } }
                    }
                    else -> null
                },
                trailing = {
                    HLPageActions(actions)
                    trailing?.invoke()
                },
            )
        } else if (place == null) {
            // A page with its title in itself scrolls under the status bar, and its clock was read through the content.
            Box(Modifier.fillMaxWidth().height(top + NavigationBarMetrics.below).hlScrollEdge(HLScrollEdge.top, solid = top / (top + NavigationBarMetrics.below)))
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
    // The bar of the page stands above the one of the tabs.
    val insets = PaddingValues(
        top = top ?: outer.calculateTopPadding(),
        bottom = maxOf(system, outer.calculateBottomPadding()) + (bottom ?: 0.dp),
    )
    CompositionLocalProvider(LocalSafeAreaInsets provides insets) {
        Box(Modifier.imePadding(), propagateMinConstraints = true) { content() }
    }
}
