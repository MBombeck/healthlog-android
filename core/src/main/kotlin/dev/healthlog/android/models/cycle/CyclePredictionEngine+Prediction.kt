package dev.healthlog.android.models.cycle

import dev.healthlog.android.models.cycle.CyclePredictionEngine.AdherenceFactors
import dev.healthlog.android.models.cycle.CyclePredictionEngine.CervicalMucus
import dev.healthlog.android.models.cycle.CyclePredictionEngine.ConfidenceLabel
import dev.healthlog.android.models.cycle.CyclePredictionEngine.CycleInput
import dev.healthlog.android.models.cycle.CyclePredictionEngine.CycleProfileInput
import dev.healthlog.android.models.cycle.CyclePredictionEngine.CycleTrackingGoal
import dev.healthlog.android.models.cycle.CyclePredictionEngine.DayLogInput
import dev.healthlog.android.models.cycle.CyclePredictionEngine.LengthEstimate
import dev.healthlog.android.models.cycle.CyclePredictionEngine.NightlyTempInput
import dev.healthlog.android.models.cycle.CyclePredictionEngine.Prediction
import dev.healthlog.android.models.cycle.CyclePredictionEngine.PredictionMethod
import dev.healthlog.android.models.cycle.CyclePredictionEngine.Tuning
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.swiftInt
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

// MARK: - Day math, from noon to noon in UTC, so no change of the clocks moves a day

internal const val msPerDay = 86_400_000.0

internal fun CyclePredictionEngine.parseDayMs(date: String): Double? {
    val parts = date.split('-')
    if (parts.size != 3 || parts[0].length != 4 || parts[1].length != 2 || parts[2].length != 2) return null
    val (year, month, day) = parts.map { it.swiftInt() ?: return null }
    // Like Foundation: a day beyond its month counts on into the next one.
    val noon = LocalDate.of(year, 1, 1).plusMonths(month - 1L).plusDays(day - 1L).atTime(LocalTime.NOON)
    return noon.toEpochSecond(ZoneOffset.UTC) * 1000.0
}

/** Positive when [a] is later. */
fun CyclePredictionEngine.dayDiff(a: String, b: String): Int {
    val ma = parseDayMs(a) ?: return 0
    val mb = parseDayMs(b) ?: return 0
    return roundHalf((ma - mb) / msPerDay).toInt()
}

fun CyclePredictionEngine.addDays(date: String, n: Int): String {
    val ms = parseDayMs(date) ?: return date
    val day = LocalDate.ofEpochDay(Math.floorDiv((ms / 1000).toLong(), 86_400L) + n)
    return String.format(Locale.ROOT, "%04d-%02d-%02d", day.year, day.monthValue, day.dayOfMonth)
}

/** Halves away from zero, to [k] decimals. */
internal fun CyclePredictionEngine.roundHalf(x: Double, k: Int = 0): Double {
    if (!x.isFinite()) return x
    val factor = 10.0.pow(k)
    return (x * factor).rounded() / factor
}

// MARK: - Robust statistics

internal fun CyclePredictionEngine.median(values: List<Double>): Double {
    if (values.isEmpty()) return Double.NaN
    val sorted = values.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
}

/** The median distance from [centre]. */
internal fun CyclePredictionEngine.mad(values: List<Double>, centre: Double): Double =
    if (values.isEmpty()) Double.NaN else median(values.map { abs(it - centre) })

// MARK: - Cycle length

internal fun CyclePredictionEngine.completedLengths(cycles: List<CycleInput>): List<Int> =
    sortedByDay(cycles.map { it.startDate }) { it }.zipWithNext { start, next -> dayDiff(next, start) }

