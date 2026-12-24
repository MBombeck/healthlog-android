package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.models.SetupState
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue

/**
 * The setup flow as the server resolved it, read for this device. The server
 * says which screens a flow has, in which order and where it stands; this only
 * says which native screen stands for each id and where the walk begins.
 */
object SetupFlowPlan {
    /** The native screens the app has for the server's screen ids. */
    enum class NativeScreen(override val rawValue: String) : RawRepresentable {
        who("who"),
        areas("areas"),
        units("units"),

        /** "Someone I look after" and "both": one sentence and Continue. The profile itself is created later on the web. */
        profile("profile"),
        sources("sources"),
        reminders("reminders"),
        ai("ai"),
    }

    /** What the app does with one screen id. */
    sealed interface Mapping {
        /** A native screen asks it. */
        data class Native(val screen: NativeScreen) : Mapping

        /** A known question this device cannot ask (data sources on a phone without Health Connect): passed on the ledger. */
        data object Passed : Mapping

        /** An id this build has no screen for: skipped, nothing is written. */
        data object Skipped : Mapping
    }

    fun mapping(`for`: String, includesHealthKit: Boolean): Mapping {
        val native = NativeScreen.entries.fromRawValue(`for`) ?: return Mapping.Skipped
        if (native == NativeScreen.sources && !includesHealthKit) return Mapping.Passed
        return Mapping.Native(native)
    }

    // MARK: Entry

    /**
     * Whether a signed-in account walks the server's flow. The server says so
     * with `firstRunOwed`. Only one that does not send the field leaves the app
     * its own rule: a planned flow resumes wherever it stands, one without a
     * plan only when the app's completion read says setup is still owed. Null
     * there means that read did not resolve, which is never a "no".
     */
    fun walksServerFlow(person: SetupState.Person, firstRunOwed: Boolean?, accountSetupComplete: Boolean?): Boolean {
        if (person.status != SetupState.FlowStatus.pending || person.currentStep == null) return false
        if (firstRunOwed != null) return firstRunOwed
        return person.planned || accountSetupComplete == false
    }

    /**
     * The screen the walk begins on: the server's `currentStep`, or an earlier
     * one this device still owes. Null when no native screen is left from there.
     */
    fun entryScreen(person: SetupState.Person, includesHealthKit: Boolean, owesDeviceScreens: Boolean): NativeScreen? {
        val screens = person.screens.map { it.id }
        val currentIndex = person.currentStep?.let(screens::indexOf)?.takeIf { it >= 0 } ?: return null
        var start = currentIndex
        if (owesDeviceScreens) {
            val deviceScreen = if (includesHealthKit) NativeScreen.sources else NativeScreen.reminders
            val owed = screens.indexOf(deviceScreen.rawValue)
            if (owed in 0 until start) start = owed
        }
        return firstNative(screens.drop(start), includesHealthKit)
    }

    /**
     * The native screen after [after] in the server's order, null at the end.
     * The order comes from the state the server answered after the last write,
     * so a plan pinned by "who" already counts.
     */
    fun nextScreen(after: NativeScreen, person: SetupState.Person, includesHealthKit: Boolean): NativeScreen? {
        val screens = person.screens.map { it.id }
        val index = screens.indexOf(after.rawValue).takeIf { it >= 0 } ?: return null
        return firstNative(screens.drop(index + 1), includesHealthKit)
    }

    /** The native screen before [before], null on the first one. */
    fun previousScreen(before: NativeScreen, person: SetupState.Person, includesHealthKit: Boolean): NativeScreen? {
        val screens = person.screens.map { it.id }
        val index = screens.indexOf(before.rawValue).takeIf { it >= 0 } ?: return null
        return firstNative(screens.take(index).reversed(), includesHealthKit)
    }

    /** The known questions between [after] and the next native one that this device passes on the ledger. */
    fun passedScreens(after: NativeScreen, person: SetupState.Person, includesHealthKit: Boolean): List<String> {
        val screens = person.screens.map { it.id }
        val index = screens.indexOf(after.rawValue).takeIf { it >= 0 } ?: return emptyList()
        val passed = mutableListOf<String>()
        for (id in screens.drop(index + 1)) {
            when (mapping(id, includesHealthKit)) {
                is Mapping.Native -> return passed
                Mapping.Passed -> passed += id
                Mapping.Skipped -> Unit
            }
        }
        return passed
    }

    private fun firstNative(screens: List<String>, includesHealthKit: Boolean): NativeScreen? =
        screens.firstNotNullOfOrNull { (mapping(it, includesHealthKit) as? Mapping.Native)?.screen }

    // MARK: Progress

    /** One segment of the progress display. */
    data class SegmentProgress(
        val id: String,
        /** From 0 to 1: how far the segment is filled. */
        val fraction: Double,
    )

    /**
     * One bar per server segment. A segment before the current one is full, the
     * current one fills a part per screen (the one on display counts), a later
     * one is empty. A segment without screens is left out.
     */
    fun progress(person: SetupState.Person, current: NativeScreen?): List<SegmentProgress> {
        val segments = person.segments.filter { it.screens.isNotEmpty() }
        val currentSegment = current?.let { screen -> segments.indexOfFirst { segment -> segment.screens.any { it.id == screen.rawValue } } }?.takeIf { it >= 0 }
        return segments.mapIndexed { index, segment ->
            if (currentSegment == null || index < currentSegment) return@mapIndexed SegmentProgress(id = segment.id, fraction = 1.0)
            if (index > currentSegment) return@mapIndexed SegmentProgress(id = segment.id, fraction = 0.0)
            val position = segment.screens.indexOfFirst { it.id == current?.rawValue }.coerceAtLeast(0)
            SegmentProgress(id = segment.id, fraction = (position + 1).toDouble() / segment.screens.size)
        }
    }

    /** The place of the current segment, from 1, and the number of segments, for the spoken progress. */
    data class Position(val position: Int, val total: Int)

    fun position(person: SetupState.Person, current: NativeScreen): Position {
        val segments = person.segments.filter { it.screens.isNotEmpty() }
        val index = segments.indexOfFirst { segment -> segment.screens.any { it.id == current.rawValue } }.coerceAtLeast(0)
        return Position(index + 1, segments.size)
    }
}
