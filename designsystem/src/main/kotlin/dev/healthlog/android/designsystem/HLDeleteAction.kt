package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.Task

/**
 * How something is deleted. The caller only names the step: a single entry
 * that can be brought back goes at once and the undo hint appears; a container
 * with history behind it asks first. What the button says and how the question
 * looks is decided here.
 */
class HLDeleteAction private constructor(
    internal val step: Step,
    /** The word on the control and on the red answer of the question. Null is "Delete". */
    private val word: String?,
    /** The sign that goes with the word. */
    internal val symbol: String,
    internal val perform: suspend () -> Unit,
) {
    internal sealed interface Step {
        data object Undoable : Step
        data class Confirmed(val title: String, val message: String?) : Step
    }

    val requiresConfirmation: Boolean get() = step is Step.Confirmed

    /** A swipe to the end deletes only where nothing is asked. */
    val allowsFullSwipe: Boolean get() = !requiresConfirmation

    /** Carries out the deletion itself, without a question. */
    suspend fun run() = perform()

    internal val question: Step.Confirmed? get() = step as? Step.Confirmed

    /** The red answer of the question, and how a control without words of its own is spoken. */
    internal val wordText: String
        @Composable
        get() = word ?: HLControlWord.delete.text

    companion object {
        const val deleteSymbol = "trash"

        /** Deletes at once. [perform] removes the entry through its store, which offers the way back. [word] is for an entry that is discarded before it was saved. */
        fun undoable(word: String? = null, perform: suspend () -> Unit) = HLDeleteAction(Step.Undoable, word, deleteSymbol, perform)

        /** Asks first, then deletes. [word] is for the few red actions that end something without deleting an entry. */
        fun confirmed(title: String, message: String? = null, word: String? = null, symbol: String = deleteSymbol, perform: suspend () -> Unit) =
            HLDeleteAction(Step.Confirmed(title, message), word, symbol, perform)
    }
}

/** Takes a deletion from the control that starts it to the question, and keeps it from running twice. */
class HLDeleteRunner {
    /** `true` from the tap until the deletion has returned. */
    var isRunning by mutableStateOf(false)
        private set

    /** The deletion the question is about. It stays after the answer, so the words do not vanish while the question fades. */
    internal var asked by mutableStateOf<HLDeleteAction?>(null)
        private set
    internal var isAsking by mutableStateOf(false)

    /**
     * What a tap on a delete control does: ask, or delete. [endsSwipe]: the
     * touch is the end of a sideways pull on the row the control stands in
     * ([LocalHlSwipeIsActive]), and no tap.
     */
    internal fun trigger(action: HLDeleteAction, endsSwipe: Boolean = false) {
        if (isRunning || endsSwipe) return
        if (action.requiresConfirmation) {
            asked = action
            isAsking = true
        } else {
            start(action)
        }
    }

    /** The answer "delete" to the question. */
    internal fun confirm() {
        isAsking = false
        val asked = asked
        if (asked == null || isRunning) return
        start(asked)
    }

    /** Carries out the deletion and reports whether it ran. A second call while one is under way does nothing. */
    suspend fun run(action: HLDeleteAction): Boolean {
        if (isRunning) return false
        isRunning = true
        try {
            action.run()
        } finally {
            isRunning = false
        }
        return true
    }

    /** Locks before the task starts: two taps in the same turn would otherwise both pass the check. */
    private fun start(action: HLDeleteAction) {
        isRunning = true
        Task {
            try {
                action.run()
            } finally {
                isRunning = false
            }
        }
    }
}

/** The question in front of a confirmed deletion. An undoable one has none. */
@Composable
internal fun HLDeleteConfirmation(runner: HLDeleteRunner) {
    val question = runner.asked?.question
    HlConfirmDestructive(
        title = question?.title.orEmpty(),
        isPresented = runner.isAsking,
        onDismiss = { runner.isAsking = false },
        confirm = runner.asked?.wordText ?: HLControlWord.delete.text,
        message = question?.message,
        action = runner::confirm,
    )
}

internal val LocalHLDeleteRunner = compositionLocalOf<HLDeleteRunner?> { null }

/**
 * `.hlDeleteConfirmation()`: asks the question for every delete entry of a menu
 * below. It belongs around the menu, never on the entry: a menu is gone the
 * moment an entry is tapped.
 */
@Composable
fun HlDeleteConfirmation(content: @Composable () -> Unit) {
    val runner = remember { HLDeleteRunner() }
    CompositionLocalProvider(LocalHLDeleteRunner provides runner, content = content)
    HLDeleteConfirmation(runner)
}