/** The median of the last cycles without the ones that stand out. */
internal fun CyclePredictionEngine.estimateCycleLength(lengths: List<Int>, goal: CycleTrackingGoal, tuning: Tuning): LengthEstimate {
    val ls = lengths.takeLast(tuning.historyWindowN).map { it.toDouble() }
    if (ls.isEmpty()) return LengthEstimate(Double.NaN, 0, sigma = tuning.sigmaFloor, cv = 0.0, cyclesObserved = 0)
    val preMedian = median(ls)
    val sigmaPre = tuning.madNormalConst * mad(ls, centre = preMedian)
    val k = if (goal == CycleTrackingGoal.perimenopause) tuning.outlierKPerimenopause else tuning.outlierK
    val fenceLow = preMedian - k * sigmaPre
    val fenceHigh = preMedian + k * sigmaPre
    val missedLogThreshold = tuning.missedLogFactor * preMedian
    val kept = ls.filter { length ->
        val beyondFence = sigmaPre > 0 && (length < fenceLow || length > fenceHigh)
        val beyondHard = length < tuning.hardCycleMin || length > tuning.hardCycleMax
        val missedLog = length >= missedLogThreshold
        !(beyondFence || beyondHard || missedLog)
    }
    val usable = kept.ifEmpty { ls }
    val lengthFractional = median(usable)
    val sigmaRaw = tuning.madNormalConst * mad(usable, centre = lengthFractional)
    val sigma = if (sigmaRaw > 0) sigmaRaw else tuning.sigmaFloor
    return LengthEstimate(
        lengthFractional = lengthFractional,
        lengthRounded = roundHalf(lengthFractional).toInt(),
        sigma = sigma,
        cv = if (lengthFractional > 0) sigma / lengthFractional else 0.0,
        // One that was left out makes the forecast less sure.
        cyclesObserved = kept.size,
    )
}

// MARK: - Period length

/** Days from the start to the last bleeding. Two days without end it. */
internal fun CyclePredictionEngine.observedPeriodLength(startDate: String, dayLogs: List<DayLogInput>, tuning: Tuning): Int {
    val bleedingByDate = dayLogs.filter { it.flow?.isBleeding == true }.mapTo(mutableSetOf()) { it.date }
    if (startDate !in bleedingByDate) return 0
    var lastBleeding = 0
    var gap = 0
    for (offset in 0..tuning.periodMax + 1) {
        if (addDays(startDate, offset) in bleedingByDate) {
            lastBleeding = offset
            gap = 0
        } else {
            gap += 1
            if (gap >= 2) break
        }
    }
    return lastBleeding + 1
}

internal fun CyclePredictionEngine.estimatePeriodLength(
    cycles: List<CycleInput>,
    dayLogs: List<DayLogInput>,
    profile: CycleProfileInput,
    tuning: Tuning,
): Int {
    val recent = sortedByDay(cycles) { it.startDate }.takeLast(tuning.periodWindowN)
    val observed = recent.map { cycle ->
        cycle.periodEndDate?.let { dayDiff(it, cycle.startDate) + 1 } ?: observedPeriodLength(cycle.startDate, dayLogs, tuning)
    }.filter { it >= tuning.periodMin }.map { it.toDouble() }
    val length = if (observed.isEmpty()) (profile.typicalPeriodLength ?: tuning.populationDefaultPeriod).toDouble() else median(observed)
    return roundHalf(length).toInt().coerceIn(tuning.periodMin, tuning.periodMax)
}

// MARK: - Luteal phase

internal fun CyclePredictionEngine.clampLuteal(raw: Int, tuning: Tuning): Int = raw.coerceIn(tuning.lutealMin, tuning.lutealMax)

internal fun CyclePredictionEngine.resolveLuteal(profile: CycleProfileInput, tuning: Tuning): Int =
    clampLuteal(profile.lutealPhaseLength ?: tuning.lutealDefault, tuning)

// MARK: - Temperature and mucus

/** Three temperatures above the six before them, the newest such place. The day before the first is the ovulation. */
internal fun CyclePredictionEngine.detectTempShift(dayLogs: List<DayLogInput>, thresholdC: Double): String? {
    val temps = sortedByDay(dayLogs.filter { it.basalBodyTempC != null }) { it.date }.map { it.date to (it.basalBodyTempC ?: 0.0) }
    if (temps.size < 9) return null
    for (i in temps.size - 3 downTo 6) {
        val sixMax = temps.subList(i - 6, i).maxOf { it.second }
        val rise = temps.subList(i, i + 3)
        if (rise.all { it.second > sixMax } && roundHalf(rise[2].second - sixMax, 2) >= thresholdC) return addDays(rise[0].first, -1)
    }
    return null
}

/** The last day with clear or watery mucus. */
internal fun CyclePredictionEngine.detectMucusPeak(dayLogs: List<DayLogInput>): String? =
    sortedByDay(dayLogs.filter { it.cervicalMucus == CervicalMucus.eggWhite || it.cervicalMucus == CervicalMucus.watery }) { it.date }.lastOrNull()?.date

