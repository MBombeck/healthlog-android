package dev.healthlog.android.screens.labs

import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.util.Locale

/** The panel of a marker: one of the catalogue in the language of the reader, any other as it was typed. */
object LabPanelName {
    fun display(raw: String?): String? {
        val trimmed = raw?.trimmingWhitespaces().orEmpty()
        if (trimmed.isEmpty()) return null
        val key = trimmed.lowercase(Locale.ROOT).replace("_", "").replace(" ", "")
        BiomarkerSeedPanel.entries.firstOrNull { it.rawValue.lowercase(Locale.ROOT) == key }?.let { return it.displayName }
        return if (key == "coagulation") localized("labs.catalog.panel.coagulation") else trimmed
    }

    /** The stored value as it was while the field still shows its label, so opening and saving a marker never rewrites "coagulation". */
    fun toSave(typed: String, stored: String?): String {
        val trimmed = typed.trimmingWhitespaces()
        return if (stored != null && trimmed == display(stored)) stored.trimmingWhitespaces() else trimmed
    }
}
