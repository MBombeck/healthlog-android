package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/** How high a sheet stands. The names say what it is for; the detents behind them are decided here. */
sealed interface HLSheetSize {
    /** Opens at half height and can be dragged to full: quick pickers, short content. */
    data object Standard : HLSheetSize

    /** Half height only: compact pickers that should never grow. */
    data object Compact : HLSheetSize

    /** Full height only: long forms and editors, where the keyboard needs room. The default. */
    data object Form : HLSheetSize

    /** As tall as its content, which the caller measured. */
    data class Fitted(val height: Dp) : HLSheetSize

    /** A form that is full height on the phone and as tall as its content in a form sheet. */
    data class FormMeasured(val height: Dp?) : HLSheetSize

    /** A `fullScreenCover`: the whole window without corners and grabber, not dragged. It goes by its cross, by back or by its content. */
    data object Cover : HLSheetSize

    /** Full height on the phone, a wide page in a large window. */
    data object Wide : HLSheetSize

    val detents: List<PresentationDetent>
        get() = when (this) {
            Standard -> listOf(PresentationDetent.Medium, PresentationDetent.Large)
            Compact -> listOf(PresentationDetent.Medium)
            Form, is FormMeasured, Cover, Wide -> listOf(PresentationDetent.Large)
            is Fitted -> listOf(PresentationDetent.Height(height))
        }

    companion object {
        /** A short sheet as tall as its scrolling content plus the bar. Until the content was measured (0) it stands at [fallback]. */
        fun content(measuredHeight: Dp, fallback: HLSheetSize = Standard): HLSheetSize =
            if (measuredHeight <= 0.dp) fallback else Fitted(ceil((measuredHeight + HLSheet.barAllowance).value).dp)
    }
}

// omitted: HLSheetSizing, HLSheetPresentationSizing: form sheets of a large window; the first version has one column everywhere
// omitted: hlPresentingSizeClass, hlSheetIsDraggable, hlPresentedInSheet: tell a form sheet from a bottom sheet, see above
// omitted: resolve, formFitted, formSystem, formHeight, page, unset, formDetent, showsDragIndicator, tallForm, proposedSize, sizing: see above
// omitted: focusesOnOpen: always true here, see above
// inlined: hlSheetHead: HLSheetScaffold, which has the stack of the pages in a sheet

object HLSheet {
    val detents: List<PresentationDetent> = HLSheetSize.Form.detents

    // omitted: dragIndicator: a sheet here always has its grabber

    /** The focus comes after the sheet has settled; earlier the keyboard cuts the rest of its way short. */
    val focusDelay: Duration = 600.milliseconds

    /** Room for a sheet's bar above content that measured itself. */
    val barAllowance: Dp = 52.dp
}

/** `.hlFocusOnSettle(_:)`: puts the keyboard up once the sheet stands. */
@Composable
fun HlFocusOnSettle(focus: FocusRequester) = LaunchedEffect(focus) {
    delay(HLSheet.focusDelay)
    focus.requestFocus()
}

/** `.hlSheetPresentation(_:selection:)`: how high the sheet around this content stands, and the detent it moves to on its own. */
@Composable
fun HlSheetPresentation(size: HLSheetSize = HLSheetSize.Form, selection: PresentationDetent? = null) {
    val host = LocalHLSheetHost.current
    SideEffect {
        host?.size = size
        host?.detent = selection
    }
}

// omitted: hlSheetContentHeight: a scrolling content reports ScrollState.maxValue plus its viewport, see HLInfoSheet
// omitted: anchored, popover, requestedSize: a popover at the control that opened it, in a regular window of an iPad; in a compact one it is this sheet
