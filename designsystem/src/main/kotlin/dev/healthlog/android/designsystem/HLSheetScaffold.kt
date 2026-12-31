package dev.healthlog.android.designsystem

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import dev.healthlog.android.util.Task

/** What the confirm button of a sheet stands for. */
enum class HLSheetActionKind {
    /** Nothing to confirm: the sheet shows something and only closes. */
    closeOnly,

    /** Keeps the input of a form. */
    save,

    /** Creates the entry the form describes. */
    add,

    /** Leaves a sheet whose changes already took effect. It closes with the cross like a sheet that only shows something. */
    done,

    /** Confirms a form whose step has a word of its own: send, connect, import. */
    confirm,
}

/** The action in a sheet's bar. The caller says what it is, the scaffold where it sits, what it looks like and how it is spoken. */
class HLSheetAction private constructor(
    val kind: HLSheetActionKind,
    val isEnabled: Boolean,
    private val ownWord: String? = null,
    internal val perform: suspend () -> Boolean,
) {
    /** How the confirm button is spoken, or null when the sheet has none. */
    val confirmLabel: String?
        @Composable
        get() = if (!HLSheetBar.showsConfirm(kind)) null else ownWord ?: HLSheetBar.confirmWord(kind)?.text

    companion object {
        /** A sheet that only shows something. */
        val none = HLSheetAction(HLSheetActionKind.closeOnly, isEnabled = true) { true }

        /** Keeps the input. [perform] returns `true` when the sheet may close. */
        fun save(isEnabled: Boolean = true, perform: suspend () -> Boolean) = HLSheetAction(HLSheetActionKind.save, isEnabled, perform = perform)

        /** Creates the entry. [perform] returns `true` when the sheet may close. */
        fun add(isEnabled: Boolean = true, perform: suspend () -> Boolean) = HLSheetAction(HLSheetActionKind.add, isEnabled, perform = perform)

        /** Confirms with a word of the caller's own. Only what is read aloud changes, the check mark and its place stay. */
        fun confirm(word: String, isEnabled: Boolean = true, perform: suspend () -> Boolean) =
            HLSheetAction(HLSheetActionKind.confirm, isEnabled, word, perform)

        /** Leaves a sheet that has nothing left to keep. [perform] runs when the cross is tapped, before the sheet goes. */
        fun done(perform: () -> Unit = {}) = HLSheetAction(HLSheetActionKind.done, isEnabled = true) {
            perform()
            true
        }
    }
}

/** The fixed rules of a sheet's bar, in one place. */
object HLSheetBar {
    /** The identifiers of the two buttons on every sheet, unless the caller names its own. */
    const val closeIdentifier = "hl.sheet.close"
    const val confirmIdentifier = "hl.sheet.confirm"

    /** What happens when the leading button is tapped. */
    enum class CloseStep {
        /** Work is under way: the sheet stays until it has ended. */
        locked,

        /** Input would be lost: the sheet asks before it goes. */
        asksFirst,

        /** Nothing to lose: the sheet goes. */
        leaves,
    }

    /** Every sheet leaves through the cross at the leading edge. */
    @Suppress("UNUSED_PARAMETER")
    fun showsClose(kind: HLSheetActionKind): Boolean = true

    fun showsConfirm(kind: HLSheetActionKind): Boolean = confirmWord(kind) != null || kind == HLSheetActionKind.confirm

    /** Next to a save the leading button cancels, on a sheet that only shows something it closes. */
    fun closeWord(kind: HLSheetActionKind): HLControlWord = when (kind) {
        HLSheetActionKind.save, HLSheetActionKind.add, HLSheetActionKind.confirm -> HLControlWord.cancel
        HLSheetActionKind.closeOnly, HLSheetActionKind.done -> HLControlWord.close
    }

    /** How the leading button is spoken. A sheet whose close stands for a decision brings its own word. */
    @Composable
    fun closeLabel(kind: HLSheetActionKind, own: String? = null): String = own ?: closeWord(kind).text

    fun confirmWord(kind: HLSheetActionKind): HLControlWord? = when (kind) {
        HLSheetActionKind.closeOnly, HLSheetActionKind.confirm, HLSheetActionKind.done -> null
        HLSheetActionKind.save -> HLControlWord.save
        HLSheetActionKind.add -> HLControlWord.add
    }

    fun closeAsksFirst(isDirty: Boolean): Boolean = isDirty

