package dev.healthlog.android.screens.visits

import androidx.compose.ui.semantics.error
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.screens.DOCUMENTS
import dev.healthlog.android.screens.FiledRecordsCapture
import dev.healthlog.android.screens.RecordsWorld
import dev.healthlog.android.screens.RecordsWorld.State
import dev.healthlog.android.screens.jpeg
import dev.healthlog.android.screens.paper
import dev.healthlog.android.screens.readsDocuments
import dev.healthlog.android.screens.withVault
import dev.healthlog.android.screens.withVisits
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.util.localized
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The visits, their procedures and the address book in every state. */
class VisitsCapture(variant: CaptureVariant) : FiledRecordsCapture(variant) {
    private fun visits(change: RecordsWorld.() -> Unit = {}) = world { withVault().withVisits().change() }

    @Test fun list() {
        val screen = page("visits", MoreRoute.visits, visits(), "visits.list.row") {
            // At the largest size it stands below the edge.
            onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasTestTag("visits.openProcedures"))
            onAllNodes(hasScrollToNodeAction()).onLast().performScrollToIndex(0)
        }
        assertTrue("only a visit that did not take place says so", screen.texts.any { localized("visit.status.cancelled") in it.text })
    }

    @Test fun empty() {
        page("visits-empty", MoreRoute.visits, world { instead["GET encounters"] = 200 to """{"upcoming":[],"past":[]}""" }, "visits.empty.add")
    }

    @Test fun routeMissing() {
        page("visits-unavailable", MoreRoute.visits, world { instead["GET encounters"] = 404 to """{"data":null,"error":"no route"}""" }, "visits.empty")
    }

    @Test fun loading() {
        page("visits-loading", MoreRoute.visits, world(State.silent), settled = null)
    }

    @Test fun failed() {
        page("visits-failed", MoreRoute.visits, world(State.refused), settled = null) { waitForText("async.list.error.title") }
    }

    @Test fun offline() {
        val world = visits()
        runBlocking { world.container.visitsStore.load() }
        world.goOffline()
        page("visits-offline", MoreRoute.visits, world, "visits.list.row")
    }

    @Test fun detail() {
        page("visit", MoreRoute.visits, visits(), "visits.list.row") {
            tap("visits.list.row")
            waitFor("related.row.document")
            waitFor("visits.questions.row")
        }
    }

    /** The end of the page: the questions, the line for another one, and what is filed against the visit. */
    @Test fun detailBelow() {
        page("visit-below", VisitRoute("v1"), visits(), "related.row.document") {
            onAllNodesWithTag("related.row.medication", useUnmergedTree = true).onFirst().performScrollTo()
            onNodeWithTag("related.row.document", useUnmergedTree = true).performClick()
        }
        assertEquals(listOf("d1"), openedAddresses)
    }

    @Test fun procedure() {
        page("visit-procedure", VisitRoute("v4"), visits(), "visits.detail.outcome")
    }

    @Test fun menu() {
        page("visit-menu", VisitRoute("v1"), visits(), "visits.detail.facts") {
            tap("visits.detail.menu")
            waitFor("visits.detail.edit")
        }
    }

    @Test fun gone() {
        page("visit-gone", VisitRoute("gone"), visits { instead["GET encounters/gone"] = 404 to """{"data":null,"error":"gone","errorCode":"encounters.notFound"}""" }, "visits.detail.notFound")
    }

    @Test fun detailFailed() {
        page("visit-failed", VisitRoute("v1"), world { instead["GET encounters/v1"] = 503 to "{}" }, "async.list.error.retry")
    }

    /** A question no server took stays on the visit, and a tap says what can be done. */
    @Test fun refusedQuestion() {
        val world = visits { instead["POST encounters/v1/questions"] = 422 to """{"data":null,"error":"refused","errorCode":"encounters.questions.invalid"}""" }
        page("visit-question-refused", VisitRoute("v1"), world, "visits.questions.add") {
            onNodeWithTag("visits.questions.add", useUnmergedTree = true).performScrollTo().performTextInput("Brauche ich eine Überweisung?")
            onNodeWithTag("visits.questions.add", useUnmergedTree = true).performImeAction()
            waitFor("visits.questions.refused")
            // Typing moved the page, how far depends on when the answer came: from the top the way is always the same.
            show("visits.detail.facts")
            show("visits.questions.refused")
            tap("visits.questions.refused")
            waitForText("settings.hkdiag.held_resend")
        }
    }

    @Test fun new() {
        val world = visits()
        page("visit-new", MoreRoute.visits, world, "visits.list.row") {
            tap("visits.toolbar.add")
            waitFor("visits.form.date")
        }
    }

    @Test fun newSaved() {
        val world = visits()
        drive({ VisitSheet(world.container, VisitSheetTarget.New()) }) {
            type("visits.form.reason", "Vorsorge")
            onNodeWithTag("hl.sheet.confirm", useUnmergedTree = true).performClick()
            waitUntil(TIMEOUT) { waitForIdle(); world.writes.isNotEmpty() }
        }
        assertTrue(world.writes.toString(), world.writes.single().startsWith("POST encounters ") && "\"reason\":\"Vorsorge\"" in world.writes.single())
    }

    @Test fun edit() {
        val container = visits().container
        sheet("visit-edit", "visits.form.status") { VisitSheet(container, VisitSheetTarget.Edit("v1")) }
    }

    /** Below: the notes and what is filed against it, with how many. */
    @Test fun editBelow() {
        val container = visits().container
        sheet("visit-edit-below", "visits.form.status", before = { show("visits.form.links.conditions") }) { VisitSheet(container, VisitSheetTarget.Edit("v1")) }
    }

    @Test fun editProcedure() {
        val container = visits().container
        sheet("visit-edit-procedure", "visits.form.bodySite", before = { show("visits.form.outcome") }) { VisitSheet(container, VisitSheetTarget.Edit("v4")) }
    }

    @Test fun editFailed() {
        val container = world { instead["GET encounters/v1"] = 503 to "{}" }.container
        sheet("visit-edit-failed", "async.list.error.retry") { VisitSheet(container, VisitSheetTarget.Edit("v1")) }
    }

    /** Nothing typed is lost when the server says no. */
    @Test fun saveRefused() {
        val container = visits { instead["POST encounters"] = 422 to """{"data":null,"error":"refused"}""" }.container
        sheet("visit-refused", "visits.form.reason", before = {
            type("visits.form.reason", "Vorsorge")
            onNodeWithTag("hl.sheet.confirm", useUnmergedTree = true).performClick()
            show("visits.form.error")
        }) { VisitSheet(container, VisitSheetTarget.New()) }
    }

    @Test fun links() {
        val container = visits().container
        sheet("visit-links", "visits.form.links.conditions", before = {
            show("visits.form.links.conditions")
            tap("visits.form.links.conditions")
            waitFor("visits.link.option")
        }) { VisitSheet(container, VisitSheetTarget.Edit("v1")) }
    }

    @Test fun doctors() {
        val container = visits().container
        sheet("visit-doctors", "practitioners.field", before = {
            tap("practitioners.field")
            waitFor("practitioners.option")
        }) { VisitSheet(container, VisitSheetTarget.Edit("v1")) }
    }

    @Test fun procedures() {
        page("visits-procedures", ProceduresRoute, visits(), "visits.procedures.row")
    }

    @Test fun proceduresEmpty() {
        page("visits-procedures-empty", ProceduresRoute, world { instead["encounters/procedures"] = 200 to """{"procedures":[]}""" }, settled = null) { waitForText("visits.procedures.empty") }
    }

    @Test fun addressBook() {
        page("practitioners", PractitionersRoute, visits(), "practitioners.row")
    }

    @Test fun addressBookEmpty() {
        page("practitioners-empty", PractitionersRoute, world { instead["GET practitioners"] = 200 to "[]" }, "practitioners.empty.add")
    }

    @Test fun addressBookFailed() {
        page("practitioners-failed", PractitionersRoute, world(State.refused), settled = null) { waitForText("async.list.error.title") }
    }

    /** A known practice stands under the field while it is typed. */
    @Test fun newPractitioner() {
        page("practitioner-new", PractitionersRoute, visits(), "practitioners.row") {
            tap("practitioners.add")
            type("practitioners.field.practice", "Praxis")
            waitFor("practitioners.suggestion")
        }
    }

    @Test fun editPractitioner() {
        page("practitioner-edit", PractitionersRoute, visits(), "practitioners.row") {
            onAllNodesWithTag("practitioners.row", useUnmergedTree = true).onLast().performClick()
            waitFor("practitioners.field.phone")
        }
    }
}
