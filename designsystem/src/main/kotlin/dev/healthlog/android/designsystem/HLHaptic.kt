package dev.healthlog.android.designsystem

import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/**
 * What a touch of the app says, by its meaning. The phone decides how each one
 * feels, and whether at all: the switch for touch feedback counts for all of them.
 */
object HLHaptic {
    /** Something else is chosen now: a segment, a point of a chart, a row. Also a button going down. */
    val selection: HapticFeedbackType get() = HapticFeedbackType.SegmentTick

    /** A wheel runs past one entry of many. */
    val wheel: HapticFeedbackType get() = HapticFeedbackType.SegmentFrequentTick

    /** It is stored. */
    val success: HapticFeedbackType get() = HapticFeedbackType.Confirm

    /** It did not work, and somebody has to look. */
    val failure: HapticFeedbackType get() = HapticFeedbackType.Reject

    /** A finger is past the point where letting go does something. */
    val threshold: HapticFeedbackType get() = HapticFeedbackType.GestureThresholdActivate

    /** Something begins: a page to record on opens, the microphone listens. */
    val start: HapticFeedbackType get() = HapticFeedbackType.ContextClick

    /** Something is lifted off the page, or lands on it. */
    val lift: HapticFeedbackType get() = HapticFeedbackType.LongPress

    val on: HapticFeedbackType get() = HapticFeedbackType.ToggleOn
    val off: HapticFeedbackType get() = HapticFeedbackType.ToggleOff
}
