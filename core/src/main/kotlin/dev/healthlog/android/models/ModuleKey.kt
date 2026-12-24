package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue

/** The areas a person can switch off, with the names of the `modules` map of `/api/auth/me`. */
enum class ModuleKey(override val rawValue: String) : RawRepresentable {
    cycle("cycle"),
    mood("mood"),
    sleep("sleep"),
    glucose("glucose"),
    workouts("workouts"),
    recovery("recovery"),
    labs("labs"),
    achievements("achievements"),
    coach("coach"),
    insights("insights"),
    doctorReport("doctorReport"),
    illness("illness"),
    inboundDocuments("inboundDocuments"),
    nutrients("nutrients"),
    medications("medications"),
    environment("environment"),
    mentalHealth("mentalHealth"),
    mcp("mcp"),
    vaccinations("vaccinations"),
    timeline("timeline"),
    seizures("seizures"),
    imaging("imaging"),
    ;

    val id: String
        get() = rawValue

    /** Whether `PATCH /api/auth/me/modules` takes this key. */
    val isUserToggleable: Boolean
        get() = this !in delegated && this !in coreNonToggleable

    val wireKey: String
        get() = rawValue

    /** The metrics that go when this module is off. Weight, blood pressure and pulse belong to none. */
    val dashboardMetricKinds: Set<MetricKind>
        get() = when (this) {
            sleep -> setOf(MetricKind.sleep, MetricKind.breathingDisturbances)
            glucose -> setOf(MetricKind.glucose, MetricKind.bloodKetones, MetricKind.insulinDelivery)
            recovery -> setOf(
                MetricKind.cardioRecovery, MetricKind.sixMinuteWalk, MetricKind.stairAscentSpeed, MetricKind.stairDescentSpeed,
                MetricKind.hrvRMSSD,
            )
            mood -> setOf(MetricKind.mood)
            cycle, workouts, labs, achievements, coach, insights, doctorReport, illness, inboundDocuments, nutrients, medications,
            environment, mentalHealth, mcp, vaccinations, timeline, seizures, imaging,
            -> emptySet()
        }

    companion object {
        /** Another part of the server owns these; a PATCH with them is refused. */
        val delegated: Set<ModuleKey> = setOf(cycle, coach)
        val coreNonToggleable: Set<ModuleKey> = emptySet()

        /** Off until the person switches them on. */
        val optIn: Set<ModuleKey> = setOf(mcp, nutrients, timeline, seizures)

        /** A server older than the module does not name these. Absent then means "has none", not "on". */
        val offeredOnlyWhenNamed: Set<ModuleKey> = setOf(timeline, seizures, imaging, vaccinations)

        /** Their switch is on the web. None at the moment. */
        val withoutAppSurface: Set<ModuleKey> = emptySet()

        /** Null for a key this app does not know. */
        fun from(wireKey: String): ModuleKey? = entries.fromRawValue(wireKey)
    }
}