    /** Running work comes first: a sheet that is saving neither closes nor asks whether to discard what it is about to keep. */
    fun closeStep(isDirty: Boolean, isBusy: Boolean): CloseStep = when {
        isBusy -> CloseStep.locked
        closeAsksFirst(isDirty) -> CloseStep.asksFirst
        else -> CloseStep.leaves
    }
}

/** Remembers how a sheet was left, so its caller hears of a close once and never after a confirm. */
internal class HLSheetExit {
    private var isSettled = false

    /** The action went through: whatever happens now is not a close. */
    fun confirmed() {
        isSettled = true
    }

    /** The sheet was closed without confirming. Runs [onClose] the first time only. */
    fun closed(onClose: (() -> Unit)?) {
        if (isSettled) return
        isSettled = true
        onClose?.invoke()
    }
}

/** Runs a sheet's action, one run at a time. */
class HLSheetActionRunner {
    var isRunning by mutableStateOf(false)
        private set

    /** Reports whether the sheet may close. A second tap while a run is under way does nothing, so a save cannot go out twice. */
    suspend fun run(action: HLSheetAction): Boolean {
        if (isRunning || !action.isEnabled) return false
        isRunning = true
        try {
            return action.perform()
        } finally {
            isRunning = false
        }
    }
}

/**
 * The frame of every sheet with a header: the inline title, the close button at
 * the leading edge and the confirm button at the trailing edge, the detents and
 * the grabber, the app background and the question before input is thrown away.
 *
 * [isBusy] is for work the content started itself; while it runs the sheet
 * cannot be closed. [onClose] runs when the sheet is left through the close
 * button, not after a confirm and not for a swipe down.
 */
@Composable
fun HLSheetScaffold(
    title: String,
    modifier: Modifier = Modifier,
    size: HLSheetSize = HLSheetSize.Form,
    action: HLSheetAction = HLSheetAction.none,
    isDirty: Boolean = false,
    isBusy: Boolean = false,
    closeWord: String? = null,
    closeIdentifier: String = HLSheetBar.closeIdentifier,
    confirmIdentifier: String = HLSheetBar.confirmIdentifier,
    onClose: (() -> Unit)? = null,
    /** `false` for a sheet that is only a choice: it leaves by a swipe down, a tap beside it or back. */
    showsCloseButton: Boolean = true,
    detent: PresentationDetent? = null,
    /** What stands in the place of the confirm on a sheet without one, `ToolbarItem`. */
    trailing: (@Composable () -> Unit)? = null,
    /** `.toolbarVisibility(_:for: .navigationBar)`: without its bar the content takes the room. */
    showsBar: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dismiss = LocalDismiss.current
    val runner = remember { HLSheetActionRunner() }
    val exit = remember { HLSheetExit() }
    val stack = remember { HLSheetStack() }
    var asksBeforeDiscard by remember { mutableStateOf(false) }
    val isWorking = isBusy || runner.isRunning

    // Leaves without confirming and tells the caller.
    val leave: () -> Unit = {
        exit.closed(onClose)
        dismiss()
    }
    val confirm: () -> Unit = {
        Task {
            if (runner.run(action)) {
                exit.confirmed()
                dismiss()
            }
        }
    }
    val close: () -> Unit = {
        when (HLSheetBar.closeStep(isDirty, isWorking)) {
            HLSheetBar.CloseStep.locked -> Unit
            HLSheetBar.CloseStep.asksFirst -> asksBeforeDiscard = true
            // The caller's last step runs, then the sheet goes like after a confirm.
            HLSheetBar.CloseStep.leaves -> if (action.kind == HLSheetActionKind.done) confirm() else leave()
        }
    }

    HlSheetPresentation(size, detent)
    val host = LocalHLSheetHost.current
    val currentClose by rememberUpdatedState(close)
    DisposableEffect(host) {
        host?.requestClose = { if (stack.pages.isEmpty()) currentClose() else stack.back() }
        host?.isLeftByBack = { stack.pages.isEmpty() }
        onDispose { host?.requestClose = null; host?.isLeftByBack = { true } }
    }
    HlDiscardGuard(isDirty || stack.holdsInput, asksBeforeDiscard, { asksBeforeDiscard = false }, isSaving = isWorking, onDiscard = leave)

    val topInset = host?.topInset ?: 0.dp
    // A cover is a page: its bar begins right under the status bar.
    val isCover = size == HLSheetSize.Cover
    val rowTop = if (isCover) NavigationBarMetrics.pageTop else NavigationBarMetrics.sheetTop
    val barHeight = if (isCover) NavigationBarMetrics.pageHeight else NavigationBarMetrics.sheetHeight
    CompositionLocalProvider(LocalHlSheetStack provides stack) {
        Box(modifier.fillMaxSize().hlScreenBackground()) {
            val fade = hlAnimation(tween<Float>(350, easing = EaseInOut))
            val barRoom by animateDpAsState(if (showsBar) barHeight else 0.dp, hlAnimation(tween(350, easing = EaseInOut)), label = "bar")
            HLGlassContent { SafeArea(top = topInset + barRoom, content = content) }
            val spoken = action.confirmLabel
            AnimatedVisibility(showsBar, enter = fadeIn(fade), exit = fadeOut(fade)) {
                NavigationBar(
                    title = title,
                    rowTop = rowTop,
                    topInset = topInset,
                    leading = if (!showsCloseButton || !HLSheetBar.showsClose(action.kind)) {
                        null
                    } else {
                        { BarButton("xmark", HLSheetBar.closeLabel(action.kind, closeWord), identifier = closeIdentifier, enabled = !isWorking, action = close) }
                    },
                    trailing = if (spoken == null) trailing else { { ConfirmItem(spoken, confirmIdentifier, action.isEnabled && !isBusy, runner.isRunning, confirm) } },
                )
            }
            SheetPages(stack, topInset, rowTop, barHeight)
        }
    }
}

