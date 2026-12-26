package dev.healthlog.android.screens.sharing

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import dev.healthlog.android.models.ReportWindow
import dev.healthlog.android.screens.CoachWorld
import dev.healthlog.android.screens.settings.sub.ShareLinkRow
import dev.healthlog.android.screens.settings.sub.ShareWithClinicianScreen
import dev.healthlog.android.screens.tapTag
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.SharingRoute
import dev.healthlog.android.stores.UnifiedSharingStore
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val CAPABILITIES =
    """{"apiContractVersion":"1.51.0","share":{"supported":true,"maxDays":90,"reportDownload":["fhir","pdf"],"selectionVersion":2,"groups":["vitals","labs","medications","sensitive"],"leaves":["WEIGHT","PULSE","LAB_RESULTS","MEDICATION_LIST","MOOD","INSURANCE"],"labels":{"WEIGHT":"Weight","PULSE":"Pulse","LAB_RESULTS":"Lab results","MEDICATION_LIST":"Medication list","MOOD":"Mood","INSURANCE":"Insurance"}}}"""
private const val SAVED = """{"profile":{"v":2,"leaves":["WEIGHT","PULSE","INSURANCE"],"format":"pdf","rangeDays":90,"includeCharts":true}}"""

private fun link(id: String, label: String, opened: Int, retired: Boolean = false) =
    """{"id":"$id","label":"$label","createdAt":"2026-11-14T22:13:20Z","expiresAt":"2026-12-20T22:13:20Z","rangeStart":"2026-08-16T22:13:20Z","rangeEnd":null,"revokedAt":null,"accessCount":$opened,"lastAccessAt":null,"active":${!retired},"allowFhirApi":false,"documentOnly":false,"needsReselection":$retired,"protected":true,"resourceTypes":[]"""

/** A new link with what only its answer carries. */
private val MINTED = link("link-9", "Dr. Test", 0) + ""","token":"example","passphrase":"river-lamp-stone","shareUrl":"https://health.example.org/c/example","qrUrl":"https://health.example.org/c/example#k=river-lamp-stone"}"""

