package dev.healthlog.android.models.cycle

/** Bleeding is noted, but no period was begun: whether the sheet asks for one before it saves. */
object CycleFlowReconciliation {
    fun shouldAskPeriodStarted(
        flow: CycleFlowLevel,
        periodAction: CyclePeriodAction?,
        date: String,
        days: List<CalendarDayDTO>,
        /** Days somebody already said no for. */
        declined: Set<String>,
    ): Boolean {
        if (!flow.isBleeding || periodAction != null || date in declined) return false
        fun day(key: String) = days.firstOrNull { it.date == key }
        // The server counts it to a period already.
        if (day(date)?.phaseValue == CyclePredictionEngine.CyclePhase.menstrual) return false
        // Only the first day of a bleeding asks.
        return day(CyclePredictionEngine.addDays(date, -1))?.flowLevel?.isBleeding != true
    }
}