/**
 * The pages pushed inside the sheet, over the form, which keeps its input below
 * them. Each comes from the right and leaves there; the ones below keep their
 * place and their state, so going back uncovers them.
 */
@Composable
private fun SheetPages(stack: HLSheetStack, topInset: Dp, rowTop: Dp, barHeight: Dp) {
    // Also the ones that are still sliding out.
    val shown = remember { mutableStateListOf<HLSheetStack.Page>() }
    for (page in stack.pages) if (page !in shown) shown += page
    val slide = hlAnimation(UnmeasuredMotion.push())
    val beside = if (LocalAccessibilityReduceMotion.current) 0f else 1f
    for (page in shown.toList()) {
        key(page) {
            val isPushed = page in stack.pages
            // 0 is in its place, 1 beside the sheet.
            val place = remember { Animatable(beside) }
            LaunchedEffect(isPushed) {
                place.animateTo(if (isPushed) 0f else 1f, slide)
                if (!isPushed) shown -= page
            }
            HLGlassScope {
                Box(Modifier.fillMaxSize().graphicsLayer { translationX = size.width * place.value }) {
                    if (page.title == null) {
                        OwnBarPage(page, stack, HLSheetBarPlace(topInset, rowTop, barHeight))
                    } else {
                        HLGlassContent {
                            CompositionLocalProvider(LocalHLSheetPage provides page) { SafeArea(top = topInset + barHeight, content = page.content) }
                        }
                        NavigationBar(
                            title = page.title,
                            rowTop = rowTop,
                            topInset = topInset,
                            leading = page.bar?.leading ?: { BackButton(stack::pop) },
                            trailing = page.bar?.trailing,
                        )
                    }
                }
            }
        }
    }
}

/** A page with its own bar. What it keeps with [rememberPageStore] goes with it, not with the page under the sheet. */
@Composable
private fun OwnBarPage(page: HLSheetStack.Page, stack: HLSheetStack, place: HLSheetBarPlace) {
    val stores = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
    DisposableEffect(stores) { onDispose { stores.viewModelStore.clear() } }
    val isTop = { stack.pages.lastOrNull() === page }
    CompositionLocalProvider(
        LocalViewModelStoreOwner provides stores,
        LocalHLSheetBarPlace provides place,
        LocalIsTopPage provides isTop,
        LocalDismiss provides { if (isTop()) stack.pop() },
        content = page.content,
    )
}

/** The check at the trailing edge, or the spinner in its place while the action runs. */
@Composable
private fun ConfirmItem(spoken: String, identifier: String, enabled: Boolean, isRunning: Boolean, confirm: () -> Unit) {
    if (isRunning) {
        Box(Modifier.size(HLLayout.iconButton), contentAlignment = Alignment.Center) { ProgressView() }
    } else {
        BarButton("checkmark", spoken, style = BarButtonStyle.confirm, identifier = identifier, enabled = enabled, action = confirm)
    }
}

object HLConfirmBarModifier {
    /** Whether the bar shows the confirm at all: always for a form, on a settings page only while there is something to save. */
    fun showsConfirm(isEnabled: Boolean, isRunning: Boolean, hidesUntilChanged: Boolean): Boolean = !hidesUntilChanged || isEnabled || isRunning
}

