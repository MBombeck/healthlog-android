package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import dev.healthlog.android.util.RawRepresentable

/** The words on the controls that recur on every screen, so the same action reads the same everywhere. */
enum class HLControlWord(override val rawValue: String) : RawRepresentable {
    /** Leaves a form without keeping its input. */
    cancel("Cancel"),

    /** Keeps the input of a form. */
    save("control.save"),

    /** Leaves a screen that has nothing to keep. */
    done("Done"),

    /** Closes a sheet that only shows something. */
    close("Close"),

    /** Creates the entry a form describes. */
    add("control.add"),
    delete("Delete"),
    edit("Edit"),

    /** Repeats a load that failed. */
    retry("Try again"),
    ;

    val catalogKey: String get() = rawValue

    // omitted: key: a text is always resolved here, use text

    val text: String
        @Composable @ReadOnlyComposable
        get() = localizedString(rawValue)
}
