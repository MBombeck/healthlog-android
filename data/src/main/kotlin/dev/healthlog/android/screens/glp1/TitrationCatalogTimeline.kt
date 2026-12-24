package dev.healthlog.android.screens.glp1

/**
 * The schedule of the label up to the dose a person has reached. Never beyond:
 * the app names no dose that is still ahead. Empty when there is nothing to
 * say: no schedule, no dose, or one below the first step.
 */
object TitrationCatalogTimeline {
    data class Step(
        /** Its place in the schedule. */
        val id: Int,
        val doseMg: Double,
        /** The last one. A dose between two steps counts as the lower. */
        val isCurrent: Boolean,
    )

    fun resolve(ladderMg: List<Double>, currentDoseMg: Double?): List<Step> {
        val rungs = ladderMg.filter { it.isFinite() && it > 0 }.sorted()
        if (rungs.size < 2 || currentDoseMg == null || !currentDoseMg.isFinite()) return emptyList()
        val currentIndex = rungs.indexOfLast { it <= currentDoseMg + epsilon }
        return rungs.take(currentIndex + 1).mapIndexed { index, mg -> Step(id = index, doseMg = mg, isCurrent = index == currentIndex) }
    }

    private const val epsilon = 1e-6
}
