package dev.healthlog.android.models

import dev.healthlog.android.util.Calendar
import java.time.Instant

/**
 * The score row follows the time of day. From five to twelve the scores of the
 * night, the sleep score and the readiness, stand before the rest; for the
 * other hours the usual order stands. Cards and tiles never move.
 *
 * - The person's order wins: a row ordered by hand is never touched.
 * - All or nothing: both rings need a value from today.
 * - Nothing moves while the page is open: the order is taken when the page is
 *   opened and kept until the next opening ([Opening]).
 * - Off until the maintainer releases it ([isOn]).
 */
object TodayTimeOfDay {
    /** The one switch. */
    const val isOn = false

    /** The rings that step forward in the morning. */
    val nightRings: List<HeroRingID> = listOf(HeroRingID.sleepScore, HeroRingID.readiness)

    /** Five to twelve on the person's clock. At noon the server's morning read stops waiting for the night. */
    fun isMorning(at: Instant, calendar: Calendar = Calendar.current): Boolean = at.atZone(calendar.timeZone).hour in 5 until 12

    /** [nightRings] in the morning when each of them has a value from today, otherwise none. */
    fun lead(isMorning: Boolean, fromToday: Set<HeroRingID>): List<HeroRingID> =
        if (isMorning && fromToday.containsAll(nightRings)) nightRings else emptyList()

    /**
     * Whether the row may follow the day: only while nobody ordered it.
     *
     * Before 1.51 the row is the same for everyone. From 1.51 on every order
     * saved for the row leaves its mark ([DashboardWidgetLayout.heroRingsVersion]).
     * Without the mark the row follows where the layout holds a default. What was
     * not read is null, and nothing moves on a guess.
     */
    fun ringsFollow(isRowChoosable: Boolean, chosen: List<HeroRingID>?, layout: DashboardWidgetLayout): Boolean {
        if (!isRowChoosable) return true
        val order = layout.heroRingOrder
        if (layout.heroRingsVersion != null || order == null) return false
        // Read by the server's rule: a copy kept from 1.50 still holds that default unfilled.
        val stored = HeroRingChoice.chosen(resolved = null, storedOrder = order)
        return chosen == stored && stored in HeroRingChoice.neverChosen
    }

    /**
     * The order of one opening of the page. What is not known at that moment
     * leaves the usual order; its late arrival and noon change nothing. The next
     * opening, from another page or from the background, decides anew.
     *
     * [lead] is empty for the usual order and null while the page is not open.
     */
    data class Opening(val lead: List<HeroRingID>? = null) {
        /** The row is drawn. Counts the first time only. */
        fun drawn(lead: List<HeroRingID>): Opening = if (this.lead == null) Opening(lead) else this

        /** Back from the background with the page open. Behind another page nothing is decided. */
        fun returned(lead: List<HeroRingID>): Opening = if (this.lead != null) Opening(lead) else this

        /** Another tab, a pushed page. */
        fun left(): Opening = Opening()

        /** [items] with the leading rings first, the rest in their order. An order the person saves meanwhile ([follows] turns false) counts at once. */
        fun <Item> order(items: List<Item>, follows: Boolean, ring: (Item) -> HeroRingID): List<Item> {
            val lead = lead
            if (!follows || lead.isNullOrEmpty()) return items
            return lead.mapNotNull { wanted -> items.firstOrNull { ring(it) == wanted } } + items.filter { ring(it) !in lead }
        }
    }
}
