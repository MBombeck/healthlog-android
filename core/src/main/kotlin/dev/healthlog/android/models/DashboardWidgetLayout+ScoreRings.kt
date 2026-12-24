package dev.healthlog.android.models

import dev.healthlog.android.medicalsources.ids
import dev.healthlog.android.util.fromRawValue

fun DashboardWidgetLayout.settingSelectedScoreRings(ids: List<ScoreRingID>): DashboardWidgetLayout =
    settingScoreRings(selected = ids, heroOrder = null)

/**
 * The selection and, beside it, the order: a ring that is no longer chosen
 * must leave both in one write. The ring of a newer server stays as long as
 * the limit has room, because the editor never showed it.
 */
fun DashboardWidgetLayout.settingScoreRings(selected: List<ScoreRingID>, heroOrder: List<HeroRingID>?): DashboardWidgetLayout {
    val deduped = selected.distinct().take(ScoreRingID.maxSelected)
    val unknownKept = unknownRawValues(selectedScoreRings) { ScoreRingID.entries.fromRawValue(it) != null }
        .take(maxOf(0, ScoreRingID.maxSelected - deduped.size))
    return changing(
        selectedScoreRings = deduped.map { it.rawValue } + unknownKept,
        heroRingOrder = heroOrder?.let { order ->
            val known = HeroRingID.resolved(order = order, selected = deduped).map { it.rawValue }
            val storedUnknown = heroRingOrder.orEmpty().filter { it in unknownKept }
            val unknownOrder = storedUnknown + unknownKept.filter { it !in storedUnknown }
            (known + unknownOrder).take(HeroRingID.maxOrderLength)
        },
    )
}

/** From server 1.51 on: the chosen rings are the order, and the selection is the same without the health score. */
fun DashboardWidgetLayout.settingHeroRings(chosen: List<HeroRingID>): DashboardWidgetLayout {
    val fields = HeroRingChoice.fields(chosen)
    val unknownOrder = unknownRawValues(heroRingOrder) { HeroRingID.entries.fromRawValue(it) != null }
    return changing(selectedScoreRings = fields.selected + unknownOrder, heroRingOrder = fields.order + unknownOrder)
}

/** The words of [raw] nobody here can read, each once. */
internal fun unknownRawValues(raw: List<String>?, isKnown: (String) -> Boolean): List<String> = raw.orEmpty().filterNot(isKnown).distinct()

val DashboardWidgetLayout.resolvedHeroRingOrder: List<HeroRingID>
    get() = HeroRingID.resolved(
        order = heroRingOrder?.mapNotNull { HeroRingID.entries.fromRawValue(it) },
        selected = resolvedScoreRingSelection,
    )

/** Whether somebody chose. Without a choice the cards of Insights stay as they are. */
val DashboardWidgetLayout.hasExplicitScoreRingSelection: Boolean
    get() = selectedScoreRings?.isEmpty() == false

val DashboardWidgetLayout.resolvedScoreRingSelection: List<ScoreRingID>
    get() {
        val stored = selectedScoreRings ?: return ScoreRingID.defaultSelection
        return stored.mapNotNull { ScoreRingID.entries.fromRawValue(it) }.ifEmpty { ScoreRingID.defaultSelection }
    }