// inlined: hlSwipeDelete, HLSwipeDelete: HLDeleteAction+Swipe.kt

/** What a [MenuContent] needs to hold a delete entry: take it where the menu is built. */
class HLDeleteMenuEntry internal constructor(private val word: String, private val action: HLDeleteAction, private val runner: HLDeleteRunner?) {
    internal fun addTo(menu: MenuContent, identifier: String?) = menu.Button(word, action.symbol, ButtonRole.destructive, identifier = identifier) {
        when {
            runner != null -> runner.trigger(action)
            action.requiresConfirmation -> HLLog.ui.warning("HLDeleteMenuItem needs HlDeleteConfirmation around its menu to ask first")
            else -> Task { action.run() }
        }
    }
}

/** The word and the runner of a delete entry, from the composition around the menu. */
@Composable
fun rememberDeleteMenuEntry(action: HLDeleteAction): HLDeleteMenuEntry = HLDeleteMenuEntry(action.wordText, action, LocalHLDeleteRunner.current)

/** Deleting as an entry of a menu. */
fun MenuContent.HLDeleteMenuItem(entry: HLDeleteMenuEntry, identifier: String? = null) = entry.addTo(this, identifier)

object HLDeleteButton {
    /** The call names the form, because the button cannot see where it stands. None is a red surface. */
    enum class Form {
        /** A row of a form: red words, flush with the rows around it. */
        row,

        /** On a page: the destructive variant of [HLButton]. */
        page,

        /** The red sign alone at the end of a row, on a touch area of 44. */
        icon,

        /** Sign and title for a bar. A question is asked by the [HlDeleteConfirmation] around the screen where there is one. */
        bar,

        /** Takes one element out of a list being edited: the red minus at the leading edge. Spoken "Remove" unless a title is given. */
        remove,
    }

    const val removeSymbol = "minus.circle.fill"
}

/** The delete button outside a swipe and a menu. Without a [title] it says the word of its action. */
@Composable
fun HLDeleteButton(
    form: HLDeleteButton.Form,
    action: HLDeleteAction,
    modifier: Modifier = Modifier,
    title: String? = null,
    enabled: Boolean = true,
    /** How wide the [HLDeleteButton.Form.page] button stands; the other forms do not read it. */
    width: HLButton.Width = HLButton.Width.full,
    /** The runner of a row that offers the same deletion in more than one way (the sign, a pull, the long-press menu). The row itself asks the question. */
    rowRunner: HLDeleteRunner? = null,
) {
    val own = remember { HLDeleteRunner() }
    val runner = rowRunner ?: own
    val swipeIsActive = LocalHlSwipeIsActive.current
    val label = title ?: if (form == HLDeleteButton.Form.remove) localizedString("Remove") else action.wordText
    val trigger = { runner.trigger(action, endsSwipe = swipeIsActive) }
    val isEnabled = enabled && !runner.isRunning
    when (form) {
        HLDeleteButton.Form.row -> Button(trigger, modifier, isEnabled) {
            Box(Modifier.fillMaxWidth().heightIn(min = HLLayout.rowMinHeight), contentAlignment = Alignment.CenterStart) {
                Text(label, font = HLRowTitle.font, foregroundStyle = HLColor.statusBad)
            }
        }
        HLDeleteButton.Form.page -> HLButton(label, modifier, variant = HLButton.Variant.destructive, width = width, isLoading = runner.isRunning, enabled = enabled, action = trigger)
        HLDeleteButton.Form.icon -> Glyph(action.symbol, HLRowTitle.font, label, modifier, isEnabled, trigger)
        HLDeleteButton.Form.remove -> Glyph(HLDeleteButton.removeSymbol, Font.hlTitle3, label, modifier, isEnabled, trigger)
        HLDeleteButton.Form.bar -> {
            val active = rowRunner ?: LocalHLDeleteRunner.current ?: own
            Button({ active.trigger(action, endsSwipe = swipeIsActive) }, modifier, enabled && !active.isRunning) { Label(label, action.symbol, font = Font.hlBody, foregroundStyle = HLColor.statusBad) }
        }
    }
    if (rowRunner == null) HLDeleteConfirmation(own)
}

// inlined: activeRunner: runner, or active in a bar
// inlined: tap: trigger

@Composable
private fun Glyph(symbol: String, font: Font, label: String, modifier: Modifier, enabled: Boolean, action: () -> Unit) = Button(
    action,
    modifier.semantics { contentDescription = label },
    enabled,
) { Box(Modifier.hlMinimumHitTarget(), contentAlignment = Alignment.Center) { Image(symbol, font = font, foregroundStyle = HLColor.statusBad) } }
