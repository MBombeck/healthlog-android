package dev.healthlog.android.screens.workouts

import androidx.compose.ui.geometry.Size
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountRecordKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.WorkoutHeartRateZones
import dev.healthlog.android.models.WorkoutListEntryDTO
import dev.healthlog.android.models.WorkoutMetadataDTO
import dev.healthlog.android.models.WorkoutPerformanceDTO
import dev.healthlog.android.models.WorkoutRouteDTO
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.services.WorkoutHRSample
import dev.healthlog.android.stores.WorkoutHRCurve
import dev.healthlog.android.util.LTTB
import dev.healthlog.android.util.hlJson
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `WorkoutDetailViewTests.swift`, `WorkoutHeartRateZonesTests.swift`, `WorkoutPerformanceTests.swift`, `WorkoutEnrichmentDecodeTests.swift` and `WorkoutDeleteTests.swift`: what the page of a workout shows. */
class WorkoutDetailViewTests : RuleTest(Locale.GERMANY) {
    private fun workout(fields: String = ""): WorkoutListEntryDTO = hlJson.decodeFromString(
        WorkoutListEntryDTO.serializer(),
        """{"id":"w-1","sportType":"running","startedAt":"2026-12-01T07:00:00Z","endedAt":"2026-12-01T07:30:00Z","durationSec":1800,"source":"APPLE_HEALTH","externalId":"hk-1"$fields}""",
    )

    // The curve.

    private fun curve(vararg bpm: Double) = WorkoutHRCurve("w", bpm.mapIndexed { index, value -> WorkoutHRSample(Instant.EPOCH.plusSeconds(index * 10L), value) })

    @Test
    fun `the curve says how many readings it has and between which`() {
        val label = WorkoutDetailView.hrAccessibilityLabel(curve(110.0, 135.0, 165.0, 142.0))
        assertTrue(label, "4 Messpunkte" in label && "110" in label && "165" in label)
        assertEquals("Herzfrequenz nicht verfügbar", WorkoutDetailView.hrAccessibilityLabel(curve()))
    }

    @Test
    fun `a long workout is thinned for the chart, and what is said keeps its whole range`() {
        val bpm = DoubleArray(5000) { 120.0 + it % 7 }.also {
            it[2500] = 191.0
            it[3700] = 61.0
        }
        val curve = curve(*bpm)
        assertEquals(LTTB.seriesPlotThreshold, curve.plotted.size)
        assertTrue(curve.samples[2500] in curve.plotted && curve.samples[3700] in curve.plotted)
        val label = WorkoutDetailView.hrAccessibilityLabel(curve)
        assertTrue(label, "61" in label && "191" in label)
    }

    // The way.

    private fun route(type: String, coordinates: String) =
        hlJson.decodeFromString(WorkoutRouteDTO.serializer(), """{"geometry":{"type":"$type","coordinates":$coordinates}}""")

    @Test
    fun `a line has the longitude first, and whatever else is no way`() {
        val way = checkNotNull(WorkoutDetailView.routeCoordinates(route("LineString", "[[11.0,49.0],[11.01,49.01],[11.02,49.02,123.4]]")))
        assertEquals(3, way.size)
        assertEquals(RouteMap.Coordinate(latitude = 49.0, longitude = 11.0), way.first())
        assertEquals(2, WorkoutDetailView.routeCoordinates(route("lineString", "[[1.0,2.0],[3.0,4.0]]"))?.size)
        assertEquals(1, WorkoutDetailView.routeCoordinates(route("LineString", "[[11.0],[11.01,49.01]]"))?.size)
        assertNull(WorkoutDetailView.routeCoordinates(route("Polygon", "[[1.0,2.0]]")))
        assertNull(WorkoutDetailView.routeCoordinates(route("LineString", "[]")))
        assertNull(WorkoutDetailView.routeCoordinates(null))
        assertTrue("412" in WorkoutDetailView.routeAccessibilityLabel(412))
    }

    private fun place(latitude: Double, longitude: Double) = RouteMap.Coordinate(latitude, longitude)

    @Test
    fun `the picture holds the whole way with a margin, and never less than a street`() {
        val region = RouteMap.fittedRegion(listOf(place(49.0, 11.0), place(49.2, 11.4)))
        assertEquals(49.1, region.center.latitude, 1e-4)
        assertEquals(11.2, region.center.longitude, 1e-4)
        assertEquals(0.28, region.latitudeDelta, 1e-9)
        val point = RouteMap.fittedRegion(listOf(place(49.0, 11.0)))
        assertTrue(point.latitudeDelta >= 0.002 && point.longitudeDelta >= 0.002)
        assertEquals(place(0.0, 0.0), RouteMap.fittedRegion(emptyList()).center)
    }

