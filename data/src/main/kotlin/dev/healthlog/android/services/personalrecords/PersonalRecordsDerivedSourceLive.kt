package dev.healthlog.android.services.personalrecords

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.derive
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.series
import dev.healthlog.android.stores.PersonalRecordsDerivedSource
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.tryOrNull
import java.time.Instant

class PersonalRecordsDerivedSourceLive(
    private val measurementsRepo: MeasurementsRepository,
    private val windowDays: Int = 365,
    private val clock: () -> Instant = { HLClock.now() },
) : PersonalRecordsDerivedSource {
    override suspend fun derivedRecords(metricTypeFilter: String?, excluding: Set<String>): List<PersonalRecordDTO> =
        StreakComputer.canonicalConfigs
            .filter { (_, config) -> config.metricType !in excluding && (metricTypeFilter == null || metricTypeFilter == config.metricType) }
            .flatMap { (kind, _) -> derive(kind) }

    /** A series that fails is no record. */
    private suspend fun derive(`for`: MetricKind): List<PersonalRecordDTO> {
        val series = tryOrNull { measurementsRepo.series(kind = `for`, days = windowDays) } ?: return emptyList()
        return StreakComputer.derive(points = series.points, kind = `for`, userId = "local", now = clock())
    }
}