/** Both signs, at most two days apart. */
internal fun CyclePredictionEngine.confirmSymptothermal(dayLogs: List<DayLogInput>, tuning: Tuning): String? {
    val shift = detectTempShift(dayLogs, thresholdC = tuning.tempShiftCManual) ?: return null
    val peak = detectMucusPeak(dayLogs) ?: return null
    return shift.takeIf { abs(dayDiff(shift, peak)) <= tuning.symptothermalAgreeDays }
}

/** Three of four nights above the mean of the six before them. */
internal fun CyclePredictionEngine.detectTemperatureTrend(nights: List<NightlyTempInput>, tuning: Tuning): String? {
    val series = sortedByDay(nights) { it.date }
    if (series.size < 10) return null
    var i = 6
    while (i + 3 < series.size) {
        val trailing = series.subList(i - 6, i)
        val mean = trailing.sumOf { it.valueC } / trailing.size
        val window = series.subList(i, i + 4)
        if (window.count { roundHalf(it.valueC - mean, 2) >= tuning.tempShiftCPassive } >= 3) return addDays(window[0].date, -1)
        i += 1
    }
    return null
}

// MARK: - Confidence

internal fun CyclePredictionEngine.countFactor(cyclesObserved: Int): Double = when {
    cyclesObserved <= 0 -> 0.2
    cyclesObserved == 1 -> 0.35
    cyclesObserved == 2 -> 0.55
    cyclesObserved <= 5 -> 0.75
    else -> 1.0
}

internal fun CyclePredictionEngine.varianceFactor(cv: Double): Double = when {
    cv <= 0.05 -> 1.0
    cv <= 0.09 -> 0.85
    cv <= 0.14 -> 0.65
    cv <= 0.2 -> 0.45
    else -> 0.25
}

/** How much of the running cycle was logged. */
internal fun CyclePredictionEngine.adherenceFactors(
    lastStart: String,
    estimatedLength: Double,
    dayLogs: List<DayLogInput>,
    today: String,
    tuning: Tuning,
): AdherenceFactors {
    val sinceStart = maxOf(0, dayDiff(today, lastStart))
    // At least one, or the first day of a cycle would divide by nothing.
    val expectedDays = maxOf(1, minOf(sinceStart, roundHalf(estimatedLength).toInt()))
    val loggedDays = dayLogs.count { log ->
        dayDiff(log.date, lastStart) in 0..expectedDays &&
            (log.flow != null || log.basalBodyTempC != null || log.ovulationTest != null || log.cervicalMucus != null)
    }
    val density = (loggedDays.toDouble() / expectedDays).coerceIn(0.0, 1.0)
    return AdherenceFactors(
        cAdherence = tuning.adherenceFloor + tuning.adherenceSlope * density,
        logSparsity = (1 - density) * tuning.logSparsityScale,
    )
}

internal fun CyclePredictionEngine.confidenceLabel(confidence: Double, tuning: Tuning): ConfidenceLabel = when {
    confidence < tuning.confidenceLabelLowMax -> ConfidenceLabel.low
    confidence > tuning.confidenceLabelHighMin -> ConfidenceLabel.high
    else -> ConfidenceLabel.medium
}

// MARK: - Public API

