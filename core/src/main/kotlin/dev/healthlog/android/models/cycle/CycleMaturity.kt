package dev.healthlog.android.models.cycle

/** Fertile days and an ovulation are only named once three cycles were seen. Before that they would be a guess with a date. */
object CycleMaturity {
    const val minCyclesForFertility = 3

    fun showsFertility(cyclesObserved: Int, stillLearning: Boolean? = null): Boolean = stillLearning != true && cyclesObserved >= minCyclesForFertility

    fun suppressFertility(cyclesObserved: Int, stillLearning: Boolean? = null): Boolean = !showsFertility(cyclesObserved, stillLearning)
}
