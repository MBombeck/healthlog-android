package dev.healthlog.android.screens.timeline

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Opening across. The session behind it is tested with the store. */
class TimelineAcrossTests {
    @Test
    fun `unless the module is off, and only on a phone`() {
        assertTrue(TimelineAcrossCover.opensAcross(moduleOn = true, compactPhone = true))
        assertTrue(TimelineAcrossCover.opensAcross(moduleOn = null, compactPhone = true))
        assertFalse(TimelineAcrossCover.opensAcross(moduleOn = false, compactPhone = true))
        assertFalse(TimelineAcrossCover.opensAcross(moduleOn = true, compactPhone = false))
    }
}
