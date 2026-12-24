package dev.healthlog.android.models

/**
 * The server's name of this kind when it is a notification a device sent, else
 * null. Such a kind is an event on a day and never a series of numbers: no
 * line, no mean, no change.
 */
val MetricKind.deviceEventType: String?
    get() = when (this) {
        MetricKind.irregularRhythmNotification, MetricKind.highHeartRateEvent, MetricKind.lowHeartRateEvent, MetricKind.walkingSteadinessEvent,
        MetricKind.breathingDisturbanceEvent, MetricKind.hypertensionEvent, MetricKind.lowCardioFitnessEvent,
        -> availabilitySummaryKey
        else -> null
    }
