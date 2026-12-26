package dev.healthlog.android.screens.notifications

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.mentalhealth.MentalHealthAssessmentDTO
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.screens.mentalhealth.MentalHealthDateFormat
import dev.healthlog.android.screens.shared.HistoryLineChart
import dev.healthlog.android.stores.MentalHealthStore
import dev.healthlog.android.stores.chartPoints
import dev.healthlog.android.util.tryOrNull

/** The past of one check-up, for as long as its sheet is open. */
class VorsorgeDetailModel(
    val row: MeasurementReminderRow,
    private val recent: suspend (MetricKind, Int) -> List<Measurement>,
    private val screenings: suspend (MentalHealthInstrument) -> List<MentalHealthAssessmentDTO>,
) {
    constructor(row: MeasurementReminderRow, measurementsRepo: MeasurementsRepository, mentalHealthStore: MentalHealthStore) : this(
        row,
        recent = { kind, limit -> measurementsRepo.recent(kind, limit) },
        screenings = { instrument ->
            mentalHealthStore.loadDetail(instrument)
            mentalHealthStore.detailHistory
        },
    )

    var points: List<HistoryLineChart.Point> by mutableStateOf(emptyList())
        private set

    /** The whole scale of a questionnaire. A metric takes one that fits its values. */
    var yDomain: ClosedFloatingPointRange<Double>? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set

    /** The newest first. */
    var metricMeasurements: List<Measurement> by mutableStateOf(emptyList())
        private set
    var screeningRows: List<MentalHealthAssessmentDTO> by mutableStateOf(emptyList())
        private set

    val arm: VorsorgeCard.DetailArm
        get() = VorsorgeCard.detailArm(row)

    suspend fun load() {
        isLoading = true
        try {
            when (val arm = arm) {
                is VorsorgeCard.DetailArm.Metric -> loadMetric(arm.kind)
                is VorsorgeCard.DetailArm.Screening -> loadScreening(arm.instrument)
                VorsorgeCard.DetailArm.FreeText -> {
                    points = emptyList()
                    yDomain = null
                }
            }
        } finally {
            isLoading = false
        }
    }

    private suspend fun loadMetric(kind: MetricKind) {
        metricMeasurements = tryOrNull { recent(kind, 60) }.orEmpty()
        points = VorsorgeCard.chartPoints(metricMeasurements).orEmpty()
        yDomain = null
    }

    private suspend fun loadScreening(instrument: MentalHealthInstrument) {
        screeningRows = screenings(instrument)
        val mapped = screeningRows.mapNotNull { row -> MentalHealthDateFormat.date(row.takenAt)?.let { HistoryLineChart.Point(row.id, it, row.totalScore.toDouble()) } }
        points = HistoryLineChart.ordered(mapped).takeIf { it.size >= 2 }.orEmpty()
        yDomain = 0.0..instrument.maxScore.toDouble()
    }
}