    @Test
    fun `every point of the way lies in the picture, north up, in true proportions`() {
        val way = listOf(place(60.0, 10.0), place(60.01, 10.02), place(59.99, 10.01))
        val region = RouteMap.fittedRegion(way)
        val size = Size(300f, 200f)
        val points = way.map { RouteMap.place(it, region, size) }
        for (point in points) assertTrue("$point", point.x in 0f..300f && point.y in 0f..200f)
        assertTrue(points[1].y < points[2].y)
        assertTrue(points[0].x < points[1].x)
        // At 60 degrees north a degree to the east is half as long as one to the north.
        val north = points[2].y - points[1].y
        val east = points[1].x - points[0].x
        assertEquals(2.0, (north / east).toDouble(), 0.02)
    }

    // The zones.

    private val server = """{"model":"tanaka","hrMax":180,"zones":[{"zone":1,"lowBpm":90,"highBpm":108,"seconds":100},{"zone":2,"lowBpm":108,"highBpm":126,"seconds":200},{"zone":3,"lowBpm":126,"highBpm":144,"seconds":0},{"zone":4,"lowBpm":144,"highBpm":162,"seconds":50},{"zone":5,"lowBpm":162,"highBpm":null,"seconds":10}]}"""

    private fun kept(source: String, count: Int) = """{"source":"$source","zones":[${(1..count).joinToString(",") { """{"zone":$it,"seconds":60}""" }}]}"""

    @Test
    fun `the zones a health store kept come before the ones the server worked out, and name their origin`() {
        val before = WorkoutDetailView.resolvedZones(workout(""","zones":$server"""), apple = null)
        assertEquals(listOf(1, 2, 4, 5), before.map { it.index })
        assertTrue(before.all { it.ramp == null })
        assertNull(WorkoutDetailView.zonesOrigin(workout(""","zones":$server"""), apple = null))

        val kept = workout(""","zones":$server,"heartRateZones":${kept("system", 9)}""")
        val shown = WorkoutDetailView.resolvedZones(kept, apple = null)
        assertEquals(9, shown.size)
        assertEquals(9, shown.mapNotNull { it.ramp }.toSet().size)
        assertEquals("workout.zones.origin.system", WorkoutDetailView.zonesOrigin(kept, apple = null))

        val phone = WorkoutHeartRateZones.of(WorkoutHeartRateZones.Source.user, listOf(60.0, 0.0, 30.0, 10.0).map { WorkoutHeartRateZones.Reading(null, null, it) })
        assertEquals(listOf("Z1", "Z3", "Z4"), WorkoutDetailView.resolvedZones(kept, phone).map { it.label })
        assertEquals("workout.zones.origin.user", WorkoutDetailView.zonesOrigin(kept, phone))
    }

    @Test
    fun `three zones stand for easy, middle and hard`() =
        assertEquals(listOf(1.0, 3.0, 5.0), WorkoutDetailView.resolvedZones(workout(""","heartRateZones":${kept("user", 3)}"""), apple = null).map { it.ramp })

    @Test
    fun `zones this app cannot read leave the ones of the server`() {
        for (zones in listOf("null", """{"source":"watch","zones":[]}""", "\"later\"")) {
            val workout = workout(""","zones":$server,"heartRateZones":$zones""")
            assertEquals(zones, listOf(1, 2, 4, 5), WorkoutDetailView.resolvedZones(workout, apple = null).map { it.index })
            assertNull(WorkoutDetailView.zonesOrigin(workout, apple = null))
        }
    }

    @Test
    fun `an older server names the zones in the metadata only`() {
        val old = workout().copy(metadata = WorkoutMetadataDTO(zoneDurations = mapOf("zone_two_milli" to 90_000.0)))
        assertEquals(listOf(2 to 90.0), WorkoutDetailView.resolvedZones(old).map { it.index to it.seconds })
        assertEquals(4, WorkoutDetailView.resolvedZones(workout(""","zones":$server""").copy(metadata = old.metadata)).size)
    }