/** The page that shares the record, from nothing chosen to what came out of it, and the links that are out already. */
class UnifiedSharingCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private val account = CoachWorld.account + mapOf("GET /api/meta/capabilities" to CAPABILITIES, "GET /api/auth/me/report-selection" to SAVED, "PUT /api/auth/me/report-selection" to SAVED)

    private fun page(name: String, world: CoachWorld, route: SharingRoute = SharingRoute(), before: ComposeContentTestRule.() -> Unit) =
        capture(name, before = before) { world.Page { UnifiedSharingScreen(world.container, route, it) } }

    private fun ComposeContentTestRule.show(tag: String) {
        waitForTag(tag)
        settle()
        onNodeWithTag(tag).performScrollTo()
    }

    @Test
    fun nothingChosen() {
        val screen = page("sharing", CoachWorld(account - "GET /api/auth/me/report-selection" + ("GET /api/auth/me/report-selection" to """{"profile":null}"""))) { waitForTag("sharing.unified.summary") }
        assertTrue(screen.elements.any { it.id == "sharing.unified.selectAll" })
    }

    @Test
    fun needsForm() {
        page("sharing-needs-form", CoachWorld(account)) { show("sharing.unified.produce.needsForm") }
    }

    /** The insurance is chosen and a link takes none: it goes, and the page says so. */
    @Test
    fun linkDrops() {
        page("sharing-link", CoachWorld(account)) {
            waitForTag("sharing.unified.summary")
            tapTag("sharing.unified.form.link")
            show("sharing.unified.dropped")
        }
    }

    @Test
    fun linkMade() {
        val world = CoachWorld(account + ("POST /api/share-links" to MINTED) + ("GET /api/share-links" to """{"shareLinks":[]}"""))
        page("sharing-link-made", world, SharingRoute(UnifiedSharingStore.OutputForm.link)) {
            waitForTag("sharing.unified.summary")
            show("sharing.unified.link.label")
            onNodeWithTag("sharing.unified.link.label").performTextInput("Dr. Test")
            tapTag("sharing.unified.produce")
            show("shareLink.token.share")
        }
        assertEquals(1, world.asked.count { it == "POST /api/share-links" })
    }

    @Test
    fun report() {
        page("sharing-pdf", CoachWorld(account), SharingRoute(UnifiedSharingStore.OutputForm.pdf)) { show("sharing.unified.practiceName") }
    }

    @Test
    fun reportRefused() {
        page("sharing-pdf-refused", CoachWorld(account), SharingRoute(UnifiedSharingStore.OutputForm.pdf)) {
            waitForTag("sharing.unified.summary")
            tapTag("sharing.unified.produce")
            show("sharing.unified.error")
        }
    }

    /** Everything is ticked, and the page says what goes along with it; the sections fold out one by one. */
    @Test
    fun everything() {
        val screen = page("sharing-everything", CoachWorld(account)) {
            waitForTag("sharing.unified.summary")
            tapTag("sharing.unified.selectAll")
            show("sharing.unified.selectAll.consequence")
        }
        assertTrue(screen.elements.any { it.id == "sharing.unified.leaf.WEIGHT" })
    }

    /** A link to nothing is none: the page asks for a section first. */
    @Test
    fun linkWithoutSection() {
        page("sharing-link-empty", CoachWorld(account), SharingRoute(UnifiedSharingStore.OutputForm.link)) {
            waitForTag("sharing.unified.summary")
            tapTag("sharing.unified.clear")
            show("sharing.unified.emptySelection.pickSection")
        }
    }

    @Test
    fun reportLanguage() {
        page("sharing-report-language", CoachWorld(account), SharingRoute(UnifiedSharingStore.OutputForm.pdf)) {
            waitForTag("sharing.unified.summary")
            tapTag("sharing.unified.advanced")
            settle()
            show("sharing.unified.reportLanguage")
        }
    }

    private fun bundle(entries: String) = "GET /api/fhir/Patient/\$everything" to """raw:{"resourceType":"Bundle","type":"searchset","total":1,"entry":[$entries]}"""

    @Test
    fun fileMade() {
        page("sharing-fhir-made", CoachWorld(account + bundle("""{"resource":{"resourceType":"Observation","id":"o1"}}""")), SharingRoute(UnifiedSharingStore.OutputForm.fhir)) {
            waitForTag("sharing.unified.summary")
            tapTag("sharing.unified.produce")
            show("sharing.unified.result.share")
        }
    }

    /** An empty bundle is no file, and no error either. */
    @Test
    fun emptyBundle() {
        val screen = page("sharing-fhir-empty", CoachWorld(account + bundle("")), SharingRoute(UnifiedSharingStore.OutputForm.fhir)) {
            waitForTag("sharing.unified.summary")
            tapTag("sharing.unified.produce")
            show("sharing.unified.emptyBundle")
        }
        assertFalse(screen.elements.any { it.id == "sharing.unified.result.share" || it.id == "sharing.unified.error" })
    }

    @Test
    fun fromTheVisit() {
        val route = SharingRoute(UnifiedSharingStore.OutputForm.zip, window = ReportWindow.of(from = "2026-09-12", to = "2026-12-04"))
        page("sharing-visit-days", CoachWorld(account), route) { show("sharing.unified.period.window") }
    }

    @Test
    fun selectionRefused() {
        page("sharing-refused", CoachWorld(CoachWorld.account)) { waitForTag("sharing.unified.retry") }
    }

    @Test
    fun loading() {
        page("sharing-loading", CoachWorld(account, silent = setOf("GET /api/meta/capabilities"))) { waitFor(hasText(localized("sharing.unified.what.title"))) }
    }

    @Test
    fun offline() {
        page("sharing-offline", CoachWorld(account, online = false)) { waitForTag("sharing.unified.retry") }
    }

    // MARK: - The links

    private fun links(name: String, world: CoachWorld, before: ComposeContentTestRule.() -> Unit) = capture(name, before = before) { world.Page { ShareWithClinicianScreen(world.container, it) } }

    @Test
    fun links() {
        val all = listOf(link("link-1", "Dr. Test", 3), link("link-2", "Physiotherapy", 0), link("link-3", "Eye doctor", 1, retired = true)).joinToString(",") { "$it}" }
        links("share-links", CoachWorld(account + ("GET /api/share-links" to """{"shareLinks":[$all]}"""))) { waitForTag("settings.shareLinks.revoke") }
    }

    @Test
    fun noLinks() {
        links("share-links-empty", CoachWorld(account + ("GET /api/share-links" to """{"shareLinks":[]}"""))) { waitForTag("settings.shareLinks.empty") }
    }

    @Test
    fun linksRefused() {
        val screen = links("share-links-refused", CoachWorld(account)) { waitForTag("settings.shareLinks.error") }
        assertFalse("no answer is not no link", screen.elements.any { it.id == "settings.shareLinks.empty" })
    }

    // MARK: - Words

    @Test
    fun `every form and every period has words of its own`() {
        val forms = UnifiedSharingStore.OutputForm.entries
        assertEquals(forms.size, forms.map(UnifiedSharingCopy::formTitle).toSet().size)
        assertEquals(forms.size, forms.map(UnifiedSharingCopy::formBody).toSet().size)
        assertEquals(forms.size, forms.map(UnifiedSharingCopy::formSymbol).toSet().size)
        assertEquals(4, UnifiedSharingStore.periodOptions.map(UnifiedSharingCopy::periodLabel).toSet().size)
        assertFalse(forms.map(UnifiedSharingCopy::formBody).any { it.startsWith("sharing.") })
        assertNotEquals(ShareLinkRow.openedText(0), ShareLinkRow.openedText(2))
    }

    @Test
    fun `the span names its last full day, and the end of a link lies between tomorrow and 90 days`() {
        val zone = ZoneId.of("Europe/Berlin")
        val now = Instant.parse("2026-11-30T09:41:00Z")
        val span = UnifiedSharingScreen.lookBack(30, now, zone)
        assertEquals(Instant.parse("2026-10-30T23:00:00Z"), span.start)
        assertEquals(now, span.end)
        assertNull(UnifiedSharingScreen.periodLine(null))
        assertNull(UnifiedSharingScreen.periodLine(ReportWindow.Interval(now, now)))
        val days = UnifiedSharingScreen.expiryRange(now, zone)
        assertEquals(Instant.parse("2026-12-01T09:41:00Z"), days.start)
        assertEquals(Instant.parse("2027-02-28T09:41:00Z"), days.endInclusive)
    }
}
