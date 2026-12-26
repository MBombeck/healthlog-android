package dev.healthlog.android.screens.settings.sub

import org.junit.Assert.assertEquals
import org.junit.Test

/** From `VendorMonitorPathTests.swift`. */
class VendorMonitorPathTests {
    @Test
    fun `three steps in order, measure, write, pick up`() =
        assertEquals(listOf("devices.vendorApp.step.measure", "devices.vendorApp.step.write", "devices.vendorApp.step.pickUp"), VendorMonitorPath.steps)
}
