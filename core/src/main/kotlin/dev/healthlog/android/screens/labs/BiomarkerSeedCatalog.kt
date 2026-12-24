package dev.healthlog.android.screens.labs

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

/** The panels of the catalogue. */
enum class BiomarkerSeedPanel(override val rawValue: String) : RawRepresentable {
    lipids("lipids"),
    glucose("glucose"),
    thyroid("thyroid"),
    iron("iron"),
    vitamins("vitamins"),
    inflammation("inflammation"),
    renal("renal"),
    liver("liver"),
    electrolytes("electrolytes"),
    bloodCount("bloodCount"),
    vision("vision"),
    hearing("hearing"),
    ;

    /** Its markers have no text of their own. */
    val isUndescribed: Boolean get() = this == vision || this == hearing

    /** Also what is written into a marker that starts from the catalogue: the server keeps a panel as text. */
    val displayName: String get() = localized("labs.catalog.panel.$rawValue")
}
