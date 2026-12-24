package dev.healthlog.android.models

import dev.healthlog.android.util.fromRawValue

/** Which kinds may appear on the card of today. A kind of a newer server was never shown in the picker, so saving it switches none off. */
fun DashboardWidgetLayout.settingEnabledHeroItemKinds(kinds: List<HeroItemKind>): DashboardWidgetLayout {
    val enabled = kinds.toSet()
    val unknownKept = unknownRawValues(enabledHeroItemKinds) { HeroItemKind.entries.fromRawValue(it) != null }
    return changing(enabledHeroItemKinds = HeroItemKind.entries.filter { it in enabled }.map { it.rawValue } + unknownKept)
}

/** The kinds of today, in the order of the server. No field means that the server filters nothing. */
val DashboardWidgetLayout.resolvedEnabledHeroItemKinds: List<HeroItemKind>
    get() {
        val stored = enabledHeroItemKinds ?: return HeroItemKind.entries
        val enabled = stored.mapNotNull { HeroItemKind.entries.fromRawValue(it) }.toSet()
        return HeroItemKind.entries.filter { it in enabled }
    }

/** Tells "all of them are off" from "this server does not know the field". */
val DashboardWidgetLayout.hasExplicitHeroItemKindSelection: Boolean
    get() = enabledHeroItemKinds != null

fun DashboardWidgetLayout.settingTodayCardVisible(visible: Boolean): DashboardWidgetLayout = changing(todayCardVisible = visible)

/** Only an explicit false hides the card. */
val DashboardWidgetLayout.resolvedTodayCardVisible: Boolean
    get() = todayCardVisible != false
