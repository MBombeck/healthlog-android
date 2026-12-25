package dev.healthlog.android.screens.timeline

import dev.healthlog.android.designsystem.MenuContent
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.TimelineSymptomOption
import dev.healthlog.android.stores.TimelineStore
import dev.healthlog.android.util.localized
import java.text.Collator

/** What the board shows: the values under the lanes and which lanes stand on top. Remembered on this phone. */
object TimelineChoicesMenu {
    /** The area that owns a line on the web. A line of an area that is off is not offered. */
    val owningModule: Map<String, ModuleKey> = mapOf(
        "RESTING_HEART_RATE" to ModuleKey.recovery,
        "HEART_RATE_VARIABILITY" to ModuleKey.recovery,
        "SLEEP_DURATION" to ModuleKey.sleep,
        "BLOOD_GLUCOSE" to ModuleKey.glucose,
        "MOOD" to ModuleKey.mood,
    )

    /** The order of the web first, then every other line the record has. */
    val preferredOrder: List<String> = listOf(
        "BLOOD_PRESSURE_SYS", "BLOOD_PRESSURE_DIA", "WEIGHT", "RESTING_HEART_RATE", "PULSE", "SLEEP_DURATION",
        "BLOOD_GLUCOSE", "BODY_FAT", "HEART_RATE_VARIABILITY", "ACTIVITY_STEPS", "MOOD",
    )

    fun measurementOptions(available: List<String>, isOn: (ModuleKey) -> Boolean): List<String> =
        available.filter { key -> owningModule[key]?.let(isOn) ?: true }
            .sortedBy { key -> preferredOrder.indexOf(key).takeIf { it >= 0 } ?: preferredOrder.size }

    /** One the person hid stays on offer for the past it has, marked, so it is not taken for a current one. */
    fun symptomTitle(option: TimelineSymptomOption): String {
        val name = option.label ?: localized("timeline.symptoms.unnamed")
        return if (option.isActive) name else localized("timeline.symptoms.hidden %@", name)
    }

    /** The current ones in the order of the server, the hidden ones after them. */
    fun symptomOptions(options: List<TimelineSymptomOption>): List<TimelineSymptomOption> = options.filter { it.isActive } + options.filter { !it.isActive }
}

/** The entries of the settings menu of the page. */
fun MenuContent.TimelineChoicesMenu(store: TimelineStore, wording: TimelineWording, moduleOn: (ModuleKey) -> Boolean) {
    val read = store.read ?: return
    // One line on or off, with the check of a choice.
    fun MenuContent.choice(title: String, key: String) {
        val shown = store.isShown(key)
        Button(title, isSelected = shown, identifier = "timeline.choices.$key") { store.setValue(key, shown = !shown) }
    }
    Section(localized("timeline.choices.values")) {
        for (key in TimelineChoicesMenu.measurementOptions(read.availableSeries, moduleOn)) {
            if (TimelineWording.names(measurement = key) || store.isShown(key)) choice(wording.title(forValue = key), key)
        }
    }
    if (moduleOn(ModuleKey.labs) && read.availableLabs.isNotEmpty()) {
        Section(localized("timeline.choices.labs")) {
            for (marker in read.availableLabs.sortedWith(compareBy(Collator.getInstance()) { it.name })) choice(marker.name, marker.key)
        }
    }
    if (moduleOn(ModuleKey.illness) && read.availableSymptoms.isNotEmpty()) {
        Section(localized("timeline.choices.symptoms")) {
            for (option in TimelineChoicesMenu.symptomOptions(read.availableSymptoms)) choice(TimelineChoicesMenu.symptomTitle(option), option.key)
        }
    }
    val lanes = TimelineLaneTrack.order.filter { read.items(of = it).isNotEmpty() }
    if (lanes.isNotEmpty()) {
        Section(localized("timeline.choices.lanes")) {
            for (lane in lanes) {
                val shown = lane !in store.hiddenLanes
                Button(wording.title(forLane = lane), TimelineWording.symbol(forLane = lane), isSelected = shown) { store.setLane(lane, shown = !shown) }
            }
        }
    }
}
// omitted: Menu, menu: a menu inside a menu; the markers and the symptoms are groups of the one list, which scrolls
// inlined: Label: the check of a choice is drawn by the menu
