package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.models.HealthKitRecordingMethod
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.measurementRowLabel
import dev.healthlog.android.models.readOnlyReason
import dev.healthlog.android.util.localized
import java.util.Locale

/**
 * What the app can say about a reading beyond its value and its time: where it
 * came from, how it was recorded and why it cannot be edited. The one wording
 * for every list and every page, shown on a tap and never by itself.
 */
@ConsistentCopyVisibility
data class ReadingBackground private constructor(
    /** "Samsung Health, Galaxy Watch6, automatically recorded" */
    val origin: String?,
    /** Why the reading is locked. */
    val lock: String?,
) {
    /** Everything as one run of sentences, for a screen reader. */
    val spoken: String
        get() = listOfNotNull(origin, lock).joinToString(". ")

    /** The value of the row or card that opens the note, so what it says is heard with the double tap that opened it. */
    fun spokenState(isOpen: Boolean): String = if (isOpen) "${localized("Expanded")}. $spoken" else localized("Collapsed")

    companion object {
        /**
         * Null when there is nothing to say. [namesSource] is false where the
         * place shows the source already, [explainsLock] true where the reading
         * could otherwise be edited.
         */
        fun of(reading: Measurement, namesSource: Boolean, explainsLock: Boolean): ReadingBackground? {
            val origin = originLine(reading, namesSource)
            val lock = if (explainsLock && reading.isServerDerivedReadOnly) reading.readOnlyReason else null
            return if (origin == null && lock == null) null else ReadingBackground(origin, lock)
        }

        /** Source, app, device and way of recording. */
        fun originLine(reading: Measurement, namesSource: Boolean): String? {
            val names = listOfNotNull(if (namesSource) reading.source.measurementRowLabel else null, reading.origin?.app, reading.origin?.device)
            val method = reading.origin?.method?.label ?: return HLRowDetail.joined(names)
            // Alone on its line the phrase starts it; product names keep their own spelling.
            if (names.isEmpty()) return method.replaceFirstChar { it.titlecase(Locale.getDefault()) }
            return HLRowDetail.joined(names + method)
        }
    }
}

/** The phrase as it stands inside a line. */
val HealthKitRecordingMethod.label: String
    get() = localized(
        when (this) {
            HealthKitRecordingMethod.active -> "measurement.recording.active"
            HealthKitRecordingMethod.automatic -> "measurement.recording.automatic"
            HealthKitRecordingMethod.manual -> "measurement.recording.manual"
        },
    )

/** The lines themselves, small and quiet under the reading they belong to. [isSpokenByOpener]: the element that opened them reads them already. */
@Composable
fun ReadingBackgroundNote(background: ReadingBackground, modifier: Modifier = Modifier, isSpokenByOpener: Boolean = false) =
    Column(modifier.fillMaxWidth().then(if (isSpokenByOpener) Modifier.clearAndSetSemantics {} else Modifier), Arrangement.spacedBy(HLSpace.xxs)) {
        background.origin?.let { Text(it, HLTextRole.footnote, Modifier.testTag("measurement.origin")) }
        background.lock?.let { Text(it, HLTextRole.footnote, Modifier.testTag("measurement.readOnly.explain")) }
    }

/**
 * A reading that says more about itself on a tap; a second tap closes it. The
 * row or the card is one button. [content] places the note itself: under the
 * row in a list, inside the card on a page. Without anything to say it stays as
 * it is, and while a list is selected from ([isSelecting]) the tap belongs to
 * the selection.
 */
@Composable
fun ReadingBackgroundDisclosure(
    background: ReadingBackground?,
    modifier: Modifier = Modifier,
    isSelecting: Boolean = false,
    /** Without a button around it [content] gets the modifier for the element that is read. The note is there while it is open. */
    content: @Composable (row: Modifier, note: (@Composable () -> Unit)?) -> Unit,
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    if (background == null || isSelecting) {
        content(modifier, null)
        return
    }
    val spoken = background.spokenState(isOpen)
    Button(
        { isOpen = !isOpen },
        modifier.testTag("measurement.background").semantics { stateDescription = spoken },
        style = HLPressableButtonStyle.hlRow,
    ) { content(Modifier, if (isOpen) { { ReadingBackgroundNote(background, isSpokenByOpener = true) } } else null) }
}

// omitted: isCard: a pointer over the card would lift it on an iPad
// omitted: measurement_background_hint: Android's screen reader has no hint; it says that the element can be opened from its value
// inlined: hlPressable: HLPressableButtonStyle.hlRow