/**
 * `.hlConfirmBar(_:)`: the confirm of a page pushed inside a sheet, for the
 * trailing place of [HLNavigationPage]. The page goes back when the action
 * returns `true`; the back button stays at the leading edge.
 */
@Composable
fun HlConfirmBar(action: HLSheetAction, identifier: String = HLSheetBar.confirmIdentifier, hidesUntilChanged: Boolean = false) {
    val dismiss = LocalDismiss.current
    val runner = remember { HLSheetActionRunner() }
    val spoken = action.confirmLabel ?: return
    if (!HLConfirmBarModifier.showsConfirm(action.isEnabled, runner.isRunning, hidesUntilChanged)) return
    ConfirmItem(spoken, identifier, action.isEnabled, runner.isRunning) {
        Task { if (runner.run(action)) dismiss() }
    }
}

/**
 * `.hlConfirmBar(_:identifier:backIdentifier:isDirty:isBusy:)` on a page pushed
 * into the stack of a sheet: the confirm stands in the bar of the page, and the
 * page goes back when the action returns `true`. Back cannot ask, so while
 * [isDirty] the cross takes its place and asks first; [isBusy] is work the page
 * started itself. [isDirty] has no default on purpose.
 */
@Composable
fun HlConfirmBar(
    action: HLSheetAction,
    identifier: String,
    isDirty: Boolean,
    backIdentifier: String = HLSheetBar.closeIdentifier,
    isBusy: Boolean = false,
) {
    val stack = LocalHlSheetStack.current ?: return
    val page = LocalHLSheetPage.current ?: return
    val runner = remember { HLSheetActionRunner() }
    var asksBeforeDiscard by remember { mutableStateOf(false) }
    val isWorking = isBusy || runner.isRunning
    val step = HLSheetBar.closeStep(isDirty, isWorking)
    val currentAction by rememberUpdatedState(action)
    val label = HLSheetBar.closeLabel(action.kind, null)
    val spoken = action.confirmLabel
    val onBack: () -> Unit = { if (step == HLSheetBar.CloseStep.asksFirst) asksBeforeDiscard = true }
    val bar = HLSheetPageBar(
        holdsBack = step != HLSheetBar.CloseStep.leaves,
        onBack = onBack,
        leading = {
            if (step == HLSheetBar.CloseStep.leaves) {
                BackButton(stack::pop)
            } else {
                BarButton("xmark", label, identifier = backIdentifier, enabled = !isWorking, action = onBack)
            }
        },
        trailing = {
            if (spoken != null) {
                ConfirmItem(spoken, identifier, currentAction.isEnabled && !isBusy, runner.isRunning) {
                    Task { if (runner.run(currentAction)) stack.pop() }
                }
            }
        },
    )
    SideEffect { page.bar = bar }
    HlDiscardQuestion(if (asksBeforeDiscard) Unit else null, { asksBeforeDiscard = false }) { stack.pop() }
}

/**
 * A page with a form of its own, pushed on the stack of a screen: the confirm in
 * its bar, and back asks first while [isDirty], also the gesture of the system.
 * `.hlConfirmBar(_:identifier:isDirty:isBusy:)` on such a page.
 */
@Composable
fun HLConfirmPage(
    title: String,
    action: HLSheetAction,
    identifier: String,
    isDirty: Boolean,
    modifier: Modifier = Modifier,
    backIdentifier: String = HLSheetBar.closeIdentifier,
    isBusy: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dismiss = LocalDismiss.current
    var asksBeforeDiscard by remember { mutableStateOf(false) }
    val holdsBack = isDirty || isBusy
    val leave = { if (isDirty && !isBusy) asksBeforeDiscard = true }
    BackHandler(enabled = holdsBack, onBack = leave)
    HlDiscardQuestion(if (asksBeforeDiscard) Unit else null, { asksBeforeDiscard = false }) { dismiss() }
    HLNavigationPage(
        onBack = dismiss,
        modifier = modifier,
        title = title,
        close = if (holdsBack) HLPageClose(HLControlWord.cancel.text, backIdentifier, isEnabled = !isBusy, action = leave) else null,
        trailing = { HlConfirmBar(action, identifier = identifier) },
        content = content,
    )
}

// omitted: titleText: the title is a parameter here, no view asks for it
// omitted: hlFormRowSurface: every Section of HLForm has it
// omitted: closeBeside, besideMenu, column, go, hasCross, sheet: a column beside the page and a popover, both on an iPad only
// omitted: hasUnsavedChanges: a list beside its page asks for it
// inlined: hlConfirmBarOnceChanged: HlConfirmBar with hidesUntilChanged and rememberAskingBack
