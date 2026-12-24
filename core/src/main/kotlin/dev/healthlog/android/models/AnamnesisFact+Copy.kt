package dev.healthlog.android.models

// The keys of the texts. The words of an answer hang on the kind, not on the
// answer alone: "NONE" is "I don't drink alcohol" for one and "no shift work"
// for another.

val AnamnesisFactKind.titleKey: String get() = "anamnesis.kind.$rawValue.title"
val AnamnesisFactKind.subtitleKey: String get() = "anamnesis.kind.$rawValue.subtitle"

val AnamnesisFactKind.symbolName: String
    get() = when (this) {
        AnamnesisFactKind.smokingStatus -> "smoke.fill"
        AnamnesisFactKind.alcoholPattern -> "wineglass.fill"
        AnamnesisFactKind.shiftSchedule -> "clock.arrow.2.circlepath"
    }

fun AnamnesisFactKind.labelKey(`for`: AnamnesisFactValue): String =
    if (`for`.isUnknown) AnamnesisCopy.unknownValue else "anamnesis.value.$rawValue.${`for`.rawValue}"

val AnamnesisFactKind.allLabelKeys: List<String> get() = allowedValues.map { labelKey(it) }

/** Null for a word this app does not know: then no badge. */
val AnamnesisFactProvenance.labelKey: String?
    get() = when (this) {
        AnamnesisFactProvenance.userReported -> "anamnesis.provenance.userReported"
        AnamnesisFactProvenance.userCorrection -> "anamnesis.provenance.userCorrection"
        else -> null
    }

object AnamnesisCopy {
    const val title = "anamnesis.title"
    const val subtitle = "anamnesis.subtitle"
    const val footer = "anamnesis.footer"
    const val neverRecorded = "anamnesis.state.neverRecorded"
    const val neverRecordedHint = "anamnesis.state.neverRecorded.hint"
    const val unreadable = "anamnesis.state.unreadable"
    const val unreadableHint = "anamnesis.state.unreadable.hint"
    const val unknownValue = "anamnesis.value.unknown"
    const val validitySince = "anamnesis.validity.since"
    const val validityRange = "anamnesis.validity.range"
    const val historyTitle = "anamnesis.history.title"
    const val actionRemove = "anamnesis.action.remove"
    const val errorDismiss = "anamnesis.error.dismiss"
    const val loadFailed = "anamnesis.loadFailed"
    const val aboutMeSubtitle = "anamnesis.aboutMe.subtitle"
    const val errorConflict = "anamnesis.error.conflict"
    const val errorStale = "anamnesis.error.stale"
    const val errorInvalidValue = "anamnesis.error.invalidValue"
    const val errorCurrentExists = "anamnesis.error.currentExists"
    const val errorInFlight = "anamnesis.error.inFlight"

    /** Every key that does not come from a kind. */
    val all: List<String> = listOf(
        title, subtitle, footer, neverRecorded, neverRecordedHint, unreadable, unreadableHint, unknownValue, validitySince, validityRange, historyTitle,
        actionRemove, errorDismiss, loadFailed, aboutMeSubtitle, errorConflict, errorStale, errorInvalidValue, errorCurrentExists, errorInFlight,
    )
}
