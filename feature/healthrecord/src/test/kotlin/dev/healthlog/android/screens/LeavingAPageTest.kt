package dev.healthlog.android.screens

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.healthlog.android.designsystem.HLSheetBar
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.screens.illness.SymptomQuickEntryPage
import dev.healthlog.android.screens.lifecircumstances.LifeServerStub
import dev.healthlog.android.screens.lifecircumstances.text
import dev.healthlog.android.screens.shared.RelatedRecordDestination
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.util.localized
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** What a page keeps while another tab or another page is in front, and what a late answer may do. */
class LeavingAPageTest(private val variant: CaptureVariant) : HealthRecordCapture(variant) {
    @Before
    fun once() = assumeTrue(variant == CaptureVariant.germanLight)

    @Test
    fun `a symptom that is half noted stays while another tab is in front`() {
        val screen = tab("harness-symptom-stays", MoreRoute.illness) { world, leaveAndReturn ->
            push(world, PushedPage { SymptomQuickEntryPage(world.container, onBack = { world.container.appRouter.morePath.pop() }) })
            tap("symptoms.chip.headache")
            show("symptoms.edit.note")
            onNodeWithTag("symptoms.edit.note").performTextInput("Nach dem Essen")
            // Without a network the page could not read its symptoms again.
            world.mode = HealthRecordWorld.Mode.broken
            leaveAndReturn()
            waitForTag("symptoms.edit.note")
        }
        assertTrue(screen.elements.single { it.id == "symptoms.chip.headache" }.selected)
        assertTrue(screen.texts.any { it.text == "Nach dem Essen" })
    }

    @Test
    fun `without a symptom the first one is added right there, and picked`() {
        val world = HealthRecordWorld()
        var made: String? = null
        world.handler = { method, path, body ->
            when {
                path != "/api/symptoms/definitions" -> null
                method == "POST" -> {
                    made = body
                    200 to """{"data":$AURA,"error":null}"""
                }
                else -> 200 to """{"data":{"definitions":[${if (made == null) "" else AURA}],"limit":30},"error":null}"""
            }
        }
        val screen = page("harness-first-symptom", MoreRoute.illness, world) {
            push(world, PushedPage { SymptomQuickEntryPage(world.container, onBack = {}) })
            press("symptoms.quick.none.add")
            waitForTag("symptoms.manage.name")
            onNodeWithTag("symptoms.manage.name").performTextInput("Aura")
            press(HLSheetBar.confirmIdentifier)
            waitForTag("symptoms.chip.aura")
        }
        assertEquals("""{"label":"Aura","icon":"Tag"}""", made)
        assertTrue(screen.elements.single { it.id == "symptoms.chip.aura" }.selected)
    }

    private companion object {
        const val AURA = """{"id":"aura","label":"Aura","icon":"Tag","isActive":true,"sortOrder":0}"""
    }

    @Test
    fun `the questionnaire keeps its answers, and the second try of a lost entry is the same entry`() {
        val world = HealthRecordWorld()
        val server = LifeServerStub(world)
        fun posts() = server.requests.filter { it.method == "POST" && it.path == LifeServerStub.AUDIT_C }
        tab("harness-questionnaire-stays", MoreRoute.lifeCircumstances, world) { _, leaveAndReturn ->
            tap("life.section.alcohol.header")
            tap("life.auditC.start")
            for (item in 0..2) tap("life.auditC.item.$item.option.1")
            server.losesAnswers = true
            tap("life.auditC.submit")
            waitForTag("life.auditC.error")
            leaveAndReturn()
            server.losesAnswers = false
            val before = posts().size
            tap("life.auditC.submit")
            waitFor { posts().size > before }
            waitForTag("life.auditC.result")
        }
        assertEquals(1, posts().map { it.body.text("externalId") }.toSet().size)
        assertEquals("the server has it once", 1, server.entries.size)
    }

    @Test
    fun `a record that was found stays without a network`() {
        val link = RelatedLink(RelatedLink.Kind.conditionEpisode, "cold", "Erkältung")
        val screen = tab("harness-related-stays", MoreRoute.vaccinations) { world, leaveAndReturn ->
            push(world, PushedPage { RelatedRecordDestination(link, world.container, world.routes, onBack = { world.container.appRouter.morePath.pop() }) })
            waitForTag("illness.detail.logDay")
            world.mode = HealthRecordWorld.Mode.broken
            leaveAndReturn()
        }
        assertTrue(screen.elements.any { it.id == "illness.detail.logDay" })
        assertTrue(screen.elements.none { it.id == "related.open.failed" })
    }

    @Test
    fun `the answer to a deletion leaves the page alone that was opened meanwhile`() {
        val world = HealthRecordWorld()
        val answer = CountDownLatch(1)
        world.handler = { method, _, _ ->
            if (method == "DELETE") answer.await()
            null
        }
        val path = world.container.appRouter.morePath
        page("harness-late-deletion", MoreRoute.vaccinations, world) {
            tap("vaccinations.list.row")
            press("vaccinations.detail.menu")
            onAllNodesWithText(localized("Delete")).onLast().performClick()
            waitForText(localized("vaccinations.deleteTitle"))
            onAllNodesWithText(localized("Delete")).onLast().performClick()
            waitFor { world.asked.any { it.method == "DELETE" } }
            press("BackButton")
            tap("vaccinations.list.row")
            answer.countDown()
            // The answer finds its way back while the page is looked at.
            repeat(20) {
                Thread.sleep(10)
                waitForIdle()
            }
        }
        assertEquals("the second dose is still open", 1, path.size)
    }
}
