package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import kotlinx.serialization.Serializable

/** The server's `MeasurementSource`. */
@Serializable(with = ServerMeasurementSourceSerializer::class)
enum class ServerMeasurementSource(override val rawValue: String) : RawRepresentable {
    manual("MANUAL"),
    appleHealth("APPLE_HEALTH"),
    withings("WITHINGS"),
    whoop("WHOOP"),
    fitbit("FITBIT"),
    googleHealth("GOOGLE_HEALTH"),
    computed("COMPUTED"),
    strava("STRAVA"),
    oura("OURA"),
    polar("POLAR"),
    nightscout("NIGHTSCOUT"),
    telegram("TELEGRAM"),
    mcp("MCP"),
    `external`("EXTERNAL"),
    healthConnect("HEALTH_CONNECT"),
    garmin("GARMIN"),
    import_("IMPORT"),

    /** A source newer than this app. Never sent. */
    unknown("__UNKNOWN__"),
    ;

    companion object
}

fun ServerMeasurementSource.toDomain(): MeasurementSource = when (this) {
    ServerMeasurementSource.manual -> MeasurementSource.manual
    ServerMeasurementSource.appleHealth -> MeasurementSource.appleHealth
    ServerMeasurementSource.withings -> MeasurementSource.withings
    ServerMeasurementSource.whoop -> MeasurementSource.whoop
    ServerMeasurementSource.fitbit -> MeasurementSource.fitbit
    ServerMeasurementSource.googleHealth -> MeasurementSource.googleHealth
    ServerMeasurementSource.computed -> MeasurementSource.computed
    ServerMeasurementSource.strava -> MeasurementSource.strava
    ServerMeasurementSource.oura -> MeasurementSource.oura
    ServerMeasurementSource.polar -> MeasurementSource.polar
    ServerMeasurementSource.nightscout -> MeasurementSource.nightscout
    ServerMeasurementSource.telegram -> MeasurementSource.telegram
    ServerMeasurementSource.mcp -> MeasurementSource.mcp
    ServerMeasurementSource.external -> MeasurementSource.external
    ServerMeasurementSource.healthConnect -> MeasurementSource.healthConnect
    ServerMeasurementSource.garmin -> MeasurementSource.garmin
    ServerMeasurementSource.import_ -> MeasurementSource.import_
    ServerMeasurementSource.unknown -> MeasurementSource.unknown
}

val MeasurementSource.wire: ServerMeasurementSource
    get() = when (this) {
        MeasurementSource.manual -> ServerMeasurementSource.manual
        MeasurementSource.appleHealth -> ServerMeasurementSource.appleHealth
        MeasurementSource.withings -> ServerMeasurementSource.withings
        MeasurementSource.whoop -> ServerMeasurementSource.whoop
        MeasurementSource.fitbit -> ServerMeasurementSource.fitbit
        MeasurementSource.googleHealth -> ServerMeasurementSource.googleHealth
        MeasurementSource.computed -> ServerMeasurementSource.computed
        MeasurementSource.strava -> ServerMeasurementSource.strava
        MeasurementSource.oura -> ServerMeasurementSource.oura
        MeasurementSource.polar -> ServerMeasurementSource.polar
        MeasurementSource.nightscout -> ServerMeasurementSource.nightscout
        MeasurementSource.telegram -> ServerMeasurementSource.telegram
        MeasurementSource.mcp -> ServerMeasurementSource.mcp
        MeasurementSource.external -> ServerMeasurementSource.external
        MeasurementSource.healthConnect -> ServerMeasurementSource.healthConnect
        MeasurementSource.garmin -> ServerMeasurementSource.garmin
        MeasurementSource.import_ -> ServerMeasurementSource.import_
        MeasurementSource.unknown -> ServerMeasurementSource.unknown
    }
