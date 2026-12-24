package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.ReportWindow
import dev.healthlog.android.repositories.ReportSelectionRepository
import dev.healthlog.android.repositories.ServerCapabilitiesRepository
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.iso8601
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** From `NextVisitWindowTests.swift`: the sharing page opened from the next visit. */
class SharingVisitWindowTests : StoreTest() {
    private val now = Instant.parse("2026-11-05T10:00:00Z")
    private val visit = checkNotNull(ReportWindow.of(from = "2026-08-12", to = "2026-11-18"))

    private suspend fun store(): UnifiedSharingStore {
        server.answer = {
            Answer.data(
                if (it.url.encodedPath == "/api/meta/capabilities") {
                    """{"apiContractVersion":"1.51.0","share":{"supported":true,"maxDays":90,"reportDownload":["fhir","pdf"],"selectionVersion":2,"groups":["vitals"],"leaves":["WEIGHT","PULSE"]}}"""
                } else {
                    """{"profile":null}"""
                },
            )
        }
        val profile = ReportSelectionStore(capabilities = ServerCapabilitiesRepository(world.api), profiles = ReportSelectionRepository(world.api))
        val store = UnifiedSharingStore(profile = profile, form = UnifiedSharingStore.OutputForm.pdf, now = { now }, calendar = Calendar(ZoneId.of("Europe/Berlin")))
        store.load()
        store.selectAll()
        return store
    }

    @Test
    fun `the days of the visit reach the file, the package and the link, and leave the period alone`() = onMain {
        val store = store()
        val days = store.periodDays
        assertNull(store.pdfArguments(locale = "de")?.window)
        assertEquals(days, store.exportRange.days)
        store.presetWindow(visit)
        assertEquals(visit, store.pdfArguments(locale = "de")?.window)
        assertEquals(days, store.periodDays)
        store.setOutputForm(UnifiedSharingStore.OutputForm.zip)
        val range = checkNotNull(store.packageRequest()).range
        assertEquals("2026-08-11T22:00:00Z", range?.startDate)
        assertEquals("it stops at now, not at the visit", "2026-11-05T10:00:00Z", range?.endDate)
        assertNull(range?.days)
        store.setOutputForm(UnifiedSharingStore.OutputForm.link)
        store.linkLabel = "Dr. Weber"
        assertEquals("2026-08-11T22:00:00Z", checkNotNull(store.shareLinkBody()).rangeStart)
        assertNull(store.shareLinkBody()?.rangeEnd)
    }

    @Test
    fun `a period, FHIR and the end of the session end the preset`() = onMain {
        val store = store()
        store.presetWindow(visit)
        store.chooseLookBack(30)
        assertNull(store.window)
        assertEquals(30, store.periodDays)
        store.presetWindow(visit)
        store.setOutputForm(UnifiedSharingStore.OutputForm.fhir)
        assertNull(store.window)
        store.presetWindow(visit)
        assertNull("FHIR cannot carry the days", store.window)
        store.setOutputForm(UnifiedSharingStore.OutputForm.pdf)
        store.presetWindow(visit)
        store.clearOnLogout()
        assertNull(store.window)
    }
}
