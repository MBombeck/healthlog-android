package dev.healthlog.android.repositories

import dev.healthlog.android.models.WorkoutIngestDTO
import dev.healthlog.android.models.withRoute
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A track leaves the phone only when this person switched it on and the server takes it. Swift: in `WorkoutRouteWireTests.swift`. */
class WorkoutRouteOptInTests {
    private fun defaults(version: String?, owner: String? = null) =
        InMemoryUserDefaults(version?.let { mapOf(KnownServerVersion.defaultsKey to it) }.orEmpty()).also { defaults ->
            owner?.let { WorkoutRouteOptIn.set(true, ownerUserID = it, defaults = defaults) }
        }

    private fun dto(id: String) = Instant.ofEpochSecond(1_762_340_000).let {
        WorkoutIngestDTO(sportType = "running", startedAt = it, endedAt = it.plusSeconds(1800), externalId = id)
    }

    @Test
    fun `from 1_44 on, and only for the one who switched it on`() {
        for ((version, on, expected) in listOf(
            Triple(null, true, false), Triple("1.43.9", true, false), Triple("1.44.0", false, false), Triple("1.44.0", true, true),
            Triple("1.47.0", true, true),
        )) {
            val defaults = defaults(version, owner = if (on) "user-A" else null)
            assertEquals("$version $on", expected, WorkoutRouteOptIn.allowsUpload(ownerUserID = "user-A", defaults = defaults))
            for (other in listOf("user-B", " ", null)) assertFalse("$other", WorkoutRouteOptIn.allowsUpload(ownerUserID = other, defaults = defaults))
        }
    }

    @Test
    fun `switched off nothing is left of it`() {
        val defaults = defaults("1.47.0", owner = "user-A")
        WorkoutRouteOptIn.set(false, ownerUserID = "user-A", defaults = defaults)
        assertFalse(WorkoutRouteOptIn.isOn(ownerUserID = "user-A", defaults = defaults))
        assertFalse(WorkoutRouteOptIn.key(ownerUserID = "user-A") in defaults.keys)
    }

    @Test
    fun `without the permission every track is taken off, and the rest goes`() {
        val track = WorkoutIngestDTO.Route(WorkoutIngestDTO.Route.Geometry(listOf(listOf(2.0, 1.0), listOf(2.0, 1.1))))
        val batch = listOf(dto("a").withRoute(track), dto("b"))
        val denied = WorkoutRouteOptIn.enforce(batch, allowed = false)
        assertTrue(denied.stripped)
        assertTrue(denied.workouts.all { it.route == null })
        assertEquals(listOf("a", "b"), denied.workouts.map { it.externalId })
        assertEquals(WorkoutRouteOptIn.Gated(batch, stripped = false), WorkoutRouteOptIn.enforce(batch, allowed = true))
        assertFalse(WorkoutRouteOptIn.enforce(listOf(dto("c")), allowed = false).stripped)
    }
}
