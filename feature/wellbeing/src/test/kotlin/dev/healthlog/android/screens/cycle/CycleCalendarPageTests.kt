package dev.healthlog.android.screens.cycle

import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.AccountRecordKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.URI

/** The way to the calendar subscription, which only the browser can set up. */
class CycleCalendarPageTests {
    private fun url(text: String) = URI(text)

    @Test
    fun `the row opens the cycle settings of the configured server`() {
        val pages = mapOf(
            "https://health.example.org" to "https://health.example.org/cycle?tab=settings",
            "https://example.org/healthlog/" to "https://example.org/healthlog/cycle?tab=settings",
        )
        for ((server, page) in pages) assertEquals(page, CycleCalendarPage.url(url(server), AccountAccess.ownerOnly).toString())
    }

    @Test
    fun `no row without a server or on a record that is not the person's own`() {
        assertNull(CycleCalendarPage.url(null, AccountAccess.ownerOnly))
        for (kind in AccountRecordKind.entries - AccountRecordKind.self) {
            assertNull(kind.name, CycleCalendarPage.url(url("https://health.example.org"), AccountAccess(emptyList(), active = null, recordKind = kind, canSwitch = true)))
        }
    }
}