/** When the next period begins, how sure that is, and when the ovulation lies. */
fun CyclePredictionEngine.predictCycle(
    cycles: List<CycleInput>,
    dayLogs: List<DayLogInput> = emptyList(),
    profile: CycleProfileInput = CycleProfileInput(),
    today: String,
    nights: List<NightlyTempInput> = emptyList(),
    tuning: Tuning = Tuning.default,
): Prediction {
    val lengths = completedLengths(cycles)
    val lutealLength = resolveLuteal(profile, tuning)
    val lastConfirmedStart = sortedByDay(cycles.map { it.startDate }) { it }.lastOrNull() ?: today

    // Without a completed cycle: what the person said, or what is usual.
    if (lengths.isEmpty()) {
        val estLen = profile.typicalCycleLength ?: tuning.populationDefaultCycle
        val nextStart = addDays(lastConfirmedStart, estLen)
        return finalize(
            method = PredictionMethod.calendar,
            nextStart = nextStart,
            halfWidth = tuning.priorsOnlyHalfWidth,
            predictedPeriodLength = (profile.typicalPeriodLength ?: tuning.populationDefaultPeriod).coerceIn(tuning.periodMin, tuning.periodMax),
            predictedOvulation = addDays(nextStart, -lutealLength),
            ovulationConfirmed = false,
            confidence = 0.2,
            cyclesObserved = 0,
            estimatedCycleLength = estLen,
            estimatedCycleSd = tuning.sigmaFloor,
            tuning = tuning,
        )
    }

    val est = estimateCycleLength(lengths, goal = profile.goal, tuning = tuning)
    val periodLen = estimatePeriodLength(cycles, dayLogs, profile, tuning)
    var method = PredictionMethod.calendar
    var nextStart = addDays(lastConfirmedStart, est.lengthRounded)
    var predictedOvulation = addDays(nextStart, -lutealLength)
    var ovulationConfirmed = false
    var confirmMultiplier = 1.0

    // An ovulation that was seen counts for more than the calendar.
    val windowStart = addDays(lastConfirmedStart, -tuning.bbtWindow)
    fun isInCurrentWindow(date: String) = dayDiff(date, windowStart) >= 0 && dayDiff(today, date) >= 0
    val symptoOvulation = confirmSymptothermal(dayLogs.filter { isInCurrentWindow(it.date) }, tuning)
    val confirmed = symptoOvulation ?: detectTemperatureTrend(nights.filter { isInCurrentWindow(it.date) }, tuning)
    if (confirmed != null) {
        val confirmedNextStart = addDays(confirmed, lutealLength)
        if (dayDiff(confirmedNextStart, today) >= 0) {
            predictedOvulation = confirmed
            nextStart = confirmedNextStart
            ovulationConfirmed = true
            confirmMultiplier = if (symptoOvulation != null) tuning.halfWidthMultSymptothermal else tuning.halfWidthMultTempTrend
            // Both together, because completed cycles exist here in every case.
            method = PredictionMethod.blended
        }
    }

    val (cAdherence, logSparsity) = adherenceFactors(lastConfirmedStart, est.lengthFractional, dayLogs, today, tuning)
    // Rounded first, then multiplied: the order of the server.
    var halfWidth = roundHalf(tuning.zBand * est.sigma * (1 + logSparsity)) * confirmMultiplier
    if (est.cyclesObserved == 1) halfWidth += tuning.coldStartBandBonus
    val confidence = (countFactor(est.cyclesObserved) * varianceFactor(est.cv) * cAdherence).coerceIn(tuning.confidenceMin, tuning.confidenceMax)
    return finalize(
        method = method,
        nextStart = nextStart,
        halfWidth = roundHalf(halfWidth).toInt().coerceIn(tuning.halfWidthMin, tuning.halfWidthMax),
        predictedPeriodLength = periodLen,
        predictedOvulation = predictedOvulation,
        ovulationConfirmed = ovulationConfirmed,
        confidence = confidence,
        cyclesObserved = est.cyclesObserved,
        estimatedCycleLength = est.lengthRounded,
        estimatedCycleSd = roundHalf(est.sigma, 2),
        tuning = tuning,
    )
}

private fun CyclePredictionEngine.finalize(
    method: PredictionMethod,
    nextStart: String,
    halfWidth: Int,
    predictedPeriodLength: Int,
    predictedOvulation: String,
    ovulationConfirmed: Boolean,
    confidence: Double,
    cyclesObserved: Int,
    estimatedCycleLength: Int,
    estimatedCycleSd: Double,
    tuning: Tuning,
): Prediction {
    val hw = halfWidth.coerceIn(tuning.halfWidthMin, tuning.halfWidthMax)
    val conf = roundHalf(confidence, 2)
    return Prediction(
        method = method,
        nextPeriodStart = nextStart,
        nextPeriodStartLow = addDays(nextStart, -hw),
        nextPeriodStartHigh = addDays(nextStart, hw),
        predictedPeriodLength = predictedPeriodLength,
        fertileWindowStart = addDays(predictedOvulation, -tuning.fertilePre),
        fertileWindowEnd = addDays(predictedOvulation, tuning.fertilePost),
        predictedOvulation = predictedOvulation,
        ovulationConfirmed = ovulationConfirmed,
        confidence = conf,
        confidenceLabel = confidenceLabel(conf, tuning),
        cyclesObserved = cyclesObserved,
        stillLearning = cyclesObserved < 3,
        estimatedCycleLength = estimatedCycleLength,
        estimatedCycleSd = estimatedCycleSd,
    )
}

/** By the day itself; a text that is no day compares as equal, as in Swift. */
private fun <T> CyclePredictionEngine.sortedByDay(values: List<T>, day: (T) -> String): List<T> = values.sortedWith { a, b -> dayDiff(day(a), day(b)) }
// omitted: clamp, clampInt: `coerceIn`
// omitted: utcCalendar: LocalDate counts days without a zone
