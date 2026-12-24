package dev.healthlog.android.models.cycle

/** Where the shown forecast comes from. A page that shows one says so. */
enum class CyclePredictionProvenance {
    server,

    /** Calculated here, because the server could not be asked. */
    onDevice,
}

/** Who wants to know the fertile days. The server decides the same way. */
object CycleGoalPolicy {
    fun allowsFertileWindow(goal: CycleGoal?): Boolean = when (goal) {
        CyclePredictionEngine.CycleTrackingGoal.tryingToConceive, CyclePredictionEngine.CycleTrackingGoal.avoidPregnancy -> true
        CyclePredictionEngine.CycleTrackingGoal.generalHealth, CyclePredictionEngine.CycleTrackingGoal.perimenopause,
        CyclePredictionEngine.CycleTrackingGoal.off, null,
        -> false
    }
}

/** The result of the device in the form of the server, so no page has to know the difference. */
fun CyclePredictionEngine.Prediction.asPredictionDTO(goalAllowsFertile: Boolean): CyclePredictionDTO {
    val fertileAllowed = goalAllowsFertile && !stillLearning
    return CyclePredictionDTO(
        method = method.rawValue,
        nextPeriodStart = nextPeriodStart,
        nextPeriodStartLow = nextPeriodStartLow,
        nextPeriodStartHigh = nextPeriodStartHigh,
        fertileWindowStart = fertileWindowStart.takeIf { fertileAllowed },
        fertileWindowEnd = fertileWindowEnd.takeIf { fertileAllowed },
        predictedOvulation = predictedOvulation.takeIf { fertileAllowed },
        ovulationConfirmed = goalAllowsFertile && ovulationConfirmed,
        confidence = confidence,
        cyclesObserved = cyclesObserved,
        stillLearning = stillLearning,
        disclaimer = "",
    )
}
