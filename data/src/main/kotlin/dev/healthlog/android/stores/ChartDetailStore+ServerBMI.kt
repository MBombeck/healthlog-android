package dev.healthlog.android.stores

import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.SeriesPoint
import java.time.Instant

// The latest body mass index of its page is the one of the server, which the
// home page shows too, and not one the page works out itself.

/** `InsightsMetricStatusDescriptor.bmiTargetType`: the row of the targets that carries it. */
const val bmiTargetType = "BMI"

/** A latest value the server came to, with its moment. */
data class ServerLatestReading(val value: Double, val at: Instant?)

/** Null without a row, or without its current value. */
// omitted: summary: the card of the home page dates it; until there is one the newest weighing does
fun ChartDetailStore.Companion.serverBMILatest(targets: InsightsTargetsResponseDTO?): ServerLatestReading? {
    val current = targets?.targets?.firstOrNull { it.type == bmiTargetType }?.current?.takeIf { it.isFinite() } ?: return null
    return ServerLatestReading(value = current, at = null)
}

/** Dated by the server, else by the newest weighing. With nothing to date it the one worked out from the weight stays. */
fun ChartDetailStore.Companion.bmiLatestPoint(server: ServerLatestReading?, derived: Measurement?): SeriesPoint? {
    if (server == null) return null
    val at = server.at ?: derived?.recordedAt ?: return null
    return SeriesPoint(id = "server-bmi", at = at, value = server.value, secondary = null)
}