    @Test
    fun `the ramp runs from easy to hard for any number of zones`() {
        for (count in 2..9) {
            val places = (1..count).map { HRZone.ramp(it, of = count) }
            assertEquals(1.0, places.first(), 0.0)
            assertEquals(5.0, places.last(), 0.0)
            assertTrue("$places", places.zipWithNext().all { (easy, hard) -> easy < hard })
        }
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0, 5.0), (1..5).map { HRZone.ramp(it, of = 5) })
    }

    // The figures of the watch.

    @Test
    fun `a row for each figure there is, with its unit`() {
        val performance = WorkoutPerformanceDTO(
            aerobicTrainingEffect = 3.24, trainingLoad = 142.4, recoveryTimeMin = 90.0, sweatLossMl = 650.0, avgPowerW = 278.0, avgVerticalOscillationMm = 84.0,
            avgGroundContactTimeMs = 246.0, avgGroundContactBalancePct = 49.5,
        )
        val rows = WorkoutDetailView.performanceRows(performance)
        assertEquals(listOf("aerobic", "load", "recovery", "sweat", "power", "oscillation", "groundContact", "balance"), rows.map { it.id })
        val value = rows.associate { it.id to it.value }
        assertEquals("3,2", value["aerobic"])
        assertEquals("142", value["load"])
        assertEquals(HLTimeFormat.duration(90.0 * 60, locale = Locale.GERMANY), value["recovery"])
        for ((id, figure, unit) in listOf(Triple("sweat", "650", "ml"), Triple("power", "278", "W"), Triple("oscillation", "8,4", "cm"), Triple("groundContact", "246", "ms"))) {
            assertTrue("$id: ${value[id]}", figure in value.getValue(id) && value.getValue(id).endsWith(unit))
        }
        assertTrue("${value["balance"]}", "49,5" in value.getValue("balance") && "50,5" in value.getValue("balance"))
        assertTrue(WorkoutDetailView.performanceRows(WorkoutPerformanceDTO()).isEmpty())
    }

    @Test
    fun `the strain is a figure of its own, from the server before the metadata`() {
        val metadata = WorkoutMetadataDTO(whoopWorkoutStrain = 12.3)
        assertEquals(9.8, WorkoutDetailView.strain(WorkoutPerformanceDTO(strain = 9.8), metadata))
        assertEquals(12.3, WorkoutDetailView.strain(null, metadata))
        assertNull(WorkoutDetailView.strain(WorkoutPerformanceDTO(), null))
        assertEquals(0.0, WorkoutDetailView.strain(WorkoutPerformanceDTO(strain = 0.0), null))
        assertNull(WorkoutDetailView.strain(null, WorkoutMetadataDTO(whoopWorkoutStrain = 0.0)))
        assertEquals(listOf("load"), WorkoutDetailView.performanceRows(WorkoutPerformanceDTO(strain = 9.8, trainingLoad = 148.0)).map { it.id })
    }

    @Test
    fun `a missing figure and a zero have no cell, and the climb stands there once`() {
        assertTrue(WorkoutDetailView.figureCells(workout(""","activeEnergyKcal":0""")).isEmpty())
        val cells = WorkoutDetailView.figureCells(workout(""","distanceM":8240,"elevationM":64,"metadata":{"altitudeGainMeter":70,"percentRecorded":0.98}"""))
        assertEquals(listOf("8,2 km", "64 m", "98 %"), cells.map { "${it.value} ${it.unit}" })
    }

    // Deleting.

    private val offered = ServerFeatureKey.workoutsDeleteAnySource.rawValue

    @Test
    fun `deleting is offered on the own record, once the server says that it deletes any source`() {
        assertFalse(WorkoutDeletePolicy.isOffered(AccountAccess.ownerOnly, null))
        assertFalse(WorkoutDeletePolicy.isOffered(null, ServerFeatureKey.workoutsListVocabulary.rawValue))
        assertTrue(WorkoutDeletePolicy.isOffered(AccountAccess.ownerOnly, offered))
        assertTrue(WorkoutDeletePolicy.isOffered(null, offered))
        val manager = hlJson.decodeFromString(AccountAccessEntry.serializer(), """{"accountId":"c","username":"m","level":"manage","recordKind":"managed","sections":null,"canWrite":true}""")
        assertFalse(WorkoutDeletePolicy.isOffered(AccountAccess(accounts = listOf(manager), active = manager, recordKind = AccountRecordKind.managed, canSwitch = true), offered))
    }

    @Test
    fun `the question names Apple Health only for a workout from there`() {
        assertEquals("workouts.delete.message.appleHealth", WorkoutDeletePolicy.messageKey("APPLE_HEALTH"))
        for (source in listOf("GARMIN", "MANUAL", "HEALTH_CONNECT")) assertEquals("workouts.delete.message", WorkoutDeletePolicy.messageKey(source))
    }
}
