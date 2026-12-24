package dev.healthlog.android.stores

import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RevalidationGateTests {
    private val gate = RevalidationGate(ttl = 60.0)
    private val start: Instant = Instant.parse("2026-12-23T08:00:00Z")

    @Test
    fun `old before the first load and from the end of the minute on`() {
        assertTrue(gate.isStale(now = start))
        gate.markLoaded(now = start)
        assertFalse(gate.isStale(now = start.plusSeconds(1)))
        assertFalse(gate.isStale(now = start.plusSeconds(59)))
        assertTrue(gate.isStale(now = start.plusSeconds(60)))
        assertTrue(gate.isStale(now = start.plusSeconds(120)))
    }

    @Test
    fun `every load begins a new minute`() {
        gate.markLoaded(now = start)
        assertTrue(gate.isStale(now = start.plusSeconds(90)))
        gate.markLoaded(now = start.plusSeconds(90))
        assertFalse(gate.isStale(now = start.plusSeconds(100)))
        gate.forget()
        assertTrue(gate.isStale(now = start.plusSeconds(100)))
    }
}
