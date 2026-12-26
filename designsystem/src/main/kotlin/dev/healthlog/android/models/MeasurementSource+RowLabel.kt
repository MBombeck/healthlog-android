package dev.healthlog.android.models

import dev.healthlog.android.util.localized

// From `MeasurementListRows.swift`. The background of a reading needs both, and it stands here.

/** The source as every place names it: rows, filters, detail pages. */
val MeasurementSource.measurementRowLabel: String
    get() = when (this) {
        MeasurementSource.manual -> localized("Manual")
        MeasurementSource.appleHealth -> "Apple Health"
        MeasurementSource.withings -> "Withings"
        MeasurementSource.whoop -> "WHOOP"
        MeasurementSource.fitbit -> "Fitbit"
        MeasurementSource.googleHealth -> "Google Health"
        MeasurementSource.strava -> "Strava"
        MeasurementSource.oura -> "Oura"
        MeasurementSource.polar -> "Polar"
        MeasurementSource.nightscout -> "Nightscout"
        MeasurementSource.healthConnect -> "Health Connect"
        MeasurementSource.garmin -> "Garmin"
        MeasurementSource.telegram -> "Telegram"
        MeasurementSource.mcp -> "MCP"
        MeasurementSource.external -> localized("measurement.source.external")
        MeasurementSource.computed -> localized("measurement.source.computed")
        MeasurementSource.import_ -> localized("Import")
        MeasurementSource.unknown -> localized("measurement.source.unknown")
    }

/** Why a reading is locked. The mean of an hour or a day and a night of sleep are summaries, not rows of a connected source. */
val Measurement.readOnlyReason: String
    get() = localized(if (isSyntheticServerRow) "measurement.readOnly.aggregate" else "measurement.readOnly.explain")
