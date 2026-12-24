package dev.healthlog.android.stores

import dev.healthlog.android.models.ModuleAccessState
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.util.localized

// A way into an area that is off. The medications have no page then, and the
// sheet of the mood would record into an area the person switched off. So the way
// ends on the first page, which says it. Nothing is recorded.

/** False until the areas are known. */
fun AppRouter.isOff(key: ModuleKey): Boolean = isModuleEnabled?.invoke(key) == false

fun AppRouter.landOnHome(moduleOff: ModuleKey) {
    selectedTab = AppRouter.TabIdentifier.home
    homePath.clear()
    moduleOffNotice = ModuleOffNotice(module = moduleOff, sequence = (moduleOffNotice?.sequence ?: 0) + 1)
}

/** The notice was closed or ran out. */
fun AppRouter.dismissModuleOffNotice(notice: ModuleOffNotice) {
    if (moduleOffNotice == notice) moduleOffNotice = null
}

/** The switches of the areas; the way back goes over the settings. */
fun AppRouter.openModuleSettings() {
    moduleOffNotice = null
    openSettings(leaf = SettingsRoute.modules)
}

/** One way that led into an area that is off. [sequence] makes a second one a second notice. */
data class ModuleOffNotice(val module: ModuleKey, val sequence: Int) {
    /** A sentence for each area, so every language can say it its own way. The rest share one. */
    val titleKey: String
        get() = when (module) {
            ModuleKey.medications -> "module.off.notice.medications.title"
            ModuleKey.mood -> "module.off.notice.mood.title"
            ModuleKey.glucose -> "module.off.notice.glucose.title"
            else -> "module.off.notice.generic.title"
        }

    companion object {
        /** How long it stays when nobody touches it. Seconds. */
        const val duration = 8.0

        /** The reason of the server when it gave one, else where the switch is. */
        fun detail(reason: String?): String = reason ?: localized("module.off.notice.body")

        /** Only for the person's own switch: that of an operator or of the owner of a record is not theirs. */
        fun offersModuleSettings(state: ModuleAccessState?): Boolean = state?.offersSwitch ?: true
    }
}

// omitted: isMedicationsOff: the bar here always has its tab, so the switch alone decides
// omitted: id: a data class is its own identity
