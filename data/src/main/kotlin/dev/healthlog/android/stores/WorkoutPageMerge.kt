package dev.healthlog.android.stores

import dev.healthlog.android.models.WorkoutListEntryDTO
import java.time.Instant

/**
 * Puts one page of the server into the rows a list already holds. The server
 * lists the newest start first and settles ties by the id, so a page covers one
 * piece of that order without gaps. Within it the page is the truth: a row it
 * no longer names was deleted. Outside it the rows stay as they are.
 */
object WorkoutPageMerge {
    fun merge(held: List<WorkoutListEntryDTO>, page: List<WorkoutListEntryDTO>, offset: Int, limit: Int): List<WorkoutListEntryDTO> {
        val rows = page.distinctBy { it.id }
        if (rows.isEmpty()) return if (offset == 0) emptyList() else held
        val pageIDs = rows.map { it.id }.toSet()
        val lower = if (offset == 0) null else rows.first()
        val upper = if (page.size < limit) null else rows.last()
        val kept = held.filter { it.id !in pageIDs && !isInside(it, lower = lower, upper = upper) }
        return (kept + rows).sortedWith(serverOrder)
    }

    /** A row without a start stands at the very end. */
    private val serverOrder: Comparator<WorkoutListEntryDTO> =
        compareByDescending<WorkoutListEntryDTO> { it.startedAt ?: Instant.EPOCH }.thenBy { it.id }

    fun precedes(lhs: WorkoutListEntryDTO, rhs: WorkoutListEntryDTO): Boolean = serverOrder.compare(lhs, rhs) < 0

    private fun isInside(row: WorkoutListEntryDTO, lower: WorkoutListEntryDTO?, upper: WorkoutListEntryDTO?): Boolean = when {
        lower != null && precedes(row, lower) -> false
        upper != null && precedes(upper, row) -> false
        else -> true
    }

    /**
     * Where to go on after a new first page went into a longer list. When the
     * total and the rows changed by the same number, everything happened inside
     * the first page and the rest only moved. Otherwise something changed further
     * down: the rows stay, and the rest is read again as the person scrolls.
     */
    fun offsetAfterFirstPage(heldBefore: Int, offsetBefore: Int, totalBefore: Int, heldAfter: Int, pageCount: Int, newTotal: Int): Int {
        if (offsetBefore >= totalBefore) return if (heldAfter == newTotal) newTotal else pageCount
        val totalDelta = newTotal - totalBefore
        return if (totalDelta == heldAfter - heldBefore) maxOf(pageCount, offsetBefore + totalDelta) else pageCount
    }
}
